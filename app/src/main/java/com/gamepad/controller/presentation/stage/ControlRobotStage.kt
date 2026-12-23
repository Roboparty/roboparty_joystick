// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.stage

import android.content.Context
import android.os.SystemClock
import android.util.Log
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.WindowManager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.gamepad.controller.presentation.components.RobotStagePlaceholder
import com.gamepad.controller.presentation.theme.RpLayoutMetrics
import java.util.Locale

/**
 * 控制工作台机器人舞台：与首页共用 [RobotStage]，场景切到原生 T14 控制场景，
 * 按设备能力选档 + 运行时帧时间降档 + 时间节拍锁 60/30fps。
 * 画面是否需要推进由上层 [StageSceneState] 决定：非运动/异常冻结当前画面，
 * 原生渲染线程在冻结/待机时停止连续渲染，只在状态或视角变化时补一帧。
 */
@Composable
fun ControlRobotStage(
    stage: RobotStage,
    sceneState: StageSceneState,
    metrics: RpLayoutMetrics,
    modifier: Modifier = Modifier
) {
    val lifecycle by stage.lifecycle.collectAsState()
    val presentation = StagePresentationPolicy.resolve(lifecycle)

    LaunchedEffect(sceneState) {
        stage.setSceneState(sceneState)
    }

    Box(modifier = modifier) {
        if (presentation.mountGlHost) {
            AndroidView(
                factory = { context ->
                    ControlStageSurfaceView(context, stage).also { it.setSceneState(sceneState) }
                },
                update = { view -> view.setSceneState(sceneState) },
                modifier = Modifier.fillMaxSize()
            )
        }
        if (presentation.showStaticFallback) {
            RobotStagePlaceholder(
                detailMode = false,
                metrics = metrics,
                modifier = Modifier.fillMaxSize()
            )
        }
    }

    DisposableEffect(stage) {
        onDispose { stage.detach() }
    }
}

private class ControlStageSurfaceView(
    context: Context,
    private val stage: RobotStage
) : SurfaceView(context), SurfaceHolder.Callback {
    private var attached = false
    private var viewWidth = 0
    private var viewHeight = 0
    private var refreshHz = 60.0
    private var selectedTier: QualityTier = QualityTier.FULL
    private var degradeTracker: HomeFrameTimeDegradeTracker? = null
    private var prevStatsFrames = 0L
    private var prevStatsNs = 0L
    private var latestSceneState = StageSceneState()

    private val pacer = StageFramePacer(
        stage = stage,
        configProvider = { stage.config.value },
        refreshHzProvider = { refreshHz }
    )

    private val qualityMonitor = object : Runnable {
        override fun run() {
            if (!attached) return
            monitorQualityWindow()
            postDelayed(this, QUALITY_MONITOR_INTERVAL_MS)
        }
    }

    init {
        holder.addCallback(this)
        isFocusable = false
        isClickable = false
    }

    fun setSceneState(state: StageSceneState) {
        latestSceneState = state
        stage.setSceneState(state)
    }

    override fun surfaceCreated(holder: SurfaceHolder) = Unit

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        viewWidth = width
        viewHeight = height
        if (!attached) {
            attached = true
            refreshHz = readRefreshRateHz()
            val base = StageConfig(
                scene = StageScene.CONTROL,
                targetFps = 60,
                label = "control"
            )
            val caps = runCatching { AndroidDeviceCapabilityProbe.probe(context) }.getOrElse { t ->
                Log.w(TAG, "CONTROL capability probe failed: ${t.message}")
                DeviceCapabilities(fallbacks = listOf("probe_failed"))
            }
            val tier = StageQualityPolicy.selectTier(caps)
            selectedTier = tier
            val config = StageQualityPolicy.applyControlTier(
                base = base,
                tier = tier,
                displayRefreshHz = refreshHz,
                configRevision = base.configRevision + 1
            )
            degradeTracker = HomeFrameTimeDegradeTracker(
                initialTier = tier,
                targetFps = config.targetFps,
                enabled = true
            )
            stage.configure(config)
            Log.i(
                TAG,
                String.format(
                    Locale.US,
                    "CONTROL_QUALITY tier=%s scale=%.2f msaa=%d shadow=%s bg=%s fps=%d refresh=%.1f caps=[%s] config=[%s]",
                    tier.key, tier.renderScale, tier.msaa, tier.shadow, tier.background,
                    config.targetFps, refreshHz, caps.summary,
                    config.nativeConfigString(maxOf(width, height))
                )
            )
            stage.attach(
                surface = holder.surface,
                assets = context.applicationContext.assets,
                surfaceMaxDimension = maxOf(width, height)
            )
            stage.setSceneState(latestSceneState)
            pacer.start()
            startQualityMonitor()
        }
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        removeCallbacks(qualityMonitor)
        pacer.stop()
        if (attached) {
            attached = false
            stage.detach()
        }
    }

    private fun startQualityMonitor() {
        removeCallbacks(qualityMonitor)
        prevStatsFrames = stage.stats.value.framesRendered
        prevStatsNs = System.nanoTime()
        postDelayed(qualityMonitor, QUALITY_MONITOR_INTERVAL_MS)
    }

    /** 只观察实际有帧的窗口；冻结/待机零帧窗口由 tracker 重置计数，不会误降档。 */
    private fun monitorQualityWindow() {
        val stats = stage.stats.value
        val lifecycle = stage.lifecycle.value
        val nowNs = System.nanoTime()
        if (lifecycle == StageLifecycle.READY && prevStatsNs > 0L) {
            val elapsedSec = (nowNs - prevStatsNs) / 1e9
            val frames = (stats.framesRendered - prevStatsFrames).coerceAtLeast(0L)
            if (elapsedSec > 0.05) {
                val nextTier = degradeTracker?.observe(frames.toInt(), elapsedSec)
                if (nextTier != null && applyQualityTier(nextTier, observedFps = frames / elapsedSec)) {
                    // 降档后舞台重挂，基线已在 applyQualityTier 内重置，保留完整下一观察窗口。
                    return
                }
            }
        }
        prevStatsFrames = stats.framesRendered
        prevStatsNs = nowNs
    }

    private fun applyQualityTier(nextTier: QualityTier, observedFps: Double): Boolean {
        val from = selectedTier
        if (from == nextTier) return false
        selectedTier = nextTier
        val base = stage.config.value
        val config = StageQualityPolicy.applyControlTier(
            base = base,
            tier = nextTier,
            displayRefreshHz = refreshHz,
            configRevision = base.configRevision + 1
        )
        degradeTracker = HomeFrameTimeDegradeTracker(
            initialTier = nextTier,
            targetFps = config.targetFps,
            enabled = true
        )
        Log.i(
            TAG,
            String.format(
                Locale.US,
                "CONTROL_QUALITY_DOWNGRADE from=%s to=%s observedFps=%.2f target=%d scale=%.2f msaa=%d shadow=%s bg=%s",
                from.key, nextTier.key, observedFps, config.targetFps,
                nextTier.renderScale, nextTier.msaa, nextTier.shadow, nextTier.background
            )
        )
        if (attached && viewWidth > 0 && viewHeight > 0 && holder.surface.isValid) {
            attached = false
            runCatching { stage.detach() }
            stage.configure(config)
            stage.attach(
                surface = holder.surface,
                assets = context.applicationContext.assets,
                surfaceMaxDimension = maxOf(viewWidth, viewHeight)
            )
            stage.setSceneState(latestSceneState)
            attached = true
        } else {
            stage.configure(config)
        }
        prevStatsFrames = stage.stats.value.framesRendered
        prevStatsNs = System.nanoTime()
        return true
    }

    private fun readRefreshRateHz(): Double {
        return try {
            val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
            @Suppress("DEPRECATION")
            val hz = (wm?.defaultDisplay?.refreshRate ?: 60f).toDouble()
            if (hz in 30.0..240.0) hz else 60.0
        } catch (t: Throwable) {
            60.0
        }
    }

    private companion object {
        const val TAG = "RpControlStage"
        const val QUALITY_MONITOR_INTERVAL_MS = 500L
    }
}
