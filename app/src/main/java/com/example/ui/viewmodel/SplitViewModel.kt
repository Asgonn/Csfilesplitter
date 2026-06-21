package com.example.ui.viewmodel

import android.app.Application
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.database.AppDatabase
import com.example.data.dao.SplitHistoryWithFiles
import com.example.data.model.SplitFileItem
import com.example.data.repository.SplitRepository
import com.example.utils.FileSplitter
import com.example.utils.LocalSplitResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

enum class SplitMode {
    BY_SIZE,
    BY_PARTS
}

class SplitViewModel(application: Application) : AndroidViewModel(application) {
    private val TAG = "SplitViewModel"
    private val repository: SplitRepository

    init {
        val database = AppDatabase.getDatabase(application)
        repository = SplitRepository(database.splitDao())
    }

    // List of history runs with their physical split records
    val allHistory: StateFlow<List<SplitHistoryWithFiles>> = repository.allHistoryWithFiles
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    // Selection properties
    private val _selectedFileUri = MutableStateFlow<Uri?>(null)
    val selectedFileUri: StateFlow<Uri?> = _selectedFileUri.asStateFlow()

    private val _selectedFileName = MutableStateFlow<String>("")
    val selectedFileName: StateFlow<String> = _selectedFileName.asStateFlow()

    private val _selectedFileSize = MutableStateFlow<Long>(0L)
    val selectedFileSize: StateFlow<Long> = _selectedFileSize.asStateFlow()

    // Config options
    private val _splitMode = MutableStateFlow(SplitMode.BY_SIZE)
    val splitMode: StateFlow<SplitMode> = _splitMode.asStateFlow()

    private val _targetChunkSizeMb = MutableStateFlow("3.5")
    val targetChunkSizeMb: StateFlow<String> = _targetChunkSizeMb.asStateFlow()

    private val _targetPartsCount = MutableStateFlow("4")
    val targetPartsCount: StateFlow<String> = _targetPartsCount.asStateFlow()

    // Progress and feedback elements
    private val _isSplitting = MutableStateFlow(false)
    val isSplitting: StateFlow<Boolean> = _isSplitting.asStateFlow()

    private val _splitProgress = MutableStateFlow(0f)
    val splitProgress: StateFlow<Float> = _splitProgress.asStateFlow()

    private val _lastGeneratedRunId = MutableStateFlow<Long?>(null)
    val lastGeneratedRunId: StateFlow<Long?> = _lastGeneratedRunId.asStateFlow()

    private val _operationStatus = MutableStateFlow<String?>(null)
    val operationStatus: StateFlow<String?> = _operationStatus.asStateFlow()

    private val _errorState = MutableStateFlow<String?>(null)
    val errorState: StateFlow<String?> = _errorState.asStateFlow()

    // Sample file generator state
    private val _isGeneratingSample = MutableStateFlow(false)
    val isGeneratingSample: StateFlow<Boolean> = _isGeneratingSample.asStateFlow()

    fun selectFile(uri: Uri) {
        _selectedFileUri.value = uri
        val (name, size) = FileSplitter.getFileInfo(getApplication(), uri)
        _selectedFileName.value = name
        _selectedFileSize.value = size
        _errorState.value = null
    }

    fun setSplitMode(mode: SplitMode) {
        _splitMode.value = mode
    }

    fun setTargetChunkSize(mb: String) {
        _targetChunkSizeMb.value = mb
    }

    fun setTargetPartsCount(parts: String) {
        _targetPartsCount.value = parts
    }

    fun clearSelectedFile() {
        _selectedFileUri.value = null
        _selectedFileName.value = ""
        _selectedFileSize.value = 0L
    }

    fun clearStatus() {
        _operationStatus.value = null
        _lastGeneratedRunId.value = null
    }

    fun clearError() {
        _errorState.value = null
    }

    /**
     * Generates a sample large .cs file dynamically in cache and registers it
     */
    fun createSampleAndSelect(sizeMb: Int) {
        viewModelScope.launch {
            _isGeneratingSample.value = true
            _errorState.value = null
            try {
                val sampleFile = withContext(Dispatchers.IO) {
                    FileSplitter.generateLargeSampleCsFile(getApplication(), sizeMb)
                }
                selectFile(Uri.fromFile(sampleFile))
            } catch (e: Exception) {
                _errorState.value = "Erro gerando amostra: ${e.localizedMessage}"
            } finally {
                _isGeneratingSample.value = false
            }
        }
    }

    /**
     * Initiates the split workflow sequentially
     */
    fun performSplit() {
        val fileUri = _selectedFileUri.value
        if (fileUri == null) {
            _errorState.value = "Nenhum arquivo selecionado"
            return
        }

        _isSplitting.value = true
        _splitProgress.value = 0f
        _errorState.value = null
        _lastGeneratedRunId.value = null

        viewModelScope.launch {
            try {
                val context = getApplication<Application>()
                val results: List<LocalSplitResult>
                val splitVal: String

                val start = System.currentTimeMillis()

                if (_splitMode.value == SplitMode.BY_SIZE) {
                    val targetMb = _targetChunkSizeMb.value.toDoubleOrNull() ?: 3.5
                    val targetBytes = (targetMb * 1024 * 1024).toLong()
                    if (targetBytes <= 0) throw IllegalArgumentException("Tamanho deve ser maior que zero")
                    splitVal = "$targetMb MB"

                    results = withContext(Dispatchers.IO) {
                        FileSplitter.splitByChunkSize(context, fileUri, targetBytes) { progress ->
                            _splitProgress.value = progress
                        }
                    }
                } else {
                    val parts = _targetPartsCount.value.toIntOrNull() ?: 4
                    if (parts <= 0) throw IllegalArgumentException("Número de partes deve ser maior que zero")
                    splitVal = "$parts partes"

                    results = withContext(Dispatchers.IO) {
                        FileSplitter.splitByPartCount(context, fileUri, parts) { progress ->
                            _splitProgress.value = progress
                        }
                    }
                }

                if (results.isEmpty()) {
                    throw IOException("Nenhum arquivo pôde ser criado.")
                }

                val duration = System.currentTimeMillis() - start
                Log.d(TAG, "File splitting complete. Duration: ${duration}ms, Parts created: ${results.size}")

                val runId = repository.saveSplitRun(
                    originalName = _selectedFileName.value,
                    originalSize = _selectedFileSize.value,
                    splitCount = results.size,
                    splitType = _splitMode.value.name,
                    splitValue = splitVal,
                    fileResults = results
                )

                _lastGeneratedRunId.value = runId
                _operationStatus.value = "Dividido com sucesso em ${results.size} partes! (${duration}ms)"
                
            } catch (e: Exception) {
                Log.e(TAG, "Error splitting file", e)
                _errorState.value = "Erro ao dividir: ${e.localizedMessage ?: "Ocorreu um erro desconhecido"}"
            } finally {
                _isSplitting.value = false
            }
        }
    }

    /**
     * Bulks export of files into user-selected SAF Document directory Uri
     */
    fun exportToSAFDirectory(context: Context, files: List<SplitFileItem>, directoryUri: Uri, onSuccess: () -> Unit) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val docUri = DocumentsContract.buildDocumentUriUsingTree(
                        directoryUri,
                        DocumentsContract.getTreeDocumentId(directoryUri)
                    )
                    for (fileItem in files) {
                        val localFile = File(fileItem.localPath)
                        if (!localFile.exists()) continue

                        val newFileUri = DocumentsContract.createDocument(
                            context.contentResolver,
                            docUri,
                            "text/plain", // Set as basic plain text / C# code style
                            fileItem.fileName
                        ) ?: throw IOException("Não foi possível criar o arquivo SAF: ${fileItem.fileName}")

                        context.contentResolver.openOutputStream(newFileUri)?.use { output ->
                            localFile.inputStream().use { input ->
                                input.copyTo(output)
                            }
                        }
                    }
                }
                onSuccess()
            } catch (e: Exception) {
                _errorState.value = "Erro ao exportar diretório: ${e.localizedMessage}"
            }
        }
    }

    /**
     * Zips split files for unified sharing
     */
    fun getZippedArchive(files: List<SplitFileItem>, onResult: (File?) -> Unit) {
        viewModelScope.launch {
            try {
                val fileRefs = files.map { File(it.localPath) }
                val zipFile = withContext(Dispatchers.IO) {
                    FileSplitter.zipFiles(getApplication(), fileRefs, "splits_export_${System.currentTimeMillis()}.zip")
                }
                onResult(zipFile)
            } catch (e: Exception) {
                _errorState.value = "Erro ao compactar arquivos: ${e.localizedMessage}"
                onResult(null)
            }
        }
    }

    /**
     * Deletes a historic run and cleans physical storage
     */
    fun deleteRun(historyId: Long) {
        viewModelScope.launch {
            repository.deleteHistory(historyId)
        }
    }

    /**
     * Clear all storage and databases to reset space
     */
    fun wipeAllHistory() {
        viewModelScope.launch {
            repository.clearAllHistory(getApplication())
            clearSelectedFile()
            clearStatus()
        }
    }
}
