// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.command

/** 共享命令核心的日志出口：Android 写 Logcat，桌面写平台日志/标准输出，测试默认静默。 */
interface CommandLogger {
    fun info(tag: String, message: String)
    fun error(tag: String, message: String, throwable: Throwable? = null)

    companion object {
        val NONE: CommandLogger = object : CommandLogger {
            override fun info(tag: String, message: String) = Unit
            override fun error(tag: String, message: String, throwable: Throwable?) = Unit
        }
    }
}
