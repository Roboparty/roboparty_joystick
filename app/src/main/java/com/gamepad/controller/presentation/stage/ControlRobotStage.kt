// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.stage

import android.content.Context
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.gamepad.controller.presentation.theme.RpLayoutMetrics
import kotlinx.coroutines.flow.distinctUntilChanged
import java.util.Locale
import com.gamepad.controller.presentation.stage.AndroidRobotStage

/**
 * 控制工作台机器人舞台：与首页共用 [RobotStage]，场景切到原生 T14 控制场景。
 *
 * 控制页固定 30fps（时间节拍锁帧，2D 控件仍按屏幕刷新率），不自动降档；
 * 画质取折中档：掌机 1.0x 原生分辨率 + MSAA2，大屏平板 0.75x + MSAA2。
 * 连续输入（左摇杆/转向）通过 [StageDrive] 直接推给原生步态，避免每帧 Compose 重组。
 * 非运动/异常冻结当前画面，原生渲染线程在冻结时停止连续渲染，只在状态/输入变化时补一帧。
 */
@Composable
fun ControlRobotStage(
    stage: AndroidRobotStage,
    sceneState: StageSceneState,
    metrics: RpLayoutMetrics,
    modifier: Modifier = Modifier,
    drive: () -> StageDrive = { StageDrive.ZERO }
) {
    val lifecycle by stage.lifecycle.collectAsState()
    val presentation = StagePresentationPolicy.resolve(lifecycle)
    val latestDriveProvider by rememberUpdatedState(drive)

    LaunchedEffect(sceneState) {
        stage.setSceneState(sceneState)
    }
    LaunchedEffect(stage) {
        snapshotFlow { latestDriveProvider() }
            .distinctUntilChanged()
            .collect { d -> stage.setControlDrive(d.x, d.y, d.yaw) }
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
    }

    DisposableEffect(stage) {
        onDispose {
            stage.setControlDrive(0f, 0f, 0f)
            stage.detach()
        }
    }
}

private class ControlStageSurfaceView(
    context: Context,
    private val stage: AndroidRobotStage
) : SurfaceView(context), SurfaceHolder.Callback {
    private var attached = false
    private var viewWidth = 0
    private var viewHeight = 0
    private var refreshHz = 60.0
    private var latestSceneState = StageSceneState()

    private val pacer = StageFramePacer(
        stage = stage,
        configProvider = { stage.config.value },
        refreshHzProvider = { refreshHz }
    )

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
            val scale = controlRenderScale(maxOf(width, height))
            val base = StageConfig(
                scene = StageScene.CONTROL,
                targetFps = 30,
                quality = StageQuality(
                    renderScale = scale,
                    renderMsaa = 2,
                    shadow = "blob",
                    background = "simple"
                ),
                label = "control"
            )
            val config = base.copy(
                displayRefreshHz = refreshHz,
                configRevision = base.configRevision + 1
            )
            stage.configure(config)
            Log.i(
                TAG,
                String.format(
                    Locale.US,
                    "CONTROL_QUALITY tier=fixed scale=%.2f msaa=%d shadow=%s bg=%s fps=%d refresh=%.1f config=[%s]",
                    scale, 2, "blob", "simple", config.targetFps, refreshHz,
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
        }
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        pacer.stop()
        if (attached) {
            attached = false
            stage.detach()
        }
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

        /** 控制页折中画质：长边 ≥2400 的大屏平板用 0.75x，其余（掌机 1920 长边）用 1.0x。 */
        fun controlRenderScale(longEdge: Int): Float = if (longEdge >= 2400) 0.75f else 1.0f
    }
}
