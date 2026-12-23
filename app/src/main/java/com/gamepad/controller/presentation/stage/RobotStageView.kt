// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.stage

import android.content.Context
import android.os.SystemClock
import android.view.WindowManager
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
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

/**
 * 首页机器人舞台：Compose 只依赖 [RobotStage]；SurfaceView 生命周期、
 * 手势与静态首帧兜底均在此封装，不直接操作 GL。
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
    }

    override fun surfaceCreated(holder: SurfaceHolder) = Unit

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        controller.updateWidth(width.toFloat())
        if (!attached) {
            attached = true
            stage.configure(stage.config.value.copy(displayRefreshHz = readRefreshRateHz()))
            stage.attach(
                surface = holder.surface,
                assets = context.applicationContext.assets,
                surfaceMaxDimension = maxOf(width, height)
            )
        }
        controller.syncView(SystemClock.uptimeMillis())
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        if (attached) {
            attached = false
            stage.detach()
        }
        resetAnimating = false
        removeCallbacks(resetFrame)
    }

    private fun handleTouch(event: MotionEvent): Boolean {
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
            val hz = wm?.defaultDisplay?.refreshRate?.toDouble() ?: 60.0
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
}
