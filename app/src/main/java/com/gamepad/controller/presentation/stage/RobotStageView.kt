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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import com.gamepad.controller.presentation.theme.RpLayoutMetrics
import com.gamepad.controller.presentation.ui.UiTestAction
import java.util.Locale

/**
 * 首页机器人舞台：Compose 只依赖 [RobotStage]；SurfaceView 生命周期、
 * 手势、设备能力自动画质、运行时帧时间降档、时间节拍与静态首帧兜底均在此封装，不直接操作 GL。
 */
@Composable
fun HomeRobotStage(
    stage: AndroidRobotStage,
    detailMode: Boolean,
    metrics: RpLayoutMetrics,
    modifier: Modifier = Modifier,
    centerRequest: Int = 0,
    onViewChanged: (StageView) -> Unit = {},
    rightStickX: Float = 0f,
    rightStickY: Float = 0f
) {
    val density = LocalDensity.current.density
    var viewSummary by remember(stage) { mutableStateOf(StageView()) }
    val latestOnViewChanged by rememberUpdatedState(onViewChanged)
    val controller = remember(stage, density) {
        HomeStageController(stage, density) { view ->
            viewSummary = view
            latestOnViewChanged(view)
        }
    }
    fun nowMs(): Long = SystemClock.uptimeMillis()
    fun formatView(view: StageView): String =
        String.format(Locale.US, "yaw=%.3f pitch=%.3f zoom=%.3f", view.yaw, view.pitch, view.zoom)

    // 模型首帧就绪前不叠加静态占位图（避免回到首页时闪白）；未加载时只保留深色背景。
    Box(modifier = modifier) {
        AndroidView(
            factory = { context ->
                StageSurfaceHostView(context, stage, controller).also {
                    it.setDetailMode(detailMode)
                    it.syncCenterRequest(centerRequest)
                }
            },
            update = { view ->
                view.setDetailMode(detailMode)
                view.syncCenterRequest(centerRequest)
                view.setRightStick(rightStickX, rightStickY)
            },
            modifier = Modifier.fillMaxSize()
        )
    }

    // 无坐标语义动作：与桌面共享同一 HomeStageController 方法，供 UI 自动化验证视角交互/回正。
    UiTestAction(
        id = "home.stage.view",
        text = formatView(viewSummary),
        onAction = {}
    )
    UiTestAction(
        id = "home.stage.rotate.left",
        enabled = !detailMode,
        text = "旋转视角左",
        onAction = { controller.nudge(-0.35, 0.0, nowMs()) }
    )
    UiTestAction(
        id = "home.stage.rotate.right",
        enabled = !detailMode,
        text = "旋转视角右",
        onAction = { controller.nudge(0.35, 0.0, nowMs()) }
    )
    UiTestAction(
        id = "home.stage.rotate.up",
        enabled = !detailMode,
        text = "旋转视角上",
        onAction = { controller.nudge(0.0, -0.10, nowMs()) }
    )
    UiTestAction(
        id = "home.stage.rotate.down",
        enabled = !detailMode,
        text = "旋转视角下",
        onAction = { controller.nudge(0.0, 0.10, nowMs()) }
    )
    UiTestAction(
        id = "home.stage.zoom.in",
        enabled = !detailMode,
        text = "放大视角",
        onAction = { controller.zoomBy(1.15, nowMs()) }
    )
    UiTestAction(
        id = "home.stage.zoom.out",
        enabled = !detailMode,
        text = "缩小视角",
        onAction = { controller.zoomBy(1.0 / 1.15, nowMs()) }
    )
    UiTestAction(
        id = "home.stage.reset",
        text = "回正视角",
        onAction = {
            val t = nowMs()
            controller.centerView(t)
            controller.advanceReset(t + HomeStageController.RESET_DURATION_MS + 10L)
        }
    )

    DisposableEffect(stage) {
        onDispose { stage.detach() }
    }
}

private class StageSurfaceHostView(
    context: Context,
    private val stage: AndroidRobotStage,
    private val controller: HomeStageController
) : SurfaceView(context), SurfaceHolder.Callback {
    private var attached = false
    private var resetAnimating = false
    private var lastCenterRequest = 0
    private var viewWidth = 0
    private var viewHeight = 0
    private var refreshHz = 60.0

    private val pacer = StageFramePacer(
        stage = stage,
        configProvider = { stage.config.value },
        refreshHzProvider = { refreshHz }
    )

    private var stickX = 0f
    private var stickY = 0f
    private var stickFrameActive = false
    private var lastStickFrameMs = 0L
    private val stickFrame = object : Runnable {
        override fun run() {
            val now = SystemClock.uptimeMillis()
            val dt = if (lastStickFrameMs == 0L) 16f else (now - lastStickFrameMs).toFloat()
            lastStickFrameMs = now
            val moving = controller.onRightStick(stickX, stickY, dt.coerceIn(1f, 50f), now)
            if (moving || stickX != 0f || stickY != 0f) {
                postOnAnimation(this)
            } else {
                stickFrameActive = false
                lastStickFrameMs = 0L
            }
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

    fun setRightStick(x: Float, y: Float) {
        stickX = x
        stickY = y
        if (x == 0f && y == 0f) {
            lastStickFrameMs = 0L
        } else if (!stickFrameActive) {
            stickFrameActive = true
            lastStickFrameMs = 0L
            removeCallbacks(stickFrame)
            postOnAnimation(stickFrame)
        }
    }

    fun syncCenterRequest(request: Int) {
        if (request == lastCenterRequest) return
        lastCenterRequest = request
        controller.centerView(SystemClock.uptimeMillis())
        scheduleResetAnimation()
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
            val tier = StageQualityPolicy.selectHomeTier(caps)
            val config = StageQualityPolicy.applyHomeTier(
                base = base,
                tier = tier,
                displayRefreshHz = refreshHz,
                configRevision = base.configRevision + 1
            )
            // 首页固定初始画质，不做运行时自动降档/重挂载；后续由用户画质设置控制。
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
        }
        controller.syncView(SystemClock.uptimeMillis())
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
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
    }
}
