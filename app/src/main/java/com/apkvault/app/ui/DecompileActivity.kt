package com.apkvault.app.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.MenuItem
import android.view.WindowManager
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import com.apkvault.app.databinding.ActivityDecompileBinding
import com.apkvault.app.model.AppInfo
import com.apkvault.app.model.BackupResult
import com.apkvault.app.utils.AppRepository
import com.apkvault.app.viewmodel.DecompileViewModel
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class DecompileActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_PACKAGE_NAME = "extra_package_name"
        const val EXTRA_APP_NAME = "extra_app_name"
    }

    private lateinit var binding: ActivityDecompileBinding
    private val viewModel: DecompileViewModel by viewModels()
    private var targetApp: AppInfo? = null

    private val folderPickerLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        uri?.let {
            contentResolver.takePersistableUriPermission(
                it,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
            viewModel.setOutputFolder(it)
            updateFolderLabel(it)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)

        binding = ActivityDecompileBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        val packageName = intent.getStringExtra(EXTRA_PACKAGE_NAME) ?: run { finish(); return }
        val appName = intent.getStringExtra(EXTRA_APP_NAME) ?: packageName

        supportActionBar?.title = "Decompile: $appName"
        binding.tvPackageName.text = packageName

        // Load the AppInfo object in background
        CoroutineScope(Dispatchers.Main).launch {
            binding.progressLoading.isVisible = true
            val apps = withContext(Dispatchers.IO) {
                AppRepository.loadInstalledApps(applicationContext, includeSystem = true)
            }
            targetApp = apps.find { it.packageName == packageName }
            binding.progressLoading.isVisible = false

            if (targetApp == null) {
                Snackbar.make(binding.root, "App not found: $packageName", Snackbar.LENGTH_LONG).show()
                binding.btnExtract.isEnabled = false
            } else {
                binding.tvApkPath.text = "APK: ${targetApp!!.apkPath}"
                val splitCount = targetApp!!.splitApkPaths.size
                binding.tvSplitInfo.text = if (splitCount > 0)
                    "+ $splitCount split APK${if (splitCount > 1) "s" else ""}"
                else
                    "Single APK (no splits)"
            }
        }

        setupButtons()
        observeViewModel()
    }

    private fun setupButtons() {
        binding.btnChooseFolder.setOnClickListener {
            folderPickerLauncher.launch(null)
        }

        binding.btnExtract.setOnClickListener {
            val app = targetApp ?: run {
                Snackbar.make(binding.root, "App info not loaded yet", Snackbar.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            viewModel.extractPyc(app)
        }
    }

    private fun observeViewModel() {
        viewModel.isExtracting.observe(this) { extracting ->
            binding.progressExtract.isVisible = extracting
            binding.btnExtract.isEnabled = !extracting
            binding.btnChooseFolder.isEnabled = !extracting
        }

        viewModel.currentProgress.observe(this) { progress ->
            progress?.let {
                binding.tvProgressLabel.isVisible = true
                binding.tvProgressLabel.text = "[${it.current}/${it.total}] ${it.message}"
            } ?: run {
                binding.tvProgressLabel.isVisible = false
            }
        }

        viewModel.results.observe(this) { results ->
            if (results.isNotEmpty() && viewModel.isExtracting.value == false) {
                val result = results.first()
                when (result) {
                    is BackupResult.Success -> {
                        val files = result.filesCreated.joinToString("\n• ", prefix = "• ")
                        binding.tvResultLog.text = "✅ Extracted ${result.filesCreated.size} file(s):\n$files"
                        binding.tvResultLog.isVisible = true
                    }
                    is BackupResult.Failure -> {
                        binding.tvResultLog.text = "❌ ${result.error}"
                        binding.tvResultLog.isVisible = true
                    }
                    else -> {}
                }
            }
        }

        viewModel.outputFolderUri.observe(this) { uri ->
            uri?.let { updateFolderLabel(it) }
        }

        viewModel.errorMessage.observe(this) { msg ->
            msg?.let {
                Snackbar.make(binding.root, it, Snackbar.LENGTH_LONG).show()
                viewModel.clearError()
            }
        }
    }

    private fun updateFolderLabel(uri: Uri) {
        val path = uri.lastPathSegment?.replace("primary:", "") ?: uri.toString()
        binding.tvOutputFolder.text = "📁 $path"
        binding.tvOutputFolder.isVisible = true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) { onBackPressedDispatcher.onBackPressed(); return true }
        return super.onOptionsItemSelected(item)
    }
}
