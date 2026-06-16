package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "transfer_history")
data class HistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val deviceName: String,
    val filesCount: Int,
    val fileNames: String, // Comma-separated list or single name
    val totalSizeBytes: Long,
    val timestamp: Long = System.currentTimeMillis(),
    val status: String, // "SUCCESS", "FAILED", "TRANSFERRING"
    val direction: String // "SENT" or "RECEIVED"
)
