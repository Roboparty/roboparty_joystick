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
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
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
    modifier: Modifier = Modifier,
    centerRequest: Int = 0,
    onViewChanged: (StageView) -> Unit = {},
    rightStickX: Float = 0f,
    rightStickY: Float = 0f
) {
    // 模型首帧就绪前不叠加静态占位图（避免回到首页时闪白）；未加载时只保留深色背景。
    Box(modifier = modifier) {
        AndroidView(
            factory = { context ->
                StageSurfaceHostView(context, stage, onViewChanged).also {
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

    DisposableEffect(stage) {
        onDispose { stage.detach() }
    }
}

private class StageSurfaceHostView(
    context: Context,
    private val stage: RobotStage,
    onViewChanged: (StageView) -> Unit
) : SurfaceView(context), SurfaceHolder.Callback {
    private val controller = HomeStageController(stage, resources.displayMetrics.density, onViewChanged)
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
