// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

/** 关于应用页连续点击版本的解锁结果。 */
sealed interface DeveloperTapResult {
    data class Progress(val count: Int, val remaining: Int, val showHint: Boolean) : DeveloperTapResult
    data object Unlocked : DeveloperTapResult
    data object AlreadyUnlocked : DeveloperTapResult
}

/**
 * 「关于应用 → 当前版本」连续点击解锁开发者模式的纯手势状态。
 *
 * 相邻两次点击间隔不超过 2 秒；超时重新计数，离开页面由调用方 [reset]。
 * 第 5 次起给出进度提示；第 10 次触发解锁。
 */
class DeveloperUnlockGesture(
    private val threshold: Int = THRESHOLD,
    private val maxGapMs: Long = MAX_GAP_MS,
    private val hintFrom: Int = HINT_FROM
) {
    private var count: Int = 0
    private var lastTapMs: Long = Long.MIN_VALUE

    fun registerTap(nowMs: Long, alreadyUnlocked: Boolean): DeveloperTapResult {
        if (alreadyUnlocked) return DeveloperTapResult.AlreadyUnlocked
        if (count > 0 && nowMs - lastTapMs > maxGapMs) {
            count = 0
        }
        count += 1
        lastTapMs = nowMs
        if (count >= threshold) {
            count = 0
            lastTapMs = Long.MIN_VALUE
            return DeveloperTapResult.Unlocked
        }
        return DeveloperTapResult.Progress(
            count = count,
            remaining = threshold - count,
            showHint = count >= hintFrom
        )
    }

    fun reset() {
        count = 0
        lastTapMs = Long.MIN_VALUE
    }

    fun currentCount(): Int = count

    companion object {
        const val THRESHOLD = 10
        const val MAX_GAP_MS = 2_000L
        const val HINT_FROM = 5
    }
}

/** 开发者页虚拟机器人列表项（含配对提示与可选调试状态）。 */
data class VirtualRobotUiItem(
    val id: String,
    val name: String,
    val displayName: String,
    val model: String,
    val paired: Boolean,
    val connected: Boolean,
    val pairingMethod: String,
    val pairingCode: String,
    val pairingColors: List<String>,
    val debug: VirtualRobotDebugUi? = null
) {
    val methodLabel: String
        get() = if (pairingMethod == "code") "6 位配对码" else "灯色序列"
}

data class VirtualRobotDebugUi(
    val connected: Boolean = false,
    val lease: String = "IDLE",
    val bodyState: String = "-",
    val lastInput: String = "-",
    val frameCount: Long = 0L,
    val lastStopReceipt: String = "-"
)

data class DeveloperUiState(
    val enabled: Boolean = false,
    val showVirtualDebug: Boolean = false,
    val robots: List<VirtualRobotUiItem> = emptyList()
)
