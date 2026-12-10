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
) {

    /** 扳机折算：模拟量高于静息容差就用模拟量，否则按键按着算满量程。 */
    fun effectiveAxes(): AxesState = axes.copy(
        lt = if (GamepadButton.LT in buttons && axes.lt <= AxesState.TRIGGER_EPSILON) 1f else axes.lt,
        rt = if (GamepadButton.RT in buttons && axes.rt <= AxesState.TRIGGER_EPSILON) 1f else axes.rt
    )
}
