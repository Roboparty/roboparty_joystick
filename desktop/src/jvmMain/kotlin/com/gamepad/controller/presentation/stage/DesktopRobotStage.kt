// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.stage

import com.gamepad.controller.command.StageDebugSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 桌面单窗口/单页面 3D 舞台：实现共享 [RobotStage]，原生侧通过离屏 EGL pbuffer +
 * glReadPixels 回读 RGBA，由 Compose 层转成 ImageBitmap 显示。
 *
 * 每个实例独立持有一个原生 Renderer handle；detach/release 只销毁自己的 handle，
 * 多窗口并发时互不影响（C++ 侧 EGL display 引用计数共享、context 独立）。
 */
class DesktopRobotStage(
    val assetDir: String,
    val pixelWidth: Int,
    val pixelHeight: Int,
    private val bindingProvider: () -> DesktopNativeBinding? = { DesktopNativeHost.obtain() }
) : RobotStage {
    private val _config = MutableStateFlow(StageConfig())
    override val config: StateFlow<StageConfig> = _config.asStateFlow()
    private val _sceneState = MutableStateFlow(StageSceneState())
    override val sceneState: StateFlow<StageSceneState> = _sceneState.asStateFlow()
    private val _lifecycle = MutableStateFlow(StageLifecycle.IDLE)
    override val lifecycle: StateFlow<StageLifecycle> = _lifecycle.asStateFlow()
    private val _stats = MutableStateFlow(StageStats())
    override val stats: StateFlow<StageStats> = _stats.asStateFlow()

    private val stateLock = Any()
    private var binding: DesktopNativeBinding? = null
    private var handle: Long = 0L
    private var createdFrames: Long = 0L
    private var lastError: String? = null
    private var currentView: StageView = StageView()
    private var currentDrive: StageDrive = StageDrive.ZERO

    val isAttached: Boolean get() = synchronized(stateLock) { handle != 0L }
    val handleId: Long get() = synchronized(stateLock) { handle }

    override fun configure(config: StageConfig) {
        _config.value = config
    }

    /** 创建本舞台的原生离屏 renderer（Compose 进入页面时调用；重复 attach 先释放旧 handle）。 */
    fun attach() {
        detach()
        val b = bindingProvider()
        if (b == null) {
            lastError = DesktopNativeHost.ensureLoaded() ?: "桌面原生 3D 宿主不可用"
            _lifecycle.value = StageLifecycle.FAILED
            _stats.value = StageStats(
                lifecycle = StageLifecycle.FAILED,
                scene = _config.value.scene,
                targetFps = _config.value.targetFps,
                error = lastError
            )
            return
        }
        val cfg = _config.value
        val configString = cfg.nativeConfigString(maxOf(pixelWidth, pixelHeight))
        val createdHandle = runCatching {
            b.create(pixelWidth, pixelHeight, assetDir, configString)
        }.getOrElse { t ->
            lastError = "桌面原生 renderer 创建失败: ${t.message}"
            _lifecycle.value = StageLifecycle.FAILED
            _stats.value = StageStats(
                lifecycle = StageLifecycle.FAILED,
                scene = cfg.scene,
                targetFps = cfg.targetFps,
                error = lastError
            )
            return
        }
        if (createdHandle == 0L) {
            lastError = "桌面原生 renderer 创建失败"
            _lifecycle.value = StageLifecycle.FAILED
            _stats.value = StageStats(
                lifecycle = StageLifecycle.FAILED,
                scene = cfg.scene,
                targetFps = cfg.targetFps,
                error = lastError
            )
            return
        }
        synchronized(stateLock) {
            binding = b
            handle = createdHandle
            createdFrames = 0L
        }
        lastError = null
        _lifecycle.value = StageLifecycle.STARTING
        _stats.value = StageStats(
            lifecycle = StageLifecycle.STARTING,
            scene = cfg.scene,
            targetFps = cfg.targetFps
        )
        // 恢复当前状态/视角/驱动到新挂载的 renderer。
        b.setSceneState(createdHandle, _sceneState.value.nativeCode())
        b.homeSetView(createdHandle, currentView.yaw, currentView.pitch, currentView.zoom, currentView.pan, 0L)
        b.setControlDrive(createdHandle, currentDrive.x, currentDrive.y, currentDrive.yaw)
    }

    override fun detach() {
        val (b, h) = synchronized(stateLock) {
            val pair = binding to handle
            binding = null
            handle = 0L
            pair
        }
        if (b != null && h != 0L) {
            runCatching { b.destroy(h) }
            _lifecycle.value = StageLifecycle.STOPPED
            refreshStats()
        }
    }

    override fun setSceneState(state: StageSceneState) {
        _sceneState.value = state
        val (b, h) = synchronized(stateLock) { binding to handle }
        if (b != null && h != 0L) b.setSceneState(h, state.nativeCode())
    }

    override fun setControlDrive(x: Float, y: Float, yaw: Float) {
        synchronized(stateLock) { currentDrive = StageDrive(x, y, yaw) }
        val (b, h) = synchronized(stateLock) { binding to handle }
        if (b != null && h != 0L) b.setControlDrive(h, x, y, yaw)
    }

    override fun setView(view: StageView, eventTimeNanos: Long) {
        synchronized(stateLock) { currentView = view }
        val (b, h) = synchronized(stateLock) { binding to handle }
        if (b != null && h != 0L) {
            b.homeSetView(h, view.yaw, view.pitch, view.zoom, view.pan, eventTimeNanos)
        }
    }

    override fun requestReset() {
        synchronized(stateLock) { currentView = StageView() }
        val (b, h) = synchronized(stateLock) { binding to handle }
        if (b != null && h != 0L) b.resetView(h)
    }

    override fun submitJointSnapshot(snapshot: JointSnapshot) {
        // 桌面预览暂不接 25 关节实时遥测流（Android 负载测试/JNI 契约保持独立）。
    }

    override fun sendCommand(command: String): Boolean = false

    override fun requestVsyncTick() {
        val (b, h) = synchronized(stateLock) { binding to handle }
        if (b != null && h != 0L) b.vsyncTick(h)
    }

    fun frameSeq(): Long {
        val (b, h) = synchronized(stateLock) { binding to handle }
        if (b == null || h == 0L) return 0L
        return runCatching { b.frameSeq(h) }.getOrDefault(0L)
    }

    /** 拷贝最近一帧 RGBA（已按从上到下翻转）；返回写入字节数。 */
    fun copyFrame(dst: ByteArray): Int {
        val (b, h) = synchronized(stateLock) { binding to handle }
        if (b == null || h == 0L) return 0
        return runCatching { b.copyFrame(h, dst) }.getOrDefault(0)
    }

    override fun refreshStats(): StageStats {
        val (b, h) = synchronized(stateLock) { binding to handle }
        val cfg = _config.value
        if (b == null || h == 0L) {
            val failed = lastError != null
            val lifecycle = when {
                failed -> StageLifecycle.FAILED
                _lifecycle.value == StageLifecycle.STOPPED -> StageLifecycle.STOPPED
                else -> _lifecycle.value
            }
            val out = StageStats(
                lifecycle = lifecycle,
                scene = cfg.scene,
                targetFps = cfg.targetFps,
                framesRendered = createdFrames,
                error = lastError
            )
            _stats.value = out
            return out
        }
        val status = runCatching { b.status(h) }.getOrDefault(2)
        val seq = runCatching { b.frameSeq(h) }.getOrDefault(0L)
        synchronized(stateLock) { createdFrames = seq }
        val lifecycle = when {
            status == 2 -> StageLifecycle.FAILED
            status == 1 || seq > 0L -> StageLifecycle.READY
            status == 3 -> StageLifecycle.STOPPED
            else -> StageLifecycle.STARTING
        }
        if (lifecycle == StageLifecycle.FAILED) {
            lastError = runCatching { b.error(h) }.getOrNull()?.takeIf { it.isNotBlank() }
                ?: "native renderer failed"
        } else if (lifecycle == StageLifecycle.READY) {
            lastError = null
        }
        val out = StageStats(
            lifecycle = lifecycle,
            scene = cfg.scene,
            targetFps = cfg.targetFps,
            framesRendered = seq,
            error = lastError
        )
        _lifecycle.value = lifecycle
        _stats.value = out
        return out
    }

    override fun release() {
        detach()
    }

    fun debugSnapshot(created: Int, destroyed: Int): StageDebugSnapshot {
        val stats = refreshStats()
        val (b, h) = synchronized(stateLock) { binding to handle }
        val width = if (b != null && h != 0L) {
            runCatching { b.width(h) }.getOrDefault(pixelWidth)
        } else pixelWidth
        val height = if (b != null && h != 0L) {
            runCatching { b.height(h) }.getOrDefault(pixelHeight)
        } else pixelHeight
        val view = synchronized(stateLock) { currentView }
        val drive = synchronized(stateLock) { currentDrive }
        return StageDebugSnapshot(
            scene = _config.value.scene.name,
            lifecycle = stats.lifecycle.name,
            frames = stats.framesRendered,
            widthPx = width,
            heightPx = height,
            viewYaw = view.yaw,
            viewPitch = view.pitch,
            viewZoom = view.zoom,
            viewPan = view.pan,
            sceneStateCode = _sceneState.value.nativeCode(),
            driveX = drive.x,
            driveY = drive.y,
            driveYaw = drive.yaw,
            created = created,
            destroyed = destroyed
        )
    }
}

/** 单窗口舞台追踪器：供 `stage status` 只读诊断切页释放/恢复与当前舞台状态。 */
class DesktopStageTracker {
    private var active: DesktopRobotStage? = null
    private var createdCount = 0
    private var destroyedCount = 0

    @Synchronized
    fun register(stage: DesktopRobotStage) {
        active = stage
        createdCount++
    }

    @Synchronized
    fun unregister(stage: DesktopRobotStage) {
        if (active === stage) active = null
        destroyedCount++
    }

    @Synchronized
    fun snapshot(): StageDebugSnapshot? {
        val stage = active ?: return null
        return stage.debugSnapshot(created = createdCount, destroyed = destroyedCount)
    }
}
