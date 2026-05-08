package com.apkvault.app.utils

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.documentfile.provider.DocumentFile
import com.apkvault.app.model.RestoreItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.zip.ZipInputStream

object RestoreRepository {

    private const val TAG = "RestoreRepository"

    // -------------------------------------------------------------------------
    // Scan a folder for backup files
    // -------------------------------------------------------------------------

    suspend fun scanRestoreFolder(
        context: Context,
        folderUri: Uri
    ): List<RestoreItem> = withContext(Dispatchers.IO) {
        val docFolder = DocumentFile.fromTreeUri(context, folderUri)
            ?: return@withContext emptyList()

        val items = mutableListOf<RestoreItem>()
        val files = docFolder.listFiles()

        // Pair .apk / .apks files with their sidecar .txt metadata if present
        val apkFiles = files.filter { f ->
            f.isFile && (f.name?.endsWith(".apk") == true || f.name?.endsWith(".apks") == true)
        }

        val metaFiles = files.filter { f -> f.isFile && f.name?.endsWith(".txt") == true }

        for (apkFile in apkFiles) {
            val apkName = apkFile.name ?: continue
            val isSplit = apkName.endsWith(".apks")

            // Try to find a sidecar metadata file with matching base name
            val baseName = apkName.substringBeforeLast(".")
            val meta = metaFiles.find { it.name?.startsWith(baseName) == true }

            val metadata = if (meta != null) parseMetadata(context, meta.uri) else emptyMap()

            val displayName = metadata["App Name"]
                ?: apkName.replace(Regex("_\\d{8}_\\d{6}.*"), "").replace("_", " ").trim()
            val packageName = metadata["Package"] ?: ""
            val versionName = metadata["Version Name"] ?: extractVersionFromName(apkName)
            val backupDate = metadata["Backup Date"] ?: "Unknown"
            val fileSize = apkFile.length()

            // Check if already installed (same package)
            val alreadyInstalled = if (packageName.isNotEmpty()) {
                isPackageInstalled(context, packageName)
            } else false

            items.add(
                RestoreItem(
                    displayName = displayName,
                    packageName = packageName,
                    versionName = versionName,
                    backupDate = backupDate,
                    fileUri = apkFile.uri,
                    isSplitBundle = isSplit,
                    fileSizeBytes = fileSize,
                    installStatus = if (alreadyInstalled)
                        com.apkvault.app.model.InstallStatus.ALREADY_INSTALLED
                    else
                        com.apkvault.app.model.InstallStatus.IDLE
                )
            )
        }

        items.sortBy { it.displayName.lowercase() }
        items
    }

    private fun parseMetadata(context: Context, uri: Uri): Map<String, String> {
        return try {
            val result = mutableMapOf<String, String>()
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BufferedReader(InputStreamReader(stream)).forEachLine { line ->
                    val colonIdx = line.indexOf(':')
                    if (colonIdx > 0) {
                        val key = line.substring(0, colonIdx).trim()
                        val value = line.substring(colonIdx + 1).trim()
                        if (key.isNotEmpty() && value.isNotEmpty()) result[key] = value
                    }
                }
            }
            result
        } catch (e: Exception) {
            Log.w(TAG, "Failed to parse metadata: ${e.message}")
            emptyMap()
        }
    }

    private fun extractVersionFromName(filename: String): String {
        // Pattern: AppName_1.2.3_20240101_120000.apk
        val versionRegex = Regex("_(\\d+\\.\\d+[\\d.]*)_")
        return versionRegex.find(filename)?.groupValues?.getOrNull(1) ?: "unknown"
    }

    private fun isPackageInstalled(context: Context, packageName: String): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= 33) {
                context.packageManager.getPackageInfo(
                    packageName,
                    PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(packageName, 0)
            }
            true
        } catch (e: PackageManager.NameNotFoundException) {
            false
        }
    }

    // -------------------------------------------------------------------------
    // Install a single APK or .apks bundle via PackageInstaller
    // -------------------------------------------------------------------------

    /**
     * Installs one [item]. Emits status strings for UI feedback.
     * The actual system install dialog is triggered by the PackageInstaller session commit.
     */
    fun installApk(
        context: Context,
        item: RestoreItem
    ): Flow<InstallEvent> = flow {
        emit(InstallEvent.Progress("Preparing install session…"))

        try {
            if (item.isSplitBundle) {
                installSplitBundle(context, item).collect { emit(it) }
            } else {
                installSingleApk(context, item).collect { emit(it) }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Install failed for ${item.displayName}", e)
            emit(InstallEvent.Failure("Install error: ${e.message}"))
        }
    }.flowOn(Dispatchers.IO)

    // Single .apk
    private fun installSingleApk(context: Context, item: RestoreItem): Flow<InstallEvent> = flow {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(item.packageName.ifEmpty { null })

        val sessionId = installer.createSession(params)
        val session = installer.openSession(sessionId)

        emit(InstallEvent.Progress("Copying APK into install session…"))

        context.contentResolver.openInputStream(item.fileUri)?.use { apkStream ->
            session.openWrite("base.apk", 0, item.fileSizeBytes).use { out ->
                apkStream.copyTo(out, bufferSize = 65_536)
                session.fsync(out)
            }
        } ?: run {
            session.abandon()
            emit(InstallEvent.Failure("Cannot read APK file"))
            return@flow
        }

        emit(InstallEvent.Progress("Committing session — system installer will appear…"))
        commitSession(context, session, sessionId)
        emit(InstallEvent.SessionCommitted(sessionId))
    }

    // Split .apks bundle (ZIP containing base.apk + split_N.apk)
    private fun installSplitBundle(context: Context, item: RestoreItem): Flow<InstallEvent> = flow {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(item.packageName.ifEmpty { null })

        val sessionId = installer.createSession(params)
        val session = installer.openSession(sessionId)

        emit(InstallEvent.Progress("Extracting split APKs from bundle…"))

        var splitCount = 0
        context.contentResolver.openInputStream(item.fileUri)?.use { raw ->
            ZipInputStream(raw).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory && entry.name.endsWith(".apk")) {
                        val entryName = entry.name
                        emit(InstallEvent.Progress("Adding split: $entryName"))
                        session.openWrite(entryName, 0, entry.size).use { out ->
                            zip.copyTo(out, bufferSize = 65_536)
                            session.fsync(out)
                        }
                        splitCount++
                    }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }
        } ?: run {
            session.abandon()
            emit(InstallEvent.Failure("Cannot read .apks bundle"))
            return@flow
        }

        if (splitCount == 0) {
            session.abandon()
            emit(InstallEvent.Failure("No APK files found inside bundle"))
            return@flow
        }

        emit(InstallEvent.Progress("Committing $splitCount split(s) — system installer will appear…"))
        commitSession(context, session, sessionId)
        emit(InstallEvent.SessionCommitted(sessionId))
    }

    private fun commitSession(
        context: Context,
        session: PackageInstaller.Session,
        sessionId: Int
    ) {
        val intent = Intent(context, InstallResultReceiver::class.java).apply {
            putExtra(InstallResultReceiver.EXTRA_SESSION_ID, sessionId)
        }
        val flags = if (Build.VERSION.SDK_INT >= 31)
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        else
            PendingIntent.FLAG_UPDATE_CURRENT

        val pendingIntent = PendingIntent.getBroadcast(context, sessionId, intent, flags)
        session.commit(pendingIntent.intentSender)
        session.close()
    }

    sealed class InstallEvent {
        data class Progress(val message: String) : InstallEvent()
        data class SessionCommitted(val sessionId: Int) : InstallEvent()
        data class Failure(val error: String) : InstallEvent()
    }
}
