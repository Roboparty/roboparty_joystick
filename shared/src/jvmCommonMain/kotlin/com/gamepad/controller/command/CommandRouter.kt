// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.command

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
    private val specs: List<CommandSpec>,
    private val logger: CommandLogger = CommandLogger.NONE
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
                "unknown command: ${redactSecrets(tokens)}; try: help"
            )

        val rest = tokens.drop(spec.path.size)
        if (!spec.acceptsArgs && rest.isNotEmpty()) {
            return CommandReply.badArgs(
                "${spec.path.joinToString(" ")} 不接受参数: ${redactSecrets(rest)}"
            )
        }
        return try {
            spec.handler(rest)
        } catch (e: CommandBadArgs) {
            CommandReply.badArgs(redactSecretText(e.message ?: "bad args", tokens))
        } catch (e: CommandNotReady) {
            CommandReply.notReady(redactSecretText(e.message ?: "not ready", tokens))
        } catch (e: Exception) {
            logger.error(
                TAG,
                "command failed: ${redactSecrets(tokens)}: " +
                    redactSecretText(e.message.orEmpty(), tokens),
                e
            )
            CommandReply.failed("internal error: ${redactSecretText(e.message.orEmpty(), tokens)}")
        }
    }

    /** 日志/错误里去掉 `--password` 等敏感选项的值，绝不回显密码。 */
    private fun redactSecrets(tokens: List<String>): String {
        val out = mutableListOf<String>()
        var i = 0
        while (i < tokens.size) {
            val token = tokens[i]
            when {
                token == "--password" -> {
                    out += token
                    out += if (i + 1 < tokens.size) "***" else ""
                    i += 2
                }
                token.startsWith("--password=") -> {
                    out += "--password=***"
                    i++
                }
                else -> {
                    out += token
                    i++
                }
            }
        }
        return out.joinToString(" ")
    }

    private fun redactSecretText(text: String, tokens: List<String>): String {
        var out = text
        var i = 0
        while (i < tokens.size) {
            val token = tokens[i]
            if (token == "--password" && i + 1 < tokens.size) {
                val value = tokens[i + 1]
                if (value.isNotEmpty()) out = out.replace(value, "***")
                i += 2
            } else if (token.startsWith("--password=")) {
                val value = token.substringAfter('=')
                if (value.isNotEmpty()) out = out.replace(value, "***")
                i++
            } else {
                i++
            }
        }
        return out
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
