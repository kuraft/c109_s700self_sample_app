package com.kuraft.s700self.data.local

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
internal interface TransactionDao {
    @Query("SELECT * FROM transactions ORDER BY createdAtMillis DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM transactions WHERE id = :id")
    suspend fun get(id: String): TransactionEntity?

    @Query("SELECT * FROM transactions WHERE createdAtMillis >= :fromMillis AND createdAtMillis < :untilMillis ORDER BY createdAtMillis")
    suspend fun between(fromMillis: Long, untilMillis: Long): List<TransactionEntity>

    @Upsert
    suspend fun upsert(transaction: TransactionEntity)
}
