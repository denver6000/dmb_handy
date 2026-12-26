package com.dmballesteros.dmbhandy.data.printer

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PushAllLimiterTest {
    @Test
    fun `each printer is asked at most once every 5 minutes`() {
        var now = 0L
        val limiter = PushAllLimiter { now }

        assertTrue(limiter.tryAcquire("A"))
        now = 299_999
        assertFalse(limiter.tryAcquire("A"))
        assertTrue(limiter.tryAcquire("B"))
        now = 300_000
        assertTrue(limiter.tryAcquire("A"))
    }
}
