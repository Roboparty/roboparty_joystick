// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.command

/**
 * 没有转义：配对 URI 里的 `&` / `?` 由 shell 侧的引号负责，这里只认成对引号。
 */
object Argv {

    fun split(line: String): List<String> {
        val out = mutableListOf<String>()
        val current = StringBuilder()
        var quote: Char? = null
        var started = false
        for (c in line) {
            when {
                quote != null -> if (c == quote) quote = null else current.append(c)
                c == '"' || c == '\'' -> {
                    quote = c
                    started = true
                }
                c.isWhitespace() -> if (started) {
                    out += current.toString()
                    current.setLength(0)
                    started = false
                }
                else -> {
                    current.append(c)
                    started = true
                }
            }
        }
        if (started) out += current.toString()
        return out
    }
}
