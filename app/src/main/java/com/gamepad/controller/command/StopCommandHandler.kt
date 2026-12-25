// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.command

import com.gamepad.controller.data.network.WifiStatusFormatter
import com.gamepad.controller.domain.model.EndControlState
import com.gamepad.controller.domain.model.LeaseState
import com.gamepad.controller.domain.model.ProtectionState
import com.gamepad.controller.domain.model.RobotBodyState
import com.gamepad.controller.domain.model.StopFeedbackState
import com.gamepad.controller.domain.model.StopStage
import java.util.Locale

/** `stop status` 的真实快照：与界面共享同一停止/保护/结束控制状态。 */
data class StopCommandSnapshot(
    val connected: Boolean,
    val leaseState: LeaseState,
    val bodyState: RobotBodyState,
    val stop: StopFeedbackState,
    val endControl: EndControlState,
    val protectionState: ProtectionState,
    val protectFailed: Boolean,
    val stateUnknown: Boolean,
    val resyncPending: Boolean,
    val foreground: Boolean,
    val requiresRecenter: Boolean,
    val serverStopLatched: Boolean = false
)

object StopStatusFormatter {
    fun format(snapshot: StopCommandSnapshot): String = buildString {
        val stop = snapshot.stop
        append("connected=").append(if (snapshot.connected) 1 else 0)
        append(" lease=").append(snapshot.leaseState.name.lowercase(Locale.ROOT))
        append(" body=").append(snapshot.bodyState.name.lowercase(Locale.ROOT))
        append(" stop_stage=").append(stop.stage.name.lowercase(Locale.ROOT))
        append(" stop_mode=").append(
            when {
                stop.stage == StopStage.CONFIRMED -> "confirmed"
                !snapshot.connected || stop.unreachable -> "unreachable"
                stop.stage == StopStage.REQUEST_SENT -> "request_sent"
                stop.stage == StopStage.RECEIVED -> "received"
                stop.stage == StopStage.UNCONFIRMED -> "unconfirmed"
                else -> "none"
            }
        )
        append(" request_id=").append(WifiStatusFormatter.quote(stop.requestId ?: "none"))
        append(" stopped_locked=").append(
            if (stop.stoppedLocked || snapshot.serverStopLatched) 1 else 0
        )
        append(" server_stop_latched=").append(if (snapshot.serverStopLatched) 1 else 0)
        append(" stop_unconfirmed=").append(if (stop.stage == StopStage.UNCONFIRMED) 1 else 0)
        append(" stop_unreachable=").append(
            if (stop.stage != StopStage.CONFIRMED &&
                (!snapshot.connected || stop.unreachable)) 1 else 0
        )
        append(" connection_interrupted=").append(
            if (!snapshot.connected || stop.unreachable) 1 else 0
        )
        append(" protection=").append(snapshot.protectionState.name.lowercase(Locale.ROOT))
        append(" protect_failed=").append(if (snapshot.protectFailed) 1 else 0)
        append(" state_unknown=").append(if (snapshot.stateUnknown) 1 else 0)
        append(" resync_pending=").append(if (snapshot.resyncPending) 1 else 0)
        append(" foreground=").append(if (snapshot.foreground) 1 else 0)
        append(" requires_recenter=").append(if (snapshot.requiresRecenter) 1 else 0)
        append(" end_step=").append(snapshot.endControl.step.name.lowercase(Locale.ROOT))
        append(" end_active=").append(if (snapshot.endControl.active) 1 else 0)
        append(" end_block_reason=").append(
            WifiStatusFormatter.quote(snapshot.endControl.blockReason ?: "none")
        )
    }
}

interface StopCommandBackend {
    fun snapshot(): StopCommandSnapshot?
    fun requestStop(): CommandReply
    fun resync(): CommandReply
    fun clearStop(): CommandReply
    fun endControl(): CommandReply
    fun confirmHoist(): CommandReply
    fun abHold(holdMs: Long): CommandReply
}

/** `stop` 广播命令（仅 debug 构建开放）：与界面共用停止/保护/结束控制同一套状态机。 */
class StopCommandHandler(
    private val backend: StopCommandBackend
) {
    fun specs(): List<CommandSpec> = listOf(
        CommandSpec(
            listOf("stop", "status"),
            "stop status",
            "停止四阶段/报错保护/结束控制/同步状态（与界面同实现）",
            acceptsArgs = false
        ) { status() },
        CommandSpec(
            listOf("stop", "request"),
            "stop request",
            "发送软件停止请求（与停止按钮同实现）",
            acceptsArgs = false
        ) { backend.requestStop() },
        CommandSpec(
            listOf("stop", "resync"),
            "stop resync",
            "请求重新同步机器人真实状态（不清除未知/保护标志）",
            acceptsArgs = false
        ) { backend.resync() },
        CommandSpec(
            listOf("stop", "clear"),
            "stop clear",
            "解除服务端停止锁存（与解除停止同实现）",
            acceptsArgs = false
        ) { backend.clearStop() },
        CommandSpec(
            listOf("stop", "end"),
            "stop end",
            "结束控制：停止确认（或已失能）后直接进 T-23，不再弹吊绳/失能确认（与界面同实现）",
            acceptsArgs = false
        ) { backend.endControl() },
        CommandSpec(
            listOf("stop", "end-confirm"),
            "stop end-confirm",
            "兼容旧结束控制吊绳确认（当前停止确认后直接结束，无待确认则返回未就绪）",
            acceptsArgs = false
        ) { backend.confirmHoist() },
        CommandSpec(
            listOf("stop", "ab"),
            "stop ab [--hold-ms N]",
            "通过真实物理输入处理路径注入 A+B 按住 N 毫秒（验证 1s 组合停止）"
        ) { ab(it) }
    )

    private fun status(): CommandReply {
        val snapshot = backend.snapshot()
            ?: throw CommandNotReady("App 未运行；stop 状态与界面共享，先启动 App")
        return CommandReply.ok(StopStatusFormatter.format(snapshot))
    }

    private fun ab(rest: List<String>): CommandReply {
        val args = CmdArgs.parse(rest, setOf("hold-ms"))
        if (args.positional.isNotEmpty()) {
            throw CommandBadArgs("多余参数: ${args.positional.joinToString(" ")}")
        }
        val holdMs = args.intFlag("hold-ms")?.toLong() ?: 1_100L
        if (holdMs !in 50..60_000) throw CommandBadArgs("--hold-ms 范围是 50..60000")
        return backend.abHold(holdMs)
    }
}
