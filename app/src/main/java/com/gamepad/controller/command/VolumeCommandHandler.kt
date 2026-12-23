// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.command

data class VolumeSnapshot(val current: Int, val max: Int)

interface VolumeCommandBackend {
    fun snapshot(): VolumeSnapshot
    fun setVolume(level: Int)
}

object VolumeStatusFormatter {
    fun format(snapshot: VolumeSnapshot): String =
        "stream=music volume=${snapshot.current} max=${snapshot.max}"
}

/** 旧音量设置页的隐藏广播命令，复用系统媒体音量（AudioManager STREAM_MUSIC）。 */
class VolumeCommandHandler(
    private val backend: VolumeCommandBackend
) {
    fun specs(): List<CommandSpec> = listOf(
        CommandSpec(
            listOf("volume", "status"),
            "volume status",
            "当前系统媒体音量/最大值",
            acceptsArgs = false
        ) { status() },
        CommandSpec(
            listOf("volume", "set"),
            "volume set <0..max>",
            "设置系统媒体音量"
        ) { set(it) },
        CommandSpec(
            listOf("volume", "up"),
            "volume up [steps]",
            "调高系统媒体音量（默认 1 档，自动夹到最大值）"
        ) { adjust(it, upward = true) },
        CommandSpec(
            listOf("volume", "down"),
            "volume down [steps]",
            "调低系统媒体音量（默认 1 档，自动夹到 0）"
        ) { adjust(it, upward = false) }
    )

    private fun status(): CommandReply =
        CommandReply.ok(VolumeStatusFormatter.format(backend.snapshot()))

    private fun set(rest: List<String>): CommandReply {
        val raw = rest.singleOrNull() ?: throw CommandBadArgs("用法: volume set <0..max>")
        val level = raw.trim().toIntOrNull()
            ?: throw CommandBadArgs("volume set 需要整数音量: $raw")
        val snapshot = backend.snapshot()
        if (level !in 0..snapshot.max) {
            throw CommandBadArgs("volume set 范围是 0..${snapshot.max}: $raw")
        }
        backend.setVolume(level)
        return CommandReply.ok(VolumeStatusFormatter.format(backend.snapshot()))
    }

    private fun adjust(rest: List<String>, upward: Boolean): CommandReply {
        if (rest.size > 1) throw CommandBadArgs("用法: volume ${if (upward) "up" else "down"} [steps]")
        val raw = rest.singleOrNull()
        val steps = if (raw == null) 1 else {
            raw.trim().toIntOrNull() ?: throw CommandBadArgs("音量步数需要正整数: $raw")
        }
        if (steps !in 1..100) throw CommandBadArgs("音量步数范围是 1..100: $raw")
        val snapshot = backend.snapshot()
        val target = if (upward) {
            (snapshot.current + steps).coerceAtMost(snapshot.max)
        } else {
            (snapshot.current - steps).coerceAtLeast(0)
        }
        backend.setVolume(target)
        return CommandReply.ok(VolumeStatusFormatter.format(backend.snapshot()))
    }
}
