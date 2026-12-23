// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ColorFlashScheduleTest {

    private val timing = PairTiming(prepareS = 3.0, onS = 1.5, gapS = 0.5, count = 4)

    @Test
    fun `default real timing totals prepare plus flashes plus gaps`() {
        // 3.0 + 4*1.5 + 3*0.5 = 10.5s
        assertEquals(10_500L, ColorFlashSchedule.durationMs(timing))
    }

    @Test
    fun `phases follow prepare on gap and stop on done without looping`() {
        assertEquals(ColorFlashPhase.PREPARE, ColorFlashSchedule.phaseAt(timing, 0L).phase)
        assertEquals(3_000L, ColorFlashSchedule.phaseAt(timing, 0L).remainingMs)
        assertEquals(ColorFlashPhase.PREPARE, ColorFlashSchedule.phaseAt(timing, 2_999L).phase)

        val firstOn = ColorFlashSchedule.phaseAt(timing, 3_000L)
        assertEquals(ColorFlashPhase.ON, firstOn.phase)
        assertEquals(0, firstOn.index)
        assertEquals(1_500L, firstOn.remainingMs)

        val firstGap = ColorFlashSchedule.phaseAt(timing, 4_500L)
        assertEquals(ColorFlashPhase.GAP, firstGap.phase)
        assertEquals(0, firstGap.index)
        assertEquals(500L, firstGap.remainingMs)

        val secondOn = ColorFlashSchedule.phaseAt(timing, 5_000L)
        assertEquals(ColorFlashPhase.ON, secondOn.phase)
        assertEquals(1, secondOn.index)

        assertEquals(ColorFlashPhase.ON, ColorFlashSchedule.phaseAt(timing, 10_499L).phase)
        val done = ColorFlashSchedule.phaseAt(timing, 10_500L)
        assertEquals(ColorFlashPhase.DONE, done.phase)
        assertEquals(4, done.index)
        // 不自动循环：远超过总时长后仍停在 DONE。
        assertEquals(ColorFlashPhase.DONE, ColorFlashSchedule.phaseAt(timing, 60_000L).phase)
        assertEquals(4, ColorFlashSchedule.phaseAt(timing, 60_000L).index)
    }

    @Test
    fun `countdown rounds up and marks last ten seconds short`() {
        val started = PairingCountdowns.from(deadlineMs = 10_000L, totalMs = 10_000L, nowMs = 0L)
        assertEquals(10, started?.remainingSeconds)
        assertEquals(10, started?.totalSeconds)
        assertTrue(started?.isShort == true)
        assertEquals(1f, started?.fraction ?: 0f, 0.0001f)

        val mid = PairingCountdowns.from(deadlineMs = 120_000L, totalMs = 120_000L, nowMs = 60_001L)
        assertEquals(60, mid?.remainingSeconds)
        assertFalse(mid?.isShort == true)

        val expired = PairingCountdowns.from(deadlineMs = 120_000L, totalMs = 120_000L, nowMs = 130_000L)
        assertEquals(0, expired?.remainingSeconds)
        assertEquals(0f, expired?.fraction ?: 1f, 0.0001f)
        assertNull(PairingCountdowns.from(null, 120_000L, 0L))
        assertNull(PairingCountdowns.from(10_000L, 0L, 0L))
    }
}
