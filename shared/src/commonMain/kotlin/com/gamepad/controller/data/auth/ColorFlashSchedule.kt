// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.auth

/** 灯色配对的灯板播放阶段（准备 → 每色亮 → 灭灯间隔 → 完成，不自动循环）。 */
enum class ColorFlashPhase { IDLE, PREPARE, ON, GAP, DONE }

data class ColorFlashPosition(
    val phase: ColorFlashPhase,
    val index: Int,
    val remainingMs: Long
)

/**
 * 机器人灯板播放时序的纯计算（与 Compose/Android 解耦）。
 *
 * 默认参数：准备 ~3s、每色亮 1.5s、间隔 0.5s、共 4 次；允许相邻同色，
 * 序列只播放一次，结束后停在 [ColorFlashPhase.DONE]，不会自动循环。
 */
object ColorFlashSchedule {
    fun durationMs(timing: PairTiming): Long {
        val count = timing.count.coerceAtLeast(0)
        val prepare = secondsToMs(timing.prepareS)
        val on = secondsToMs(timing.onS) * count
        val gaps = secondsToMs(timing.gapS) * (count - 1).coerceAtLeast(0)
        return prepare + on + gaps
    }

    fun phaseAt(timing: PairTiming, elapsedMs: Long): ColorFlashPosition {
        val elapsed = elapsedMs.coerceAtLeast(0L)
        val count = timing.count.coerceAtLeast(0)
        if (count == 0) {
            val prepare = secondsToMs(timing.prepareS)
            return if (elapsed < prepare) {
                ColorFlashPosition(ColorFlashPhase.PREPARE, 0, prepare - elapsed)
            } else {
                ColorFlashPosition(ColorFlashPhase.DONE, 0, 0)
            }
        }
        val prepare = secondsToMs(timing.prepareS)
        if (elapsed < prepare) {
            return ColorFlashPosition(ColorFlashPhase.PREPARE, 0, prepare - elapsed)
        }
        var cursor = prepare
        val on = secondsToMs(timing.onS)
        val gap = secondsToMs(timing.gapS)
        for (index in 0 until count) {
            if (elapsed < cursor + on) {
                return ColorFlashPosition(ColorFlashPhase.ON, index, cursor + on - elapsed)
            }
            cursor += on
            if (index < count - 1) {
                if (elapsed < cursor + gap) {
                    return ColorFlashPosition(ColorFlashPhase.GAP, index, cursor + gap - elapsed)
                }
                cursor += gap
            }
        }
        return ColorFlashPosition(ColorFlashPhase.DONE, count, 0)
    }

    private fun secondsToMs(s: Double): Long = (s.coerceAtLeast(0.0) * 1000.0).toLong()
}

/** App 内配对页与桌面独立亮灯窗口共用的闪灯状态文案（同一 [ColorFlashSchedule] 相位）。 */
fun colorFlashStatus(
    timing: PairTiming,
    startedAtMs: Long?,
    nowMs: Long,
    message: String
): String {
    if (startedAtMs == null) {
        return message.takeIf { it.isNotBlank() } ?: "等待机器人闪灯…"
    }
    val position = ColorFlashSchedule.phaseAt(timing, nowMs - startedAtMs)
    return when (position.phase) {
        ColorFlashPhase.PREPARE -> {
            val seconds = (position.remainingMs + 999L) / 1000L
            "准备闪灯… ${seconds} 秒"
        }
        ColorFlashPhase.ON ->
            "机器人灯板第 ${position.index + 1}/${timing.count} 次闪灯"
        ColorFlashPhase.GAP -> "颜色间隔…"
        ColorFlashPhase.DONE -> "闪灯完成，请按顺序选择颜色"
        ColorFlashPhase.IDLE -> message.takeIf { it.isNotBlank() } ?: "等待机器人闪灯…"
    }
}

/** 配对倒计时纯计算：剩余秒数向上取整，<=10 秒进入警示色。 */
data class PairingCountdown(
    val totalSeconds: Int,
    val remainingSeconds: Int
) {
    val fraction: Float
        get() = if (totalSeconds <= 0) 0f else {
            (remainingSeconds.toFloat() / totalSeconds.toFloat()).coerceIn(0f, 1f)
        }

    val isShort: Boolean get() = remainingSeconds <= 10
}

object PairingCountdowns {
    fun from(deadlineMs: Long?, totalMs: Long, nowMs: Long): PairingCountdown? {
        if (deadlineMs == null || totalMs <= 0L) return null
        val remainingMs = (deadlineMs - nowMs).coerceAtLeast(0L)
        val remainingSec = ((remainingMs + 999L) / 1000L).toInt()
        val totalSec = ((totalMs + 999L) / 1000L).toInt().coerceAtLeast(1)
        return PairingCountdown(totalSec, remainingSec.coerceAtMost(totalSec))
    }
}
