// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

import com.gamepad.controller.data.model.enums.ConnectionStatus

/**
 * 从 Android UiState/机器人状态映射安全须知取消输入（ViewModel 唯一读取入口，便于 JVM 覆盖）。
 *
 * `protectFailed` 来自 [UiState.protectFailed] 显式状态 seam：当前协议还没有独立的
 * 保护失败字段，默认 false；后续票 09 接入真实协议/通知后更新该字段，不在真机伪造 true。
 */
fun UiState.toSafetyCancelInput(bodyState: RobotBodyState): SafetyCancelInput = SafetyCancelInput(
    connected = connectionStatus == ConnectionStatus.CONNECTED,
    bodyState = bodyState,
    busy = isEstopping || estopStatus == EstopStatus.SENDING || estopStatus == EstopStatus.WAITING,
    protectFailed = protectFailed
)
