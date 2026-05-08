package com.apkvault.app.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.apkvault.app.model.InstallStatus
import com.apkvault.app.model.RestoreItem
import com.apkvault.app.utils.RestoreRepository
import kotlinx.coroutines.launch

class RestoreViewModel(application: Application) : AndroidViewModel(application) {

    private val _items = MutableLiveData<List<RestoreItem>>(emptyList())
    val items: LiveData<List<RestoreItem>> = _items

    private val _isScanning = MutableLiveData(false)
    val isScanning: LiveData<Boolean> = _isScanning

    private val _isInstalling = MutableLiveData(false)
    val isInstalling: LiveData<Boolean> = _isInstalling

    private val _installLog = MutableLiveData<List<String>>(emptyList())
    val installLog: LiveData<List<String>> = _installLog

    private val _errorMessage = MutableLiveData<String?>(null)
    val errorMessage: LiveData<String?> = _errorMessage

    private val _restoreFolderUri = MutableLiveData<Uri?>(null)
    val restoreFolderUri: LiveData<Uri?> = _restoreFolderUri

    private var searchQuery = ""
    private var allItems: List<RestoreItem> = emptyList()

    // Active installs: sessionId → packageName (for result matching)
    private val pendingSessions = mutableMapOf<Int, String>()

    fun setRestoreFolder(uri: Uri) {
        _restoreFolderUri.value = uri
        scanFolder(uri)
    }

    fun scanFolder(uri: Uri) {
        _isScanning.value = true
        _installLog.value = emptyList()
        viewModelScope.launch {
            try {
                allItems = RestoreRepository.scanRestoreFolder(getApplication(), uri)
                applyFilter()
            } catch (e: Exception) {
                _errorMessage.value = "Scan failed: ${e.message}"
            } finally {
                _isScanning.value = false
            }
        }
    }

    fun search(query: String) {
        searchQuery = query
        applyFilter()
    }

    private fun applyFilter() {
        val filtered = if (searchQuery.isBlank()) allItems
        else allItems.filter {
            it.displayName.contains(searchQuery, ignoreCase = true) ||
                    it.packageName.contains(searchQuery, ignoreCase = true)
        }
        _items.value = filtered
    }

    fun toggleSelection(fileUri: Uri) {
        val updated = _items.value?.map { item ->
            if (item.fileUri == fileUri) item.copy(isSelected = !item.isSelected) else item
        } ?: return
        _items.value = updated
        allItems = allItems.map { item ->
            updated.find { it.fileUri == item.fileUri } ?: item
        }
    }

    fun selectAll() {
        val updated = _items.value?.map { it.copy(isSelected = true) } ?: return
        _items.value = updated
        allItems = allItems.map { a -> updated.find { it.fileUri == a.fileUri } ?: a }
    }

    fun clearSelection() {
        val updated = _items.value?.map { it.copy(isSelected = false) } ?: return
        _items.value = updated
        allItems = allItems.map { it.copy(isSelected = false) }
    }

    fun selectedCount(): Int = _items.value?.count { it.isSelected } ?: 0

    // Install a single item
    fun installItem(item: RestoreItem) {
        _isInstalling.value = true
        appendLog("▶ Starting install: ${item.displayName}")
        updateItemStatus(item.fileUri, InstallStatus.INSTALLING)

        viewModelScope.launch {
            RestoreRepository.installApk(getApplication(), item).collect { event ->
                when (event) {
                    is RestoreRepository.InstallEvent.Progress ->
                        appendLog("  ${event.message}")

                    is RestoreRepository.InstallEvent.SessionCommitted -> {
                        pendingSessions[event.sessionId] = item.packageName
                        appendLog("  Session ${event.sessionId} committed — awaiting user confirmation…")
                        _isInstalling.value = false
                    }

                    is RestoreRepository.InstallEvent.Failure -> {
                        appendLog("❌ Failed: ${event.error}")
                        updateItemStatus(item.fileUri, InstallStatus.FAILED)
                        _isInstalling.value = false
                    }
                }
            }
        }
    }

    // Install all selected items sequentially
    fun installSelected() {
        val selected = allItems.filter { it.isSelected }
        if (selected.isEmpty()) {
            _errorMessage.value = "No items selected"
            return
        }
        _isInstalling.value = true
        viewModelScope.launch {
            for (item in selected) {
                appendLog("▶ ${item.displayName}")
                updateItemStatus(item.fileUri, InstallStatus.INSTALLING)

                RestoreRepository.installApk(getApplication(), item).collect { event ->
                    when (event) {
                        is RestoreRepository.InstallEvent.Progress -> appendLog("  ${event.message}")
                        is RestoreRepository.InstallEvent.SessionCommitted -> {
                            pendingSessions[event.sessionId] = item.packageName
                            appendLog("  Session ${event.sessionId} pending user action…")
                        }
                        is RestoreRepository.InstallEvent.Failure -> {
                            appendLog("❌ ${event.error}")
                            updateItemStatus(item.fileUri, InstallStatus.FAILED)
                        }
                    }
                }
            }
            _isInstalling.value = false
        }
    }

    /** Called by RestoreActivity when a broadcast arrives from InstallResultReceiver */
    fun onInstallResult(sessionId: Int, success: Boolean, packageName: String, error: String) {
        val pkg = pendingSessions.remove(sessionId) ?: packageName
        val item = allItems.find {
            it.packageName == pkg || it.packageName == packageName
        }
        if (item != null) {
            val status = if (success) InstallStatus.SUCCESS else InstallStatus.FAILED
            updateItemStatus(item.fileUri, status)
            appendLog(if (success) "✅ Installed: ${item.displayName}" else "❌ Failed: ${item.displayName} — $error")
        } else {
            appendLog(if (success) "✅ Install complete (pkg=$packageName)" else "❌ Install failed: $error")
        }
    }

    private fun updateItemStatus(fileUri: Uri, status: InstallStatus) {
        allItems = allItems.map { if (it.fileUri == fileUri) it.copy(installStatus = status) else it }
        applyFilter()
    }

    private fun appendLog(line: String) {
        val current = _installLog.value?.toMutableList() ?: mutableListOf()
        current.add(line)
        _installLog.value = current
    }

    fun clearError() { _errorMessage.value = null }
}
