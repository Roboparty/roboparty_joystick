// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.command

import com.gamepad.controller.data.network.WifiConnectOutcome
import com.gamepad.controller.data.network.WifiConnectRequest
import com.gamepad.controller.data.network.WifiDisconnectOutcome
import com.gamepad.controller.data.network.WifiFailureReason
import com.gamepad.controller.data.network.WifiScanFormatter
import com.gamepad.controller.data.network.WifiScanOutcome
import com.gamepad.controller.data.network.WifiStatusFormatter
import com.gamepad.controller.data.network.WifiStatusSnapshot

/** WiFi 命令所需后端；抽成接口便于纯 JVM 单测注入 fake。 */
interface WifiCommandBackend {
    fun connect(request: WifiConnectRequest): WifiConnectOutcome
    fun scan(timeoutSeconds: Int): WifiScanOutcome
    fun status(): WifiStatusSnapshot
    fun disconnect(): WifiDisconnectOutcome
}

/** `wifi ...` 参数解析（纯 Kotlin；错误信息不含密码值）。 */
object WifiCommandParser {

    const val DEFAULT_CONNECT_TIMEOUT_SECONDS = 15
    const val DEFAULT_SCAN_TIMEOUT_SECONDS = 10
    const val MAX_TIMEOUT_SECONDS = 120

    fun parseConnect(tokens: List<String>): WifiConnectRequest {
        val args = CmdArgs.parse(tokens, setOf("password", "timeout"))
        val ssid = args.positional.singleOrNull()
            ?: throw CommandBadArgs(connectUsage())
        if (args.positional.size > 1) {
            throw CommandBadArgs("多余位置参数（SSID 含空格请用引号包裹）")
        }
        validateSsid(ssid)
        val password = args.flag("password")?.let { validatePassword(it) }
        val timeout = parseTimeout(
            args.flag("timeout"),
            DEFAULT_CONNECT_TIMEOUT_SECONDS
        )
        return WifiConnectRequest(ssid, password, timeout)
    }

    fun parseScan(tokens: List<String>): Int {
        val args = CmdArgs.parse(tokens, setOf("timeout"))
        if (args.positional.isNotEmpty()) {
            throw CommandBadArgs("多余参数（wifi scan 只接受 --timeout <seconds>）")
        }
        return parseTimeout(args.flag("timeout"), DEFAULT_SCAN_TIMEOUT_SECONDS)
    }

    private fun connectUsage(): String =
        "用法: wifi connect <ssid> [--password <password>] [--timeout <seconds>]"

    private fun parseTimeout(raw: String?, default: Int): Int {
        val seconds = raw?.let {
            it.toIntOrNull() ?: throw CommandBadArgs("--timeout 需要整数秒: $it")
        } ?: default
        if (seconds !in 1..MAX_TIMEOUT_SECONDS) {
            throw CommandBadArgs("--timeout 范围是 1..$MAX_TIMEOUT_SECONDS 秒")
        }
        return seconds
    }

    private fun validateSsid(ssid: String) {
        if (ssid.isBlank()) throw CommandBadArgs("SSID 不能为空或全空白")
        if (ssid.any { it.code < 0x20 || it.code == 0x7f }) {
            throw CommandBadArgs("SSID 不能包含控制字符")
        }
        val bytes = ssid.toByteArray(Charsets.UTF_8).size
        if (bytes > 32) throw CommandBadArgs("SSID 最长 32 字节（当前 ${bytes} 字节）")
    }

    private fun validatePassword(password: String): String {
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

/**
 * WiFi 广播命令执行层（纯 Kotlin，不依赖 Android）。
 *
 * 只做参数解析、响应格式化和错误映射；真实系统调用由 [WifiCommandBackend] 完成。
 */
class WifiCommandHandler(
    private val backend: WifiCommandBackend
) {

    fun specs(): List<CommandSpec> = listOf(
        CommandSpec(
            listOf("wifi", "status"),
            "wifi status",
            "当前 WiFi 开关/SSID/连接状态",
            acceptsArgs = false
        ) { wifiStatus() },
        CommandSpec(
            listOf("wifi", "scan"),
            "wifi scan [--timeout <s>]",
            "扫描可见 WiFi（SSID/信号/安全类型，按信号排序）"
        ) { wifiScan(it) },
        CommandSpec(
            listOf("wifi", "connect"),
            "wifi connect <ssid> [--password <password>] [--timeout <seconds>]",
            "连接指定 WiFi（系统可能弹一次确认框；不输出密码）"
        ) { wifiConnect(it) },
        CommandSpec(
            listOf("wifi", "disconnect"),
            "wifi disconnect",
            "释放本 App 发起的 WiFi 连接（系统 WiFi 受平台限制）",
            acceptsArgs = false
        ) { wifiDisconnect() }
    )

    private fun wifiStatus(): CommandReply {
        val snapshot = try {
            backend.status()
        } catch (e: Exception) {
            return failure("status", null, WifiFailureReason.INTERNAL, e.message, null)
        }
        return CommandReply.ok(WifiStatusFormatter.format(snapshot))
    }

    private fun wifiScan(rest: List<String>): CommandReply {
        val timeout = WifiCommandParser.parseScan(rest)
        val outcome = try {
            backend.scan(timeout)
        } catch (e: Exception) {
            WifiScanOutcome.Failed(WifiFailureReason.INTERNAL, e.message ?: "")
        }
        return when (outcome) {
            is WifiScanOutcome.Scanned -> CommandReply.ok(formatScan(outcome, timeout))
            is WifiScanOutcome.Failed -> failure(
                "scan",
                null,
                outcome.reason,
                outcome.detail,
                null,
                timeoutSeconds = timeout
            )
        }
    }

    private fun wifiConnect(rest: List<String>): CommandReply {
        val request = WifiCommandParser.parseConnect(rest)
        val outcome = try {
            backend.connect(request)
        } catch (e: Exception) {
            WifiConnectOutcome.Failed(WifiFailureReason.INTERNAL, e.message ?: "")
        }
        return when (outcome) {
            is WifiConnectOutcome.Connected -> CommandReply.ok(buildString {
                append("ssid=").append(WifiStatusFormatter.quote(outcome.ssid.ifBlank { request.ssid }))
                append(" connected=1 state=connected timeout=")
                    .append(request.timeoutSeconds).append("s")
            })
            is WifiConnectOutcome.Failed -> failure(
                "connect",
                request.ssid,
                outcome.reason,
                outcome.detail,
                request.password,
                timeoutSeconds = request.timeoutSeconds
            )
        }
    }

    private fun wifiDisconnect(): CommandReply {
        val outcome = try {
            backend.disconnect()
        } catch (e: Exception) {
            WifiDisconnectOutcome.Failed(WifiFailureReason.INTERNAL, e.message ?: "")
        }
        return when (outcome) {
            is WifiDisconnectOutcome.Released -> CommandReply.ok(buildString {
                append("disconnected=").append(if (outcome.wasConnected) 1 else 0)
                append(" released_app_request=1 source=app_request")
                append(" ssid=").append(WifiStatusFormatter.quote(outcome.ssid))
            })
            is WifiDisconnectOutcome.Failed -> failure(
                "disconnect",
                null,
                outcome.reason,
                outcome.detail,
                null
            )
        }
    }

    private fun formatScan(outcome: WifiScanOutcome.Scanned, timeoutSeconds: Int): String =
        buildString {
            append("count=").append(outcome.networks.size)
            append(" fresh=").append(if (outcome.fresh) 1 else 0)
            append(" timeout=").append(timeoutSeconds).append("s")
            outcome.networks.forEach { network ->
                append('\n')
                append("network ssid=").append(WifiStatusFormatter.quote(network.ssid))
                append(" rssi=").append(network.rssi)
                append(" level=").append(network.level)
                append(" security=").append(WifiStatusFormatter.quote(network.security))
                if (network.bssid.isNotBlank()) append(" bssid=").append(network.bssid)
                if (network.frequency > 0) append(" freq=").append(network.frequency)
            }
        }

    private fun failure(
        command: String,
        ssid: String?,
        reason: WifiFailureReason,
        detail: String?,
        password: String?,
        timeoutSeconds: Int? = null
    ): CommandReply {
        val safeDetail = redactPassword(
            detail?.takeIf { it.isNotBlank() } ?: reason.message,
            password
        )
        return CommandReply.failed(buildString {
            append("wifi ").append(command).append(" failed reason=").append(reason.code)
            if (ssid != null) append(" ssid=").append(WifiStatusFormatter.quote(ssid))
            if (timeoutSeconds != null) append(" timeout=").append(timeoutSeconds).append("s")
            append(" detail=").append(WifiStatusFormatter.quote(safeDetail))
        })
    }

    private fun redactPassword(text: String, password: String?): String {
        if (password.isNullOrEmpty()) return text
        return text.replace(password, "***")
    }
}
