// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.components

import androidx.compose.ui.geometry.Rect
import com.gamepad.controller.presentation.components.settings.navigation.NavDirection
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

    @Test
    fun `device button row switches left right and down jumps to history row`() {
        val nav = MyDevicesNavController()
        var detail = 0
        var disconnect = 0
        var primary = 0
        var historyDetail = 0
        var historyConnect = 0
        // 设备卡片三按钮同一行
        nav.register("detail"); nav.update("detail", true) { detail++ }
        nav.updateBounds("detail", Rect(0f, 100f, 100f, 140f))
        nav.register("disconnect"); nav.update("disconnect", true) { disconnect++ }
        nav.updateBounds("disconnect", Rect(110f, 100f, 210f, 140f))
        nav.register("primary"); nav.update("primary", true) { primary++ }
        nav.updateBounds("primary", Rect(220f, 100f, 320f, 140f))
        // 历史设备整行 + 行内子操作
        nav.register("history_row")
        nav.updateParent("history_row", null)
        nav.updateChildren("history_row", listOf("history_detail", "history_connect"))
        nav.update("history_row", true) { historyDetail++ }
        nav.updateBounds("history_row", Rect(0f, 200f, 320f, 260f))
        nav.register("history_detail")
        nav.updateParent("history_detail", "history_row")
        nav.update("history_detail", true) { historyDetail++ }
        nav.updateBounds("history_detail", Rect(220f, 210f, 260f, 250f))
        nav.register("history_connect")
        nav.updateParent("history_connect", "history_row")
        nav.update("history_connect", true) { historyConnect++ }
        nav.updateBounds("history_connect", Rect(270f, 210f, 315f, 250f))

        nav.focus("detail")
        assertTrue(nav.move(NavDirection.RIGHT))
        assertEquals("disconnect", nav.focusedId)
        assertTrue(nav.move(NavDirection.RIGHT))
        assertEquals("primary", nav.focusedId)
        assertTrue(nav.move(NavDirection.RIGHT))
        assertEquals("primary", nav.focusedId)
        assertTrue(nav.move(NavDirection.LEFT))
        assertEquals("disconnect", nav.focusedId)

        // 下键从设备按钮直接进入历史设备整行，而不是停在按钮行的下一个按钮
        assertTrue(nav.move(NavDirection.DOWN))
        assertEquals("history_row", nav.focusedId)
        assertTrue(nav.confirmFocused())
        assertEquals(1, historyDetail)
        // 整行内左右切换到「连接」，A 激活连接
        assertTrue(nav.move(NavDirection.RIGHT))
        assertEquals("history_connect", nav.activeChild("history_row"))
        assertTrue(nav.confirmFocused())
        assertEquals(1, historyConnect)
        assertTrue(nav.move(NavDirection.LEFT))
        assertEquals("history_detail", nav.activeChild("history_row"))
        // 上下跨行，不卡在行内；回到按钮行记住的上次焦点（断开连接）
        assertTrue(nav.move(NavDirection.UP))
        assertEquals("disconnect", nav.focusedId)
    }

    @Test
    fun `offscreen items remain in navigation order so bottom is reachable`() {
        val nav = MyDevicesNavController()
        for (i in 0 until 12) {
            val id = "item$i"
            nav.register(id)
            nav.update(id, true) {}
            // 第 5 项起位于屏幕/裁剪区域之外，仍必须有有效 bounds
            nav.updateBounds(id, Rect(0f, i * 80f, 300f, i * 80f + 60f))
        }
        nav.focus("item0")
        repeat(11) { assertTrue(nav.move(NavDirection.DOWN)) }
        assertEquals("item11", nav.focusedId)
        assertTrue(nav.confirmFocused())
    }

}
