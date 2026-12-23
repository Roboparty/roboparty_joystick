// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.stage

import android.content.Context
import android.os.SystemClock
import android.util.Log
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.WindowManager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.gamepad.controller.presentation.components.RobotStagePlaceholder
import com.gamepad.controller.presentation.theme.RpLayoutMetrics
import java.util.Locale

/**
 * 首页机器人舞台：Compose 只依赖 [RobotStage]；SurfaceView 生命周期、
 * 手势、设备能力自动画质、运行时帧时间降档、时间节拍与静态首帧兜底均在此封装，不直接操作 GL。
 */
@Composable
fun HomeRobotStage(
    stage: RobotStage,
    detailMode: Boolean,
    metrics: RpLayoutMetrics,
    modifier: Modifier = Modifier
) {
    val lifecycle by stage.lifecycle.collectAsState()
    val presentation = remember(lifecycle) { StagePresentationPolicy.resolve(lifecycle) }

    Box(modifier = modifier) {
        if (presentation.mountGlHost) {
            AndroidView(
                factory = { context ->
                    StageSurfaceHostView(context, stage).also { it.setDetailMode(detailMode) }
                },
                update = { view -> view.setDetailMode(detailMode) },
                modifier = Modifier.fillMaxSize()
            )
        }
        if (presentation.showStaticFallback) {
            RobotStagePlaceholder(
                detailMode = detailMode,
                metrics = metrics,
                modifier = Modifier.fillMaxSize()
            )
        }
    }

    DisposableEffect(stage) {
        onDispose { stage.detach() }
    }
}

private class StageSurfaceHostView(
    context: Context,
    private val stage: RobotStage
) : SurfaceView(context), SurfaceHolder.Callback {
    private val controller = HomeStageController(stage, resources.displayMetrics.density)
    private var attached = false
    private var resetAnimating = false
    private var viewWidth = 0
    private var viewHeight = 0
    private var refreshHz = 60.0
    private var capabilities: DeviceCapabilities? = null
    private var selectedTier: QualityTier = QualityTier.FULL
    private var degradeTracker: HomeFrameTimeDegradeTracker? = null
    private var prevStatsFrames = 0L
    private var prevStatsNs = 0L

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

    private val resetFrame = object : Runnable {
        override fun run() {
            if (!controller.isResetAnimating) {
                resetAnimating = false
                return
            }
            val more = controller.advanceReset(SystemClock.uptimeMillis())
            if (more) {
                postOnAnimation(this)
            } else {
                resetAnimating = false
            }
        }
    }

    init {
        holder.addCallback(this)
        isFocusable = false
        isClickable = true
        setOnTouchListener { _, event ->
            handleTouch(event)
            true
        }
    }

    fun setDetailMode(enabled: Boolean) {
        controller.setDetailMode(enabled, SystemClock.uptimeMillis())
        if (controller.isDetailMode) {
            resetAnimating = false
            removeCallbacks(resetFrame)
        }
    }

    override fun surfaceCreated(holder: SurfaceHolder) = Unit

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        viewWidth = width
        viewHeight = height
        controller.updateWidth(width.toFloat())
        if (!attached) {
            attached = true
            refreshHz = readRefreshRateHz()
            val base = stage.config.value
            val caps = runCatching { AndroidDeviceCapabilityProbe.probe(context) }.getOrElse { t ->
                Log.w(TAG, "HOME capability probe failed: ${t.message}")
                DeviceCapabilities(fallbacks = listOf("probe_failed"))
            }
            capabilities = caps
            val tier = StageQualityPolicy.selectHomeTier(caps)
            selectedTier = tier
            val config = StageQualityPolicy.applyHomeTier(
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
                    "HOME_QUALITY tier=%s home=%d/msaa%d shadow=%s bg=%s fps=%d refresh=%.1f caps=[%s] config=[%s]",
                    tier.key, tier.homeResolution, tier.homeMsaa, tier.shadow, tier.background,
                    config.targetFps, refreshHz, caps.summary,
                    config.nativeConfigString(maxOf(width, height))
                )
            )
            stage.attach(
                surface = holder.surface,
                assets = context.applicationContext.assets,
                surfaceMaxDimension = maxOf(width, height)
            )
            pacer.start()
            startQualityMonitor()
        }
        controller.syncView(SystemClock.uptimeMillis())
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        removeCallbacks(qualityMonitor)
        pacer.stop()
        if (attached) {
            attached = false
            stage.detach()
        }
        resetAnimating = false
        removeCallbacks(resetFrame)
    }

    private fun handleTouch(event: MotionEvent): Boolean {
        // 查看配对灯（详情模式）期间屏蔽查看器手势，触控事件仍由舞台消费，避免穿透到下层。
        if (controller.isDetailMode) return true
        val now = event.eventTime
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                controller.onDown(pointerAt(event, event.actionIndex), now)
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                controller.onPointerDown(pointerAt(event, event.actionIndex), now)
            }
            MotionEvent.ACTION_MOVE -> {
                val list = ArrayList<StagePointer>(event.pointerCount)
                for (i in 0 until event.pointerCount) {
                    list.add(pointerAt(event, i))
                }
                controller.onMove(list, now)
            }
            MotionEvent.ACTION_POINTER_UP -> {
                controller.onPointerUp(event.getPointerId(event.actionIndex), now)
            }
            MotionEvent.ACTION_UP -> {
                val reset = controller.onUp(pointerAt(event, event.actionIndex), now)
                if (reset) scheduleResetAnimation()
            }
            MotionEvent.ACTION_CANCEL -> {
                controller.onCancel()
                resetAnimating = false
                removeCallbacks(resetFrame)
            }
        }
        return true
    }

    private fun startQualityMonitor() {
        removeCallbacks(qualityMonitor)
        prevStatsFrames = stage.stats.value.framesRendered
        prevStatsNs = System.nanoTime()
        postDelayed(qualityMonitor, QUALITY_MONITOR_INTERVAL_MS)
    }

    /** 观察实际渲染帧窗口；空闲零帧窗口由 tracker 重置计数，不会误降档。 */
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
        val config = StageQualityPolicy.applyHomeTier(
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
                "HOME_QUALITY_DOWNGRADE from=%s to=%s observedFps=%.2f target=%d home=%d/msaa%d shadow=%s bg=%s",
                from.key, nextTier.key, observedFps, config.targetFps,
                nextTier.homeResolution, nextTier.homeMsaa, nextTier.shadow, nextTier.background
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
            attached = true
            controller.syncView(SystemClock.uptimeMillis())
        } else {
            stage.configure(config)
        }
        prevStatsFrames = stage.stats.value.framesRendered
        prevStatsNs = System.nanoTime()
        return true
    }

    private fun pointerAt(event: MotionEvent, index: Int): StagePointer =
        StagePointer(event.getPointerId(index), event.getX(index), event.getY(index))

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

    private fun scheduleResetAnimation() {
        if (resetAnimating) return
        resetAnimating = true
        removeCallbacks(resetFrame)
        postOnAnimation(resetFrame)
    }

    private companion object {
        const val TAG = "RpHomeStage"
        const val QUALITY_MONITOR_INTERVAL_MS = 500L
    }
}
