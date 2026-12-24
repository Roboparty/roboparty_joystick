// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.components.settings.navigation

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsNavControllerTest {

    private fun SettingsNavController.addItem(
        id: String,
        top: Float,
        bottom: Float,
        enabled: Boolean = true,
        confirm: (() -> Unit)? = null,
        adjustLeft: (() -> Unit)? = null,
        adjustRight: (() -> Unit)? = null,
        editStart: (() -> Unit)? = null,
        editEnd: (() -> Unit)? = null,
        focusable: Boolean = enabled
    ) {
        registerItem(id)
        updateItemBounds(id, Rect(0f, top, 100f, bottom))
        updateItem(id, enabled, confirm, adjustLeft, adjustRight, editStart, editEnd, focusable)
    }

    @Test
    fun `horizontal tab selection clamps and resets content focus`() {
        val nav = SettingsNavController()
        nav.navItemCount = 3
        nav.handle(NavGestureEvent.Direction(NavDirection.LEFT))
        assertEquals(0, nav.selectedNavIndex)
        nav.handle(NavGestureEvent.Direction(NavDirection.RIGHT))
        nav.handle(NavGestureEvent.Direction(NavDirection.RIGHT))
        nav.handle(NavGestureEvent.Direction(NavDirection.RIGHT))
        assertEquals(2, nav.selectedNavIndex)
        nav.handle(NavGestureEvent.Direction(NavDirection.DOWN))
        assertEquals(SettingsPane.CONTENT, nav.pane)
    }

    @Test
    fun `back button is not focusable and keys stay on tabs and content`() {
        val nav = SettingsNavController()
        nav.navItemCount = 3
        var backActions = 0
        var navFocusRequests = 0
        nav.onBackAction = { backActions++ }
        nav.onRequestNavFocus = { navFocusRequests++ }

        // 上方向不再进入返回按钮
        nav.handle(NavGestureEvent.Direction(NavDirection.UP))
        assertEquals(SettingsPane.SIDEBAR, nav.pane)
        nav.handle(NavGestureEvent.Direction(NavDirection.UP))
        assertEquals(SettingsPane.SIDEBAR, nav.pane)
        // 第一个 tab 按左进入左侧导航列，不会聚焦返回按钮
        nav.handle(NavGestureEvent.Direction(NavDirection.LEFT))
        assertEquals(1, navFocusRequests)
        assertEquals(SettingsPane.SIDEBAR, nav.pane)
        nav.handle(NavGestureEvent.Confirm)
        assertEquals(SettingsPane.CONTENT, nav.pane)
        assertEquals(0, backActions)
    }

    @Test
    fun `content moves focus only among fully visible enabled controls`() {
        val nav = SettingsNavController()
        nav.navItemCount = 1
        nav.setViewport(Rect(0f, 0f, 500f, 200f))
        nav.addItem("a", 0f, 40f)
        nav.addItem("disabled", 50f, 90f, enabled = false)
        nav.addItem("b", 100f, 140f)
        nav.addItem("offscreen", 250f, 290f)

        nav.handle(NavGestureEvent.Direction(NavDirection.DOWN))
        assertEquals("a", nav.focusedContentId)

        nav.handle(NavGestureEvent.Direction(NavDirection.DOWN))
        // 跳过 disabled，落到可见的 b
        assertEquals("b", nav.focusedContentId)

        var scrolled = 0
        nav.onScrollContent = { scrolled++ }
        nav.handle(NavGestureEvent.Direction(NavDirection.DOWN))
        // 下一个控件在屏幕外：焦点不动，滚屏幕
        assertEquals("b", nav.focusedContentId)
        assertEquals(1, scrolled)
    }

    @Test
    fun `page without controls scrolls on direction`() {
        val nav = SettingsNavController()
        nav.navItemCount = 1
        nav.setViewport(Rect(0f, 0f, 500f, 200f))
        nav.registerItem("disabled")
        nav.updateItemBounds("disabled", Rect(0f, 0f, 100f, 40f))
        nav.updateItem("disabled", false, null, null, null, null, null)

        nav.handle(NavGestureEvent.Direction(NavDirection.DOWN))
        assertNull(nav.focusedContentId)

        val dirs = mutableListOf<NavDirection>()
        nav.onScrollContent = { dirs += it }
        nav.handle(NavGestureEvent.Direction(NavDirection.DOWN))
        nav.handle(NavGestureEvent.Direction(NavDirection.UP))
        assertEquals(listOf(NavDirection.DOWN), dirs)
        assertEquals(SettingsPane.SIDEBAR, nav.pane)
    }

    @Test
    fun `LB RB switch tabs without wrapping and content up returns to tabs`() {
        val nav = SettingsNavController()
        nav.navItemCount = 3
        nav.handle(NavGestureEvent.PreviousTab)
        assertEquals(0, nav.selectedNavIndex)
        nav.handle(NavGestureEvent.NextTab)
        nav.handle(NavGestureEvent.NextTab)
        assertEquals(2, nav.selectedNavIndex)
        nav.handle(NavGestureEvent.NextTab)
        assertEquals(2, nav.selectedNavIndex)
        nav.handle(NavGestureEvent.PreviousTab)
        assertEquals(1, nav.selectedNavIndex)

        nav.setViewport(Rect(0f, 0f, 500f, 200f))
        nav.addItem("first", 0f, 40f)
        nav.addItem("second", 60f, 100f)
        nav.handle(NavGestureEvent.Direction(NavDirection.DOWN))
        nav.handle(NavGestureEvent.Confirm)
        assertEquals("first", nav.focusedContentId)
        nav.handle(NavGestureEvent.Direction(NavDirection.UP))
        assertEquals(SettingsPane.SIDEBAR, nav.pane)
        nav.handle(NavGestureEvent.Confirm)
        assertEquals(SettingsPane.CONTENT, nav.pane)
        nav.handle(NavGestureEvent.Direction(NavDirection.DOWN))
        assertEquals("second", nav.focusedContentId)
        nav.handle(NavGestureEvent.Direction(NavDirection.UP))
        assertEquals("first", nav.focusedContentId)
        nav.handle(NavGestureEvent.Direction(NavDirection.UP))
        assertEquals(SettingsPane.SIDEBAR, nav.pane)
    }

    @Test
    fun `A confirms B backs out level by level`() {
        val nav = SettingsNavController()
        nav.navItemCount = 1
        nav.setViewport(Rect(0f, 0f, 500f, 200f))
        var clicks = 0
        nav.addItem("button", 0f, 40f, confirm = { clicks++ })

        nav.handle(NavGestureEvent.Direction(NavDirection.DOWN))
        nav.handle(NavGestureEvent.Confirm)
        assertEquals(1, clicks)

        nav.handle(NavGestureEvent.Back)
        assertEquals(SettingsPane.SIDEBAR, nav.pane)
        assertEquals("button" to 1, "button" to clicks)

        var closed = 0
        nav.onClosePanel = { closed++ }
        nav.handle(NavGestureEvent.Back)
        assertEquals(1, closed)
    }

    @Test
    fun `slider card requires A to enter control adjust mode before left right changes value`() {
        val nav = SettingsNavController()
        nav.navItemCount = 1
        nav.setViewport(Rect(0f, 0f, 500f, 200f))
        var value = 5
        // 整张卡片是唯一可聚焦项，内部 slider 不直接拿焦点
        nav.addItem(
            "slider-card",
            0f,
            100f,
            confirm = { nav.startAdjusting("slider") }
        )
        nav.addItem(
            "slider",
            20f,
            80f,
            focusable = false,
            adjustLeft = { value-- },
            adjustRight = { value++ }
        )
        nav.handle(NavGestureEvent.Direction(NavDirection.DOWN))
        assertEquals("slider-card", nav.focusedContentId)
        assertNull(nav.adjustingId)

        // 普通焦点态：左右不直接改值，左返回左侧
        nav.handle(NavGestureEvent.Direction(NavDirection.RIGHT))
        nav.handle(NavGestureEvent.Direction(NavDirection.LEFT))
        assertEquals(5, value)
        assertEquals(SettingsPane.SIDEBAR, nav.pane)

        // A 二次确认选中卡片内控件，再左右调整
        nav.handle(NavGestureEvent.Direction(NavDirection.DOWN))
        nav.handle(NavGestureEvent.Confirm)
        assertEquals("slider", nav.adjustingId)
        assertEquals("slider-card", nav.focusedContentId)
        nav.handle(NavGestureEvent.Direction(NavDirection.RIGHT))
        nav.handle(NavGestureEvent.Direction(NavDirection.RIGHT))
        nav.handle(NavGestureEvent.Direction(NavDirection.LEFT))
        assertEquals(6, value)
        // 调整态上下不移动焦点
        nav.handle(NavGestureEvent.Direction(NavDirection.DOWN))
        assertEquals("slider-card", nav.focusedContentId)

        // B 先退出调整态回到卡片焦点，不离开右侧
        nav.handle(NavGestureEvent.Back)
        assertNull(nav.adjustingId)
        assertEquals(SettingsPane.CONTENT, nav.pane)
        nav.handle(NavGestureEvent.Back)
        assertEquals(SettingsPane.SIDEBAR, nav.pane)
    }

    @Test
    fun `direct adjust slider changes value on left right without entering adjust mode and A confirms`() {
        val nav = SettingsNavController()
        nav.navItemCount = 1
        nav.setViewport(Rect(0f, 0f, 500f, 200f))
        var value = 8
        var confirms = 0
        nav.addItem(
            "speed-slider",
            0f,
            80f,
            confirm = { confirms++ },
            adjustLeft = { value-- },
            adjustRight = { value++ }
        )
        nav.registerItem("speed-slider")
        // directAdjust 项在普通焦点态下左右直接改值，不离开右侧也不进入调整态
        nav.updateItem(
            id = "speed-slider",
            enabled = true,
            confirm = { confirms++ },
            adjustLeft = { value-- },
            adjustRight = { value++ },
            editStart = null,
            editEnd = null,
            focusable = true,
            directAdjust = true
        )
        nav.handle(NavGestureEvent.Direction(NavDirection.DOWN))
        assertEquals("speed-slider", nav.focusedContentId)
        nav.handle(NavGestureEvent.Direction(NavDirection.RIGHT))
        nav.handle(NavGestureEvent.Direction(NavDirection.LEFT))
        assertEquals(8, value)
        assertEquals(SettingsPane.CONTENT, nav.pane)
        assertNull(nav.adjustingId)

        nav.handle(NavGestureEvent.Confirm)
        assertEquals(1, confirms)
        assertNull(nav.adjustingId)
        assertEquals(SettingsPane.CONTENT, nav.pane)
    }

    @Test
    fun `text field edit mode consumes directions and B exits edit`() {
        val nav = SettingsNavController()
        nav.navItemCount = 2
        nav.setViewport(Rect(0f, 0f, 500f, 200f))
        var editStart = 0
        var editEnd = 0
        nav.addItem(
            "field",
            0f,
            40f,
            editStart = { editStart++ },
            editEnd = { editEnd++ }
        )
        nav.addItem("button", 60f, 100f)

        nav.handle(NavGestureEvent.Direction(NavDirection.DOWN))
        nav.handle(NavGestureEvent.Confirm)
        assertEquals("field", nav.editingId)
        assertEquals(1, editStart)

        // 编辑中方向键不移动焦点
        nav.handle(NavGestureEvent.Direction(NavDirection.DOWN))
        assertEquals("field", nav.focusedContentId)

        nav.handle(NavGestureEvent.Back)
        assertNull(nav.editingId)
        assertEquals(1, editEnd)
        assertEquals(SettingsPane.CONTENT, nav.pane)
    }

    @Test
    fun `dialog steals A and B`() {
        val nav = SettingsNavController()
        nav.navItemCount = 1
        var confirmed = 0
        var dismissed = 0
        var itemClicks = 0
        nav.addItem("button", 0f, 40f, confirm = { itemClicks++ })
        nav.handle(NavGestureEvent.Direction(NavDirection.DOWN))
        nav.pushDialog(object : SettingsNavDialogHandler {
            override fun confirm() { confirmed++ }
            override fun dismiss() { dismissed++ }
        })
        nav.handle(NavGestureEvent.Confirm)
        nav.handle(NavGestureEvent.Back)
        assertEquals(1, confirmed)
        assertEquals(1, dismissed)
        assertEquals(0, itemClicks)
    }

    @Test
    fun `navigable dialog moves focus and confirms current item only`() {
        val nav = SettingsNavController()
        var first = 0
        var second = 0
        nav.pushDialog(object : SettingsNavDialogHandler {
            override fun confirm() { nav.confirmDialogItem() }
            override fun dismiss() = Unit
            override fun onDirection(direction: NavDirection): Boolean {
                nav.navigateDialog(direction)
                return true
            }
        })
        val items: List<Triple<String, Float, () -> Unit>> = listOf(
            Triple<String, Float, () -> Unit>("first", 0f, { first++ }),
            Triple<String, Float, () -> Unit>("second", 50f, { second++ })
        )
        for ((id, top, action) in items) {
            nav.registerDialogItem(id)
            nav.updateDialogItemBounds(id, Rect(0f, top, 100f, top + 40f))
            nav.updateDialogItem(id, true, action)
        }
        assertEquals("first", nav.dialogFocusedId)
        nav.handle(NavGestureEvent.Confirm)
        assertEquals(1, first)
        assertEquals(0, second)

        nav.handle(NavGestureEvent.Direction(NavDirection.DOWN))
        assertEquals("second", nav.dialogFocusedId)
        nav.handle(NavGestureEvent.Confirm)
        assertEquals(1, second)
    }

    @Test
    fun `estop fires even while dialog open`() {
        val nav = SettingsNavController()
        var estop = 0
        nav.onEstop = { estop++ }
        nav.pushDialog(object : SettingsNavDialogHandler {
            override fun confirm() = Unit
            override fun dismiss() = Unit
        })
        nav.handle(NavGestureEvent.Estop)
        assertEquals(1, estop)
        assertTrue(nav.pane == SettingsPane.SIDEBAR)
    }
}
