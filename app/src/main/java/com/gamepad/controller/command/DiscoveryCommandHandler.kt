// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.command

import com.gamepad.controller.data.network.WifiStatusFormatter
import com.gamepad.controller.data.virtual.VirtualTargets
import com.gamepad.controller.domain.model.DiscoveryScanPhase
import com.gamepad.controller.domain.model.DiscoveryUiState
import java.util.Locale

/**
 * T-02/T-03a 发现流程广播命令所需后端；实现由正在运行的界面 ViewModel 提供，
 * 与 UI 共用同一份 DiscoveryUiState、DeviceDiscoveryReducer、保存密码存储与真实连接路径。
 */
interface DiscoveryCommandBackend {
    fun state(): DiscoveryUiState?
    fun scan(): CommandReply
    fun select(ssid: String): CommandReply
    fun connect(ssid: String, password: String?, remember: Boolean?): CommandReply
    fun password(password: String, remember: Boolean?): CommandReply
    fun cancelPassword(): CommandReply
}

/** `discover status` 的纯文本输出：报告真实 Wi-Fi 热点与开发者模式注入的虚拟候选及当前步骤，不输出密码。 */
object DiscoveryStatusFormatter {

    fun format(state: DiscoveryUiState): String = buildString {
        val virtualCount = state.devices.count { it.isVirtual }
        val realCount = state.devices.size - virtualCount
        val kind = when {
            virtualCount > 0 && realCount > 0 -> "mixed"
            virtualCount > 0 -> "virtual"
            else -> "wifi_hotspot"
        }
        append("screen=").append(state.screen.name.lowercase(Locale.ROOT))
        append(" scan=").append(scanPhaseName(state.scanPhase))
        append(" candidates=").append(state.devices.size)
        append(" candidate_kind=").append(kind)
        append(" virtual_candidates=").append(virtualCount)
        append(" ap_supported=").append(if (state.apSupported) 1 else 0)
        append(" expanded=").append(
            WifiStatusFormatter.quote(state.selectedDevice?.ssid ?: state.expandedSsid.orEmpty())
        )
        append(" link=").append(state.selectedLink.name.lowercase(Locale.ROOT))
        state.connectingSsid?.let {
            append(" connecting_ssid=").append(WifiStatusFormatter.quote(it))
        }
        state.connectError?.let {
            append(" connect_error=").append(WifiStatusFormatter.quote(it))
        }
        append(" target=").append(WifiStatusFormatter.quote(state.passwordTargetSsid.orEmpty()))
        append(" password_connecting=").append(if (state.passwordConnecting) 1 else 0)
        append(" password_visible=").append(if (state.passwordVisible) 1 else 0)
        append(" remember=").append(if (state.rememberPassword) 1 else 0)
        append(" password_focus=").append(state.passwordFocusRequest)
        state.passwordError?.let {
            append(" password_error=").append(WifiStatusFormatter.quote(it))
        }
        state.scanMessage?.let {
            append(" scan_error=").append(WifiStatusFormatter.quote(it))
        }
        state.devices.forEach { device ->
            append('\n')
            append("candidate ssid=").append(WifiStatusFormatter.quote(device.ssid))
            if (device.isVirtual) {
                append(" kind=virtual")
                append(" virtual_id=").append(WifiStatusFormatter.quote(device.virtualId.orEmpty()))
                append(" key=").append(WifiStatusFormatter.quote(device.key))
                append(" signal=").append(WifiStatusFormatter.quote(device.signalLabel))
                append(" remembered=0")
                append(" paired=").append(if (device.paired) 1 else 0)
                append(" links=virtual")
            } else {
                append(" kind=wifi_hotspot")
                append(" rssi=").append(device.rssi)
                append(" level=").append(device.level)
                append(" security=").append(WifiStatusFormatter.quote(device.security))
                append(" signal=").append(WifiStatusFormatter.quote(device.signalLabel))
                append(" remembered=").append(if (device.remembered) 1 else 0)
                append(" links=").append(
                    device.supportedLinks.joinToString(",") { it.name.lowercase(Locale.ROOT) }
                )
            }
        }
    }

    private fun scanPhaseName(phase: DiscoveryScanPhase): String =
        phase.name.lowercase(Locale.ROOT)
}

/**
 * T-02 热点搜索 / T-03a AP 密码页的广播命令入口（纯 Kotlin 执行层）。
 *
 * 只做参数解析/校验与状态格式化；扫描、选择、连接、密码提交全部委托给 App 内
 * ViewModel 的同一套实现，异步结果通过 `discover status` 轮询；密码不输出、不入日志。
 */
class DiscoveryCommandHandler(
    private val backend: DiscoveryCommandBackend
) {

    fun specs(): List<CommandSpec> = listOf(
        CommandSpec(
            listOf("discover", "scan"),
            "discover scan",
            "扫描附近 Wi-Fi 候选热点（与界面 T-02 同实现；异步，之后 discover status）",
            acceptsArgs = false
        ) { backend.scan() },
        CommandSpec(
            listOf("discover", "status"),
            "discover status",
            "T-02/T-03a 状态与候选热点列表（不输出密码）",
            acceptsArgs = false
        ) { discoveryStatus() },
        CommandSpec(
            listOf("discover", "select"),
            "discover select <ssid>",
            "展开/收起候选卡片（虚拟项可传显示名或 virtual://<id>；与界面 T-02 同实现）"
        ) { discoverySelect(it) },
        CommandSpec(
            listOf("discover", "connect"),
            "discover connect <ssid> [--password <password>] [--remember 0|1]",
            "连接候选热点；虚拟项已配对则直接连接，未配对进入现有配对页（虚拟项不接受 --password；异步）"
        ) { discoveryConnect(it) },
        CommandSpec(
            listOf("discover", "password"),
            "discover password --password <password> [--remember 0|1]",
            "提交当前 T-03a AP 密码步骤（异步，之后 discover status）"
        ) { discoveryPassword(it) },
        CommandSpec(
            listOf("discover", "cancel"),
            "discover cancel",
            "取消当前 AP 密码步骤并回到候选热点列表",
            acceptsArgs = false
        ) { backend.cancelPassword() }
    )

    private fun discoveryStatus(): CommandReply {
        val state = backend.state()
            ?: throw CommandNotReady(
                "App 未在运行；discover 状态与界面共享，先启动 App"
            )
        return CommandReply.ok(DiscoveryStatusFormatter.format(state))
    }

    private fun discoverySelect(rest: List<String>): CommandReply {
        val ssid = rest.singleOrNull() ?: throw CommandBadArgs("用法: discover select <ssid>")
        return backend.select(WifiInputRules.requireValidDiscoverySelector(ssid))
    }

    private fun discoveryConnect(rest: List<String>): CommandReply {
        val args = CmdArgs.parse(rest, setOf("password", "remember"))
        val ssid = args.positional.singleOrNull()
            ?: throw CommandBadArgs(
                "用法: discover connect <ssid> [--password <password>] [--remember 0|1]"
            )
        if (args.positional.size > 1) {
            throw CommandBadArgs("多余位置参数（SSID 含空格请用引号包裹）")
        }
        val password = args.flag("password")?.let { requirePassword(it) }
        val remember = parseRemember(args.flag("remember"))
        return backend.connect(
            ssid = WifiInputRules.requireValidDiscoverySelector(ssid),
            password = password,
            remember = remember
        )
    }

    private fun discoveryPassword(rest: List<String>): CommandReply {
        val args = CmdArgs.parse(rest, setOf("password", "remember"))
        if (args.positional.isNotEmpty()) {
            throw CommandBadArgs("多余位置参数: ${args.positional.joinToString(" ")}")
        }
        val raw = args.flag("password")
            ?: throw CommandBadArgs("用法: discover password --password <password> [--remember 0|1]")
        val password = requirePassword(raw)
        val remember = parseRemember(args.flag("remember"))
        return backend.password(password, remember)
    }

    private fun requirePassword(raw: String): String {
        if (raw.trim().isEmpty()) throw CommandBadArgs("密码不能为空")
        return WifiInputRules.requireValidPassword(raw)
    }

    private fun parseRemember(raw: String?): Boolean? = when (raw?.lowercase(Locale.ROOT)) {
        null -> null
        "1", "true", "yes", "on" -> true
        "0", "false", "no", "off" -> false
        else -> throw CommandBadArgs("--remember 只接受 0 或 1")
    }
}
