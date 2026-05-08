package com.apkvault.app.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.view.MenuItem
import android.view.WindowManager
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.apkvault.app.databinding.ActivitySettingsBinding
import com.google.android.material.snackbar.Snackbar
import java.io.File

class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)

        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = "Settings"

        setupLogSection()
        setupAbout()
    }

    private fun setupLogSection() {
        val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val logDir = File(downloadsDir, "ApkVault_Logs")

        binding.tvLogDirectory.text = logDir.absolutePath

        binding.btnOpenLogs.setOnClickListener {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(Uri.fromFile(logDir), "resource/folder")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                startActivity(intent)
            } catch (e: Exception) {
                Snackbar.make(binding.root, "Use a file manager to browse: ${logDir.absolutePath}", Snackbar.LENGTH_LONG).show()
            }
        }

        binding.btnClearLogs.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Clear Crash Logs")
                .setMessage("Delete all crash log files from Downloads/ApkVault_Logs?")
                .setPositiveButton("Delete") { _, _ ->
                    val deleted = logDir.listFiles()?.count { it.delete() } ?: 0
                    Snackbar.make(binding.root, "Deleted $deleted log file(s)", Snackbar.LENGTH_SHORT).show()
                }
                .setNegativeButton("Cancel", null)
                .show()
        }
    }

    private fun setupAbout() {
        try {
            val pi = packageManager.getPackageInfo(packageName, 0)
            binding.tvVersion.text = "Version ${pi.versionName} (${pi.longVersionCode})"
        } catch (e: Exception) {
            binding.tvVersion.text = "Version unknown"
        }
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) { onBackPressedDispatcher.onBackPressed(); return true }
        return super.onOptionsItemSelected(item)
    }
}
