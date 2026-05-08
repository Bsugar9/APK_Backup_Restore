package com.apkvault.app.ui

import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SearchView
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import com.apkvault.app.R
import com.apkvault.app.databinding.ActivityMainBinding
import com.apkvault.app.model.BackupResult
import com.apkvault.app.viewmodel.MainViewModel
import com.google.android.material.snackbar.Snackbar

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private val viewModel: MainViewModel by viewModels()
    private lateinit var prefs: SharedPreferences
    private lateinit var adapter: AppListAdapter

    companion object {
        private const val PREF_NAME = "apkvault_prefs"
        private const val PREF_OUTPUT_URI = "output_folder_uri"
        private const val PREF_INCLUDE_SYSTEM = "include_system"
    }

    // Folder picker for backup output
    private val folderPickerLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        uri?.let {
            // Persist permission across reboots
            contentResolver.takePersistableUriPermission(
                it,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
            prefs.edit().putString(PREF_OUTPUT_URI, it.toString()).apply()
            viewModel.setOutputFolder(it)
            updateFolderLabel(it)
            Snackbar.make(binding.root, "Output folder set", Snackbar.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Keep keyboard from pushing content off-screen — layout handles adjustResize
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)

        prefs = getSharedPreferences(PREF_NAME, MODE_PRIVATE)

        setupRecyclerView()
        setupButtons()
        observeViewModel()
        restoreSavedState()

        viewModel.loadApps(prefs.getBoolean(PREF_INCLUDE_SYSTEM, false))
    }

    // -------------------------------------------------------------------------
    // Setup
    // -------------------------------------------------------------------------

    private fun setupRecyclerView() {
        adapter = AppListAdapter(
            onToggleSelect = { packageName ->
                viewModel.toggleSelection(packageName)
                updateSelectionUI()
            },
            onDecompileClick = { app ->
                val intent = Intent(this, DecompileActivity::class.java).apply {
                    putExtra(DecompileActivity.EXTRA_PACKAGE_NAME, app.packageName)
                    putExtra(DecompileActivity.EXTRA_APP_NAME, app.appName)
                }
                startActivity(intent)
            }
        )
        binding.rvApps.layoutManager = LinearLayoutManager(this)
        binding.rvApps.adapter = adapter
        binding.rvApps.setHasFixedSize(false)
    }

    private fun setupButtons() {
        binding.btnChooseFolder.setOnClickListener {
            folderPickerLauncher.launch(null)
        }

        binding.btnGoRestore.setOnClickListener {
            startActivity(Intent(this, RestoreActivity::class.java))
        }

        binding.btnSelectAll.setOnClickListener {
            viewModel.selectAll()
            updateSelectionUI()
        }

        binding.btnClearSelection.setOnClickListener {
            viewModel.clearSelection()
            updateSelectionUI()
        }

        binding.btnBackup.setOnClickListener {
            val count = viewModel.selectedCount()
            if (count == 0) {
                Snackbar.make(binding.root, "Select at least one app", Snackbar.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            AlertDialog.Builder(this)
                .setTitle("Backup $count App${if (count > 1) "s" else ""}")
                .setMessage("Copy APK${if (count > 1) "s" else ""} to the chosen output folder?")
                .setPositiveButton("Backup") { _, _ -> viewModel.backupSelected() }
                .setNegativeButton("Cancel", null)
                .show()
        }

        binding.switchSystemApps.setOnCheckedChangeListener { _, checked ->
            prefs.edit().putBoolean(PREF_INCLUDE_SYSTEM, checked).apply()
            viewModel.loadApps(checked)
        }
    }

    private fun observeViewModel() {
        viewModel.apps.observe(this) { apps ->
            adapter.submitList(apps)
            binding.tvAppCount.text = "${apps.size} apps"
            updateSelectionUI()
        }

        viewModel.isLoading.observe(this) { loading ->
            binding.progressLoading.isVisible = loading
            binding.rvApps.isVisible = !loading
        }

        viewModel.isBackingUp.observe(this) { backing ->
            binding.progressBackup.isVisible = backing
            binding.btnBackup.isEnabled = !backing
            binding.btnSelectAll.isEnabled = !backing
            binding.btnClearSelection.isEnabled = !backing
        }

        viewModel.currentProgress.observe(this) { progress ->
            progress?.let {
                binding.tvProgressLabel.isVisible = true
                binding.tvProgressLabel.text = "[${it.current}/${it.total}] ${it.message}"
                binding.progressBackup.progress = ((it.current.toFloat() / it.total) * 100).toInt()
            } ?: run {
                binding.tvProgressLabel.isVisible = false
            }
        }

        viewModel.backupResults.observe(this) { results ->
            if (results.isNotEmpty() && viewModel.isBackingUp.value == false) {
                showResultsSummary(results)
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

    private fun restoreSavedState() {
        // Restore saved output folder
        prefs.getString(PREF_OUTPUT_URI, null)?.let { uriStr ->
            try {
                val uri = Uri.parse(uriStr)
                viewModel.setOutputFolder(uri)
                updateFolderLabel(uri)
            } catch (e: Exception) {
                // Saved URI is stale — ignore
            }
        }
        binding.switchSystemApps.isChecked = prefs.getBoolean(PREF_INCLUDE_SYSTEM, false)
    }

    // -------------------------------------------------------------------------
    // UI Helpers
    // -------------------------------------------------------------------------

    private fun updateSelectionUI() {
        val count = viewModel.selectedCount()
        binding.tvSelectedCount.text = if (count > 0) "$count selected" else ""
        binding.btnBackup.isEnabled = count > 0
        binding.tvSelectedCount.isVisible = count > 0
    }

    private fun updateFolderLabel(uri: Uri) {
        val path = uri.lastPathSegment?.replace("primary:", "") ?: uri.toString()
        binding.tvOutputFolder.text = "📁 $path"
        binding.tvOutputFolder.isVisible = true
    }

    private fun showResultsSummary(results: List<BackupResult>) {
        val successes = results.filterIsInstance<BackupResult.Success>()
        val failures = results.filterIsInstance<BackupResult.Failure>()

        val msg = buildString {
            append("✅ ${successes.size} succeeded")
            if (failures.isNotEmpty()) append("  ❌ ${failures.size} failed")
        }

        val snackbar = Snackbar.make(binding.root, msg, Snackbar.LENGTH_LONG)
        if (failures.isNotEmpty()) {
            snackbar.setAction("Details") {
                showFailureDetails(failures)
            }
        }
        snackbar.show()
    }

    private fun showFailureDetails(failures: List<BackupResult.Failure>) {
        val detail = failures.joinToString("\n\n") { "• ${it.appName}\n  ${it.error}" }
        AlertDialog.Builder(this)
            .setTitle("Backup Failures")
            .setMessage(detail)
            .setPositiveButton("OK", null)
            .show()
    }

    // -------------------------------------------------------------------------
    // Menu
    // -------------------------------------------------------------------------

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_main, menu)

        val searchItem = menu.findItem(R.id.action_search)
        val searchView = searchItem.actionView as SearchView
        searchView.queryHint = "Search apps…"
        searchView.setOnQueryTextListener(object : SearchView.OnQueryTextListener {
            override fun onQueryTextSubmit(query: String?) = true
            override fun onQueryTextChange(newText: String?): Boolean {
                viewModel.search(newText ?: "")
                return true
            }
        })
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            R.id.action_restore -> {
                startActivity(Intent(this, RestoreActivity::class.java))
                true
            }
            R.id.action_settings -> {
                startActivity(Intent(this, SettingsActivity::class.java))
                true
            }
            R.id.action_refresh -> {
                viewModel.loadApps(prefs.getBoolean(PREF_INCLUDE_SYSTEM, false))
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }
}
