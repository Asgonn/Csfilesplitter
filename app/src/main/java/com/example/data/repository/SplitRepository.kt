package com.example.data.repository

import android.content.Context
import android.util.Log
import com.example.data.dao.SplitDao
import com.example.data.dao.SplitHistoryWithFiles
import com.example.data.model.SplitFileItem
import com.example.data.model.SplitHistory
import com.example.utils.LocalSplitResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File

class SplitRepository(private val splitDao: SplitDao) {
    private val TAG = "SplitRepository"

    val allHistoryWithFiles: Flow<List<SplitHistoryWithFiles>> = splitDao.getAllHistoryWithFiles()

    /**
     * Saves a full split simulation run into database inside a logical transaction-like sequence.
     */
    suspend fun saveSplitRun(
        originalName: String,
        originalSize: Long,
        splitCount: Int,
        splitType: String,
        splitValue: String,
        fileResults: List<LocalSplitResult>
    ): Long = withContext(Dispatchers.IO) {
        val history = SplitHistory(
            originalFileName = originalName,
            originalSize = originalSize,
            splitCount = splitCount,
            splitType = splitType,
            splitValue = splitValue
        )
        
        val historyId = splitDao.insertHistory(history)
        
        for (res in fileResults) {
            val fileItem = SplitFileItem(
                historyId = historyId,
                fileName = res.fileName,
                fileSize = res.fileSize,
                localPath = res.localPath,
                lineCount = res.lineCount
            )
            splitDao.insertFileItem(fileItem)
        }
        
        historyId
    }

    /**
     * Deletes a historic split entry and removes its physical files from internal sandbox storage.
     */
    suspend fun deleteHistory(historyId: Long) = withContext(Dispatchers.IO) {
        try {
            val historyWithFiles = splitDao.getHistoryWithFilesById(historyId)
            if (historyWithFiles != null) {
                // Remove each generated file physically
                for (fileItem in historyWithFiles.files) {
                    val file = File(fileItem.localPath)
                    if (file.exists()) {
                        val deleted = file.delete()
                        Log.d(TAG, "Deleted physical file: ${file.name}, success=$deleted")
                    }
                }
                
                // Also clean up parent split directory if appropriate
                if (historyWithFiles.files.isNotEmpty()) {
                    val firstFile = File(historyWithFiles.files.first().localPath)
                    firstFile.parentFile?.let { parentDir ->
                        if (parentDir.exists() && parentDir.name.startsWith("run_") && parentDir.listFiles()?.isEmpty() == true) {
                            parentDir.delete()
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error cleaning up physical database files", e)
        }
        
        // Remove DB reference (cascade deletes files relation too)
        splitDao.deleteHistoryById(historyId)
    }

    /**
     * Clears all historic logs and files from memory/storage.
     */
    suspend fun clearAllHistory(context: Context) = withContext(Dispatchers.IO) {
        try {
            val splitsDir = File(context.filesDir, "splits")
            if (splitsDir.exists()) {
                splitsDir.deleteRecursively()
            }
            val samplesDir = File(context.cacheDir, "samples")
            if (samplesDir.exists()) {
                samplesDir.deleteRecursively()
            }
            val exportsDir = File(context.cacheDir, "exports")
            if (exportsDir.exists()) {
                exportsDir.deleteRecursively()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error performing exhaustive storage wipe", e)
        }
        
        splitDao.clearAllHistory()
    }
}
