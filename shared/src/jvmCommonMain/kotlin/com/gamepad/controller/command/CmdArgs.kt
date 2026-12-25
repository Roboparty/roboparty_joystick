// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.command

/**
 * 极小的参数解析：位置参数 + `--key value` / `--key=value`。
 *
 * 不认识的选项直接失败，不静默忽略——脚本敲错名字比敲错值更难发现。
 * 选项值允许以单个 `-` 开头（负数），但以 `--` 开头且是已知选项名时视为漏值。
 */
class CmdArgs private constructor(
    val positional: List<String>,
    private val flags: Map<String, String>
) {

    fun flag(name: String): String? = flags[name]

    fun intFlag(name: String): Int? = flags[name]?.let {
        it.toIntOrNull() ?: throw CommandBadArgs("--$name 需要整数: $it")
    }

    fun floatFlag(name: String): Float? = flags[name]?.let {
        it.toFloatOrNull() ?: throw CommandBadArgs("--$name 需要数字: $it")
    }

    companion object {

        fun parse(tokens: List<String>, known: Set<String>): CmdArgs {
            val positional = mutableListOf<String>()
            val flags = mutableMapOf<String, String>()
            var i = 0
            while (i < tokens.size) {
                val token = tokens[i]
                if (!token.startsWith("--") || token.length <= 2) {
                    positional += token
                    i++
                    continue
                }
                val eq = token.indexOf('=')
                val name = if (eq > 2) token.substring(2, eq) else token.substring(2)
                if (name !in known) throw CommandBadArgs("未知选项 --$name")
                if (eq > 2) {
                    flags[name] = token.substring(eq + 1)
                    i++
                    continue
                }
                val value = tokens.getOrNull(i + 1)
                    ?: throw CommandBadArgs("--$name 缺少值")
                if (value.startsWith("--") && value.substring(2).substringBefore('=') in known) {
                    throw CommandBadArgs("--$name 缺少值")
                }
                flags[name] = value
                i += 2
            }
            return CmdArgs(positional, flags)
        }
    }
}
