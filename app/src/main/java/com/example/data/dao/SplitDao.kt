package com.example.data.dao

import androidx.room.*
import com.example.data.model.SplitFileItem
import com.example.data.model.SplitHistory
import kotlinx.coroutines.flow.Flow

data class SplitHistoryWithFiles(
    @Embedded val history: SplitHistory,
    @Relation(
        parentColumn = "id",
        entityColumn = "historyId"
    )
    val files: List<SplitFileItem>
)

@Dao
interface SplitDao {
    @Transaction
    @Query("SELECT * FROM split_history ORDER BY timestamp DESC")
    fun getAllHistoryWithFiles(): Flow<List<SplitHistoryWithFiles>>

    @Transaction
    @Query("SELECT * FROM split_history WHERE id = :id LIMIT 1")
    suspend fun getHistoryWithFilesById(id: Long): SplitHistoryWithFiles?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertHistory(history: SplitHistory): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFileItem(fileItem: SplitFileItem): Long

    @Query("DELETE FROM split_history WHERE id = :id")
    suspend fun deleteHistoryById(id: Long)

    @Query("DELETE FROM split_history")
    suspend fun clearAllHistory()
}
