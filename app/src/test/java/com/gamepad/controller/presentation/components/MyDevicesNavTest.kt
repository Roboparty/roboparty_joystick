// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.components

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MyDevicesNavTest {

    @Test
    fun `vertical focus orders by screen position clamps and confirms`() {
        val nav = MyDevicesNavController()
        var backClicks = 0
        var connectClicks = 0
        nav.register("back")
        nav.update("back", true) { backClicks++ }
        nav.updateBounds("back", Rect(0f, 0f, 100f, 40f))
        nav.register("connect")
        nav.update("connect", true) { connectClicks++ }
        nav.updateBounds("connect", Rect(0f, 60f, 100f, 100f))

        assertNull(nav.focusedId)
        nav.moveVertical(1)
        assertEquals("back", nav.focusedId)
        nav.moveVertical(1)
        assertEquals("connect", nav.focusedId)
        nav.moveVertical(1)
        assertEquals("connect", nav.focusedId)
        assertTrue(nav.confirmFocused())
        assertEquals(1, connectClicks)
        nav.moveVertical(-1)
        nav.moveVertical(-1)
        assertEquals("back", nav.focusedId)
        assertTrue(nav.confirmFocused())
        assertEquals(1, backClicks)

        nav.focus("connect")
        assertEquals("connect", nav.focusedId)
    }
}
