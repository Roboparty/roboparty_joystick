// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.roboparty.desktop

import com.gamepad.controller.presentation.stage.DesktopNativeBinding
import com.gamepad.controller.presentation.stage.DesktopNativePaths
import com.gamepad.controller.presentation.stage.DesktopRobotStage
import com.gamepad.controller.presentation.stage.DesktopStageTracker
import com.gamepad.controller.presentation.stage.StageDrive
import com.gamepad.controller.presentation.stage.StageLifecycle
import com.gamepad.controller.presentation.stage.StageMotionMode
import com.gamepad.controller.presentation.stage.StageScene
import com.gamepad.controller.presentation.stage.StageSceneState
import com.gamepad.controller.presentation.stage.StageView
import com.gamepad.controller.presentation.stage.StageConfig
import com.gamepad.controller.presentation.stage.computeDesktopStageHeightPx
import com.gamepad.controller.presentation.stage.resolveDesktopStageParams
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeDesktopBinding : DesktopNativeBinding {
    var nextHandle = 100L
    val created = mutableMapOf<Long, String>()
    val destroyed = mutableListOf<Long>()
    val calls = mutableListOf<String>()
    val frameSeqByHandle = mutableMapOf<Long, Long>()
    val statusByHandle = mutableMapOf<Long, Int>()
    val errorByHandle = mutableMapOf<Long, String>()
    val widthByHandle = mutableMapOf<Long, Int>()
    val heightByHandle = mutableMapOf<Long, Int>()
    var failCreate = false
    var frameBytes: ByteArray? = null

    override fun create(width: Int, height: Int, assetDir: String, config: String): Long {
        if (failCreate) return 0L
        val h = nextHandle++
        created[h] = "w=$width h=$height asset=$assetDir config=$config"
        widthByHandle[h] = width
        heightByHandle[h] = height
        statusByHandle[h] = 0
        frameSeqByHandle[h] = 0L
        return h
    }

    override fun destroy(handle: Long) {
        destroyed += handle
        created.remove(handle)
    }

    override fun setSceneState(handle: Long, state: Int) { calls += "scene:$handle:$state" }
    override fun setControlDrive(handle: Long, x: Float, y: Float, yaw: Float) {
        calls += "drive:$handle:$x:$y:$yaw"
    }
    override fun homeSetView(handle: Long, yaw: Double, pitch: Double, zoom: Double, pan: Double, eventTimeNanos: Long) {
        calls += "view:$handle:$yaw:$pitch:$zoom:$pan:$eventTimeNanos"
    }
    override fun resetView(handle: Long) { calls += "reset:$handle" }
    override fun vsyncTick(handle: Long) { calls += "vsync:$handle" }
    override fun frameSeq(handle: Long): Long = frameSeqByHandle[handle] ?: 0L
    override fun copyFrame(handle: Long, dst: ByteArray): Int {
        val bytes = frameBytes ?: return 0
        if (dst.size < bytes.size) return -1
        bytes.copyInto(dst)
        return bytes.size
    }
    override fun status(handle: Long): Int = statusByHandle[handle] ?: 3
    override fun error(handle: Long): String = errorByHandle[handle].orEmpty()
    override fun width(handle: Long): Int = widthByHandle[handle] ?: 0
    override fun height(handle: Long): Int = heightByHandle[handle] ?: 0
}

class DesktopStageTest {
    @Test
    fun nativePathsResolvePlatformNamesAndOverrides() {
        assertEquals("librpstage.so", DesktopNativePaths.libraryFileName("Linux"))
        assertEquals("rpstage.dll", DesktopNativePaths.libraryFileName("Windows 11"))
        assertEquals("librpstage.dylib", DesktopNativePaths.libraryFileName("Mac OS X"))

        val tmp = Files.createTempDirectory("rp-stage-paths").toFile()
        try {
            val libFile = File(tmp, "librpstage.so")
            libFile.writeBytes(byteArrayOf(1))
            val resolved = DesktopNativePaths.resolveNativeLibrary(
                osName = "Linux",
                env = emptyMap(),
                props = mapOf("roboparty.native.dir" to tmp.absolutePath),
                cwd = tmp
            )
            assertEquals(libFile.canonicalFile, resolved?.canonicalFile)

            val assets = File(tmp, "assets").apply { mkdirs() }
            File(assets, "mesh_full.bin").writeBytes(byteArrayOf(1))
            File(assets, "gait.bin").writeBytes(byteArrayOf(1))
            File(assets, "mesh_meta.json").writeText("{}")
            val resolvedAssets = DesktopNativePaths.resolveAssetsDir(
                env = emptyMap(),
                props = mapOf("roboparty.assets.dir" to assets.absolutePath),
                cwd = tmp
            )
            assertEquals(assets.canonicalPath, resolvedAssets)

            val angle = File(tmp, "angle").apply { mkdirs() }
            assertEquals(
                angle.canonicalFile,
                DesktopNativePaths.resolveAngleLibDir(
                    env = mapOf("ROBOPARTY_ANGLE_LIB_DIR" to angle.absolutePath),
                    props = emptyMap(),
                    cwd = tmp
                )?.canonicalFile
            )
            assertNull(
                DesktopNativePaths.resolveAngleLibDir(
                    env = emptyMap(),
                    props = emptyMap(),
                    cwd = tmp
                )
            )
        } finally {
            tmp.deleteRecursively()
        }
    }

    @Test
    fun stageParamsEnvOverridesAndConfigRendering() {
        val defaults = resolveDesktopStageParams(emptyMap())
        assertEquals(480, defaults.homeMaxWidthPx)
        assertEquals(640, defaults.controlMaxWidthPx)
        assertEquals(512, defaults.homeResolution)
        assertEquals(60, defaults.targetFpsHome)
        assertEquals(30, defaults.targetFpsControl)
        assertEquals(360, computeDesktopStageHeightPx(640, 808f, 454.7f))

        val overridden = resolveDesktopStageParams(
            mapOf(
                "ROBOPARTY_DESKTOP_STAGE_HOME_PX" to "700",
                "ROBOPARTY_DESKTOP_STAGE_CONTROL_PX" to "900",
                "ROBOPARTY_DESKTOP_STAGE_HOME_RES" to "768",
                "ROBOPARTY_DESKTOP_STAGE_HOME_MSAA" to "2",
                "ROBOPARTY_DESKTOP_STAGE_CONTROL_SCALE" to "0.5",
                "ROBOPARTY_DESKTOP_STAGE_CONTROL_MSAA" to "4",
                "ROBOPARTY_DESKTOP_STAGE_HOME_SHADOW" to "bogus",
                "ROBOPARTY_DESKTOP_STAGE_CONTROL_FPS" to "60"
            )
        )
        assertEquals(700, overridden.homeMaxWidthPx)
        assertEquals(900, overridden.controlMaxWidthPx)
        assertEquals(768, overridden.homeResolution)
        assertEquals(2, overridden.homeMsaa)
        assertEquals(0.5f, overridden.controlScale, 0.001f)
        assertEquals(4, overridden.controlMsaa)
        assertEquals("blob", overridden.homeShadow)
        // 帧率策略保持 60/30，不接受外部改成 90/其它值。
        assertEquals(30, overridden.targetFpsControl)

        val home = com.gamepad.controller.presentation.stage.buildDesktopStageConfig(StageScene.HOME, defaults)
            .nativeConfigString(480)
        assertTrue(home.contains("scene=home"))
        assertTrue(home.contains("homeRes=512"))
        assertTrue(home.contains("msaa=0"))
        assertTrue(home.contains("fps=60"))
        val control = com.gamepad.controller.presentation.stage.buildDesktopStageConfig(StageScene.CONTROL, defaults)
            .nativeConfigString(640)
        assertTrue(control.contains("scene=t14"))
        assertTrue(control.contains("scale=0.75"))
        assertTrue(control.contains("msaa=0"))
        assertTrue(control.contains("fps=30"))
        assertTrue(control.contains("paced=1"))
    }

    @Test
    fun stageLifecycleFramesAndCallsAreIndependentPerInstance() {
        val binding = FakeDesktopBinding()
        val stageA = DesktopRobotStage("/tmp/assets", 480, 320) { binding }
        val stageB = DesktopRobotStage("/tmp/assets", 640, 360) { binding }
        stageA.configure(StageConfig(scene = StageScene.HOME, label = "home-desktop"))
        stageB.configure(StageConfig(scene = StageScene.CONTROL, targetFps = 30, label = "control-desktop"))
        stageA.attach()
        stageB.attach()
        assertTrue(stageA.handleId != stageB.handleId)
        assertTrue(binding.created[stageA.handleId]!!.contains("w=480 h=320"))
        assertTrue(binding.created[stageB.handleId]!!.contains("w=640 h=360"))
        assertTrue(binding.created[stageB.handleId]!!.contains("scene=t14"))

        val state = StageSceneState(motion = StageMotionMode.WALK, frozen = false)
        stageB.setSceneState(state)
        stageB.setControlDrive(1f, 0.5f, -0.25f)
        val view = StageView(yaw = 0.4, pitch = 0.1, zoom = 1.2)
        stageA.setView(view, 123L)
        stageA.requestReset()
        stageA.requestVsyncTick()
        assertTrue(binding.calls.any { it == "scene:${stageB.handleId}:${state.nativeCode()}" })
        assertTrue(binding.calls.any { it.startsWith("drive:${stageB.handleId}:1.0:0.5:-0.25") })
        assertTrue(binding.calls.any { it.startsWith("view:${stageA.handleId}:0.4:0.1:1.2:0.0:123") })
        assertTrue(binding.calls.any { it == "reset:${stageA.handleId}" })
        assertTrue(binding.calls.any { it == "vsync:${stageA.handleId}" })

        // 首帧到达后 READY；debugSnapshot 带独立 view/drive/scene_state 与计数。
        binding.frameSeqByHandle[stageA.handleId] = 3L
        binding.statusByHandle[stageA.handleId] = 1
        val stats = stageA.refreshStats()
        assertEquals(StageLifecycle.READY, stats.lifecycle)
        assertEquals(3L, stats.framesRendered)
        val snapshot = stageA.debugSnapshot(created = 2, destroyed = 1)
        assertEquals("HOME", snapshot.scene)
        assertEquals("READY", snapshot.lifecycle)
        assertEquals(3L, snapshot.frames)
        assertEquals(480, snapshot.widthPx)
        assertEquals(320, snapshot.heightPx)
        assertEquals(StageView().yaw, snapshot.viewYaw, 1e-6)
        assertEquals(1.0, snapshot.viewZoom, 1e-6)
        assertEquals(1, snapshot.sceneStateCode)
        assertEquals(0f, snapshot.driveX, 0.001f)
        assertEquals(2, snapshot.created)
        assertEquals(1, snapshot.destroyed)

        val bytes = ByteArray(640 * 360 * 4)
        binding.frameBytes = ByteArray(bytes.size) { 7 }
        binding.frameSeqByHandle[stageB.handleId] = 5L
        assertEquals(bytes.size, stageB.copyFrame(bytes))
        assertEquals(7.toByte(), bytes[0])

        // 销毁 A 不影响 B 的 handle/资源。
        val handleA = stageA.handleId
        val handleB = stageB.handleId
        stageA.release()
        assertEquals(listOf(handleA), binding.destroyed)
        assertFalse(stageA.isAttached)
        assertTrue(stageB.isAttached)
        assertEquals(1, binding.created.size)
        stageB.release()
        assertEquals(listOf(handleA, handleB), binding.destroyed)
        assertTrue(binding.created.isEmpty())
    }

    @Test
    fun stageFailureAndMissingBindingExposeFailedLifecycle() {
        val binding = FakeDesktopBinding()
        val failedCreate = DesktopRobotStage("/tmp/assets", 320, 240) { binding }
        failedCreate.configure(StageConfig())
        binding.failCreate = true
        failedCreate.attach()
        assertEquals(StageLifecycle.FAILED, failedCreate.lifecycle.value)
        assertFalse(failedCreate.isAttached)

        val unavailable = DesktopRobotStage("/tmp/assets", 320, 240) { null }
        unavailable.configure(StageConfig())
        unavailable.attach()
        assertEquals(StageLifecycle.FAILED, unavailable.lifecycle.value)
        assertEquals(StageLifecycle.FAILED, unavailable.refreshStats().lifecycle)
    }

    @Test
    fun trackerTracksActiveStageCountsAndRelease() {
        val binding = FakeDesktopBinding()
        val tracker = DesktopStageTracker()
        assertNull(tracker.snapshot())
        val stageA = DesktopRobotStage("/tmp/assets", 480, 320) { binding }
        stageA.configure(StageConfig(scene = StageScene.HOME))
        stageA.attach()
        tracker.register(stageA)
        val first = tracker.snapshot()
        assertNotNull(first)
        assertEquals(1, first!!.created)
        assertEquals(0, first.destroyed)
        assertEquals("HOME", first.scene)

        tracker.unregister(stageA)
        stageA.release()
        assertNull(tracker.snapshot())

        val stageB = DesktopRobotStage("/tmp/assets", 640, 360) { binding }
        stageB.configure(StageConfig(scene = StageScene.CONTROL, targetFps = 30))
        stageB.attach()
        tracker.register(stageB)
        val second = tracker.snapshot()
        assertNotNull(second)
        assertEquals(2, second!!.created)
        assertEquals(1, second.destroyed)
        assertEquals("CONTROL", second.scene)
        tracker.unregister(stageB)
        stageB.release()
    }
}
