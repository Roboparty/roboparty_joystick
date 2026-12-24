// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.stage

import android.content.res.AssetManager
import android.view.Surface
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale

/** 3D 场景：HOME-01 查看器与控制工作台复用同一原生渲染宿主。 */
enum class StageScene { HOME, CONTROL }

/** 状态级运动模式（后续控制页映射用；P1 不消费逐关节角度）。 */
enum class StageMotionMode(val code: Int) {
    IDLE(0),
    WALK(1),
    RUN(2),
    FOLLOW(3)
}

/** 原生宿主生命周期：由 surface 创建/销毁与首帧/失败状态驱动。 */
enum class StageLifecycle(val nativeCode: Int) {
    IDLE(-1),
    STARTING(0),
    READY(1),
    FAILED(2),
    STOPPED(3);

    companion object {
        fun fromNative(code: Int): StageLifecycle = when (code) {
            0 -> STARTING
            1 -> READY
            2 -> FAILED
            3 -> STOPPED
            else -> IDLE
        }
    }
}

/** 渲染质量档；首页默认 1024 级 + MSAA4，按需渲染。 */
data class StageQuality(
    val homeResolution: Int = 1024,
    val homeMsaa: Int = 4,
    val renderScale: Float? = null,
    val shadow: String = "blob",
    val background: String = "simple",
    /** 显式 MSAA（0/2/4）；为空时沿用场景默认（首页 homeMsaa / 控制页按分辨率）。 */
    val renderMsaa: Int? = null
)

/** 隐藏负载测试附加的原生模拟负载/线程参数；默认全部关闭，不影响普通页面。 */
data class StageLoadOptions(
    val enabled: Boolean = false,
    val controlEnabled: Boolean = true,
    val controlHz: Int = 50,
    val inputEnabled: Boolean = true,
    val inputHz: Int = 200,
    val comm: Boolean = true,
    val jointHz: Int = 50,
    val jointDropEvery: Int = 0,
    val renderCpuMask: Long = 0L,
    val autodrag: Boolean = false,
    val benchLabel: String = ""
)

/**
 * 场景配置。目标帧率入口只允许 60fps 或 30fps，禁止 90fps。
 */
data class StageConfig(
    val scene: StageScene = StageScene.HOME,
    val targetFps: Int = 60,
    val quality: StageQuality = StageQuality(),
    val renderNice: Int = 5,
    val label: String = "home",
    val displayRefreshHz: Double = 60.0,
    val load: StageLoadOptions = StageLoadOptions(),
    /** 上层配置版本号（仅用于等待新配置真正 attach 完成，不传给原生）。 */
    val configRevision: Int = 0
) {
    init {
        require(targetFps == 60 || targetFps == 30) {
            "Stage targetFps must be 60 or 30, got $targetFps"
        }
    }

    /** 生成传给原生 Config::parse 的配置串。 */
    fun nativeConfigString(surfaceMaxDimension: Int = 0): String {
        val scale = when (scene) {
            StageScene.HOME -> quality.renderScale ?: 1.0f
            StageScene.CONTROL -> quality.renderScale ?: when {
                surfaceMaxDimension >= 2400 -> 0.50f
                surfaceMaxDimension >= 1800 -> 0.75f
                else -> 1.0f
            }
        }
        val paced = if (targetFps == 30 || (targetFps == 60 && displayRefreshHz > 65.0)) 1 else 0
        val msaa = if (scene == StageScene.HOME) {
            quality.renderMsaa ?: quality.homeMsaa
        } else {
            quality.renderMsaa ?: defaultControlMsaa(quality.renderScale, surfaceMaxDimension)
        }
        val loadLabel = load.benchLabel.ifBlank { label }
        val loadConfig = if (load.enabled) String.format(
            Locale.US,
            ";bench=1;control=%d;controlHz=%d;input=%d;inputHz=%d;comm=%d;" +
                "jointHz=%d;jointDropEvery=%d;renderCpuMask=0x%x",
            if (load.controlEnabled) 1 else 0,
            load.controlHz.coerceAtLeast(1),
            if (load.inputEnabled) 1 else 0,
            load.inputHz.coerceAtLeast(1),
            if (load.comm) 1 else 0,
            load.jointHz.coerceAtLeast(0),
            load.jointDropEvery.coerceAtLeast(0),
            load.renderCpuMask
        ) else ""
        return String.format(
            Locale.US,
            "scene=%s;mesh=full;shadow=%s;bg=%s;scale=%.2f;homeRes=%d;msaa=%d;fps=%d;" +
                "shadowSize=512;autodrag=%d;ubo=1;face=1;route=%d;skin=gpu;fxaa=0;" +
                "renderNice=%d;joints=%d;paced=%d;label=%s",
            if (scene == StageScene.HOME) "home" else "t14",
            quality.shadow,
            quality.background,
            scale,
            quality.homeResolution,
            msaa,
            targetFps,
            if (load.enabled && load.autodrag) 1 else 0,
            if (scene == StageScene.HOME) 0 else 1,
            renderNice,
            if (scene == StageScene.HOME) 0 else 1,
            paced,
            loadLabel.substringBefore(';').substringBefore('=')
        ) + loadConfig
    }

    private fun defaultControlMsaa(renderScale: Float?, maxDim: Int): Int {
        if (renderScale != null) return if (renderScale <= 0.75f) 2 else 0
        return when {
            maxDim >= 2400 -> 2
            maxDim >= 1800 -> 2
            else -> 0
        }
    }
}

/** 首页/控制页相机视图状态（与原型 initRP1Viewer 一致）。 */
data class StageView(
    val yaw: Double = DEFAULT_YAW,
    val pitch: Double = DEFAULT_PITCH,
    val zoom: Double = 1.0,
    val pan: Double = 0.0
) {
    companion object {
        const val DEFAULT_YAW = -0.46
        const val DEFAULT_PITCH = 0.038
        const val DEFAULT_ZOOM = 1.0
    }
}

/**
 * 控制页连续输入（与原型 STATE.move.x/y、STATE.yaw 同语义）：
 * x 右为正，y 前为正，yaw 右转为正。由 ControlWorkspace 在输入变化时直接推给原生，
 * 不经过 Compose 重组。
 */
data class StageDrive(
    val x: Float = 0f,
    val y: Float = 0f,
    val yaw: Float = 0f
) {
    companion object {
        val ZERO = StageDrive()
    }
}

/**
 * 状态快照/冻结钩子。冻结时控制页保持当前画面；异常状态由上层置位。
 * firstPerson 只影响控制场景相机（第三/第一视角）；HOME 场景忽略。
 */
data class StageSceneState(
    val motion: StageMotionMode = StageMotionMode.IDLE,
    val frozen: Boolean = true,
    val anomaly: Boolean = false,
    val firstPerson: Boolean = false
) {
    fun nativeCode(): Int =
        (if (frozen) 1 else 0) or
            (if (anomaly) 2 else 0) or
            (motion.code shl 2) or
            (if (firstPerson) FIRST_PERSON_BIT else 0)

    companion object {
        const val FIRST_PERSON_BIT = 16
    }
}

/** 控制工作台纯模型 → 原生舞台状态映射（amp/soft 复用行走动画；非运动冻结）。 */
fun com.gamepad.controller.domain.model.ControlWorkspaceUi.toStageSceneState(): StageSceneState =
    StageSceneState(
        motion = if (stage.motionActive) StageMotionMode.WALK else StageMotionMode.IDLE,
        frozen = stage.frozen,
        anomaly = stage.anomaly,
        firstPerson = input.view == com.gamepad.controller.domain.model.ControlCameraView.FIRST
    )

/** 25 关节遥测快照（P1 只预留接口与预分配 ring buffer，不用于 UI/动画消费）。 */
class JointSnapshot(
    val seq: Long,
    val timestampNanos: Long,
    val offsets: FloatArray = FloatArray(JOINT_CHANNELS)
) {
    init {
        require(offsets.size == JOINT_CHANNELS) {
            "JointSnapshot requires 25x3 offsets, got ${offsets.size}"
        }
    }

    companion object {
        const val JOINT_COUNT = 25
        const val JOINT_CHANNELS = JOINT_COUNT * 3
    }
}

/** 渲染统计快照（供首页/后续隐藏负载测试复用）。 */
data class StageStats(
    val lifecycle: StageLifecycle = StageLifecycle.IDLE,
    val scene: StageScene = StageScene.HOME,
    val targetFps: Int = 60,
    val framesRendered: Long = 0L,
    val lastIntervalMs: Double = 0.0,
    val burstFrames: Int = 0,
    val burstFps: Double = 0.0,
    val burstAvgMs: Double = 0.0,
    val burstP99Ms: Double = 0.0,
    val burstOver33: Int = 0,
    val lastGaitMs: Double = 0.0,
    val error: String? = null,
    val displayIntervalMs: Double = 0.0,
    val lastCpuMs: Double = 0.0,
    val gpuPct: Int = -1,
    val jointHz: Int = 0,
    val jointRxHz: Double = 0.0,
    val jointDecodeAvgUs: Double = 0.0,
    val jointApplyAvgUs: Double = 0.0,
    val ctrlIntervalMs: Double = 0.0,
    val ctrlLateMs: Double = 0.0,
    val inputIntervalMs: Double = 0.0,
    val inputToPacketMs: Double = 0.0,
    val bench: Boolean = false,
    val paused: Boolean = false
)

/**
 * 原生 GLES 宿主边界：只接收已创建的 Surface 与资产，不依赖 Compose。
 * 独立启动/销毁，不持有 Activity；可由 fake 替换用于 JVM 测试。
 */
interface GLSceneHost {
    fun isAvailable(): Boolean
    fun start(surface: Surface, assets: AssetManager, config: StageConfig, surfaceMaxDimension: Int = 0): Boolean
    fun stop()
    fun setView(view: StageView, eventTimeNanos: Long = 0L)
    fun resetView()
    fun setSceneState(state: StageSceneState)
    fun setControlDrive(x: Float, y: Float, yaw: Float) = Unit
    fun submitJointSnapshot(snapshot: JointSnapshot)
    fun requestVsyncTick()
    fun lifecycle(): StageLifecycle
    fun errorMessage(): String?
    fun pollStats(): StageStats
    fun configInfo(): String
    /** 隐藏负载测试/控制用的原生命令（start/stop/snapshot/pause/resume）。 */
    fun sendCommand(command: String): Boolean = false
}

/**
 * 上层唯一 3D 抽象：Compose 只依赖本接口，不直接触碰 GL/EGL/JNI。
 */
interface RobotStage {
    val config: StateFlow<StageConfig>
    val sceneState: StateFlow<StageSceneState>
    val lifecycle: StateFlow<StageLifecycle>
    val stats: StateFlow<StageStats>

    fun configure(config: StageConfig)
    fun attach(surface: Surface, assets: AssetManager, surfaceMaxDimension: Int = 0)
    fun detach()
    fun setSceneState(state: StageSceneState)
    fun setControlDrive(x: Float, y: Float, yaw: Float) = Unit
    fun setView(view: StageView, eventTimeNanos: Long = 0L)
    fun requestReset()
    fun submitJointSnapshot(snapshot: JointSnapshot)
    fun refreshStats(): StageStats
    fun sendCommand(command: String): Boolean = false
    fun requestVsyncTick() = Unit
    fun release()
}
