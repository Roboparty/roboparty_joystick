// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

/** 一次输入的来源：某个输入设备、虚拟摇杆，或 adb 命令注入。 */
sealed interface InputSourceId {
    data class Device(val id: Int) : InputSourceId
    data object Virtual : InputSourceId
    data object Command : InputSourceId
}
