// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

import com.gamepad.controller.data.model.enums.GamepadButton
import com.gamepad.controller.data.model.packet.AxesState

/**
 * 主线程与控制线程之间传递的输入快照。
 *
 * 主线程每个输入事件整体替换一次（AtomicReference），控制线程只读最新值，
 * 不做逐字段共享，避免两个线程同时读改写同一份可变状态。
 */
data class ControlSnapshot(
    val axes: AxesState = AxesState.ZERO,
    val buttons: Set<GamepadButton> = emptySet()
)
