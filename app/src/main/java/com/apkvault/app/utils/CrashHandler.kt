package com.apkvault.app.utils

import android.content.Context
import android.os.Build
import android.util.Log
import java.io.File
import java.io.FileWriter
import java.io.PrintWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Global uncaught exception handler.
 * On any crash, writes a detailed log to the provided [logDir] folder
 * (which should be inside Downloads so the user can find it easily).
 */
class CrashHandler(
    private val context: Context,
    private val logDir: File
) : Thread.UncaughtExceptionHandler {

    private val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()

    override fun uncaughtException(thread: Thread, throwable: Throwable) {
        try {
            writeCrashLog(thread, throwable)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to write crash log", e)
        } finally {
            // Let the system handle the crash normally (show ANR/crash dialog)
            defaultHandler?.uncaughtException(thread, throwable)
        }
    }

    private fun writeCrashLog(thread: Thread, throwable: Throwable) {
        if (!logDir.exists()) {
            logDir.mkdirs()
        }

        val timestamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(Date())
        val logFile = File(logDir, "ApkVault_crash_$timestamp.log")

        PrintWriter(FileWriter(logFile)).use { writer ->
            writer.println("=== APK Vault Crash Report ===")
            writer.println("Timestamp    : $timestamp")
            writer.println("Thread       : ${thread.name} (id=${thread.id})")
            writer.println()
            writer.println("--- Device Info ---")
            writer.println("Manufacturer : ${Build.MANUFACTURER}")
            writer.println("Model        : ${Build.MODEL}")
            writer.println("Android      : ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
            writer.println("ABI          : ${Build.SUPPORTED_ABIS.joinToString()}")
            writer.println()
            writer.println("--- App Info ---")
            try {
                val pi = context.packageManager.getPackageInfo(context.packageName, 0)
                writer.println("Version Name : ${pi.versionName}")
                writer.println("Version Code : ${pi.longVersionCode}")
            } catch (e: Exception) {
                writer.println("(could not read package info)")
            }
            writer.println()
            writer.println("--- Stack Trace ---")
            throwable.printStackTrace(writer)

            // Include full cause chain
            var cause = throwable.cause
            while (cause != null) {
                writer.println()
                writer.println("--- Caused by ---")
                cause.printStackTrace(writer)
                cause = cause.cause
            }

            writer.println()
            writer.println("=== End of Report ===")
            writer.flush()
        }

        Log.e(TAG, "Crash log written to: ${logFile.absolutePath}")
    }

    companion object {
        private const val TAG = "CrashHandler"
    }
}
