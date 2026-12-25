// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation

import com.gamepad.controller.data.auth.PairedApp
import com.gamepad.controller.data.auth.PairingUseCase
import com.gamepad.controller.data.auth.RobotBindingStore
import com.gamepad.controller.data.model.DeviceIdentity
import com.gamepad.controller.data.model.FullAbout
import com.gamepad.controller.data.model.PublicAbout
import com.gamepad.controller.data.model.enums.ConnectionStatus
import com.gamepad.controller.data.network.WifiConnectOutcome
import com.gamepad.controller.data.network.WifiFailureReason
import com.gamepad.controller.data.network.WifiNetworkInfo
import com.gamepad.controller.data.virtual.VirtualRobotProfile
import com.gamepad.controller.domain.model.ConfirmGateFailure
import com.gamepad.controller.domain.model.HapticsEvent
import com.gamepad.controller.domain.model.PairingTarget
import com.gamepad.controller.domain.model.RobotBodyStatusUi
import com.gamepad.controller.domain.model.RobotControlState
import com.gamepad.controller.domain.model.SpeedSyncState
import com.gamepad.controller.domain.model.TerminalType

/** 连接建立时共享校验门禁的请求参数。 */
data class ConfirmValidationRequest(
    val minProtocolVersion: Int? = null,
    val additionalFeatures: Set<String> = emptySet(),
    val speedFault: Boolean = false
)

/** 共享校验结果；真实 RobotValidationGate 与桌面虚拟连接都收敛到这里。 */
data class ConfirmValidationResult(
    val failure: ConfirmGateFailure?,
    val speedSync: SpeedSyncState
)

/** WiFi 扫描结果（Android 真实扫描 / 桌面模拟扫描共用）。 */
sealed interface SessionScanOutcome {
    data class Scanned(
        val networks: List<WifiNetworkInfo>,
        val savedSsids: Set<String>
    ) : SessionScanOutcome

    data class Failed(
        val reason: WifiFailureReason,
        val detail: String = ""
    ) : SessionScanOutcome
}

/** 共享会话编排发起连接后的即时结果。 */
enum class ConnectionStartResult { CONNECTED, IN_PROGRESS, FAILED }

/**
 * 共享 [AppSessionController] 的平台接缝：
 * 查询连接/机器人/关于信息、注入真实或虚拟连接校验、WiFi/AP、信任后端、
 * 提示/振动与平台专有路由钩子。共享层不引用 Android 或桌面类型。
 */
interface AppSessionPlatform {
    // ==================== 会话/连接查询 ====================

    fun terminalType(): TerminalType
    fun appVersion(): String
    fun connectionStatus(): ConnectionStatus
    fun isConnected(): Boolean
    fun serverHost(): String
    fun serverPort(): Int
    fun connectionError(): String?

    /** 展示/确认/安全须知使用的实际连接主机与端口（桌面已连接时取 connectedHost）。 */
    fun displayHost(): String = serverHost()
    fun displayPort(): Int = serverPort()
    fun activeConnectionHost(): String? = if (isConnected()) serverHost() else null

    fun bodyStatus(): RobotBodyStatusUi
    fun batterySocPercent(): Float?
    fun connectionMode(): String? = null
    fun robotName(): String? = null
    fun firmwareVersion(): String? = null
    fun identity(): DeviceIdentity? = null
    fun fullAbout(): FullAbout? = null
    fun publicAbout(): PublicAbout? = null
    fun deviceBinding(): RobotBindingStore.Binding? = null
    fun fallbackRobotName(): String = serverHost().ifBlank { "机器人" }
    fun hasGamepad(): Boolean
    fun isConnectBusy(): Boolean
    fun apSupported(): Boolean
    fun offlineBindingsShowRobotInfo(): Boolean = false

    // ==================== 端点/连接副作用 ====================

    fun applyEndpointConfig(host: String?, port: Int?, clearError: Boolean = false)
    fun requestConnection(host: String, port: Int): ConnectionStartResult
    fun disconnectTransport()
    /** 开始连接新端点/目标机器人或从虚拟端点切离时调用：平台应清理上一台机器人的 about/identity 派生缓存。 */
    fun onEndpointChanged(host: String?, port: Int?) {}
    fun onConnectionEstablishedHook() {}
    fun onBindingRefresh() {}
    fun onEndpointsSwitchedOffVirtual() {}
    fun handleControlRouteBack() {}
    fun ensureDiscoveryScanOnNavigate(): Boolean = false
    fun onControlStateChanged(state: RobotControlState) {}
    fun switchEndpointsOffVirtualWhenDisconnected(): Boolean = true

    // ==================== 连接校验 ====================

    fun validationIdentity(): DeviceIdentity? = identity()
    fun validationProtocolVersion(): Int? = null
    fun validationFeatures(): Set<String> = emptySet()
    fun validationBinding(): RobotBindingStore.Binding? = deviceBinding()

    /** 桌面虚拟连接建立时恒通过；真实/命令受控检查仍走 RobotValidationGate。 */
    fun validateStrictOnConnect(): Boolean = false
    /** 进入控制被拒绝的 toast 是否按 warning 处理（Android base=false，桌面 base=true）。 */
    fun enterControlRejectedToastWarning(): Boolean = false
    /** 「我的设备」主按钮 OPEN_CONFIRM 在未连接（openConfirmCurrentDevice=false）时是否回退到确认页（Android base=false，桌面 base=true）。 */
    fun openConfirmFallbackNavigatesToConfirm(): Boolean = false
    fun confirmRetryAllowed(): Boolean = true
    fun confirmRetryDelayMs(): Long = 0L
    fun onValidationFailureHaptic() {}
    fun onConnectValidationHaptic(failure: ConfirmGateFailure?) {}

    // ==================== 反馈 ====================

    fun onToast(message: String, warning: Boolean) {}
    fun onHaptic(event: HapticsEvent) {}
    fun onMyDevicesDecisionHaptic(event: HapticsEvent) {}

    // ==================== 发现/配对 ====================

    suspend fun scanNetworks(): SessionScanOutcome
    suspend fun connectAccessPoint(ssid: String, password: String?): WifiConnectOutcome =
        WifiConnectOutcome.Failed(WifiFailureReason.INTERNAL, "当前平台不支持 Wi-Fi 连接")

    fun savedApPassword(ssid: String): String? = null
    fun rememberApPassword(ssid: String, password: String) {}
    fun forgetApPassword(ssid: String) {}
    fun onLinkEstablished(ssid: String) {}
    fun onDiscoveryLeft() {}
    fun cancelPairingEntry() {}
    fun onTrustedConnectArmed(target: PairingTarget) {}
    fun onPairingConnected(target: PairingTarget, outcome: PairingUseCase.Outcome) {}
    fun onPairedVirtualConnectCompleted(name: String) {}
    fun onBindingConnectCompleted(name: String) {}
    fun onVirtualPairingReturned(wasActive: Boolean, message: String) {}
    fun onVirtualRobotRenamed(profile: VirtualRobotProfile) {}
    fun onPairingError() {}

    // ==================== 信任设备 ====================

    suspend fun listTrustedApps(binding: RobotBindingStore.Binding): List<PairedApp>
    suspend fun revokeTrustedApp(appKeyId: String, binding: RobotBindingStore.Binding)
    fun trustAppKeyId(): String
    fun applyTrustOverlay(targetKey: String, apps: List<PairedApp>): List<PairedApp> = apps
    fun recordTrustRevoked(targetKey: String, appKeyId: String) {}
}
