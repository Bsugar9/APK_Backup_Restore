package com.apkvault.app.utils

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.util.Log

/**
 * Receives the result of a PackageInstaller session commit.
 * Broadcasts the outcome locally so the UI can react without polling.
 */
class InstallResultReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val sessionId = intent.getIntExtra(EXTRA_SESSION_ID, -1)
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val statusMessage = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "Unknown"
        val packageName = intent.getStringExtra(PackageInstaller.EXTRA_PACKAGE_NAME) ?: ""

        Log.d(TAG, "Install result: sessionId=$sessionId status=$status pkg=$packageName msg=$statusMessage")

        when (status) {
            PackageInstaller.STATUS_SUCCESS -> {
                Log.i(TAG, "Install SUCCESS: $packageName")
                sendLocalBroadcast(context, sessionId, success = true, packageName = packageName)
            }

            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                // System needs to show the user a confirmation dialog — launch it
                val confirmIntent = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                confirmIntent?.let {
                    it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(it)
                }
                // Don't broadcast yet — wait for the next result after user confirms/denies
            }

            else -> {
                Log.w(TAG, "Install FAILED: $statusMessage (status=$status)")
                sendLocalBroadcast(
                    context, sessionId, success = false,
                    packageName = packageName, error = statusMessage
                )
            }
        }
    }

    private fun sendLocalBroadcast(
        context: Context,
        sessionId: Int,
        success: Boolean,
        packageName: String,
        error: String = ""
    ) {
        val local = Intent(ACTION_INSTALL_RESULT).apply {
            putExtra(EXTRA_SESSION_ID, sessionId)
            putExtra(EXTRA_SUCCESS, success)
            putExtra(EXTRA_PACKAGE_NAME, packageName)
            putExtra(EXTRA_ERROR, error)
            // Use explicit package so only our app receives it
            setPackage(context.packageName)
        }
        context.sendBroadcast(local)
    }

    companion object {
        const val TAG = "InstallResultReceiver"
        const val ACTION_INSTALL_RESULT = "com.apkvault.app.ACTION_INSTALL_RESULT"
        const val EXTRA_SESSION_ID = "session_id"
        const val EXTRA_SUCCESS = "success"
        const val EXTRA_PACKAGE_NAME = "package_name"
        const val EXTRA_ERROR = "error"
    }
}
