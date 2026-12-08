// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

import com.gamepad.controller.data.model.BatteryData
import com.gamepad.controller.data.model.ImuData
import com.gamepad.controller.data.model.MotorStatus

/**
 * 机器人遥测数据（低频）。
 *
 * 与 UiState 分开：遥测包由 OkHttp 线程写入，若混在 UiState 里会让摇杆所在的
 * 组合每秒被重启几十次。
 */
data class TelemetryState(
    val batteryData: BatteryData? = null,
    val imuData: ImuData? = null,
    val motors: List<MotorStatus> = emptyList(),
    val motorCount: Int = 0
)
