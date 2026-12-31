package com.kuraft.s700self.data.scan

import com.kuraft.s700self.domain.connection.FoundServer
import com.kuraft.s700self.domain.connection.ServerFinder
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onStart

/** Lists the servers any of [finders] sees, one entry per name; earlier finders win on a clash. */
class CombinedServerFinder(private vararg val finders: ServerFinder) : ServerFinder {
    override fun find(): Flow<List<FoundServer>> =
        combine(finders.map { finder -> finder.find().onStart { emit(emptyList()) }.catch { emitAll(flowOf(emptyList())) } }) { lists ->
            lists.flatMap { it }.distinctBy { it.name }
        }.distinctUntilChanged()
}
