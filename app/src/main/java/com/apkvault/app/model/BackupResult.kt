package com.apkvault.app.model

sealed class BackupResult {
    data class Success(
        val appName: String,
        val packageName: String,
        val outputPath: String,
        val filesCreated: List<String>
    ) : BackupResult()

    data class Failure(
        val appName: String,
        val packageName: String,
        val error: String
    ) : BackupResult()

    data class Progress(
        val appName: String,
        val packageName: String,
        val current: Int,
        val total: Int,
        val message: String
    ) : BackupResult()
}
