package com.apkvault.app.model

import android.net.Uri

/**
 * Represents a single backup file (or split .apks bundle) found in the restore folder.
 */
data class RestoreItem(
    val displayName: String,       // Friendly name shown in list (from metadata or filename)
    val packageName: String,       // May be empty if metadata not available
    val versionName: String,       // May be "unknown"
    val backupDate: String,        // From metadata or file last-modified
    val fileUri: Uri,              // SAF URI of the .apk or .apks file
    val isSplitBundle: Boolean,    // true if this is a .apks ZIP
    val fileSizeBytes: Long,
    var isSelected: Boolean = false,
    var installStatus: InstallStatus = InstallStatus.IDLE
)

enum class InstallStatus {
    IDLE,
    INSTALLING,
    SUCCESS,
    FAILED,
    ALREADY_INSTALLED   // Same package + version already on device
}
