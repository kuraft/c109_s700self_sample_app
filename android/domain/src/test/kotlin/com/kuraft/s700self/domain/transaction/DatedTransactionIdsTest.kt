package com.kuraft.s700self.domain.transaction

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneId

class DatedTransactionIdsTest {
    private val tokyo = ZoneId.of("Asia/Tokyo")
    private val clock = Clock.fixed(Instant.parse("2026-12-26T17:23:00Z"), tokyo)

    @Test
    fun localDateAndShortRandomPart() {
        val ids = DatedTransactionIds(clock, tokyo) { "41dc53a08af1" }
        assertEquals(TransactionId("20261227-41dc53a08af1"), ids.next())
    }

    @Test
    fun defaultRandomPartIsTwelveHexDigits() {
        val id = DatedTransactionIds(clock, tokyo).next().value
        assertTrue(id, Regex("20261227-[0-9a-f]{12}").matches(id))
    }
}
