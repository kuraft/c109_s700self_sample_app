package com.kuraft.s700self.data.local

import com.kuraft.s700self.domain.transaction.Transaction
import com.kuraft.s700self.domain.transaction.TransactionId
import com.kuraft.s700self.domain.transaction.TransactionRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Instant

internal class RoomTransactionRepository(private val dao: TransactionDao) : TransactionRepository {
    override fun observeRecent(limit: Int): Flow<List<Transaction>> =
        dao.observeRecent(limit).map { rows -> rows.map(TransactionEntity::toDomain) }

    override suspend fun get(id: TransactionId): Transaction? = dao.get(id.value)?.toDomain()
    override suspend fun save(transaction: Transaction) = dao.upsert(TransactionEntity.from(transaction))

    override suspend fun between(from: Instant, until: Instant): List<Transaction> =
        dao.between(from.toEpochMilli(), until.toEpochMilli()).map(TransactionEntity::toDomain)
}
