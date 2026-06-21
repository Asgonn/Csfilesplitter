package com.example.data.model

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "split_history")
data class SplitHistory(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val originalFileName: String,
    val originalSize: Long,
    val splitCount: Int,
    val splitType: String, // "SIZE" or "PART"
    val splitValue: String,
    val timestamp: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "split_file_items",
    foreignKeys = [
        ForeignKey(
            entity = SplitHistory::class,
            parentColumns = ["id"],
            childColumns = ["historyId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["historyId"])]
)
data class SplitFileItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val historyId: Long,
    val fileName: String,
    val fileSize: Long,
    val localPath: String, // Path under cache/filesDir
    val lineCount: Int
)
