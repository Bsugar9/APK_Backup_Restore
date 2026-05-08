package com.apkvault.app.utils

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.documentfile.provider.DocumentFile
import com.apkvault.app.model.AppInfo
import com.apkvault.app.model.BackupResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import java.io.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

object AppRepository {

    private const val TAG = "AppRepository"
    private const val BUF_SIZE = 65_536

    // -------------------------------------------------------------------------
    // Load installed apps
    // -------------------------------------------------------------------------

    suspend fun loadInstalledApps(
        context: Context,
        includeSystem: Boolean = false
    ): List<AppInfo> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= 33) {
            PackageManager.GET_META_DATA.toLong() or
                    PackageManager.PackageInfoFlags.of(0L).value
        } else {
            PackageManager.GET_META_DATA.toLong()
        }

        val packages = if (Build.VERSION.SDK_INT >= 33) {
            pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(flags))
        } else {
            @Suppress("DEPRECATION")
            pm.getInstalledPackages(0)
        }

        packages.mapNotNull { pi ->
            try {
                val ai = pi.applicationInfo ?: return@mapNotNull null
                val isSystem = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0

                if (!includeSystem && isSystem) return@mapNotNull null
                if (ai.sourceDir == null) return@mapNotNull null

                // Collect split APK paths if any
                val splitPaths = ai.splitSourceDirs?.toList() ?: emptyList()

                AppInfo(
                    packageName = pi.packageName,
                    appName = pm.getApplicationLabel(ai).toString(),
                    versionName = pi.versionName ?: "unknown",
                    versionCode = if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else pi.versionCode.toLong(),
                    apkPath = ai.sourceDir,
                    splitApkPaths = splitPaths,
                    icon = pm.getApplicationIcon(ai),
                    isSystemApp = isSystem,
                    installDate = pi.firstInstallTime,
                    dataSize = 0L
                )
            } catch (e: Exception) {
                Log.w(TAG, "Skipping package: ${pi.packageName}", e)
                null
            }
        }.sortedBy { it.appName.lowercase() }
    }

    // -------------------------------------------------------------------------
    // Batch APK backup
    // -------------------------------------------------------------------------

    fun backupApks(
        context: Context,
        apps: List<AppInfo>,
        outputFolderUri: Uri
    ): Flow<BackupResult> = flow {
        val total = apps.size
        apps.forEachIndexed { index, app ->
            emit(
                BackupResult.Progress(
                    appName = app.appName,
                    packageName = app.packageName,
                    current = index + 1,
                    total = total,
                    message = "Backing up ${app.appName}…"
                )
            )
            val result = backupSingleApp(context, app, outputFolderUri)
            emit(result)
        }
    }.flowOn(Dispatchers.IO)

    private fun backupSingleApp(
        context: Context,
        app: AppInfo,
        outputFolderUri: Uri
    ): BackupResult {
        return try {
            val docFolder = DocumentFile.fromTreeUri(context, outputFolderUri)
                ?: return BackupResult.Failure(app.appName, app.packageName, "Cannot access output folder")

            val safeAppName = app.appName.replace(Regex("[^A-Za-z0-9._\\-]"), "_")
            val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val filesCreated = mutableListOf<String>()

            if (app.splitApkPaths.isEmpty()) {
                // Single APK — just copy it
                val fileName = "${safeAppName}_${app.versionName}_$timestamp.apk"
                val destFile = docFolder.createFile("application/vnd.android.package-archive", fileName)
                    ?: return BackupResult.Failure(app.appName, app.packageName, "Could not create output file")

                context.contentResolver.openOutputStream(destFile.uri)?.use { out ->
                    FileInputStream(app.apkPath).use { inp -> inp.copyTo(out, BUF_SIZE) }
                } ?: return BackupResult.Failure(app.appName, app.packageName, "Could not open output stream")

                filesCreated += fileName
            } else {
                // Split APKs — bundle all into one ZIP for easy restore
                val zipName = "${safeAppName}_${app.versionName}_${timestamp}_split.apks"
                val destFile = docFolder.createFile("application/zip", zipName)
                    ?: return BackupResult.Failure(app.appName, app.packageName, "Could not create ZIP output")

                context.contentResolver.openOutputStream(destFile.uri)?.buffered()?.let { rawOut ->
                    ZipOutputStream(rawOut).use { zos ->
                        // Write base APK
                        writeZipEntry(zos, File(app.apkPath), "base.apk")
                        // Write splits
                        app.splitApkPaths.forEachIndexed { i, splitPath ->
                            writeZipEntry(zos, File(splitPath), "split_${i}.apk")
                        }
                        // Write metadata
                        writeMetadataEntry(zos, app)
                    }
                } ?: return BackupResult.Failure(app.appName, app.packageName, "Could not open ZIP stream")

                filesCreated += zipName
            }

            // Write a small metadata sidecar file (preserves version/purchase info)
            val metaName = "${safeAppName}_${app.versionName}_$timestamp.txt"
            val metaFile = docFolder.createFile("text/plain", metaName)
            metaFile?.let {
                context.contentResolver.openOutputStream(it.uri)?.use { out ->
                    out.writer().use { w ->
                        w.write(buildMetadataText(app))
                    }
                }
                filesCreated += metaName
            }

            BackupResult.Success(app.appName, app.packageName, outputFolderUri.toString(), filesCreated)

        } catch (e: Exception) {
            Log.e(TAG, "Backup failed for ${app.packageName}", e)
            BackupResult.Failure(app.appName, app.packageName, e.message ?: "Unknown error")
        }
    }

    private fun writeZipEntry(zos: ZipOutputStream, file: File, entryName: String) {
        if (!file.exists()) return
        zos.putNextEntry(ZipEntry(entryName))
        FileInputStream(file).use { it.copyTo(zos, BUF_SIZE) }
        zos.closeEntry()
    }

    private fun writeMetadataEntry(zos: ZipOutputStream, app: AppInfo) {
        zos.putNextEntry(ZipEntry("metadata.txt"))
        zos.writer().apply {
            write(buildMetadataText(app))
            flush()
        }
        zos.closeEntry()
    }

    private fun buildMetadataText(app: AppInfo): String {
        val installDateStr = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(app.installDate))
        return buildString {
            appendLine("=== APK Vault Backup Metadata ===")
            appendLine("App Name     : ${app.appName}")
            appendLine("Package      : ${app.packageName}")
            appendLine("Version Name : ${app.versionName}")
            appendLine("Version Code : ${app.versionCode}")
            appendLine("Install Date : $installDateStr")
            appendLine("Backup Date  : ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())}")
            appendLine("Is System    : ${app.isSystemApp}")
            appendLine("Split APKs   : ${app.splitApkPaths.size}")
            appendLine()
            appendLine("NOTE: Keep this file with the APK to preserve version/purchase information.")
            appendLine("=== End of Metadata ===")
        }
    }

    // -------------------------------------------------------------------------
    // Decompile — extract main.pyc from APK
    // -------------------------------------------------------------------------

    fun extractPycFiles(
        context: Context,
        app: AppInfo,
        outputFolderUri: Uri
    ): Flow<BackupResult> = flow {
        emit(BackupResult.Progress(app.appName, app.packageName, 0, 1, "Scanning APK for .pyc files…"))

        try {
            val docFolder = DocumentFile.fromTreeUri(context, outputFolderUri)
                ?: run {
                    emit(BackupResult.Failure(app.appName, app.packageName, "Cannot access output folder"))
                    return@flow
                }

            val safeAppName = app.appName.replace(Regex("[^A-Za-z0-9._\\-]"), "_")
            val outDir = docFolder.createDirectory("${safeAppName}_decompiled")
                ?: run {
                    emit(BackupResult.Failure(app.appName, app.packageName, "Could not create output directory"))
                    return@flow
                }

            val allApkPaths = listOf(app.apkPath) + app.splitApkPaths
            val extractedFiles = mutableListOf<String>()

            for (apkPath in allApkPaths) {
                val apkFile = File(apkPath)
                if (!apkFile.exists()) continue

                try {
                    ZipFile(apkFile).use { zip ->
                        val entries = zip.entries().toList()
                        val pycEntries = entries.filter { entry ->
                            !entry.isDirectory && (
                                    entry.name.endsWith(".pyc") ||
                                            entry.name == "main.pyc" ||
                                            entry.name.contains("assets/") && entry.name.endsWith(".pyc")
                                    )
                        }

                        if (pycEntries.isEmpty()) {
                            Log.d(TAG, "No .pyc files in ${apkFile.name}")
                        }

                        pycEntries.forEachIndexed { i, entry ->
                            emit(BackupResult.Progress(
                                app.appName, app.packageName, i + 1, pycEntries.size,
                                "Extracting: ${entry.name}"
                            ))

                            // Flatten path and create safe filename
                            val safeEntryName = entry.name.replace('/', '_')
                            val outFile = outDir.createFile("application/octet-stream", safeEntryName)
                                ?: return@forEachIndexed

                            context.contentResolver.openOutputStream(outFile.uri)?.use { out ->
                                zip.getInputStream(entry).use { inp -> inp.copyTo(out, BUF_SIZE) }
                            }
                            extractedFiles += safeEntryName
                        }

                        // Also extract classes.dex files
                        val dexEntries = entries.filter { it.name.endsWith(".dex") && !it.isDirectory }
                        dexEntries.forEach { entry ->
                            val outFile = outDir.createFile("application/octet-stream", entry.name)
                                ?: return@forEach
                            context.contentResolver.openOutputStream(outFile.uri)?.use { out ->
                                zip.getInputStream(entry).use { inp -> inp.copyTo(out, BUF_SIZE) }
                            }
                            extractedFiles += entry.name
                        }
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Error reading ${apkFile.name}", e)
                }
            }

            if (extractedFiles.isEmpty()) {
                emit(BackupResult.Failure(
                    app.appName, app.packageName,
                    "No .pyc or .dex files found. This app may not be Python-based."
                ))
            } else {
                emit(BackupResult.Success(
                    app.appName, app.packageName,
                    outputFolderUri.toString(),
                    extractedFiles
                ))
            }

        } catch (e: Exception) {
            Log.e(TAG, "Extract failed for ${app.packageName}", e)
            emit(BackupResult.Failure(app.appName, app.packageName, e.message ?: "Unknown error"))
        }
    }.flowOn(Dispatchers.IO)
}
