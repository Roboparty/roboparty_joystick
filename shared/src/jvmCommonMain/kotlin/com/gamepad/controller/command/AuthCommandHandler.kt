// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.command

data class AuthCommandSnapshot(
    val appKeyId: String,
    val bindingCount: Int,
    val activeBinding: String?
)

interface AuthCommandBackend {
    fun snapshot(): AuthCommandSnapshot
    fun clearKey()
}

object AuthStatusFormatter {
    fun format(snapshot: AuthCommandSnapshot): String =
        "app_key_id=${snapshot.appKeyId.ifBlank { "none" }} " +
            "bindings=${snapshot.bindingCount} " +
            "active=${snapshot.activeBinding?.takeIf { it.isNotBlank() } ?: "none"}"
}

/**
 * 旧授权与绑定设置页的隐藏广播命令（与既有 `pair` 命令共用同一 KeyStore/绑定存储）。
 *
 * `auth clear-key` 对应旧页面“清除 App 配对密钥”：只清本机密钥，不删除绑定记录，
 * 也不吊销机器人端信任记录（需用 pair revoke 另行处理）。
 */
class AuthCommandHandler(
    private val backend: AuthCommandBackend
) {
    fun specs(): List<CommandSpec> = listOf(
        CommandSpec(
            listOf("auth", "status"),
            "auth status",
            "本机 App 密钥与机器人绑定概况",
            acceptsArgs = false
        ) { status() },
        CommandSpec(
            listOf("auth", "clear-key"),
            "auth clear-key",
            "清除本机 App 配对密钥（绑定记录保留但后续认证会失败）",
            acceptsArgs = false
        ) { clearKey() }
    )

    private fun status(): CommandReply =
        CommandReply.ok(AuthStatusFormatter.format(backend.snapshot()))

    private fun clearKey(): CommandReply {
        backend.clearKey()
        val next = backend.snapshot()
        return CommandReply.ok(
            "cleared=1 app_key_id=none bindings=${next.bindingCount} " +
                "note=server_trust_records_unchanged; use pair revoke"
        )
    }
}
