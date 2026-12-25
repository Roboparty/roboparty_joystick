// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.stage

import com.gamepad.controller.command.CommandReply
import com.gamepad.controller.command.StageCommandBackend
import com.gamepad.controller.command.StageCommandHandler
import com.gamepad.controller.command.StageDebugSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private class RecordingStage : RobotStage {
    private val _config = MutableStateFlow(StageConfig())
    override val config: StateFlow<StageConfig> = _config.asStateFlow()
    private val _sceneState = MutableStateFlow(StageSceneState())
    override val sceneState: StateFlow<StageSceneState> = _sceneState.asStateFlow()
    private val _lifecycle = MutableStateFlow(StageLifecycle.READY)
    override val lifecycle: StateFlow<StageLifecycle> = _lifecycle.asStateFlow()
    private val _stats = MutableStateFlow(StageStats())
    override val stats: StateFlow<StageStats> = _stats.asStateFlow()
    val views = mutableListOf<StageView>()
    override fun configure(config: StageConfig) { _config.value = config }
    override fun detach() = Unit
    override fun setSceneState(state: StageSceneState) { _sceneState.value = state }
    override fun setView(view: StageView, eventTimeNanos: Long) { views += view }
    override fun requestReset() = Unit
    override fun submitJointSnapshot(snapshot: JointSnapshot) = Unit
    override fun refreshStats(): StageStats = _stats.value
    override fun release() = Unit
}

class StageInteractionTest {
    private fun controller(): Pair<HomeStageController, RecordingStage> {
        val stage = RecordingStage()
        val c = HomeStageController(stage, density = 2f)
        c.updateWidth(1000f)
        return c to stage
    }

    @Test
    fun nudgeAndZoomUpdateViewAndRespectDetailMode() {
        val (c, stage) = controller()
        assertTrue(c.nudge(0.35, 0.10, 100L))
        assertEquals(-0.11, c.view.yaw, 1e-6)
        assertEquals(0.138, c.view.pitch, 1e-6)
        assertEquals(c.view, stage.views.last())

        assertTrue(c.zoomBy(1.15, 200L))
        assertEquals(1.15, c.view.zoom, 1e-6)
        // 上限夹紧
        repeat(10) { c.zoomBy(1.15, 300L) }
        assertEquals(HomeStageController.MAX_ZOOM, c.view.zoom, 1e-9)
        repeat(20) { c.zoomBy(1.0 / 1.15, 400L) }
        assertEquals(HomeStageController.MIN_ZOOM, c.view.zoom, 1e-9)

        c.setDetailMode(true, 500L)
        val views = stage.views.size
        assertFalse(c.nudge(0.5, 0.2, 600L))
        assertFalse(c.zoomBy(1.2, 700L))
        assertEquals(views, stage.views.size)
    }

    @Test
    fun resetAfterNudgeCompletesAtFrontView() {
        val (c, stage) = controller()
        c.nudge(0.4, 0.1, 100L)
        c.zoomBy(1.3, 110L)
        assertTrue(c.centerView(200L))
        assertTrue(c.advanceReset(350L))
        assertFalse(c.advanceReset(500L))
        assertEquals(StageView(yaw = 0.0, pitch = 0.0, zoom = 1.0, pan = 0.0), c.view)
        assertEquals(c.view, stage.views.last())
    }

    @Test
    fun desktopStageConfigUsesSharedModelFormatAndTargetFps() {
        val home = StageConfig(
            scene = StageScene.HOME,
            targetFps = 60,
            quality = StageQuality(homeResolution = 512, homeMsaa = 0),
            label = "home-desktop"
        ).nativeConfigString(480)
        assertTrue(home.contains("scene=home"))
        assertTrue(home.contains("homeRes=512"))
        assertTrue(home.contains("msaa=0"))
        assertTrue(home.contains("fps=60"))

        val control = StageConfig(
            scene = StageScene.CONTROL,
            targetFps = 30,
            quality = StageQuality(renderScale = 0.75f, renderMsaa = 0),
            label = "control-desktop"
        ).nativeConfigString(640)
        assertTrue(control.contains("scene=t14"))
        assertTrue(control.contains("fps=30"))
        assertTrue(control.contains("scale=0.75"))
        assertTrue(control.contains("msaa=0"))
        assertTrue(control.contains("paced=1"))
    }

    @Test
    fun stageStatusCommandFormatsSnapshotAndNullAsInactive() {
        val snapshot = StageDebugSnapshot(
            scene = "CONTROL",
            lifecycle = "READY",
            frames = 42,
            widthPx = 640,
            heightPx = 360,
            viewYaw = -0.0,
            viewPitch = 0.038,
            viewZoom = 1.15,
            viewPan = 0.0,
            sceneStateCode = 4,
            driveX = 1f,
            driveY = 0.5f,
            driveYaw = -0.25f,
            created = 3,
            destroyed = 2
        )
        val handler = StageCommandHandler(object : StageCommandBackend {
            override fun snapshot(): StageDebugSnapshot = snapshot
        })
        val reply = handler.specs().single().handler(emptyList())
        assertEquals(CommandReply.OK, reply.code)
        val body = reply.body
        assertTrue(body.contains("active=1"))
        assertTrue(body.contains("scene=control"))
        assertTrue(body.contains("lifecycle=ready"))
        assertTrue(body.contains("frames=42"))
        assertTrue(body.contains("size=640x360"))
        assertTrue(body.contains("view_yaw=0.000"))
        assertTrue(body.contains("view_pitch=0.038"))
        assertTrue(body.contains("view_zoom=1.150"))
        assertTrue(body.contains("scene_state=4"))
        assertTrue(body.contains("drive_x=1.000"))
        assertTrue(body.contains("drive_y=0.500"))
        assertTrue(body.contains("drive_yaw=-0.250"))
        assertTrue(body.contains("created=3 destroyed=2"))

        val inactive = StageCommandHandler(object : StageCommandBackend {
            override fun snapshot(): StageDebugSnapshot? = null
        }).specs().single().handler(emptyList())
        assertEquals("active=0", inactive.body)
    }
}
