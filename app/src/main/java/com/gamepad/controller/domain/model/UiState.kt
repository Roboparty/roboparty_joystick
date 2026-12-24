// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

import androidx.compose.runtime.Immutable
import com.gamepad.controller.data.model.DeviceIdentity
import com.gamepad.controller.data.model.enums.ConnectionStatus
import com.gamepad.controller.data.settings.SystemScreenTimeout
import com.gamepad.controller.data.model.enums.GamepadButton
import roboparty.v1.Status.InferenceStatus
import roboparty.v1.Status.Notice
import roboparty.v1.Status.RouteState

/**
 * 姿态模式
 */
enum class PostureMode(val label: String) {
    STAND("站起"),
    SIT("坐下"),
    IDLE("待机")
}

/**
 * 「重启推理」请求的本地状态。
 *
 * 只表示这次点击的下场：等服务端 status 推回 RUNNING 才回 IDLE，超时则 FAILED。
 */
enum class InferenceRestartState {
    IDLE,
    REQUESTED,
    FAILED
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
    /** 是否有实体手柄输入（掌机内置或外接，含热插拔）；决定键帽提示与手柄焦点导航。 */
    val hasPhysicalGamepad: Boolean = false,
    val buttons: Int = 0,
    val isEstopping: Boolean = false,
    val estopStatus: EstopStatus = EstopStatus.IDLE,
    val isTokenValid: Boolean = false,  // Token 是否有效
    val connectionError: String? = null, // 最近一次连接失败原因
    val pendingPairing: DeviceIdentity? = null, // 等待用户确认绑定的机器人
    // 服务器配置
    val serverHost: String = "10.43.21.32",
    val serverPort: Int = 9000,
    // 系统熄屏超时（毫秒），0 = 常亮
    val screenOffTimeoutMs: Long = SystemScreenTimeout.DEFAULT_SCREEN_OFF_TIMEOUT_MS.toLong(),
    // 是否已获 WRITE_SETTINGS 权限（未授权时无法改有限系统超时）
    val screenTimeoutWritable: Boolean = true,
    // 姿态
    val posture: PostureMode = PostureMode.STAND,
    val pressedButtons: Set<GamepadButton> = emptySet(),
    val lastKeyCode: Int = -1,
    val lastKeySource: Int = -1,
    val lastKeyAction: Int = -1,
    val lastKeyButton: GamepadButton? = null,
    // 机器人状态（服务端 RobotStatus 推送）
    val route: RouteState = RouteState.ROUTE_STATE_UNSPECIFIED,
    val inference: InferenceStatus? = null,
    // 已收到的通知，最新在前（最多 50 条）
    val notices: List<Notice> = emptyList(),
    // 最新一条未被划掉的通知（粘性通知只能由服务端条件解除）
    val activeNotice: Notice? = null,
    val inferenceRestartState: InferenceRestartState = InferenceRestartState.IDLE,
    // 推理进程活着但就绪服务没应答（服务端 fields 里 inference_ready=false）
    val inferenceReady: Boolean = true,
    // 机器人报错保护失败状态（由真实 SkillState.protect_state 映射，禁止本地伪造）。
    val protectFailed: Boolean = false,
    // 报错保护四态（来自真实 proto 字段 protect_state/stale/missing）。
    val protectionState: ProtectionState = ProtectionState.NONE,
    // 请求超时未确认后的显式状态未知；只有收到真实新鲜状态快照（重同步后）才清除。
    val stateUnknown: Boolean = false,
    // 状态快照过期后后台静默重同步一段时间仍未恢复，或用户尝试操控仍不可控时，
    // 才允许弹出状态错误遮罩；收到新鲜快照后清除。
    val stateSyncError: Boolean = false,
    // 服务端上报的真实软件停止锁存状态（RobotStatus.fields control_stop_latched），
    // 重连/重启 App 后也据此提供解除停止入口，不靠本地标志清锁存。
    val controlStopLatched: Boolean = false,
    // 租约：被服务端回收 / 被别的控制端占用。都不是连接故障。
    val leaseState: LeaseState = LeaseState.IDLE,
    // 接管确认：上一台收到别台请求；本机作为请求方的占用/等待/确认/拒绝状态。
    val takeoverRequest: TakeoverRequest? = null,
    val takeoverOutcome: TakeoverOutcome? = null,
    // 手柄占用时每碰一次摇杆加一，UI 据此重新弹提示
    val appBlockHintCount: Int = 0,
    // OTA 更新状态
    val otaState: OtaState = OtaState()
) {
    val isConnected: Boolean get() = connectionStatus.isConnected

    /** 手柄插在机器人上时，掌机的输入不会生效。 */
    val appBlocked: Boolean get() = route == RouteState.ROUTE_STATE_GAMEPAD
}
