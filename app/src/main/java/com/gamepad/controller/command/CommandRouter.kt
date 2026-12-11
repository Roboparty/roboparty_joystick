// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.command

import android.util.Log

/** `help` 由这张表生成，不再另维护文档表。 */
data class CommandSpec(
    val path: List<String>,
    val usage: String,
    val summary: String,
    /** 无参数命令收到多余 token 直接报错，不静默忽略。 */
    val acceptsArgs: Boolean = true,
    val handler: (List<String>) -> CommandReply
)

/**
 * 命令路由：按最长路径匹配，`help` / `-h` / `--help` 任意位置都回到帮助。
 */
class CommandRouter(
    private val entry: String,
    private val specs: List<CommandSpec>
) {

    private companion object {
        const val TAG = "CommandRouter"
    }

    fun dispatch(tokens: List<String>): CommandReply {
        if (tokens.isEmpty()) return help(emptyList())
        val helpAt = tokens.indexOfFirst { it == "-h" || it == "--help" }
        if (helpAt >= 0) return help(tokens.take(helpAt))
        if (tokens.last() == "help") return help(tokens.dropLast(1))

        val spec = specs
            .filter { tokens.size >= it.path.size && tokens.subList(0, it.path.size) == it.path }
            .maxByOrNull { it.path.size }
            ?: return CommandReply.unknown(
                "unknown command: ${tokens.joinToString(" ")}; try: help"
            )

        val rest = tokens.drop(spec.path.size)
        if (!spec.acceptsArgs && rest.isNotEmpty()) {
            return CommandReply.badArgs("${spec.path.joinToString(" ")} 不接受参数: ${rest.joinToString(" ")}")
        }
        return try {
            spec.handler(rest)
        } catch (e: CommandBadArgs) {
            CommandReply.badArgs(e.message ?: "bad args")
        } catch (e: CommandNotReady) {
            CommandReply.notReady(e.message ?: "not ready")
        } catch (e: Exception) {
            Log.e(TAG, "command failed: ${tokens.joinToString(" ")}", e)
            CommandReply.failed("internal error: ${e.message}")
        }
    }

    fun help(prefix: List<String>): CommandReply {
        val visible = specs.filter { it.path.take(prefix.size) == prefix }
        if (visible.isEmpty()) return CommandReply.unknown("unknown command: ${prefix.joinToString(" ")}")

        val body = buildString {
            append("entry: ").append(entry).append('\n')
            visible.sortedBy { it.path.joinToString(" ") }.forEach { spec ->
                append('\n').append(spec.usage.padEnd(34)).append(spec.summary)
            }
        }
        return CommandReply.ok(body)
    }
}
