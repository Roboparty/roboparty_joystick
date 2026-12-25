// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.stage

import android.content.res.AssetManager
import android.view.Surface

/**
 * 原生 GLES 宿主边界：只接收已创建的 Surface 与资产，不依赖 Compose。
 * 独立启动/销毁，不持有 Activity；可由 fake 替换用于 JVM 测试。
 */
interface GLSceneHost {
    fun isAvailable(): Boolean
    fun start(surface: Surface, assets: AssetManager, config: StageConfig, surfaceMaxDimension: Int = 0): Boolean
    fun stop()
    fun setView(view: StageView, eventTimeNanos: Long = 0L)
    fun resetView()
    fun setSceneState(state: StageSceneState)
    fun setControlDrive(x: Float, y: Float, yaw: Float) = Unit
    fun submitJointSnapshot(snapshot: JointSnapshot)
    fun requestVsyncTick()
    fun lifecycle(): StageLifecycle
    fun errorMessage(): String?
    fun pollStats(): StageStats
    fun configInfo(): String
    /** 隐藏负载测试/控制用的原生命令（start/stop/snapshot/pause/resume）。 */
    fun sendCommand(command: String): Boolean = false
}

/**
 * Android 平台舞台：在共享 [RobotStage] 之上保留 SurfaceView/EGL/JNI 的 attach 契约，
 * 桌面端使用各自的原生宿主，不触碰这份 Android 实现。
 */
interface AndroidRobotStage : RobotStage {
    fun attach(surface: Surface, assets: AssetManager, surfaceMaxDimension: Int = 0)
}
