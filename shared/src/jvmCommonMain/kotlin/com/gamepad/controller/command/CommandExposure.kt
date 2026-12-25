// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.command

/**
 * adb 广播命令暴露策略：与既有 CommandReceiver 约定一致，仅 debug 构建开放。
 *
 * perf 与 debug 同包名但不可调试，BuildConfig.DEBUG=false；CommandReceiver 和
 * CommandExecutor 都会在非 debug 构建统一返回 NOT_EXPOSED（code=4），
 * 包括 loadtest/diag/ota/voice 等全部命令，避免“只对 loadtest 特别过滤”的分叉。
 */
object CommandExposure {
    const val NOT_EXPOSED_MESSAGE =
        "仅 debug 构建开放 adb 命令入口；perf/release 构建不开放（NOT_EXPOSED）"

    fun isExposed(debugBuild: Boolean): Boolean = debugBuild

    fun rejection(): CommandReply = CommandReply.notExposed(NOT_EXPOSED_MESSAGE)
}
