// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

import androidx.compose.runtime.Immutable
import com.gamepad.controller.data.model.DeviceIdentity
import com.gamepad.controller.data.model.enums.ConnectionStatus
import com.gamepad.controller.data.model.enums.GamepadButton

/**
 * 姿态模式
 */
enum class PostureMode(val label: String) {
    STAND("站起"),
    SIT("坐下"),
    IDLE("待机")
}

/**
 * 急停确认状态
 */
enum class EstopStatus(val label: String, val description: String) {
    IDLE("待命", "急停系统正常"),
    SENDING("发送中", "正在发送急停请求..."),
    WAITING("等待确认", "等待服务器确认..."),
    CONFIRMED("已确认", "服务器已确认急停"),
    FAILED("确认失败", "服务器未响应")
}

/**
 * UI 唯一可信状态（MVI 架构）
 *
 * 只放低频状态。摇杆位置在 [com.gamepad.controller.presentation.state.StickState]，
 * 遥测在 [TelemetryState] —— 它们更新频率高，混进来会让整屏反复重组。
 */
@Immutable
data class UiState(
    val connectionStatus: ConnectionStatus = ConnectionStatus.DISCONNECTED,
    val activeDeviceId: Int = -1,
    val deviceName: String = "",
    val buttons: Int = 0,
    val isEstopping: Boolean = false,
    val estopStatus: EstopStatus = EstopStatus.IDLE,
    val isTokenValid: Boolean = false,  // Token 是否有效
    val connectionError: String? = null, // 最近一次连接失败原因
    val pendingPairing: DeviceIdentity? = null, // 等待用户确认绑定的机器人
    // 服务器配置
    val serverHost: String = "10.43.21.32",
    val serverPort: Int = 9000,
    // 熄屏超时（毫秒），0 = 常亮
    val screenOffTimeoutMs: Long = 5 * 60 * 1000L,
    // 姿态
    val posture: PostureMode = PostureMode.STAND,
    val pressedButtons: Set<GamepadButton> = emptySet(),
    val lastKeyCode: Int = -1,
    val lastKeySource: Int = -1,
    val lastKeyAction: Int = -1,
    val lastKeyButton: GamepadButton? = null,
    // OTA 更新状态
    val otaState: OtaState = OtaState()
) {
    val isConnected: Boolean get() = connectionStatus.isConnected
}
