// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

/** 单次振动时序映射到 rumble 的步骤：在 [atMs] 启动一段强度（0 表示停止）。 */
data class RumbleStep(
    val atMs: Long,
    val active: Boolean,
    val durationMs: Long
)

/** 一次振动请求的 rumble 时间线（用于外接手柄左右马达分段驱动）。 */
data class RumbleTimeline(
    val steps: List<RumbleStep>,
    val totalMs: Long
)

/**
 * 把 Web vibrate / [HapticsEvent.timingsMs] 语义（振、停、振…）映射为
 * 手柄 rumble 的启停分段：偶数段振动，奇数段停顿；末尾补一个停止步骤。
 */
object HapticsRumbleMapper {

    fun map(timingsMs: LongArray): RumbleTimeline {
        val steps = mutableListOf<RumbleStep>()
        var at = 0L
        var vibrating = true
        timingsMs.forEach { raw ->
            val duration = raw.coerceAtLeast(0L)
            if (duration > 0L) {
                if (vibrating) {
                    steps += RumbleStep(atMs = at, active = true, durationMs = duration)
                } else {
                    steps += RumbleStep(atMs = at, active = false, durationMs = 0L)
                }
                at += duration
                vibrating = !vibrating
            }
        }
        if (steps.isNotEmpty()) {
            steps += RumbleStep(atMs = at, active = false, durationMs = 0L)
        }
        return RumbleTimeline(steps = steps, totalMs = at)
    }
}
