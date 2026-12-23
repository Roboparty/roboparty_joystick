// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.command

/** SSID / WPA 密码参数校验：`wifi ...` 与 `discover ...` 命令共用，避免两套规则分叉。 */
object WifiInputRules {

    fun requireValidSsid(ssid: String): String {
        if (ssid.isBlank()) throw CommandBadArgs("SSID 不能为空或全空白")
        if (ssid.any { it.code < 0x20 || it.code == 0x7f }) {
            throw CommandBadArgs("SSID 不能包含控制字符")
        }
        val bytes = ssid.toByteArray(Charsets.UTF_8).size
        if (bytes > 32) throw CommandBadArgs("SSID 最长 32 字节（当前 ${bytes} 字节）")
        return ssid
    }

    fun requireValidPassword(password: String): String {
        if (password.isEmpty()) {
            throw CommandBadArgs("密码不能为空（开放网络请省略 --password）")
        }
        if (password.any { it.code < 0x20 || it.code == 0x7f }) {
            throw CommandBadArgs("密码不能包含控制字符")
        }
        if (password.length !in 8..63) {
            throw CommandBadArgs("WPA 密码长度需为 8..63 个字符")
        }
        return password
    }
}
