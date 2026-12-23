// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.stage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeStageControllerTest {

    private fun controller(): Pair<HomeStageController, FakeRobotStage> {
        val stage = FakeRobotStage()
        val c = HomeStageController(stage, density = 2f)
        c.updateWidth(1000f)
        return c to stage
    }

    @Test
    fun singleFingerRotateChangesYawPitchAndClamps() {
        val (c, stage) = controller()
        c.onDown(StagePointer(0, 100f, 100f), 1000L)
        c.onMove(listOf(StagePointer(0, 101f, 101f)), 1010L)
        assertTrue("small jitter under slop should not emit", stage.views.isEmpty())

        c.onMove(listOf(StagePointer(0, 200f, 150f)), 1020L)
        assertEquals(1, stage.views.size)
        val v = stage.views.last()
        assertTrue(v.yaw != StageView.DEFAULT_YAW)
        assertTrue(v.pitch > StageView.DEFAULT_PITCH)

        // 大幅竖直拖动被限幅，且俯仰不越界。
        c.onMove(listOf(StagePointer(0, 200f, 5000f)), 1030L)
        assertEquals(HomeStageController.MAX_PITCH, stage.views.last().pitch, 1e-6)
        c.onMove(listOf(StagePointer(0, 200f, -5000f)), 1040L)
        assertEquals(HomeStageController.MIN_PITCH, stage.views.last().pitch, 1e-6)
    }

    @Test
    fun pinchZoomScalesAndClamps() {
        val (c, stage) = controller()
        c.onDown(StagePointer(0, 100f, 100f), 1000L)
        c.onPointerDown(StagePointer(1, 300f, 100f), 1010L)
        // 手指距离 200 -> 400 倍率 2.0
        c.onMove(
            listOf(StagePointer(0, 0f, 100f), StagePointer(1, 400f, 100f)),
            1020L
        )
        assertEquals(2.0, stage.views.last().zoom, 1e-4)

        // 继续拉大超过上限
        c.onMove(
            listOf(StagePointer(0, -1000f, 100f), StagePointer(1, 1400f, 100f)),
            1030L
        )
        assertEquals(HomeStageController.MAX_ZOOM, stage.views.last().zoom, 1e-4)

        // 缩小到下限
        c.onMove(
            listOf(StagePointer(0, 240f, 100f), StagePointer(1, 260f, 100f)),
            1040L
        )
        assertEquals(HomeStageController.MIN_ZOOM, stage.views.last().zoom, 1e-4)
    }

    @Test
    fun doubleTapTriggersEaseOutResetBackToDefault() {
        val (c, stage) = controller()
        c.onDown(StagePointer(0, 100f, 100f), 1000L)
        c.onMove(listOf(StagePointer(0, 220f, 180f)), 1020L)
        assertTrue(stage.views.isNotEmpty())
        c.onUp(StagePointer(0, 220f, 180f), 1030L)
        assertFalse(c.isResetAnimating)

        // 拖动后第一次轻点 -> 记录点击；第二次快速轻点 -> 回正
        c.onDown(StagePointer(0, 100f, 100f), 1200L)
        assertFalse(c.onUp(StagePointer(0, 100f, 100f), 1210L))
        c.onDown(StagePointer(0, 100f, 100f), 1300L)
        val trigger = c.onUp(StagePointer(0, 100f, 100f), 1310L)
        assertTrue(trigger)
        assertTrue(c.isResetAnimating)

        // 150ms：缓动中途，仍在原来的半途
        assertTrue(c.advanceReset(1310L + 150L))
        assertTrue(c.isResetAnimating)
        assertTrue(c.view.yaw != 0.0)
        // 300ms：完成回正
        assertFalse(c.advanceReset(1310L + 300L))
        assertFalse(c.isResetAnimating)
        assertEquals(StageView.DEFAULT_YAW * 0.0, c.view.yaw, 1e-9)
        assertEquals(0.0, c.view.pitch, 1e-9)
        assertEquals(1.0, c.view.zoom, 1e-9)
        assertEquals(0.0, c.view.pan, 1e-9)
    }

    @Test
    fun slowSecondTapDoesNotReset() {
        val (c, _) = controller()
        c.onDown(StagePointer(0, 100f, 100f), 1000L)
        assertFalse(c.onUp(StagePointer(0, 100f, 100f), 1010L))
        c.onDown(StagePointer(0, 100f, 100f), 1600L)
        assertFalse(c.onUp(StagePointer(0, 100f, 100f), 1610L))
        assertFalse(c.isResetAnimating)
    }

    @Test
    fun detailModeChangesBaseZoomAndDoubleTapResetsThere() {
        val (c, stage) = controller()
        c.setDetailMode(true, 100L)
        assertEquals(HomeStageController.DETAIL_ZOOM, c.view.zoom, 1e-6)
        assertEquals(HomeStageController.DETAIL_ZOOM, stage.views.last().zoom, 1e-6)

        c.onDown(StagePointer(0, 100f, 100f), 1000L)
        c.onMove(listOf(StagePointer(0, 200f, 120f)), 1010L)
        c.onUp(StagePointer(0, 200f, 120f), 1020L)
        c.onDown(StagePointer(0, 100f, 100f), 1100L)
        assertFalse(c.onUp(StagePointer(0, 100f, 100f), 1110L))
        c.onDown(StagePointer(0, 100f, 100f), 1200L)
        assertTrue(c.onUp(StagePointer(0, 100f, 100f), 1210L))
        assertFalse(c.advanceReset(1210L + 300L))
        assertEquals(HomeStageController.DETAIL_ZOOM, c.view.zoom, 1e-9)
        assertEquals(0.0, c.view.yaw, 1e-9)
    }
}
