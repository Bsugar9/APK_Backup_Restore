package com.apkvault.app.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.apkvault.app.model.AppInfo
import com.apkvault.app.model.BackupResult
import com.apkvault.app.utils.AppRepository
import kotlinx.coroutines.launch

class MainViewModel(application: Application) : AndroidViewModel(application) {

    // All installed apps (filtered by search)
    private val _apps = MutableLiveData<List<AppInfo>>(emptyList())
    val apps: LiveData<List<AppInfo>> = _apps

    private val _isLoading = MutableLiveData(false)
    val isLoading: LiveData<Boolean> = _isLoading

    private val _backupResults = MutableLiveData<List<BackupResult>>(emptyList())
    val backupResults: LiveData<List<BackupResult>> = _backupResults

    private val _currentProgress = MutableLiveData<BackupResult.Progress?>(null)
    val currentProgress: LiveData<BackupResult.Progress?> = _currentProgress

    private val _isBackingUp = MutableLiveData(false)
    val isBackingUp: LiveData<Boolean> = _isBackingUp

    private val _errorMessage = MutableLiveData<String?>(null)
    val errorMessage: LiveData<String?> = _errorMessage

    // Output folder URI (persisted via SharedPreferences)
    private val _outputFolderUri = MutableLiveData<Uri?>(null)
    val outputFolderUri: LiveData<Uri?> = _outputFolderUri

    private var allApps: List<AppInfo> = emptyList()
    private var includeSystem = false
    private var searchQuery = ""

    fun setOutputFolder(uri: Uri) {
        _outputFolderUri.value = uri
    }

    fun loadApps(includeSystemApps: Boolean = false) {
        includeSystem = includeSystemApps
        _isLoading.value = true
        viewModelScope.launch {
            try {
                allApps = AppRepository.loadInstalledApps(getApplication(), includeSystemApps)
                applyFilter()
            } catch (e: Exception) {
                _errorMessage.value = "Failed to load apps: ${e.message}"
            } finally {
                _isLoading.value = false
            }
        }
    }

    fun search(query: String) {
        searchQuery = query
        applyFilter()
    }

    private fun applyFilter() {
        val filtered = if (searchQuery.isBlank()) {
            allApps
        } else {
            allApps.filter {
                it.appName.contains(searchQuery, ignoreCase = true) ||
                        it.packageName.contains(searchQuery, ignoreCase = true)
            }
        }
        _apps.value = filtered
    }

    fun toggleSelection(packageName: String) {
        val updated = _apps.value?.map { app ->
            if (app.packageName == packageName) app.copy(isSelected = !app.isSelected) else app
        } ?: return
        _apps.value = updated
        // Also update allApps so filtering preserves selection
        allApps = allApps.map { app ->
            updated.find { it.packageName == app.packageName } ?: app
        }
    }

    fun selectAll() {
        val updated = _apps.value?.map { it.copy(isSelected = true) } ?: return
        _apps.value = updated
        allApps = allApps.map { app ->
            if (updated.any { it.packageName == app.packageName }) app.copy(isSelected = true) else app
        }
    }

    fun clearSelection() {
        val updated = _apps.value?.map { it.copy(isSelected = false) } ?: return
        _apps.value = updated
        allApps = allApps.map { it.copy(isSelected = false) }
    }

    fun selectedCount(): Int = _apps.value?.count { it.isSelected } ?: 0

    fun backupSelected() {
        val selected = allApps.filter { it.isSelected }
        if (selected.isEmpty()) {
            _errorMessage.value = "No apps selected"
            return
        }
        val folderUri = _outputFolderUri.value ?: run {
            _errorMessage.value = "Please choose an output folder first"
            return
        }

        _isBackingUp.value = true
        _backupResults.value = emptyList()

        viewModelScope.launch {
            val results = mutableListOf<BackupResult>()
            AppRepository.backupApks(getApplication(), selected, folderUri).collect { result ->
                when (result) {
                    is BackupResult.Progress -> _currentProgress.value = result
                    else -> {
                        results.add(result)
                        _backupResults.value = results.toList()
                    }
                }
            }
            _isBackingUp.value = false
            _currentProgress.value = null
        }
    }

    fun clearError() {
        _errorMessage.value = null
    }
}
