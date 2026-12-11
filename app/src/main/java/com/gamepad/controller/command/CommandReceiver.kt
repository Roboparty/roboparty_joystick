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
        val reply = if (!BuildConfig.DEBUG) {
            CommandReply.notExposed("release 构建不开放命令入口；v1 只对 .debug 包生效")
        } else {
            executor.dispatch(line)
        }
        setResultCode(reply.code)
        resultData = reply.resultData()
        // 整条命令里有配对 URI（一次性码 / pin），只记第一个词。
        Log.i(TAG, "cmd=${line.substringBefore(' ').ifBlank { "<none>" }} code=${reply.code}")
    }

    companion object {
        const val EXTRA_CMD = "cmd"
        private const val TAG = "CommandReceiver"
    }
}
