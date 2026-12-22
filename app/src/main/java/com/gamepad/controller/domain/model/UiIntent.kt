// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

/**
 * UI 意图 — 密封类
 *
 * UI 发起的操作（连接 / 姿态 / 急停 / 配置）统一封装为 UiIntent，
 * 由 ViewModel 消费并更新 UiState
 */
sealed class UiIntent {

    data object ConnectRobot : UiIntent()

    data object DisconnectRobot : UiIntent()

    data class DeviceChanged(val deviceId: Int, val isConnected: Boolean) : UiIntent()

    data object Estop : UiIntent()

    data object EstopRelease : UiIntent()

    data class PostureChanged(val posture: PostureMode) : UiIntent()

    data class ServerConfigChanged(val host: String, val port: Int) : UiIntent()

    data class ScreenTimeoutChanged(val timeoutMs: Long) : UiIntent()

    /** 划掉一条非粘性通知。 */
    data class DismissNotice(val id: Long) : UiIntent()

    /** 请求机器人重启推理进程。 */
    data object RestartInference : UiIntent()

    /** 手动取消操控并释放控制权，停止自动抢回。 */
    data object ReleaseControl : UiIntent()

    /** 手动请求/重试获取控制权。 */
    data object RequestControl : UiIntent()

    /** 当前控制者确认/拒绝下一台设备的接管请求。 */
    data class RespondTakeover(val requestId: String, val accept: Boolean) : UiIntent()
}
