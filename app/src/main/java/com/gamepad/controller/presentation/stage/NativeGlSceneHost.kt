// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.stage

import android.content.res.AssetManager
import android.util.Log
import android.view.Surface
import org.json.JSONObject

/**
 * 原生 librpstage（C++ EGL/GLES 3.2）JNI 适配层。
 * 库加载失败时安全降级为不可用，交由上层展示静态首帧。
 */
class NativeGlSceneHost : GLSceneHost {
    private val available: Boolean = try {
        System.loadLibrary("rpstage")
        true
    } catch (t: Throwable) {
        Log.e(TAG, "librpstage load failed: ${t.message}")
        false
    }

    override fun isAvailable(): Boolean = available

    override fun start(
        surface: Surface,
        assets: AssetManager,
        config: StageConfig,
        surfaceMaxDimension: Int
    ): Boolean {
        if (!available) return false
        return try {
            nativeStart(surface, assets, config.nativeConfigString(surfaceMaxDimension))
        } catch (t: Throwable) {
            Log.e(TAG, "nativeStart failed: ${t.message}")
            false
        }
    }

    override fun stop() {
        if (!available) return
        runCatching { nativeStop() }.onFailure { Log.e(TAG, "nativeStop failed: ${it.message}") }
    }

    override fun setView(view: StageView, eventTimeNanos: Long) {
        if (!available) return
        runCatching { nativeHomeSetView(view.yaw, view.pitch, view.zoom, view.pan, eventTimeNanos) }
    }

    override fun resetView() {
        if (!available) return
        runCatching { nativeResetView() }
    }

    override fun setSceneState(state: StageSceneState) {
        if (!available) return
        runCatching { nativeSetSceneState(state.nativeCode()) }
    }

    override fun setControlDrive(x: Float, y: Float, yaw: Float) {
        if (!available) return
        runCatching { nativeSetControlDrive(x, y, yaw) }
    }

    override fun submitJointSnapshot(snapshot: JointSnapshot) {
        if (!available) return
        runCatching { nativeSubmitJoints(snapshot.offsets, snapshot.timestampNanos, snapshot.seq.toInt()) }
    }

    override fun requestVsyncTick() {
        if (!available) return
        runCatching { nativeVsyncTick() }
    }

    override fun lifecycle(): StageLifecycle {
        if (!available) return StageLifecycle.FAILED
        return runCatching { StageLifecycle.fromNative(nativeGetStatus()) }
            .getOrDefault(StageLifecycle.FAILED)
    }

    override fun errorMessage(): String? {
        if (!available) return "librpstage unavailable"
        return runCatching { nativeGetError().takeIf { it.isNotBlank() } }.getOrNull()
    }

    override fun pollStats(): StageStats {
        if (!available) {
            return StageStats(lifecycle = StageLifecycle.FAILED, error = "librpstage unavailable")
        }
        return try {
            val json = JSONObject(nativeGetStatsJson())
            val scene = if (json.optString("scene") == "t14") StageScene.CONTROL else StageScene.HOME
            val status = StageLifecycle.fromNative(json.optInt("status", 0))
            StageStats(
                lifecycle = status,
                scene = scene,
                targetFps = json.optInt("targetFps", 60),
                framesRendered = json.optLong("frames", 0L),
                lastIntervalMs = json.optDouble("lastIntervalMs", 0.0),
                burstFrames = json.optInt("burstFrames", 0),
                burstFps = json.optDouble("burstFps", 0.0),
                burstAvgMs = json.optDouble("burstAvgMs", 0.0),
                burstP99Ms = json.optDouble("burstP99Ms", 0.0),
                burstOver33 = json.optInt("burstOver33", 0),
                lastGaitMs = json.optDouble("lastGaitMs", 0.0),
                error = json.optString("error").takeIf { it.isNotBlank() },
                displayIntervalMs = json.optDouble("lastDisplayMs", 0.0),
                lastCpuMs = json.optDouble("lastCpuMs", 0.0),
                gpuPct = json.optInt("gpuPct", -1),
                jointHz = json.optInt("jointHz", 0),
                jointRxHz = json.optDouble("jointRxHz", 0.0),
                jointDecodeAvgUs = json.optDouble("jointDecodeAvgUs", 0.0),
                jointApplyAvgUs = json.optDouble("jointApplyAvgUs", 0.0),
                ctrlIntervalMs = json.optDouble("ctrlIntervalMs", 0.0),
                ctrlLateMs = json.optDouble("ctrlLateMs", 0.0),
                inputIntervalMs = json.optDouble("inputIntervalMs", 0.0),
                inputToPacketMs = json.optDouble("inputToPacketMs", 0.0),
                bench = json.optInt("bench", 0) == 1,
                paused = json.optInt("paused", 0) == 1
            )
        } catch (t: Throwable) {
            Log.w(TAG, "pollStats failed: ${t.message}")
            StageStats(lifecycle = lifecycle(), error = t.message)
        }
    }

    override fun configInfo(): String {
        if (!available) return "unavailable"
        return runCatching { nativeInfo() }.getOrDefault("")
    }

    override fun sendCommand(command: String): Boolean {
        if (!available) return false
        return runCatching { nativeCommand(command) }.getOrDefault(false)
    }

    /** 离屏 EGL 探测 GPU 型号/GLES 版本，失败返回空串（能力探测回退）。 */
    fun probeGpuInfo(): String {
        if (!available) return ""
        return runCatching { nativeProbeGpu() }.getOrDefault("")
    }

    private external fun nativeStart(surface: Surface, assets: AssetManager, config: String): Boolean
    private external fun nativeCommand(command: String): Boolean
    private external fun nativeProbeGpu(): String
    private external fun nativeStop()
    private external fun nativeHomeSetView(yaw: Double, pitch: Double, zoom: Double, pan: Double, eventTimeNanos: Long)
    private external fun nativeResetView()
    private external fun nativeSetSceneState(state: Int)
    private external fun nativeSetControlDrive(x: Float, y: Float, yaw: Float)
    private external fun nativeSubmitJoints(offsets: FloatArray, timestampNanos: Long, seq: Int)
    private external fun nativeGetStatus(): Int
    private external fun nativeGetError(): String
    private external fun nativeVsyncTick()
    private external fun nativeInfo(): String
    private external fun nativeGetStatsJson(): String

    private companion object {
        const val TAG = "RpStage"
    }
}
