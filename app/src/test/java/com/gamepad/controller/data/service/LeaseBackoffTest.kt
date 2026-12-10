// SPDX-License-Identifier: GPL-3.0-or-later
package com.gamepad.controller.data.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LeaseBackoffTest {

    @Test
    fun firstAttemptIsAllowedImmediately() {
        val backoff = LeaseBackoff(baseMs = 500, maxMs = 5_000)
        assertTrue(backoff.mayRetry(0))
    }

    @Test
    fun failuresDoubleTheWaitAndCapAtMax() {
        val backoff = LeaseBackoff(baseMs = 500, maxMs = 5_000)
        var now = 0L

        backoff.recordFailure(now)
        assertFalse(backoff.mayRetry(499))
        assertTrue(backoff.mayRetry(500))

        now = 500
        backoff.recordFailure(now)
        assertFalse(backoff.mayRetry(1_499))
        assertTrue(backoff.mayRetry(1_500))

        now = 1_500
        backoff.recordFailure(now)
        assertFalse(backoff.mayRetry(3_499))
        assertTrue(backoff.mayRetry(3_500))

        now = 3_500
        backoff.recordFailure(now)
        assertFalse(backoff.mayRetry(7_499))
        assertTrue(backoff.mayRetry(7_500))

        // 8 s would exceed the 5 s cap, so the wait stays at 5 s.
        now = 7_500
        backoff.recordFailure(now)
        assertFalse(backoff.mayRetry(12_499))
        assertTrue(backoff.mayRetry(12_500))
    }

    @Test
    fun resetAllowsAnImmediateRetryAgain() {
        val backoff = LeaseBackoff(baseMs = 500, maxMs = 5_000)
        repeat(4) { backoff.recordFailure(0) }
        assertFalse(backoff.mayRetry(1_000))

        backoff.reset()
        assertTrue(backoff.mayRetry(0))

        // The first wait after a reset is the base again, not the grown one.
        backoff.recordFailure(0)
        assertFalse(backoff.mayRetry(499))
        assertTrue(backoff.mayRetry(500))
    }
}
