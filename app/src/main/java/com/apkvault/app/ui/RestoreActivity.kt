package com.apkvault.app.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.MenuItem
import android.view.WindowManager
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SearchView
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import com.apkvault.app.R
import com.apkvault.app.databinding.ActivityRestoreBinding
import com.apkvault.app.utils.InstallResultReceiver
import com.apkvault.app.viewmodel.RestoreViewModel
import com.google.android.material.snackbar.Snackbar

class RestoreActivity : AppCompatActivity() {

    private lateinit var binding: ActivityRestoreBinding
    private val viewModel: RestoreViewModel by viewModels()
    private lateinit var adapter: RestoreAdapter
    private lateinit var prefs: SharedPreferences

    companion object {
        private const val PREF_NAME = "apkvault_prefs"
        private const val PREF_RESTORE_URI = "restore_folder_uri"
    }

    // Broadcast receiver for PackageInstaller results
    private val installResultReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != InstallResultReceiver.ACTION_INSTALL_RESULT) return
            val sessionId = intent.getIntExtra(InstallResultReceiver.EXTRA_SESSION_ID, -1)
            val success = intent.getBooleanExtra(InstallResultReceiver.EXTRA_SUCCESS, false)
            val packageName = intent.getStringExtra(InstallResultReceiver.EXTRA_PACKAGE_NAME) ?: ""
            val error = intent.getStringExtra(InstallResultReceiver.EXTRA_ERROR) ?: ""
            viewModel.onInstallResult(sessionId, success, packageName, error)
        }
    }

    private val folderPickerLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        uri?.let {
            contentResolver.takePersistableUriPermission(
                it,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
            prefs.edit().putString(PREF_RESTORE_URI, it.toString()).apply()
            viewModel.setRestoreFolder(it)
            updateFolderLabel(it)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)

        binding = ActivityRestoreBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = "Restore APKs"

        prefs = getSharedPreferences(PREF_NAME, MODE_PRIVATE)

        setupRecyclerView()
        setupButtons()
        setupSearch()
        observeViewModel()
        registerInstallReceiver()
        restoreSavedFolder()
    }

    override fun onDestroy() {
        super.onDestroy()
        unregisterReceiver(installResultReceiver)
    }

    // -------------------------------------------------------------------------

    private fun setupRecyclerView() {
        adapter = RestoreAdapter(
            onToggleSelect = { uri ->
                viewModel.toggleSelection(uri)
                updateSelectionUI()
            },
            onInstallClick = { item ->
                AlertDialog.Builder(this)
                    .setTitle("Install ${item.displayName}?")
                    .setMessage(
                        buildString {
                            append("Package: ${item.packageName.ifEmpty { "unknown" }}\n")
                            append("Version: v${item.versionName}\n\n")
                            append("The system installer will handle permissions.")
                            if (item.isSplitBundle) append("\n\nThis is a split APK bundle.")
                        }
                    )
                    .setPositiveButton("Install") { _, _ -> viewModel.installItem(item) }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
        )
        binding.rvRestoreItems.layoutManager = LinearLayoutManager(this)
        binding.rvRestoreItems.adapter = adapter
        binding.rvRestoreItems.setHasFixedSize(false)
    }

    private fun setupButtons() {
        binding.btnChooseRestoreFolder.setOnClickListener {
            folderPickerLauncher.launch(null)
        }

        binding.btnRefreshScan.setOnClickListener {
            val uri = viewModel.restoreFolderUri.value ?: run {
                Snackbar.make(binding.root, "Choose a folder first", Snackbar.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            viewModel.scanFolder(uri)
        }

        binding.btnSelectAll.setOnClickListener {
            viewModel.selectAll()
            updateSelectionUI()
        }

        binding.btnClearSelection.setOnClickListener {
            viewModel.clearSelection()
            updateSelectionUI()
        }

        binding.btnInstallSelected.setOnClickListener {
            val count = viewModel.selectedCount()
            if (count == 0) {
                Snackbar.make(binding.root, "Select at least one backup", Snackbar.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            AlertDialog.Builder(this)
                .setTitle("Install $count App${if (count > 1) "s" else ""}?")
                .setMessage(
                    "This will install $count APK${if (count > 1) "s" else ""} using the system installer.\n\n" +
                            "Each app will trigger a confirmation dialog. You may be prompted multiple times."
                )
                .setPositiveButton("Install All") { _, _ -> viewModel.installSelected() }
                .setNegativeButton("Cancel", null)
                .show()
        }
    }

    private fun setupSearch() {
        binding.searchRestoreView.setOnQueryTextListener(object : SearchView.OnQueryTextListener {
            override fun onQueryTextSubmit(query: String?) = true
            override fun onQueryTextChange(newText: String?): Boolean {
                viewModel.search(newText ?: "")
                return true
            }
        })
    }

    private fun observeViewModel() {
        viewModel.items.observe(this) { items ->
            adapter.submitList(items)
            val count = items.size
            binding.tvRestoreCount.text = "$count backup${if (count != 1) "s" else ""} found"
            binding.tvEmptyState.isVisible = items.isEmpty() && viewModel.isScanning.value == false
            updateSelectionUI()
        }

        viewModel.isScanning.observe(this) { scanning ->
            binding.progressScan.isVisible = scanning
            binding.rvRestoreItems.isVisible = !scanning
            binding.btnRefreshScan.isEnabled = !scanning
        }

        viewModel.isInstalling.observe(this) { installing ->
            binding.btnInstallSelected.isEnabled = !installing && (viewModel.selectedCount() > 0)
        }

        viewModel.installLog.observe(this) { log ->
            if (log.isNotEmpty()) {
                binding.cardInstallLog.isVisible = true
                binding.tvInstallLog.text = log.joinToString("\n")
                // Auto-scroll to bottom
                binding.scrollInstallLog.post {
                    binding.scrollInstallLog.fullScroll(android.view.View.FOCUS_DOWN)
                }
            }
        }

        viewModel.restoreFolderUri.observe(this) { uri ->
            uri?.let { updateFolderLabel(it) }
        }

        viewModel.errorMessage.observe(this) { msg ->
            msg?.let {
                Snackbar.make(binding.root, it, Snackbar.LENGTH_LONG).show()
                viewModel.clearError()
            }
        }
    }

    private fun registerInstallReceiver() {
        val filter = IntentFilter(InstallResultReceiver.ACTION_INSTALL_RESULT)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(installResultReceiver, filter, RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(installResultReceiver, filter)
        }
    }

    private fun restoreSavedFolder() {
        prefs.getString(PREF_RESTORE_URI, null)?.let { uriStr ->
            try {
                val uri = Uri.parse(uriStr)
                viewModel.setRestoreFolder(uri)
                updateFolderLabel(uri)
            } catch (e: Exception) { /* stale URI, ignore */ }
        }
    }

    private fun updateFolderLabel(uri: Uri) {
        val path = uri.lastPathSegment?.replace("primary:", "") ?: uri.toString()
        binding.tvRestoreFolder.text = "📁 $path"
        binding.tvRestoreFolder.isVisible = true
    }

    private fun updateSelectionUI() {
        val count = viewModel.selectedCount()
        binding.tvSelectedCount.text = if (count > 0) "$count selected" else ""
        binding.tvSelectedCount.isVisible = count > 0
        binding.btnInstallSelected.isEnabled = count > 0 && viewModel.isInstalling.value == false
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) { onBackPressedDispatcher.onBackPressed(); return true }
        return super.onOptionsItemSelected(item)
    }
}
