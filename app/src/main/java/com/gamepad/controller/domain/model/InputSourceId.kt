// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

/** 一次输入的来源：某个输入设备，或虚拟摇杆。 */
sealed interface InputSourceId {
    data class Device(val id: Int) : InputSourceId
    data object Virtual : InputSourceId
}
