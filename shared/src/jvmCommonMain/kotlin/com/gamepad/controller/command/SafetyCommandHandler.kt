// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.command

import com.gamepad.controller.data.model.enums.ConnectionStatus
import com.gamepad.controller.data.network.WifiStatusFormatter
import com.gamepad.controller.domain.model.RobotBodyState
import com.gamepad.controller.domain.model.SAFETY_NOTICE_VERSION
import com.gamepad.controller.domain.model.SafetyCancelDecision
import com.gamepad.controller.domain.model.SafetyCancelInput
import com.gamepad.controller.domain.model.SafetyNoticePolicy
import java.util.Locale

/** `safety status` 的真实快照：确认记忆、弹窗状态与取消资格。 */
data class SafetyCommandSnapshot(
    val version: String = SAFETY_NOTICE_VERSION,
    val robotId: String,
    val robotName: String,
    val acknowledged: Boolean,
    val modalVisible: Boolean,
    val checkedCount: Int,
    val canConfirm: Boolean,
    val focus: Int,
    val connected: Boolean,
    val bodyState: RobotBodyState,
    val busy: Boolean,
    val protectFailed: Boolean
) {
    val cancelDecision: SafetyCancelDecision
        get() = SafetyNoticePolicy.cancelDecision(
            SafetyCancelInput(
                connected = connected,
                bodyState = bodyState,
                busy = busy,
                protectFailed = protectFailed
            )
        )
}

interface SafetyCommandBackend {
    fun snapshot(): SafetyCommandSnapshot?
    fun resetAcknowledgements(): CommandReply
}

object SafetyStatusFormatter {
    fun format(snapshot: SafetyCommandSnapshot): String = buildString {
        append("version=").append(snapshot.version)
        append(" robot_id=").append(WifiStatusFormatter.quote(snapshot.robotId))
        append(" robot_name=").append(WifiStatusFormatter.quote(snapshot.robotName))
        append(" acknowledged=").append(if (snapshot.acknowledged) 1 else 0)
        append(" modal_visible=").append(if (snapshot.modalVisible) 1 else 0)
        append(" checked=").append(snapshot.checkedCount)
        append(" can_confirm=").append(if (snapshot.canConfirm) 1 else 0)
        append(" focus=").append(snapshot.focus)
        append(" connected=").append(if (snapshot.connected) 1 else 0)
        append(" body=").append(snapshot.bodyState.name.lowercase(Locale.ROOT))
        append(" cancel=").append(
            when (snapshot.cancelDecision) {
                SafetyCancelDecision.AllowReturnConfirm -> "allow_return_confirm"
                SafetyCancelDecision.BlockDisconnected -> "block_disconnected"
                SafetyCancelDecision.BlockWaitConfirm -> "block_wait_confirm"
                SafetyCancelDecision.BlockNotDisabled -> "block_not_disabled"
                SafetyCancelDecision.BlockProtectFailed -> "block_protect_failed"
            }
        )
    }
}

/** `safety` 广播命令：与界面共用同一安全须知状态与持久化记忆（仅 debug 构建开放）。 */
class SafetyCommandHandler(
    private val backend: SafetyCommandBackend
) {
    fun specs(): List<CommandSpec> = listOf(
        CommandSpec(
            listOf("safety", "status"),
            "safety status",
            "首次安全须知确认记忆/弹窗/取消资格（与界面同实现）",
            acceptsArgs = false
        ) { status() },
        CommandSpec(
            listOf("safety", "reset"),
            "safety reset",
            "清除本机全部机器人的安全须知确认记录（保留密码与配对）",
            acceptsArgs = false
        ) { backend.resetAcknowledgements() }
    )

    private fun status(): CommandReply {
        val snapshot = backend.snapshot()
            ?: throw CommandNotReady("App 未运行；safety 状态与界面共享，先启动 App")
        return CommandReply.ok(SafetyStatusFormatter.format(snapshot))
    }
}
