// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.command

data class ScreenCommandSnapshot(
    val timeoutMs: Long,
    val alwaysOn: Boolean,
    val writable: Boolean
)

interface ScreenCommandBackend {
    fun snapshot(): ScreenCommandSnapshot
    fun applyMs(ms: Long): Boolean
    fun grantCommand(): String
}

object ScreenStatusFormatter {
    fun offLabel(snapshot: ScreenCommandSnapshot): String = when {
        snapshot.alwaysOn || snapshot.timeoutMs == 0L -> "off"
        snapshot.timeoutMs < 0L -> "system=${snapshot.timeoutMs}ms"
        else -> "${snapshot.timeoutMs / 1000}s"
    }

    fun format(snapshot: ScreenCommandSnapshot): String =
        "screen_off=${offLabel(snapshot)} " +
            "always_on=${if (snapshot.alwaysOn) 1 else 0} " +
            "writable=${if (snapshot.writable) 1 else 0}"
}

/**
 * 旧屏幕设置页的隐藏广播命令。
 *
 * `screen timeout <sec|off>` 保持既有脚本的参数、返回码与输出格式不变；
 * `screen status` 只读展示当前系统超时/常亮档/写权限。
 */
class ScreenCommandHandler(
    private val backend: ScreenCommandBackend
) {
    fun specs(): List<CommandSpec> = listOf(
        CommandSpec(
            listOf("screen", "status"),
            "screen status",
            "当前熄屏超时/常亮档/写权限",
            acceptsArgs = false
        ) { status() },
        CommandSpec(
            listOf("screen", "timeout"),
            "screen timeout <sec|off>",
            "系统熄屏超时，off = 常亮"
        ) { timeout(it) }
    )

    private fun status(): CommandReply =
        CommandReply.ok(ScreenStatusFormatter.format(backend.snapshot()))

    private fun timeout(rest: List<String>): CommandReply {
        val arg = rest.singleOrNull() ?: throw CommandBadArgs("用法: screen timeout <sec|off>")
        val ms = if (arg == "off") 0L else {
            val sec = arg.toLongOrNull() ?: throw CommandBadArgs("需要秒数或 off: $arg")
            if (sec !in 0..86_400) throw CommandBadArgs("秒数范围是 0..86400")
            sec * 1000L
        }
        if (!backend.applyMs(ms)) {
            return CommandReply.failed(
                "无法写入系统熄屏时间：缺少 WRITE_SETTINGS；先 ${backend.grantCommand()}"
            )
        }
        return CommandReply.ok(if (ms == 0L) "screen_off=off" else "screen_off=${ms / 1000}s")
    }
}
