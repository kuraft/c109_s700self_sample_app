package com.kuraft.s700self.domain.staff

import com.kuraft.s700self.domain.testing.FakeSettings
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StaffPinTest {
    private val settings = FakeSettings()
    private val pin = StaffPin(settings)

    @Test
    fun defaultPinWorksUntilChanged() = runTest {
        assertTrue(pin.verify(StaffPin.DEFAULT_PIN))
        pin.change("2468")
        assertFalse(pin.verify(StaffPin.DEFAULT_PIN))
        assertTrue(pin.verify("2468"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun shortPinIsRejected() = runTest {
        pin.change("12")
    }
}
