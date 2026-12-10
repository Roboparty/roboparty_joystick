// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.model.packet

/**
 * 控制指令包 — 通道内部 DTO，由 [com.gamepad.controller.data.proto.EnvelopeMapping]
 * 转成 rp_server `/ws` 的 protobuf `ControlFrame`。
 *
 * 字段说明：
 * - timestamp: 毫秒时间戳
 * - sequence: 单调递增序列号
 * - left_stick_x/y: 左摇杆归一化 [-1, 1]
 * - right_stick_x/y: 右摇杆归一化 [-1, 1]
 * - btn_*: 按键布尔状态
 * - lt/rt: 扳机模拟量 [0, 1]
 * - dpad_*: 方向键布尔状态
 */
data class ControlPacket(
    val timestamp: Long,
    val sequence: Long,
    val leftStickX: Float = 0f,
    val leftStickY: Float = 0f,
    val rightStickX: Float = 0f,
    val rightStickY: Float = 0f,
    val btnA: Boolean = false,
    val btnB: Boolean = false,
    val btnX: Boolean = false,
    val btnY: Boolean = false,
    val btnLb: Boolean = false,
    val btnRb: Boolean = false,
    val btnLt: Boolean = false,
    val btnRt: Boolean = false,
    val lt: Float = 0f,
    val rt: Float = 0f,
    val dpadUp: Boolean = false,
    val dpadDown: Boolean = false,
    val dpadLeft: Boolean = false,
    val dpadRight: Boolean = false
)
