package com.apkvault.app

import android.app.Application
import android.os.Environment
import com.apkvault.app.utils.CrashHandler
import java.io.File

class ApkVaultApplication : Application() {

    override fun onCreate() {
        super.onCreate()

        // Install global crash handler — writes log to Downloads/ApkVault_crash_<timestamp>.log
        val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val logDir = File(downloadsDir, "ApkVault_Logs")
        Thread.setDefaultUncaughtExceptionHandler(CrashHandler(this, logDir))
    }
}
