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
    fun detailModeCentersOnEnterAndRestoresSavedPoseOnExit() {
        val (c, stage) = controller()
        c.setDetailMode(true, 100L)
        assertTrue(c.isDetailMode)
        assertEquals(StageView(yaw = 0.0, pitch = 0.0, zoom = HomeStageController.DETAIL_ZOOM, pan = 0.0), c.view)
        assertEquals(c.view, stage.views.last())

        // 幂等：重复进入不会覆盖已保存姿态或重复推送视图。
        val viewsAfterEnter = stage.views.size
        c.setDetailMode(true, 110L)
        assertEquals(viewsAfterEnter, stage.views.size)

        c.setDetailMode(false, 120L)
        assertFalse(c.isDetailMode)
        assertEquals(StageView(), c.view)
        assertEquals(StageView(), stage.views.last())
        assertEquals(1.0, c.baseZoom, 1e-9)

        // 退出后恢复普通手势。
        c.onDown(StagePointer(0, 100f, 100f), 200L)
        c.onMove(listOf(StagePointer(0, 200f, 150f)), 210L)
        assertTrue(c.view.yaw != StageView.DEFAULT_YAW)
    }

    @Test
    fun detailModeBlocksRotatePinchAndDoubleTapReset() {
        val (c, stage) = controller()
        // 先在普通模式旋转/缩放出一个非默认姿态。
        c.onDown(StagePointer(0, 100f, 100f), 1000L)
        c.onMove(listOf(StagePointer(0, 220f, 180f)), 1010L)
        c.onPointerDown(StagePointer(1, 300f, 100f), 1020L)
        c.onMove(listOf(StagePointer(0, 220f, 180f), StagePointer(1, 380f, 100f)), 1030L)
        c.onPointerUp(1, 1040L)
        c.onUp(StagePointer(0, 220f, 180f), 1050L)
        val savedPose = c.view
        assertTrue(savedPose.yaw != StageView.DEFAULT_YAW)
        assertTrue(savedPose.zoom != 1.0)

        c.setDetailMode(true, 1100L)
        val detailView = c.view
        val viewsAfterEnter = stage.views.size
        assertEquals(0.0, detailView.yaw, 1e-9)
        assertEquals(0.0, detailView.pitch, 1e-9)
        assertEquals(HomeStageController.DETAIL_ZOOM, detailView.zoom, 1e-9)

        // 单指旋转无效。
        c.onDown(StagePointer(0, 100f, 100f), 1200L)
        c.onMove(listOf(StagePointer(0, 300f, 260f)), 1210L)
        c.onUp(StagePointer(0, 300f, 260f), 1220L)
        assertEquals(viewsAfterEnter, stage.views.size)

        // 双指缩放无效。
        c.onDown(StagePointer(0, 100f, 100f), 1300L)
        c.onPointerDown(StagePointer(1, 300f, 100f), 1310L)
        c.onMove(listOf(StagePointer(0, 0f, 100f), StagePointer(1, 400f, 100f)), 1320L)
        c.onPointerUp(1, 1330L)
        c.onUp(StagePointer(0, 0f, 100f), 1340L)
        assertEquals(viewsAfterEnter, stage.views.size)

        // 双击回正无效。
        c.onDown(StagePointer(0, 150f, 150f), 1400L)
        assertFalse(c.onUp(StagePointer(0, 150f, 150f), 1410L))
        c.onDown(StagePointer(0, 150f, 150f), 1500L)
        assertFalse(c.onUp(StagePointer(0, 150f, 150f), 1510L))
        assertFalse(c.isResetAnimating)
        assertEquals(viewsAfterEnter, stage.views.size)
        assertEquals(detailView, c.view)

        // 退出详情模式恢复进入前姿态，手势重新可用。
        c.setDetailMode(false, 1600L)
        assertFalse(c.isDetailMode)
        assertEquals(savedPose, c.view)
        assertEquals(savedPose, stage.views.last())
        val viewsAfterExit = stage.views.size
        c.onDown(StagePointer(0, 100f, 100f), 1700L)
        c.onMove(listOf(StagePointer(0, 200f, 150f)), 1710L)
        assertTrue(stage.views.size > viewsAfterExit)
        assertTrue(c.view.yaw != savedPose.yaw)
    }

    @Test
    fun centerViewExitsDetailAndResetsView() {
        val (c, stage) = controller()
        c.setDetailMode(true, 100L)
        assertTrue(c.isDetailMode)

        assertTrue(c.centerView(200L))
        assertFalse(c.isDetailMode)
        assertEquals(1.0, c.baseZoom, 1e-9)
        assertTrue(c.isResetAnimating)
        assertTrue(c.advanceReset(200L + 150L))
        assertFalse(c.advanceReset(200L + 300L))
        assertEquals(StageView(yaw = 0.0, pitch = 0.0, zoom = 1.0, pan = 0.0), c.view)
        assertEquals(c.view, stage.views.last())

        // 普通模式旋转后 centerView 同样回正。
        c.onDown(StagePointer(0, 100f, 100f), 1000L)
        c.onMove(listOf(StagePointer(0, 220f, 180f)), 1010L)
        c.onUp(StagePointer(0, 220f, 180f), 1020L)
        assertTrue(c.centerView(1100L))
        assertFalse(c.advanceReset(1100L + 300L))
        assertEquals(StageView(yaw = 0.0, pitch = 0.0, zoom = 1.0, pan = 0.0), c.view)
    }

    @Test
    fun enteringDetailCancelsInProgressGestureAndReset() {
        val (c, stage) = controller()
        c.onDown(StagePointer(0, 100f, 100f), 1000L)
        c.onMove(listOf(StagePointer(0, 220f, 150f)), 1010L)
        val movedPose = c.view
        c.setDetailMode(true, 1020L)
        assertTrue(c.isDetailMode)
        assertEquals(StageView(yaw = 0.0, pitch = 0.0, zoom = HomeStageController.DETAIL_ZOOM), c.view)

        // 进入前未抬起的触点不应在退出后继续影响视图。
        val viewsAfterEnter = stage.views.size
        c.onMove(listOf(StagePointer(0, 400f, 400f)), 1030L)
        c.onUp(StagePointer(0, 400f, 400f), 1040L)
        assertEquals(viewsAfterEnter, stage.views.size)
        assertEquals(StageView(yaw = 0.0, pitch = 0.0, zoom = HomeStageController.DETAIL_ZOOM), c.view)

        c.setDetailMode(false, 1050L)
        assertEquals(movedPose, c.view)
    }

    @Test
    fun rightStickRotatesPreviewWithDeadzoneAndClampsPitch() {
        val (c, stage) = controller()
        assertFalse(c.onRightStick(0.1f, 0.1f, 16f, 100L))
        assertTrue(stage.views.isEmpty())

        assertTrue(c.onRightStick(0.8f, 0.6f, 100f, 200L))
        val v = stage.views.last()
        assertTrue(v.yaw != StageView.DEFAULT_YAW)
        assertTrue(v.pitch > StageView.DEFAULT_PITCH)
        val zoomBefore = v.zoom
        assertEquals(1.0, zoomBefore, 1e-6)

        // 俯仰限幅与手指拖动一致
        c.onRightStick(0f, 1f, 10_000f, 300L)
        assertEquals(HomeStageController.MAX_PITCH, c.view.pitch, 1e-6)
        c.onRightStick(0f, -1f, 10_000f, 400L)
        assertEquals(HomeStageController.MIN_PITCH, c.view.pitch, 1e-6)

        // 详情模式屏蔽右摇杆
        c.setDetailMode(true, 500L)
        val views = stage.views.size
        assertFalse(c.onRightStick(1f, 0f, 100f, 600L))
        assertEquals(views, stage.views.size)
    }

}
