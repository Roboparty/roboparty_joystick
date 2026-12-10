// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.service

/**
 * 心跳超时判定：距离上一次收到心跳超过 [timeoutMs] 就算断线。
 *
 * [mark] 必须在新一轮心跳开始前调用，否则一个长时间没心跳的旧时间戳
 * 会在第一拍就被误判成超时。
 */
class HeartbeatClock(private val timeoutMs: Long) {
    @Volatile private var lastMs = 0L

    fun mark(nowMs: Long) {
        lastMs = nowMs
    }

    /** 从没收到过心跳时不算超时。 */
    fun isTimedOut(nowMs: Long): Boolean = lastMs > 0 && nowMs - lastMs > timeoutMs
}
