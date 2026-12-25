// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.command

/**
 * 桌面输入适配器调试语义入口的后端：模拟键盘按键、焦点变化、假外接手柄热插拔都走
 * 同一个 `GamepadInputService` 适配器与业务回调，不绕过输入合并/导航/停止链路。
 */
interface InputDebugCommandBackend {
    fun key(name: String, state: String): CommandReply
    fun focus(on: Boolean): CommandReply
    fun status(): CommandReply
    fun fakeGamepad(on: Boolean): CommandReply
    fun keyMap(): CommandReply
}

/** 仅桌面注入的 `input desktop ...` 调试命令（Android 不暴露）。 */
class InputDebugCommandHandler(
    private val backend: InputDebugCommandBackend
) {
    fun specs(): List<CommandSpec> = listOf(
        CommandSpec(
            listOf("input", "desktop", "key"),
            "input desktop key <KEY> [--state down|up|tap]",
            "通过桌面键盘适配器映射并注入按键（走 GamepadInputService 同一链路）"
        ) { key(it) },
        CommandSpec(
            listOf("input", "desktop", "focus"),
            "input desktop focus <on|off>",
            "模拟窗口焦点变化：失焦释放全部按键/摇杆，不触发按键动作"
        ) { focus(it) },
        CommandSpec(
            listOf("input", "desktop", "status"),
            "input desktop status",
            "桌面输入适配器状态（焦点/手柄/文本焦点/按住输入）",
            acceptsArgs = false
        ) { backend.status() },
        CommandSpec(
            listOf("input", "desktop", "fake-gamepad"),
            "input desktop fake-gamepad <on|off>",
            "切换假外接手柄连接（热插拔与假 rumble 接收日志，仅本机调试口）"
        ) { fakeGamepad(it) },
        CommandSpec(
            listOf("input", "desktop", "keys"),
            "input desktop keys",
            "桌面键盘键位映射表",
            acceptsArgs = false
        ) { backend.keyMap() }
    )

    private fun key(rest: List<String>): CommandReply {
        val args = CmdArgs.parse(rest, setOf("state"))
        val key = args.positional.singleOrNull()?.trim()?.takeIf { it.isNotEmpty() }
            ?: throw CommandBadArgs("用法: input desktop key <KEY> [--state down|up|tap]")
        val state = (args.flag("state") ?: "tap").lowercase()
        if (state !in setOf("down", "up", "tap")) {
            throw CommandBadArgs("--state 只能是 down|up|tap: $state")
        }
        return backend.key(key, state)
    }

    private fun focus(rest: List<String>): CommandReply {
        val raw = rest.singleOrNull()?.trim()?.lowercase()
            ?: throw CommandBadArgs("用法: input desktop focus <on|off>")
        val on = when (raw) {
            "on" -> true
            "off" -> false
            else -> throw CommandBadArgs("focus 只能是 on|off: $raw")
        }
        return backend.focus(on)
    }

    private fun fakeGamepad(rest: List<String>): CommandReply {
        val raw = rest.singleOrNull()?.trim()?.lowercase()
            ?: throw CommandBadArgs("用法: input desktop fake-gamepad <on|off>")
        val on = when (raw) {
            "on" -> true
            "off" -> false
            else -> throw CommandBadArgs("fake-gamepad 只能是 on|off: $raw")
        }
        return backend.fakeGamepad(on)
    }
}
