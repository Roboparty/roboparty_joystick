// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.command

/** 旧语音设置页的配置项快照（当前 App 无语音服务接入，仅保存本机配置）。 */
data class VoiceSettingsSnapshot(
    val disabled: Boolean = false,
    val language: String = "zh",
    val timbre: String = "default_female",
    val listenSeconds: Int = 5
)

interface VoiceCommandBackend {
    fun snapshot(): VoiceSettingsSnapshot
    fun setDisabled(disabled: Boolean)
    fun setLanguage(language: String)
    fun setTimbre(timbre: String)
    fun setListenSeconds(seconds: Int)
}

object VoiceStatusFormatter {
    fun format(snapshot: VoiceSettingsSnapshot): String =
        "disabled=${if (snapshot.disabled) 1 else 0} " +
            "language=${snapshot.language} " +
            "timbre=${snapshot.timbre} " +
            "listen_seconds=${snapshot.listenSeconds}"
}

/**
 * 旧语音设置页的隐藏广播命令。
 *
 * 旧页面本来只有“禁用语音交互/交互语言/播报音色/聆听时长”配置项、没有语音服务
 * 协议实现；这里保留这些配置项的查询和修改并持久化，不伪称已下发到机器人。
 */
class VoiceCommandHandler(
    private val backend: VoiceCommandBackend
) {
    companion object {
        private const val USAGE =
            "用法: voice set disabled <on|off>|language <zh|en>|" +
                "timbre <default_female|default_male>|listen <1..60>"
    }

    fun specs(): List<CommandSpec> = listOf(
        CommandSpec(
            listOf("voice", "status"),
            "voice status",
            "语音设置项状态（旧设置页配置项）",
            acceptsArgs = false
        ) { status() },
        CommandSpec(
            listOf("voice", "set"),
            "voice set <key> <value>",
            "修改语音设置项（disabled/language/timbre/listen）"
        ) { set(it) }
    )

    private fun status(): CommandReply =
        CommandReply.ok(VoiceStatusFormatter.format(backend.snapshot()))

    private fun set(rest: List<String>): CommandReply {
        if (rest.size != 2) throw CommandBadArgs(USAGE)
        val (key, rawValue) = rest
        val value = rawValue.trim()
        when (key) {
            "disabled" -> {
                val disabled = when (value.lowercase()) {
                    "on", "1", "true" -> true
                    "off", "0", "false" -> false
                    else -> throw CommandBadArgs("voice set disabled 需要 on 或 off: $rawValue")
                }
                backend.setDisabled(disabled)
            }
            "language" -> {
                val language = value.lowercase()
                if (language !in setOf("zh", "en")) {
                    throw CommandBadArgs("voice set language 只支持 zh 或 en: $rawValue")
                }
                backend.setLanguage(language)
            }
            "timbre" -> {
                val timbre = value.lowercase()
                if (timbre !in setOf("default_female", "default_male")) {
                    throw CommandBadArgs(
                        "voice set timbre 只支持 default_female 或 default_male: $rawValue"
                    )
                }
                backend.setTimbre(timbre)
            }
            "listen" -> {
                val seconds = value.toIntOrNull()
                    ?: throw CommandBadArgs("voice set listen 需要整数秒: $rawValue")
                if (seconds !in 1..60) {
                    throw CommandBadArgs("voice set listen 范围是 1..60: $rawValue")
                }
                backend.setListenSeconds(seconds)
            }
            else -> throw CommandBadArgs("未知语音设置项 $key；$USAGE")
        }
        return CommandReply.ok(VoiceStatusFormatter.format(backend.snapshot()))
    }
}
