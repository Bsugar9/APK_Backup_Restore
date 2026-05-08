package com.apkvault.app.model

import android.graphics.drawable.Drawable

data class AppInfo(
    val packageName: String,
    val appName: String,
    val versionName: String,
    val versionCode: Long,
    val apkPath: String,          // Path to the base APK on disk
    val splitApkPaths: List<String> = emptyList(), // For split APKs
    val icon: Drawable?,
    val isSystemApp: Boolean,
    val installDate: Long,        // ms since epoch
    val dataSize: Long,           // bytes
    var isSelected: Boolean = false
)
