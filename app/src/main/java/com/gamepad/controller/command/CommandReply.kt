// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.command

/**
 * 命令的返回值。ordered broadcast 的 `resultCode` 用 [code]，
 * `resultData` 用 [resultData]，脚本只看这两样。
 */
data class CommandReply(val code: Int, val body: String) {

    fun resultData(): String =
        (if (code == OK) "ok " else "err code=$code ") + body

    companion object {
        const val OK = 0
        const val BAD_ARGS = 1
        const val UNKNOWN_CMD = 2
        const val NOT_READY = 3
        const val NOT_EXPOSED = 4
        const val BUSY = 5

        /** 命令本身没错，执行失败了（配对被拒、内部异常）。 */
        const val FAILED = 6

        fun ok(body: String) = CommandReply(OK, body)
        fun badArgs(body: String) = CommandReply(BAD_ARGS, body)
        fun unknown(body: String) = CommandReply(UNKNOWN_CMD, body)
        fun notReady(body: String) = CommandReply(NOT_READY, body)
        fun notExposed(body: String) = CommandReply(NOT_EXPOSED, body)
        fun busy(body: String) = CommandReply(BUSY, body)
        fun failed(body: String) = CommandReply(FAILED, body)
    }
}

/** 参数不合法；由路由器转成 `err code=1`。 */
class CommandBadArgs(message: String) : Exception(message)

/** 命令本身没问题，但当前进程状态做不了；由路由器转成 `err code=3`。 */
class CommandNotReady(message: String) : Exception(message)
