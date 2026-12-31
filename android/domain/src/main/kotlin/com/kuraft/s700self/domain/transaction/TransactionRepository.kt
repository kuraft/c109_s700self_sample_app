package com.kuraft.s700self.domain.transaction

import kotlinx.coroutines.flow.Flow
import java.time.Instant

interface TransactionRepository {
    fun observeRecent(limit: Int): Flow<List<Transaction>>
    suspend fun get(id: TransactionId): Transaction?
    suspend fun save(transaction: Transaction)
    suspend fun between(from: Instant, until: Instant): List<Transaction>
}

fun interface TransactionIdGenerator {
    fun next(): TransactionId
}
