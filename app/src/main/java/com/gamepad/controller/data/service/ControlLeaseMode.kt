// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.service

/**
 * 本机控制权手动模式（纯逻辑，便于单测）。
 *
 * 释放控制权只抑制自动申请与发送控制帧，不涉及 WebSocket 会话：
 * 连接保持、遥测/状态照收；用户重新获取后才恢复申请。
 */
class ControlLeaseMode {

    @Volatile
    var released: Boolean = false
        private set

    val canSendControl: Boolean get() = !released

    val canAutoAcquire: Boolean get() = !released

    /** 用户主动释放或确认让出控制权。 */
    fun release() {
        released = true
    }

    /** 用户点击“重新获取控制权”：清除抑制，恢复申请。 */
    fun request() {
        released = false
    }

    /** 服务端授予租约：已拿到控制权，回到自动模式。 */
    fun onLeaseAcquired() {
        released = false
    }

    /** 连接断开/重建：本地释放状态不跨会话保留。 */
    fun reset() {
        released = false
    }
}
