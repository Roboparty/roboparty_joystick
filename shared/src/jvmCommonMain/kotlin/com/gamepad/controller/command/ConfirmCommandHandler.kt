// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.command

import com.gamepad.controller.data.model.enums.ConnectionStatus
import com.gamepad.controller.data.network.WifiStatusFormatter
import com.gamepad.controller.domain.model.ConfirmFlowState
import com.gamepad.controller.domain.model.ConfirmPageMode
import com.gamepad.controller.domain.model.ConfirmUiModel
import com.gamepad.controller.domain.model.DeviceSummary
import com.gamepad.controller.domain.model.SpeedSyncState
import java.util.Locale

/** `confirm status` 所需的真实状态快照；全部来自当前连接会话/握手/绑定/about。 */
data class ConfirmCommandSnapshot(
    val flow: ConfirmFlowState,
    val ui: ConfirmUiModel,
    val device: DeviceSummary,
    val host: String,
    val port: Int,
    val connectionStatus: ConnectionStatus
)

/**
 * 确认页（T-03/T-03x/T-03s/T-23）广播命令所需后端；实现由运行中的 ViewModel
 * 提供，确保命令与界面共用同一份 ConfirmFlowState 和校验门禁。
 */
interface ConfirmCommandBackend {
    fun snapshot(): ConfirmCommandSnapshot?
    fun startControl(): CommandReply
    fun retryValidation(): CommandReply
    fun openCurrentDevice(): CommandReply
    fun endControlSession(): CommandReply
    fun checkConnectionGate(
        minProtocolVersion: Int?,
        additionalRequiredFeature: String?,
        speedFault: Boolean
    ): CommandReply
}

object ConfirmStatusFormatter {

    fun format(snapshot: ConfirmCommandSnapshot): String = buildString {
        val flow = snapshot.flow
        val failure = flow.failure
        append("screen=confirm")
        append(" mode=").append(modeName(flow.mode))
        append(" connected=").append(if (snapshot.connectionStatus == ConnectionStatus.CONNECTED) 1 else 0)
        append(" conn=").append(snapshot.connectionStatus.name)
        append(" validated=").append(if (flow.validated) 1 else 0)
        append(" failure=").append(failure?.kind?.name?.lowercase(Locale.ROOT) ?: "none")
        if (failure != null) {
            append(" failure_title=").append(WifiStatusFormatter.quote(failure.title))
            append(" failure_recoverable=").append(if (failure.recoverable) 1 else 0)
        }
        append(" speed=").append(speedName(flow.speedSync))
        append(" speed_mps=").append(String.format(Locale.ROOT, "%.1f", flow.effectiveMaxSpeedMps))
        append(" in_session=").append(if (flow.inSession) 1 else 0)
        append(" session_ended=").append(if (flow.sessionEnded) 1 else 0)
        append(" retrying=").append(if (flow.retrying) 1 else 0)
        append(" primary_enabled=").append(if (snapshot.ui.primaryEnabled) 1 else 0)
        append(" retry_visible=").append(if (snapshot.ui.showRetry) 1 else 0)
        append(" stop_visible=").append(if (snapshot.ui.showStop) 1 else 0)
        append(" host=").append(snapshot.host)
        append(" port=").append(snapshot.port)
        val device = snapshot.device
        append(" name=").append(WifiStatusFormatter.quote(device.name))
        append(" model=").append(WifiStatusFormatter.quote(device.model))
        append(" id=").append(WifiStatusFormatter.quote(device.identifier))
        append(" firmware=").append(WifiStatusFormatter.quote(device.firmwareVersion ?: "未上报"))
        append(" link=").append(WifiStatusFormatter.quote(device.linkLabel))
        append(" protocol=").append(device.protocolVersion?.toString() ?: "unknown")
        append(" features=").append(
            device.features.joinToString(",").ifBlank { "none" }
        )
        append(" current_state=").append(WifiStatusFormatter.quote(device.currentStateLabel))
        append(" binding=").append(if (device.bindingPresent) 1 else 0)
    }

    private fun modeName(mode: ConfirmPageMode): String = when (mode) {
        ConfirmPageMode.FIRST_CONFIRM -> "t03_confirm"
        ConfirmPageMode.VALIDATION_ERROR -> "t03x_validation_error"
        ConfirmPageMode.CURRENT_DEVICE -> "t03s_current_device"
        ConfirmPageMode.SESSION_ENDED -> "t23_session_ended"
    }

    private fun speedName(speed: SpeedSyncState): String = when (speed) {
        SpeedSyncState.Unavailable -> "unavailable"
        is SpeedSyncState.Synced -> "synced"
        is SpeedSyncState.Failed -> "failed"
    }
}

/**
 * `confirm` 广播命令：检查确认页状态、开始/结束控制会话、重试可恢复异常，
 * 以及用当前真实握手做受控要求的门禁检查（用于验证 T-03x 异常页）。
 */
class ConfirmCommandHandler(
    private val backend: ConfirmCommandBackend
) {

    fun specs(): List<CommandSpec> = listOf(
        CommandSpec(
            listOf("confirm", "status"),
            "confirm status",
            "确认页状态/门禁结果/真实设备摘要（与界面同实现）",
            acceptsArgs = false
        ) { confirmStatus() },
        CommandSpec(
            listOf("confirm", "start"),
            "confirm start",
            "开始控制会话（与确认页主按钮同实现；后续 confirm status）",
            acceptsArgs = false
        ) { backend.startControl() },
        CommandSpec(
            listOf("confirm", "retry"),
            "confirm retry",
            "重试可恢复的校验异常（速度同步失败等）",
            acceptsArgs = false
        ) { backend.retryValidation() },
        CommandSpec(
            listOf("confirm", "current"),
            "confirm current",
            "打开当前设备的确认/会话页（T-03/T-03x/T-03s/T-23）",
            acceptsArgs = false
        ) { backend.openCurrentDevice() },
        CommandSpec(
            listOf("confirm", "end"),
            "confirm end",
            "结束当前控制会话并保持连接（进入 T-23；完整结束流程由后续票实现）",
            acceptsArgs = false
        ) { backend.endControlSession() },
        CommandSpec(
            listOf("confirm", "check"),
            "confirm check [--min-protocol N] [--require-feature F] [--speed-fault 0|1]",
            "用当前真实握手重新校验（可临时提高要求以验证 T-03x；不带参数恢复默认）"
        ) { confirmCheck(it) }
    )

    private fun confirmStatus(): CommandReply {
        val snapshot = backend.snapshot()
            ?: throw CommandNotReady("App 未运行；confirm 状态与界面共享，先启动 App")
        return CommandReply.ok(ConfirmStatusFormatter.format(snapshot))
    }

    private fun confirmCheck(rest: List<String>): CommandReply {
        val args = CmdArgs.parse(rest, setOf("min-protocol", "require-feature", "speed-fault"))
        if (args.positional.isNotEmpty()) {
            throw CommandBadArgs("多余参数: ${args.positional.joinToString(" ")}")
        }
        val minProtocol = args.flag("min-protocol")?.let { raw ->
            val value = raw.toIntOrNull()
                ?: throw CommandBadArgs("--min-protocol 需要整数: $raw")
            if (value !in 1..999) throw CommandBadArgs("--min-protocol 范围是 1..999: $value")
            value
        }
        val feature = args.flag("require-feature")?.let { raw ->
            val value = raw.trim()
            if (value.isEmpty() || !value.matches(Regex("[A-Za-z0-9._-]+"))) {
                throw CommandBadArgs("--require-feature 需要能力名: $raw")
            }
            value
        }
        val speedFault = when (args.flag("speed-fault")?.lowercase(Locale.ROOT)) {
            null, "0", "false", "no", "off" -> false
            "1", "true", "yes", "on" -> true
            else -> throw CommandBadArgs("--speed-fault 只接受 0 或 1")
        }
        return backend.checkConnectionGate(minProtocol, feature, speedFault)
    }
}
