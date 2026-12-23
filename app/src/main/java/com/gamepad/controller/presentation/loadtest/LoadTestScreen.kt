// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.loadtest

import android.content.Context
import android.view.Choreographer
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.gamepad.controller.presentation.stage.DeviceCapabilities
import com.gamepad.controller.presentation.stage.NativeRobotStage
import com.gamepad.controller.presentation.stage.QualityTier
import com.gamepad.controller.presentation.stage.RobotStage
import com.gamepad.controller.presentation.stage.StageConfig
import com.gamepad.controller.presentation.stage.StageMotionMode
import com.gamepad.controller.presentation.stage.StageQualityPolicy
import com.gamepad.controller.presentation.stage.StageScene
import com.gamepad.controller.presentation.stage.StageSceneState
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.sin

/**
 * 隐藏渲染负载测试页：原生 3D 舞台 + 2D HUD/动画负载 + 广播配置。
 * 默认不在任何正常路由中展示；只有 `loadtest start` 激活。
 *
 * 指标 HUD 使用独立 Canvas View 并单独订阅 4Hz 快照，避免 Compose 整页重组污染 2D 帧率测量。
 */
@Composable
fun LoadTestScreen(
    controller: LoadTestController,
    state: LoadTestUiState,
    modifier: Modifier = Modifier
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val stage = remember { NativeRobotStage() }
    val uiMonitor = remember { UiFrameMonitor() }
    val hudHolder = remember { AtomicReference<LoadTestHudView?>(null) }
    val refreshHz = remember { readRefreshHz(context) }
    val tier: QualityTier = state.tier ?: state.config.resolveTier(
        state.capabilities ?: DeviceCapabilities()
    )
    val stageConfig = remember(state.config, tier, refreshHz, state.revision) {
        state.config.toStageConfig(refreshHz, tier).copy(configRevision = state.revision)
    }

    BackHandler { controller.stop() }

    DisposableEffect(stage) {
        controller.bindStage(stage)
        controller.bindUiProvider { uiMonitor.snapshot() }
        uiMonitor.start()
        onDispose {
            uiMonitor.stop()
            controller.bindUiProvider(null)
            controller.bindStage(null)
            hudHolder.set(null)
            stage.release()
        }
    }

    // HUD 快照单独收集并直接喂给 Canvas View，不写入 Compose 状态。
    LaunchedEffect(controller) {
        controller.snapshot.collect { snap ->
            hudHolder.get()?.setSnapshot(snap)
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        AndroidView(
            factory = { ctx ->
                LoadTestStageSurface(ctx, stage).also { view ->
                    view.setConfig(stageConfig, state.revision, refreshHz)
                }
            },
            update = { view ->
                view.setConfig(stageConfig, state.revision, refreshHz)
            },
            modifier = Modifier.fillMaxSize()
        )

        // 轻量 2D 动画负载：Native View 每帧重绘，避免 Compose 全量重组干扰测量。
        AndroidView(
            factory = { ctx -> LoadTestAnimView(ctx) },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 24.dp, bottom = 18.dp)
                .size(width = 132.dp, height = 12.dp)
        )

        if (state.config.hud) {
            AndroidView(
                factory = { ctx ->
                    LoadTestHudView(ctx).also { view ->
                        view.setSnapshot(controller.snapshot.value)
                        hudHolder.set(view)
                    }
                },
                update = { view -> view.setSnapshot(controller.snapshot.value) },
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

private fun readRefreshHz(context: Context): Double = runCatching {
    val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
    @Suppress("DEPRECATION")
    val hz = (wm?.defaultDisplay?.refreshRate ?: 60f).toDouble()
    if (hz in 30.0..240.0) hz else 60.0
}.getOrDefault(60.0)

private class LoadTestStageSurface(
    context: Context,
    private val stage: RobotStage
) : SurfaceView(context), SurfaceHolder.Callback {
    private var config: StageConfig? = null
    private var revision: Int = -1
    private var attachedRevision: Int = -1
    private var attached = false
    private var width = 0
    private var height = 0
    private var refreshHz = 60.0
    private var nextTickNs = 0L
    private var pacingActive = false

    private val paceCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!attached || !pacingActive) return
            val c = config
            if (c != null && c.scene == StageScene.CONTROL) {
                val policy = StageQualityPolicy.pacingFor(c.targetFps, refreshHz)
                if (policy.paced) {
                    if (nextTickNs == 0L) nextTickNs = frameTimeNanos
                    if (frameTimeNanos + 1_500_000L >= nextTickNs) {
                        stage.requestVsyncTick()
                        nextTickNs += policy.periodNanos
                        if (nextTickNs < frameTimeNanos) nextTickNs = frameTimeNanos + policy.periodNanos
                    }
                }
            }
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    init {
        holder.addCallback(this)
        isFocusable = false
        keepScreenOn = true
    }

    fun setConfig(newConfig: StageConfig, newRevision: Int, hz: Double) {
        refreshHz = hz
        if (config == newConfig && revision == newRevision) return
        config = newConfig
        revision = newRevision
        if (attached) {
            attached = false
            attachedRevision = -1
            stage.detach()
            maybeAttach(holder)
        }
    }

    override fun surfaceCreated(holder: SurfaceHolder) = Unit

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        this.width = width
        this.height = height
        maybeAttach(holder)
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        attached = false
        attachedRevision = -1
        pacingActive = false
        Choreographer.getInstance().removeFrameCallback(paceCallback)
        stage.detach()
    }

    private fun maybeAttach(holder: SurfaceHolder) {
        val c = config ?: return
        if (width <= 0 || height <= 0 || !holder.surface.isValid) return
        if (attached && attachedRevision == revision) return
        if (attached) {
            attached = false
            stage.detach()
        }
        stage.configure(c)
        stage.attach(
            surface = holder.surface,
            assets = context.applicationContext.assets,
            surfaceMaxDimension = maxOf(width, height)
        )
        attached = true
        attachedRevision = revision
        nextTickNs = 0L
        applySceneState(c)
        if (!pacingActive) {
            pacingActive = true
            Choreographer.getInstance().postFrameCallback(paceCallback)
        }
    }

    private fun applySceneState(c: StageConfig) {
        if (c.scene == StageScene.CONTROL) {
            // 负载测试 T14 使用行走态持续渲染；暂停由原生命令 pause 停止整个 3D 循环。
            stage.setSceneState(StageSceneState(motion = StageMotionMode.WALK, frozen = false, anomaly = false))
        } else {
            stage.setSceneState(StageSceneState())
        }
    }
}

/** 主线程 Choreographer 帧间隔采样（2D UI 帧率/帧间隔）。 */
private class UiFrameMonitor {
    private val intervals = ArrayList<Long>(2048)
    private var active = false
    private var started = false
    private var lastNs = 0L

    private val callback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!active) return
            if (!started) {
                started = true
                lastNs = frameTimeNanos
            } else {
                val d = frameTimeNanos - lastNs
                lastNs = frameTimeNanos
                if (d in 1L..1_000_000_000L) {
                    synchronized(intervals) {
                        intervals.add(d)
                        if (intervals.size > 6000) intervals.removeAt(0)
                    }
                }
            }
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    fun start() {
        if (active) return
        active = true
        started = false
        lastNs = 0L
        Choreographer.getInstance().postFrameCallback(callback)
    }

    fun stop() {
        active = false
        Choreographer.getInstance().removeFrameCallback(callback)
    }

    fun snapshot(): UiFrameStats = synchronized(intervals) {
        computeUiFrameStats(intervals.toList())
    }
}

private class LoadTestAnimView(context: Context) : android.view.View(context) {
    private val bg = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x552B3A52
    }
    private val fg = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF56D9A2.toInt()
    }
    private val rect = android.graphics.RectF()
    private var lastNs = 0L
    private var phase = 0f

    override fun onDraw(canvas: android.graphics.Canvas) {
        val now = System.nanoTime()
        if (lastNs != 0L) {
            phase += ((now - lastNs) / 1e9f).coerceAtMost(0.05f) * 4.2f
        }
        lastNs = now
        val w = width.toFloat()
        val h = height.toFloat()
        val radius = h / 2f
        rect.set(0f, 0f, w, h)
        canvas.drawRoundRect(rect, radius, radius, bg)
        val fill = 0.30f + 0.70f * (0.5f + 0.5f * sin(phase * 1.5f))
        rect.set(0f, 0f, w * fill.coerceIn(0.1f, 1f), h)
        canvas.drawRoundRect(rect, radius, radius, fg)
        postInvalidateOnAnimation()
    }
}
