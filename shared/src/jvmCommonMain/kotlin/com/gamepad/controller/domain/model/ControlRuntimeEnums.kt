// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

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
