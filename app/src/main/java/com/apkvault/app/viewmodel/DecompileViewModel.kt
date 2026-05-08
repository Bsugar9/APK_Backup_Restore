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

class DecompileViewModel(application: Application) : AndroidViewModel(application) {

    private val _isExtracting = MutableLiveData(false)
    val isExtracting: LiveData<Boolean> = _isExtracting

    private val _results = MutableLiveData<List<BackupResult>>(emptyList())
    val results: LiveData<List<BackupResult>> = _results

    private val _currentProgress = MutableLiveData<BackupResult.Progress?>(null)
    val currentProgress: LiveData<BackupResult.Progress?> = _currentProgress

    private val _errorMessage = MutableLiveData<String?>(null)
    val errorMessage: LiveData<String?> = _errorMessage

    private val _outputFolderUri = MutableLiveData<Uri?>(null)
    val outputFolderUri: LiveData<Uri?> = _outputFolderUri

    fun setOutputFolder(uri: Uri) {
        _outputFolderUri.value = uri
    }

    fun extractPyc(app: AppInfo) {
        val folderUri = _outputFolderUri.value ?: run {
            _errorMessage.value = "Please choose an output folder first"
            return
        }

        _isExtracting.value = true
        _results.value = emptyList()

        viewModelScope.launch {
            val results = mutableListOf<BackupResult>()
            AppRepository.extractPycFiles(getApplication(), app, folderUri).collect { result ->
                when (result) {
                    is BackupResult.Progress -> _currentProgress.value = result
                    else -> {
                        results.add(result)
                        _results.value = results.toList()
                    }
                }
            }
            _isExtracting.value = false
            _currentProgress.value = null
        }
    }

    fun clearError() {
        _errorMessage.value = null
    }
}
