// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.auth

/**
 * 灯色序列配对的纯逻辑辅助（与 Compose/Android 解耦，便于 JVM 单测）。
 *
 * 机器人一次显示 4 次红/黄/蓝/绿（允许相邻相同，间隔灭灯区分），用户按顺序
 * 点选 4 次后提交。这里只负责颜色名称规范化、按序追加/撤销和标签展示。
 */
object PairingColors {
    const val RED = "red"
    const val YELLOW = "yellow"
    const val BLUE = "blue"
    const val GREEN = "green"
    const val ROUNDS = 4

    val ORDER: List<String> = listOf(RED, YELLOW, BLUE, GREEN)

    fun normalize(raw: String): String? =
        raw.trim().lowercase().takeIf { it in ORDER }

    fun label(color: String): String = when (color) {
        RED -> "红"
        YELLOW -> "黄"
        BLUE -> "蓝"
        GREEN -> "绿"
        else -> color
    }

    fun normalizeSequence(colors: List<String>): List<String>? {
        if (colors.size != ROUNDS) return null
        val normalized = colors.map { normalize(it) ?: return null }
        return normalized
    }

    /**
     * 解析广播命令里的颜色序列参数。
     *
     * 支持三种写法：
     * - 4 个英文全名 token：`red yellow blue green`（大小写不敏感）
     * - 4 个分开的首字母：`r y b g`（大小写不敏感）
     * - 单个 4 字母缩写：`RYBG`（大小写不敏感）
     *
     * 必须恰好 4 个合法颜色，其他组合返回 null。
     */
    fun parseSequence(tokens: List<String>): List<String>? {
        if (tokens.size == 1) {
            val compact = tokens[0].trim().lowercase()
            if (compact.length != ROUNDS) return null
            return compact.map { colorForInitial(it) ?: return null }
        }
        if (tokens.size != ROUNDS) return null
        val normalized = tokens.map { it.trim().lowercase() }
        if (normalized.all { it in ORDER }) return normalized
        if (normalized.all { it.length == 1 }) {
            return normalized.map { colorForInitial(it[0]) ?: return null }
        }
        return null
    }

    private fun colorForInitial(ch: Char): String? = when (ch) {
        'r' -> RED
        'y' -> YELLOW
        'b' -> BLUE
        'g' -> GREEN
        else -> null
    }

    fun append(current: List<String>, color: String, rounds: Int = ROUNDS): List<String>? {
        val normalized = normalize(color) ?: return null
        if (current.size >= rounds) return null
        return current + normalized
    }

    fun undo(current: List<String>): List<String> = current.dropLast(1)

    fun summary(colors: List<String>, rounds: Int = ROUNDS): String {
        val slots = (0 until rounds).map { index ->
            val color = colors.getOrNull(index)
            if (color == null) "第${index + 1}次: _"
            else "第${index + 1}次: ${label(color)}"
        }
        return slots.joinToString("  ")
    }
}
