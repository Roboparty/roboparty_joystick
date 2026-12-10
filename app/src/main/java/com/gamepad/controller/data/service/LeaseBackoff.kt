// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.service

/**
 * 租约获取失败后的退避。
 *
 * 只回答「现在能不能再试」；真正发起重试的是后续的控制帧，这里不排定时器。
 */
class LeaseBackoff(
    private val baseMs: Long = 500L,
    private val maxMs: Long = 5_000L
) {
    @Volatile private var retryAfterMs = 0L
    @Volatile private var currentMs = baseMs

    fun mayRetry(nowMs: Long): Boolean = nowMs >= retryAfterMs

    /** 记一次失败：下一次要等 [currentMs]，之后每次翻倍直到 [maxMs]。 */
    fun recordFailure(nowMs: Long) {
        retryAfterMs = nowMs + currentMs
        currentMs = (currentMs * 2).coerceAtMost(maxMs)
    }

    fun reset() {
        retryAfterMs = 0L
        currentMs = baseMs
    }
}
