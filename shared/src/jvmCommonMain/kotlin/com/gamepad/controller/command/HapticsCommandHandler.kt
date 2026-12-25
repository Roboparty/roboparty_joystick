// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.command

interface HapticsCommandBackend {
    fun snapshot(): Boolean?
    fun setEnabled(enabled: Boolean)
}

object HapticsStatusFormatter {
    fun format(enabled: Boolean): String =
        "enabled=${if (enabled) 1 else 0} state=${if (enabled) "on" else "off"}"
}

/** `haptics` 广播命令：与设置页振动提示开关共用 ViewModel/HapticsSettingStore（仅 debug 构建开放）。 */
class HapticsCommandHandler(
    private val backend: HapticsCommandBackend
) {
    fun specs(): List<CommandSpec> = listOf(
        CommandSpec(
            listOf("haptics", "status"),
            "haptics status",
            "振动提示开关状态（与设置页同实现）",
            acceptsArgs = false
        ) { status() },
        CommandSpec(
            listOf("haptics", "set"),
            "haptics set <on|off>",
            "开关振动提示并持久化（与设置页同实现）"
        ) { set(it) }
    )

    private fun status(): CommandReply {
        val enabled = backend.snapshot()
            ?: throw CommandNotReady("App 未运行；haptics 状态与设置页共享，先启动 App")
        return CommandReply.ok(HapticsStatusFormatter.format(enabled))
    }

    private fun set(rest: List<String>): CommandReply {
        val raw = rest.singleOrNull()
            ?: throw CommandBadArgs("用法: haptics set <on|off>")
        val enabled = when (raw.trim().lowercase()) {
            "on" -> true
            "off" -> false
            else -> throw CommandBadArgs("haptics set 需要 on 或 off: $raw")
        }
        backend.setEnabled(enabled)
        return CommandReply.ok(HapticsStatusFormatter.format(enabled))
    }
}
