// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.stage

import android.content.res.AssetManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Surface
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * RobotStage 默认实现：管理原生 GLSceneHost 的启动/销毁/重建、
 * surface 生命周期与状态/统计流；不接触 Compose。
 */
class NativeRobotStage(
    private val host: GLSceneHost = NativeGlSceneHost(),
    private val startupTimeoutMs: Long = 4000L
) : AndroidRobotStage {
    private val _config = MutableStateFlow(StageConfig())
    override val config: StateFlow<StageConfig> = _config.asStateFlow()

    private val _sceneState = MutableStateFlow(StageSceneState())
    override val sceneState: StateFlow<StageSceneState> = _sceneState.asStateFlow()

    private val _lifecycle = MutableStateFlow(StageLifecycle.IDLE)
    override val lifecycle: StateFlow<StageLifecycle> = _lifecycle.asStateFlow()

    private val _stats = MutableStateFlow(StageStats())
    override val stats: StateFlow<StageStats> = _stats.asStateFlow()

    private var handler: Handler? = null
    private var attached = false
    private var startTimeMs = 0L
    private var lastView = StageView()
    private var lastDriveX = 0f
    private var lastDriveY = 0f
    private var lastDriveYaw = 0f
    private var lastError: String? = null

    private val statusPoll = object : Runnable {
        override fun run() {
            if (!attached) return
            val h = handler ?: return
            val remote = runCatching { host.lifecycle() }.getOrDefault(StageLifecycle.FAILED)
            when (remote) {
                StageLifecycle.READY -> {
                    lastError = null
                    if (_lifecycle.value != StageLifecycle.READY) {
                        _lifecycle.value = StageLifecycle.READY
                        Log.i(TAG, "STAGE_READY ${host.configInfo()}")
                    }
                    refreshStats()
                    h.postDelayed(statsPoll, STATS_POLL_MS)
                }
                StageLifecycle.FAILED -> {
                    lastError = runCatching { host.errorMessage() }.getOrNull() ?: "native renderer failed"
                    _lifecycle.value = StageLifecycle.FAILED
                    Log.e(TAG, "STAGE_FAILED $lastError")
                    refreshStats()
                }
                StageLifecycle.STOPPED -> {
                    attached = false
                    _lifecycle.value = StageLifecycle.STOPPED
                    refreshStats()
                }
                StageLifecycle.STARTING, StageLifecycle.IDLE -> {
                    if (SystemClock.uptimeMillis() - startTimeMs > startupTimeoutMs) {
                        lastError = "native renderer start timeout"
                        _lifecycle.value = StageLifecycle.FAILED
                        Log.e(TAG, "STAGE_FAILED $lastError")
                        runCatching { host.stop() }
                        attached = false
                        refreshStats()
                    } else {
                        h.postDelayed(this, STATUS_POLL_MS)
                    }
                }
            }
        }
    }

    private val statsPoll = object : Runnable {
        override fun run() {
            if (!attached || _lifecycle.value != StageLifecycle.READY) return
            refreshStats()
            handler?.postDelayed(this, STATS_POLL_MS)
        }
    }

    override fun configure(config: StageConfig) {
        _config.value = config
    }

    override fun attach(surface: Surface, assets: AssetManager, surfaceMaxDimension: Int) {
        if (attached || _lifecycle.value == StageLifecycle.STARTING) {
            detach()
        }
        if (!host.isAvailable()) {
            lastError = "native library unavailable"
            _lifecycle.value = StageLifecycle.FAILED
            Log.e(TAG, "STAGE_FAILED $lastError")
            _stats.value = StageStats(
                lifecycle = StageLifecycle.FAILED,
                scene = _config.value.scene,
                targetFps = _config.value.targetFps,
                error = lastError
            )
            return
        }
        val started = runCatching {
            host.start(surface, assets, _config.value, surfaceMaxDimension)
        }.getOrDefault(false)
        if (!started) {
            lastError = runCatching { host.errorMessage() }.getOrNull() ?: "host start failed"
            _lifecycle.value = StageLifecycle.FAILED
            Log.e(TAG, "STAGE_FAILED $lastError")
            _stats.value = StageStats(
                lifecycle = StageLifecycle.FAILED,
                scene = _config.value.scene,
                targetFps = _config.value.targetFps,
                error = lastError
            )
            return
        }
        attached = true
        startTimeMs = SystemClock.uptimeMillis()
        lastError = null
        _lifecycle.value = StageLifecycle.STARTING
        _stats.value = StageStats(
            lifecycle = StageLifecycle.STARTING,
            scene = _config.value.scene,
            targetFps = _config.value.targetFps
        )
        val h = handler ?: Handler(Looper.getMainLooper()).also { handler = it }
        h.removeCallbacks(statusPoll)
        h.removeCallbacks(statsPoll)
        host.setSceneState(_sceneState.value)
        host.setControlDrive(lastDriveX, lastDriveY, lastDriveYaw)
        host.setView(lastView, 0L)
        h.postDelayed(statusPoll, STATUS_POLL_MS)
    }

    override fun detach() {
        handler?.removeCallbacks(statusPoll)
        handler?.removeCallbacks(statsPoll)
        if (attached) {
            attached = false
            runCatching { host.stop() }
            _lifecycle.value = StageLifecycle.STOPPED
            refreshStats()
        } else if (_lifecycle.value == StageLifecycle.STARTING || _lifecycle.value == StageLifecycle.READY) {
            _lifecycle.value = StageLifecycle.STOPPED
        }
    }

    override fun setSceneState(state: StageSceneState) {
        _sceneState.value = state
        host.setSceneState(state)
    }

    override fun setControlDrive(x: Float, y: Float, yaw: Float) {
        if (x == lastDriveX && y == lastDriveY && yaw == lastDriveYaw) return
        lastDriveX = x
        lastDriveY = y
        lastDriveYaw = yaw
        host.setControlDrive(x, y, yaw)
    }

    override fun setView(view: StageView, eventTimeNanos: Long) {
        lastView = view
        host.setView(view, eventTimeNanos)
    }

    override fun requestReset() {
        lastView = StageView()
        host.resetView()
    }

    override fun submitJointSnapshot(snapshot: JointSnapshot) {
        host.submitJointSnapshot(snapshot)
    }

    override fun sendCommand(command: String): Boolean =
        runCatching { host.sendCommand(command) }.getOrDefault(false)

    override fun requestVsyncTick() {
        runCatching { host.requestVsyncTick() }
    }

    override fun refreshStats(): StageStats {
        val remote = runCatching { host.pollStats() }.getOrNull()
        val merged = if (remote == null) {
            StageStats(
                lifecycle = _lifecycle.value,
                scene = _config.value.scene,
                targetFps = _config.value.targetFps,
                error = lastError
            )
        } else {
            remote.copy(
                lifecycle = if (_lifecycle.value == StageLifecycle.FAILED ||
                    _lifecycle.value == StageLifecycle.STOPPED ||
                    _lifecycle.value == StageLifecycle.READY
                ) _lifecycle.value else remote.lifecycle,
                scene = _config.value.scene,
                targetFps = _config.value.targetFps,
                error = lastError ?: remote.error
            )
        }
        _stats.value = merged
        return merged
    }

    override fun release() {
        detach()
    }

    private companion object {
        const val TAG = "RpStage"
        const val STATUS_POLL_MS = 80L
        const val STATS_POLL_MS = 500L
    }
}
