package com.kuraft.s700self.domain.transaction

import java.time.Clock
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

class DatedTransactionIds(
    private val clock: Clock,
    private val zone: ZoneId,
    private val random: () -> String = { UUID.randomUUID().toString().substringAfterLast('-') },
) : TransactionIdGenerator {
    override fun next(): TransactionId =
        TransactionId("${date.format(clock.instant().atZone(zone))}-${random()}")

    private companion object {
        val date: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd")
    }
}
