// SPDX-License-Identifier: GPL-3.0-or-later
package com.gamepad.controller.data.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HeartbeatClockTest {

    @Test
    fun neverMarkedIsNotTimedOut() {
        assertFalse(HeartbeatClock(timeoutMs = 5_000).isTimedOut(1_000_000))
    }

    @Test
    fun timedOutOnlyAfterTheTimeoutElapses() {
        val clock = HeartbeatClock(timeoutMs = 5_000)
        clock.mark(10_000)
        assertFalse(clock.isTimedOut(15_000))
        assertTrue(clock.isTimedOut(15_001))
    }

    @Test
    fun aStaleMarkIsTimedOutUntilItIsRefreshed() {
        val clock = HeartbeatClock(timeoutMs = 5_000)
        // A long lease-retry window leaves the clock at the auth time.
        clock.mark(10_000)
        assertTrue(clock.isTimedOut(20_000))

        // Marking before the first tick is what keeps the new session alive.
        clock.mark(20_000)
        assertFalse(clock.isTimedOut(20_500))
    }
}
