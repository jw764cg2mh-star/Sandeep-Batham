package com.example.data

import kotlinx.coroutines.flow.Flow

class HistoryRepository(private val historyDao: HistoryDao) {
    val allHistory: Flow<List<HistoryEntity>> = historyDao.getAllHistory()

    suspend fun insert(history: HistoryEntity): Long {
        return historyDao.insert(history)
    }

    suspend fun updateStatus(id: Int, status: String) {
        historyDao.updateStatus(id, status)
    }

    suspend fun deleteById(id: Int) {
        historyDao.deleteById(id)
    }

    suspend fun clearAll() {
        historyDao.clearAll()
    }
}
