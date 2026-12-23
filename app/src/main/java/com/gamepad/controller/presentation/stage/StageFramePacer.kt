// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.stage

import android.view.Choreographer

/**
 * 共享渲染节拍器：HOME 查看器与控制页/负载测试共用。
 * 高刷新率屏（90/120Hz）上按 Choreographer 帧时间戳累加 60/30fps deadline 发送 vsync tick；
 * 60Hz 屏 60fps 或非 paced 配置不发送 tick，避免与 eglSwapInterval(1)/原生节拍重复 pacing。
 * 必须在主线程 start/stop。
 */
class StageFramePacer(
    private val stage: RobotStage,
    private val configProvider: () -> StageConfig,
    private val refreshHzProvider: () -> Double
) {
    private var running = false
    private var nextTickNs = 0L
    private var lastPeriodNs = 0L

    private val callback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!running) return
            val cfg = configProvider()
            val decision = StageQualityPolicy.nextPacingTick(
                frameTimeNanos = frameTimeNanos,
                nextTickNs = nextTickNs,
                lastPeriodNs = lastPeriodNs,
                targetFps = cfg.targetFps,
                refreshHz = refreshHzProvider()
            )
            nextTickNs = decision.nextTickNs
            lastPeriodNs = decision.periodNs
            if (decision.sendTick) stage.requestVsyncTick()
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    fun start() {
        if (running) return
        running = true
        nextTickNs = 0L
        lastPeriodNs = 0L
        Choreographer.getInstance().postFrameCallback(callback)
    }

    fun stop() {
        if (!running) return
        running = false
        Choreographer.getInstance().removeFrameCallback(callback)
    }
}
