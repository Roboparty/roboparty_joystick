// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.command

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.gamepad.controller.BuildConfig
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * adb 命令入口：显式组件（只能 `-n` 指定），靠 ordered broadcast 的
 * resultCode/resultData 把结果交回脚本。
 */
@AndroidEntryPoint
class CommandReceiver : BroadcastReceiver() {

    @Inject
    lateinit var executor: CommandExecutor

    override fun onReceive(context: Context, intent: Intent) {
        val line = intent.getStringExtra(EXTRA_CMD).orEmpty()
        if (!BuildConfig.DEBUG) {
            deliver(
                CommandReply.notExposed("release 构建不开放命令入口；v1 只对 .debug 包生效"),
                line
            )
            return
        }
        if (isSlowCommand(line)) {
            val pending = goAsync()
            executor.dispatchAsync(line) { reply ->
                pending.setResultCode(reply.code)
                pending.setResultData(reply.resultData())
                pending.finish()
                logCommand(line, reply.code)
            }
            return
        }
        deliver(executor.dispatch(line), line)
    }

    private fun deliver(reply: CommandReply, line: String) {
        setResultCode(reply.code)
        resultData = reply.resultData()
        logCommand(line, reply.code)
    }

    private fun logCommand(line: String, code: Int) {
        // 整条命令里可能有配对码/WiFi 密码等敏感参数，只记第一个词。
        Log.i(TAG, "cmd=${line.substringBefore(' ').ifBlank { "<none>" }} code=$code")
    }

    private fun isSlowCommand(line: String): Boolean {
        val tokens = Argv.split(line)
        return tokens.size >= 2 && tokens[0] == "wifi" &&
            (tokens[1] == "connect" || tokens[1] == "scan")
    }

    companion object {
        const val EXTRA_CMD = "cmd"
        private const val TAG = "CommandReceiver"
    }
}
