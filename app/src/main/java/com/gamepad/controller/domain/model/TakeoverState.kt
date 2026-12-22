// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

/**
 * 服务器发给当前控制者的接管确认请求（type=takeover_request）。
 */
data class TakeoverRequest(
    val requestId: String,
    val fromAppKeyId: String = "",
    val fromDeviceName: String = "",
    val expiresInMs: Long = 15_000L
) {
    val displayName: String
        get() = fromDeviceName.ifBlank {
            fromAppKeyId.ifBlank { "另一台设备" }
        }
}

/**
 * 接管请求/结果状态（type=takeover_result 的 status 或本地等待态）。
 */
enum class TakeoverStatus(val wire: String, val defaultMessage: String) {
    WAITING(
        "waiting",
        "上一个掌机正在操控，已发送接管确认请求；请先在上一个掌机上手动取消操控或断连，或等待上一台确认释放"
    ),
    ACCEPTED("accepted", "上一个掌机已确认释放控制权，正在接管"),
    REJECTED(
        "rejected",
        "上一个掌机拒绝了接管请求；请先在上一个掌机上手动取消操控或断连后再重试"
    ),
    EXPIRED(
        "expired",
        "接管确认请求已超时；请先在上一个掌机上手动取消操控或断连后再重试"
    ),
    RELEASED("released", "上一个掌机已释放控制权，正在接管"),
    CANCELLED("cancelled", "接管请求已取消"),
    SUPERSEDED("superseded", "已有新的设备发起接管请求，请稍后重试");

    companion object {
        fun fromWire(value: String?): TakeoverStatus? =
            entries.firstOrNull { it.wire == value?.trim()?.lowercase() }
    }
}

/**
 * 最近一次接管交互结果（占用/等待/确认/拒绝/超时/上一台已释放）。
 */
data class TakeoverOutcome(
    val requestId: String = "",
    val status: TakeoverStatus = TakeoverStatus.WAITING,
    val message: String = ""
) {
    val displayMessage: String
        get() = message.ifBlank { status.defaultMessage }
}
