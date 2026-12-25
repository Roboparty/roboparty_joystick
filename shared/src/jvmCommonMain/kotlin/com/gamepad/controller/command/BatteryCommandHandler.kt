// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.command

import java.util.Locale

/** 调试电池状态快照：真实遥测 + 受控注入覆盖（不持久化，不伪造真实值）。 */
data class BatteryCommandSnapshot(
    val realSoc: Float?,
    val injectedSoc: Float?,
    val effectiveSoc: Float?
)

object BatteryStatusFormatter {
    private fun value(raw: Float?): String {
        if (raw == null || !raw.isFinite() || raw < 0f) return "none"
        return String.format(Locale.ROOT, "%.1f", raw)
    }

    fun format(snapshot: BatteryCommandSnapshot): String {
        val source = when {
            snapshot.injectedSoc != null -> "injected"
            snapshot.realSoc != null && snapshot.realSoc.isFinite() && snapshot.realSoc >= 0f -> "real"
            else -> "unavailable"
        }
        return "real_soc=${value(snapshot.realSoc)} " +
            "injected_soc=${value(snapshot.injectedSoc)} " +
            "effective_soc=${value(snapshot.effectiveSoc)} " +
            "source=$source"
    }
}

interface BatteryCommandBackend {
    fun snapshot(): BatteryCommandSnapshot?
    fun setInjected(percent: Float)
    fun clearInjected()
}

/**
 * 调试广播命令 `battery status|set|clear`（仅 debug 构建开放）。
 *
 * 只覆盖全局状态栏/低电量两档使用的有效 SOC 用于受控验收；不写真实遥测、
 * 不伪造安全状态、不参与低电量保护逻辑，App 重启即失效。
 */
class BatteryCommandHandler(
    private val backend: BatteryCommandBackend
) {
    fun specs(): List<CommandSpec> = listOf(
        CommandSpec(
            listOf("battery", "status"),
            "battery status",
            "真实/注入/有效 SOC（与全局状态栏同实现）",
            acceptsArgs = false
        ) { status() },
        CommandSpec(
            listOf("battery", "set"),
            "battery set <0..100>",
            "受控注入 SOC 用于低电量/告警 UI 验收（仅 debug，不持久化）"
        ) { set(it) },
        CommandSpec(
            listOf("battery", "clear"),
            "battery clear",
            "清除受控注入 SOC，恢复真实遥测展示",
            acceptsArgs = false
        ) { clear() }
    )

    private fun status(): CommandReply {
        val snapshot = backend.snapshot()
            ?: throw CommandNotReady("App 未运行；battery 状态与界面共享，先启动 App")
        return CommandReply.ok(BatteryStatusFormatter.format(snapshot))
    }

    private fun set(rest: List<String>): CommandReply {
        val raw = rest.singleOrNull()
            ?: throw CommandBadArgs("用法: battery set <0..100>")
        val percent = raw.trim().toFloatOrNull()
            ?: throw CommandBadArgs("battery set 需要 0..100 的数字: $raw")
        if (!percent.isFinite() || percent < 0f || percent > 100f) {
            throw CommandBadArgs("battery set 范围是 0..100: $raw")
        }
        backend.setInjected(percent)
        val snapshot = backend.snapshot()
            ?: throw CommandNotReady("App 未运行；battery 状态与界面共享，先启动 App")
        return CommandReply.ok(BatteryStatusFormatter.format(snapshot))
    }

    private fun clear(): CommandReply {
        backend.clearInjected()
        val snapshot = backend.snapshot()
            ?: throw CommandNotReady("App 未运行；battery 状态与界面共享，先启动 App")
        return CommandReply.ok(BatteryStatusFormatter.format(snapshot))
    }
}
