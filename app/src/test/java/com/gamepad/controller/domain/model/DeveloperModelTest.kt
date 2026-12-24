// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeveloperModelTest {

    @Test
    fun `ten consecutive taps within two seconds unlock and hint from fifth`() {
        val gesture = DeveloperUnlockGesture()
        var result: DeveloperTapResult? = null
        for (i in 0 until 10) {
            result = gesture.registerTap(nowMs = i * 2_000L, alreadyUnlocked = false)
            if (i < 4) {
                assertFalse((result as DeveloperTapResult.Progress).showHint)
            } else if (i < 9) {
                val progress = result as DeveloperTapResult.Progress
                assertTrue(progress.showHint)
                assertEquals(10 - (i + 1), progress.remaining)
            }
        }
        assertEquals(DeveloperTapResult.Unlocked, result)
    }

    @Test
    fun `gap over two seconds resets count`() {
        val gesture = DeveloperUnlockGesture()
        repeat(6) { gesture.registerTap(it * 1_000L, false) }
        assertEquals(6, gesture.currentCount())
        val reset = gesture.registerTap(5 * 1_000L + 2_001L, false)
        val progress = reset as DeveloperTapResult.Progress
        assertEquals(1, progress.count)
        assertFalse(progress.showHint)
    }

    @Test
    fun `already unlocked ignores taps and reset clears count`() {
        val gesture = DeveloperUnlockGesture()
        assertEquals(
            DeveloperTapResult.AlreadyUnlocked,
            gesture.registerTap(0L, alreadyUnlocked = true)
        )
        repeat(3) { gesture.registerTap(it.toLong(), false) }
        gesture.reset()
        assertEquals(0, gesture.currentCount())
    }
}
