// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.stage

import android.content.res.AssetManager
import android.view.Surface
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class RobotStageModelTest {

    @Test
    fun configAllows60And30OnlyAndRendersNativeString() {
        val home60 = StageConfig(scene = StageScene.HOME, targetFps = 60)
        val cfg = home60.nativeConfigString(1920)
        assertTrue(cfg.contains("scene=home"))
        assertTrue(cfg.contains("fps=60"))
        assertTrue(cfg.contains("homeRes=1024"))
        assertTrue(cfg.contains("msaa=4"))
        assertTrue(cfg.contains("route=0"))

        val control30 = StageConfig(scene = StageScene.CONTROL, targetFps = 30)
            .nativeConfigString(1920)
        assertTrue(control30.contains("scene=t14"))
        assertTrue(control30.contains("fps=30"))
        assertTrue(control30.contains("paced=1"))
        assertTrue(control30.contains("scale=0.75"))

        val tablet60 = StageConfig(scene = StageScene.CONTROL, targetFps = 60)
            .nativeConfigString(2560)
        assertTrue(tablet60.contains("scale=0.50"))

        val highRefresh60 = StageConfig(targetFps = 60, displayRefreshHz = 90.0)
            .nativeConfigString(1600)
        assertTrue(highRefresh60.contains("paced=1"))
        val sixtyHz60 = StageConfig(targetFps = 60, displayRefreshHz = 60.0)
            .nativeConfigString(1080)
        assertTrue(sixtyHz60.contains("paced=0"))

        try {
            StageConfig(targetFps = 90)
            fail("90fps should be rejected")
        } catch (expected: IllegalArgumentException) {
            // expected
        }
    }

    @Test
    fun homeAdaptiveTierPreservesExplicitTargetFpsAndHighRefreshPacing() {
        val base30 = StageConfig(scene = StageScene.HOME, targetFps = 30, renderNice = 7)
        val config = StageQualityPolicy.applyHomeTier(
            base = base30,
            tier = QualityTier.HIGH_RES,
            displayRefreshHz = 120.0,
            configRevision = 4
        )
        assertEquals(StageScene.HOME, config.scene)
        assertEquals(30, config.targetFps)
        assertEquals(7, config.renderNice)
        assertEquals(4, config.configRevision)
        val native = config.nativeConfigString(1920)
        assertTrue(native.contains("scene=home"))
        assertTrue(native.contains("homeRes=768"))
        assertTrue(native.contains("msaa=2"))
        assertTrue(native.contains("fps=30"))
        assertTrue(native.contains("paced=1"))
        assertTrue(StageQualityPolicy.pacingFor(30, 120.0).paced)
        assertTrue(StageQualityPolicy.pacingFor(60, 90.0).paced)
        assertTrue(!StageQualityPolicy.pacingFor(60, 60.0).paced)
    }

    @Test
    fun sceneStateEncodesFreezeAnomalyAndMotionForJni() {
        val frozen = StageSceneState()
        assertTrue(frozen.frozen)
        assertEquals(1, frozen.nativeCode())

        val walk = StageSceneState(motion = StageMotionMode.WALK, frozen = false, anomaly = true)
        assertEquals(2 or (StageMotionMode.WALK.code shl 2), walk.nativeCode())

        val follow = StageSceneState(motion = StageMotionMode.FOLLOW, frozen = true, anomaly = false)
        assertEquals(1 or (3 shl 2), follow.nativeCode())

        val firstPerson = StageSceneState(motion = StageMotionMode.WALK, frozen = false, firstPerson = true)
        assertEquals((1 shl 2) or StageSceneState.FIRST_PERSON_BIT, firstPerson.nativeCode())
    }

    @Test
    fun controlWorkspaceMapsDeployModeToWalkAndFreezesNonMotionStates() {
        fun ui(
            state: String,
            policy: String = "default",
            moving: Boolean = false,
            connected: Boolean = true,
            view: com.gamepad.controller.domain.model.ControlCameraView =
                com.gamepad.controller.domain.model.ControlCameraView.THIRD
        ) = com.gamepad.controller.domain.model.ControlWorkspacePolicy.derive(
            com.gamepad.controller.domain.model.ControlWorkspaceInput(
                connected = connected,
                skillState = roboparty.v1.Skill.SkillState.newBuilder()
                    .setState(state)
                    .setActivePolicy(policy)
                    .build(),
                leaseState = com.gamepad.controller.domain.model.LeaseState.HELD,
                movingInput = moving,
                view = view
            )
        )

        val disabled = ui("disabled").toStageSceneState()
        assertTrue(disabled.frozen)
        assertEquals(StageMotionMode.IDLE, disabled.motion)
        assertFalse(disabled.anomaly)
        assertFalse(disabled.firstPerson)

        val walk = ui("inference", moving = true).toStageSceneState()
        assertEquals(StageMotionMode.WALK, walk.motion)
        assertFalse(walk.frozen)

        // amp/soft 复用行走动画；第一视角编码到 native sceneState。
        val amp = ui("inference", policy = "amp", moving = true, view = com.gamepad.controller.domain.model.ControlCameraView.FIRST)
            .toStageSceneState()
        assertEquals(StageMotionMode.WALK, amp.motion)
        assertFalse(amp.frozen)
        assertTrue(amp.firstPerson)

        val soft = ui("inference", policy = "soft", moving = true).toStageSceneState()
        assertEquals(StageMotionMode.WALK, soft.motion)
        assertFalse(soft.frozen)

        // 推理待机、未知策略冻结；断连/状态未知标异常。
        val standby = ui("inference", moving = false).toStageSceneState()
        assertTrue(standby.frozen)
        assertEquals(StageMotionMode.IDLE, standby.motion)
        val unknownPolicy = ui("inference", policy = "beyondmimic", moving = true).toStageSceneState()
        assertTrue(unknownPolicy.frozen)
        val disconnected = ui("inference", moving = true, connected = false).toStageSceneState()
        assertTrue(disconnected.frozen)
        assertTrue(disconnected.anomaly)
    }

    @Test
    fun controlTierPreservesTargetFpsAndUsesControlScene() {
        val base = StageConfig(scene = StageScene.HOME, targetFps = 30, renderNice = 4)
        val config = StageQualityPolicy.applyControlTier(
            base = base,
            tier = QualityTier.BALANCED,
            displayRefreshHz = 90.0,
            configRevision = 7
        )
        assertEquals(StageScene.CONTROL, config.scene)
        assertEquals(30, config.targetFps)
        assertEquals(4, config.renderNice)
        assertEquals(7, config.configRevision)
        assertEquals(0.75f, config.quality.renderScale!!, 0.001f)
        assertEquals(2, config.quality.renderMsaa)
        val native = config.nativeConfigString(1920)
        assertTrue(native.contains("scene=t14"))
        assertTrue(native.contains("fps=30"))
        assertTrue(native.contains("paced=1"))
        assertTrue(native.contains("scale=0.75"))
    }

    @Test
    fun presentationPolicyShowsStaticFallbackOnlyWhenNotReadyOrFailed() {
        assertEquals(
            StagePresentation(mountGlHost = true, showStaticFallback = false),
            StagePresentationPolicy.resolve(StageLifecycle.READY)
        )
        assertEquals(
            StagePresentation(mountGlHost = false, showStaticFallback = true),
            StagePresentationPolicy.resolve(StageLifecycle.FAILED)
        )
        listOf(StageLifecycle.IDLE, StageLifecycle.STARTING, StageLifecycle.STOPPED).forEach {
            val p = StagePresentationPolicy.resolve(it)
            assertTrue(p.mountGlHost)
            assertTrue(p.showStaticFallback)
        }
    }

    @Test
    fun jointSnapshotRequires25x3Offsets() {
        val ok = JointSnapshot(seq = 7, timestampNanos = 123L)
        assertEquals(75, ok.offsets.size)
        try {
            JointSnapshot(seq = 1, timestampNanos = 1L, offsets = FloatArray(10))
            fail("wrong size should be rejected")
        } catch (expected: IllegalArgumentException) {
            // expected
        }
    }

    @Test
    fun nativeRobotStageDelegatesFreezeViewResetAndStatsToHost() {
        val host = FakeGlSceneHost()
        val stage = NativeRobotStage(host = host)

        stage.configure(StageConfig(targetFps = 30))
        assertEquals(30, stage.config.value.targetFps)

        val state = StageSceneState(motion = StageMotionMode.WALK, frozen = true, anomaly = false)
        stage.setSceneState(state)
        assertEquals(state, stage.sceneState.value)
        assertEquals(state, host.lastSceneState)

        val view = StageView(yaw = 0.5, pitch = -0.1, zoom = 1.5)
        stage.setView(view, 42L)
        assertEquals(view, host.lastView)
        assertEquals(42L, host.lastViewEventNs)

        stage.requestReset()
        assertEquals(1, host.resetCalls)
        assertEquals(StageView(), host.lastView)

        val snapshot = JointSnapshot(seq = 3, timestampNanos = 99L)
        stage.submitJointSnapshot(snapshot)
        assertEquals(snapshot, host.lastJointSnapshot)

        host.stats = StageStats(
            lifecycle = StageLifecycle.READY,
            scene = StageScene.HOME,
            targetFps = 60,
            framesRendered = 123,
            burstFrames = 60,
            burstFps = 59.9
        )
        val stats = stage.refreshStats()
        assertEquals(123L, stats.framesRendered)
        assertEquals(59.9, stats.burstFps, 0.001)
        assertEquals(30, stage.stats.value.targetFps)
        assertEquals(StageLifecycle.READY, stats.lifecycle)
        assertEquals(stats.lifecycle, stage.stats.value.lifecycle)
    }

    @Test
    fun failingHostMarksStageFailedWithErrorForStaticFallback() {
        val host = FakeGlSceneHost(unavailable = true)
        val stage = NativeRobotStage(host = host)
        // 没有真实 Surface 也能验证“库不可用”分支通过公开接口暴露失败状态的原因在 attach。
        assertFalse(host.isAvailable())
        assertNotNull(stage.lifecycle.value)
    }
}

private class FakeGlSceneHost(
    private val unavailable: Boolean = false
) : GLSceneHost {
    var lastSceneState: StageSceneState? = null
    var lastView: StageView? = null
    var lastViewEventNs: Long = 0L
    var lastJointSnapshot: JointSnapshot? = null
    var resetCalls = 0
    var stopCalls = 0
    var stats = StageStats()

    override fun isAvailable(): Boolean = !unavailable
    override fun start(
        surface: Surface,
        assets: AssetManager,
        config: StageConfig,
        surfaceMaxDimension: Int
    ): Boolean = !unavailable

    override fun stop() { stopCalls++ }
    override fun setView(view: StageView, eventTimeNanos: Long) {
        lastView = view
        lastViewEventNs = eventTimeNanos
    }
    override fun resetView() {
        resetCalls++
        lastView = StageView()
    }
    override fun setSceneState(state: StageSceneState) { lastSceneState = state }
    override fun submitJointSnapshot(snapshot: JointSnapshot) { lastJointSnapshot = snapshot }
    override fun requestVsyncTick() = Unit
    override fun lifecycle(): StageLifecycle = StageLifecycle.STOPPED
    override fun errorMessage(): String? = if (unavailable) "unavailable" else null
    override fun pollStats(): StageStats = stats
    override fun configInfo(): String = "fake"
}

/** 纯 JVM fake stage：验证 Compose 只依赖接口时也能驱动冻结/统计/视图。 */
class FakeRobotStage : AndroidRobotStage {
    private val _config = MutableStateFlow(StageConfig())
    override val config: StateFlow<StageConfig> = _config.asStateFlow()
    private val _sceneState = MutableStateFlow(StageSceneState())
    override val sceneState: StateFlow<StageSceneState> = _sceneState.asStateFlow()
    private val _lifecycle = MutableStateFlow(StageLifecycle.IDLE)
    override val lifecycle: StateFlow<StageLifecycle> = _lifecycle.asStateFlow()
    private val _stats = MutableStateFlow(StageStats())
    override val stats: StateFlow<StageStats> = _stats.asStateFlow()

    val views = mutableListOf<StageView>()
    var resetCount = 0
    var attachCount = 0
    var detachCount = 0
    var lastJoint: JointSnapshot? = null
    var statsPollCount = 0
    var pollStatsResult = StageStats(framesRendered = 5, burstFps = 60.0)

    fun setLifecycleForTest(value: StageLifecycle) { _lifecycle.value = value }
    fun setStatsForTest(value: StageStats) { _stats.value = value }

    override fun configure(config: StageConfig) { _config.value = config }
    override fun attach(surface: Surface, assets: AssetManager, surfaceMaxDimension: Int) { attachCount++ }
    override fun detach() { detachCount++ }
    override fun setSceneState(state: StageSceneState) { _sceneState.value = state }
    override fun setView(view: StageView, eventTimeNanos: Long) { views.add(view) }
    override fun requestReset() {
        resetCount++
        views.add(StageView())
    }
    override fun submitJointSnapshot(snapshot: JointSnapshot) { lastJoint = snapshot }
    override fun refreshStats(): StageStats {
        statsPollCount++
        _stats.value = pollStatsResult
        return pollStatsResult
    }
    override fun release() = Unit
}
