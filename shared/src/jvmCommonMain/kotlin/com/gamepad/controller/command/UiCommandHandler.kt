// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.command

import com.gamepad.controller.presentation.ui.UiActionNode
import com.gamepad.controller.presentation.ui.UiActionResult

/** `ui nodes/click/input` 的界面动作后端；由正在运行的界面会话提供。 */
interface UiActionCommandBackend {
    /** 返回当前注册且可见的节点；界面未运行时应抛 [CommandNotReady]。 */
    fun nodes(prefix: String?): List<UiActionNode>

    fun click(id: String): UiActionResult

    fun input(id: String, text: String): UiActionResult
}

/**
 * 调试/自动化 UI 语义命令 `ui nodes [prefix]` / `ui click <id>` / `ui input <id> --text <value>`。
 *
 * 与 Android adb 广播、桌面 `ctl --window` 共用同一实现；动作在 UI 主线程由平台会话执行。
 * 不绘制 ID、不改布局，仍受现有 debug/CommandExposure 与桌面本机回环门禁约束。
 */
class UiCommandHandler(
    private val backend: UiActionCommandBackend
) {

    fun specs(): List<CommandSpec> = listOf(
        CommandSpec(
            listOf("ui", "nodes"),
            "ui nodes [prefix]",
            "列出当前可见 UI 动作节点（id / enabled / text，支持前缀过滤）"
        ) { nodes(it) },
        CommandSpec(
            listOf("ui", "click"),
            "ui click <id>",
            "按稳定 ID 触发真实 UI 回调（不存在/禁用明确报错）"
        ) { click(it) },
        CommandSpec(
            listOf("ui", "input"),
            "ui input <id> --text <value>",
            "给已注册文本输入控件写入真实 onValueChange"
        ) { input(it) }
    )

    private fun nodes(rest: List<String>): CommandReply {
        val args = CmdArgs.parse(rest, emptySet())
        if (args.positional.size > 1) {
            throw CommandBadArgs("用法: ui nodes [prefix]")
        }
        val prefix = args.positional.singleOrNull()?.trim()?.takeIf { it.isNotEmpty() }
        val nodes = backend.nodes(prefix)
        if (nodes.isEmpty()) return CommandReply.ok("nodes=0")
        val body = buildString {
            append("nodes=").append(nodes.size)
            nodes.forEach { node ->
                append('\n')
                append("id=").append(node.id)
                append(" enabled=").append(if (node.enabled) 1 else 0)
                append(" text=").append(formatText(node.text))
            }
        }
        return CommandReply.ok(body)
    }

    private fun click(rest: List<String>): CommandReply {
        val id = rest.singleOrNull()?.trim()?.takeIf { it.isNotEmpty() }
            ?: throw CommandBadArgs("用法: ui click <id>")
        return when (val result = backend.click(id)) {
            is UiActionResult.Ok -> CommandReply.ok("clicked id=${result.id}")
            is UiActionResult.NotFound -> CommandReply.notReady(
                "reason=node_not_found id=${result.id} hint=" + notFoundHint(result.suggestions)
            )
            is UiActionResult.Disabled -> CommandReply.notReady(
                "reason=node_disabled id=${result.id} text=${formatText(result.text)}"
            )
            is UiActionResult.NotInput -> CommandReply.notReady(
                "reason=node_not_input id=${result.id}"
            )
            is UiActionResult.Failed -> CommandReply.failed(
                "reason=action_failed id=${result.id} error=${formatText(result.message)}"
            )
        }
    }

    private fun input(rest: List<String>): CommandReply {
        val args = CmdArgs.parse(rest, setOf("text"))
        if (args.positional.size != 1) {
            throw CommandBadArgs("用法: ui input <id> --text <value>")
        }
        val id = args.positional.single().trim()
        if (id.isEmpty()) throw CommandBadArgs("用法: ui input <id> --text <value>")
        val text = args.flag("text")
            ?: throw CommandBadArgs("用法: ui input <id> --text <value>")
        return when (val result = backend.input(id, text)) {
            is UiActionResult.Ok -> CommandReply.ok("input id=${result.id}")
            is UiActionResult.NotFound -> CommandReply.notReady(
                "reason=node_not_found id=${result.id} hint=" + notFoundHint(result.suggestions)
            )
            is UiActionResult.Disabled -> CommandReply.notReady(
                "reason=node_disabled id=${result.id} text=${formatText(result.text)}"
            )
            is UiActionResult.NotInput -> CommandReply.notReady(
                "reason=node_not_input id=${result.id}"
            )
            is UiActionResult.Failed -> CommandReply.failed(
                "reason=input_failed id=${result.id} error=${formatText(result.message)}"
            )
        }
    }

    private fun notFoundHint(suggestions: List<String>): String =
        if (suggestions.isEmpty()) "use_ui_nodes" else "similar:" + suggestions.joinToString(",")

    /** 受控摘要：转义换行/制表/反斜杠，去掉控制字符并截断，避免命令输出被巨量文本撑爆。 */
    private fun formatText(raw: String): String {
        val builder = StringBuilder()
        var truncated = false
        for (ch in raw) {
            if (builder.length >= MAX_TEXT_LENGTH) {
                truncated = true
                break
            }
            when (ch) {
                '\\' -> builder.append("\\\\")
                '\n' -> builder.append("\\n")
                '\r' -> builder.append("\\r")
                '\t' -> builder.append("\\t")
                else -> if (ch.code < 0x20 || ch.code == 0x7F) {
                    builder.append(' ')
                } else {
                    builder.append(ch)
                }
            }
        }
        return if (truncated) {
            builder.substring(0, MAX_TEXT_LENGTH - 3) + "..."
        } else {
            builder.toString()
        }
    }

    private companion object {
        const val MAX_TEXT_LENGTH = 120
    }
}
