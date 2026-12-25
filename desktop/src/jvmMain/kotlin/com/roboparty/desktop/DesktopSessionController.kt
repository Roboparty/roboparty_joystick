// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.roboparty.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.gamepad.controller.command.CommandReply
import com.gamepad.controller.command.UiNavigationSnapshot
import com.gamepad.controller.data.auth.PairedApp
import com.gamepad.controller.data.auth.PairingUseCase
import com.gamepad.controller.data.auth.RobotBindingStore
import com.gamepad.controller.data.model.DeviceIdentity
import com.gamepad.controller.data.model.FullAbout
import com.gamepad.controller.data.model.PublicAbout
import com.gamepad.controller.data.model.enums.ConnectionStatus
import com.gamepad.controller.data.network.WifiConnectOutcome
import com.gamepad.controller.data.network.WifiFailureReason
import com.gamepad.controller.data.virtual.VirtualRobotDebugState
import com.gamepad.controller.data.virtual.VirtualRobotProfile
import com.gamepad.controller.data.virtual.VirtualRobotTelemetry
import com.gamepad.controller.data.virtual.VirtualTargets
import com.gamepad.controller.domain.model.AppRoute
import com.gamepad.controller.domain.model.AppSessionEvent
import com.gamepad.controller.domain.model.AppSessionState
import com.gamepad.controller.domain.model.ConfirmFlowState
import com.gamepad.controller.domain.model.ConfirmGateFailure
import com.gamepad.controller.domain.model.ConfirmPageMode
import com.gamepad.controller.domain.model.DeveloperUiState
import com.gamepad.controller.domain.model.DeviceDetailModel
import com.gamepad.controller.domain.model.DeviceSummary
import com.gamepad.controller.domain.model.DiscoveryEvent
import com.gamepad.controller.domain.model.DiscoveryScanPhase
import com.gamepad.controller.domain.model.DiscoveryUiState
import com.gamepad.controller.domain.model.GamepadHardwarePolicy
import com.gamepad.controller.domain.model.GlobalStatusUi
import com.gamepad.controller.domain.model.HapticsEvent
import com.gamepad.controller.domain.model.HomeUiModel
import com.gamepad.controller.domain.model.MyDevicesDialogAction
import com.gamepad.controller.domain.model.MyDevicesDialogState
import com.gamepad.controller.domain.model.MyDevicesPrimaryAction
import com.gamepad.controller.domain.model.MyDevicesPrimaryActionUi
import com.gamepad.controller.domain.model.MyDevicesState
import com.gamepad.controller.domain.model.PairingTarget
import com.gamepad.controller.domain.model.RawInput
import com.gamepad.controller.domain.model.RobotBodyState
import com.gamepad.controller.domain.model.RobotBodyStateMapper
import com.gamepad.controller.domain.model.RobotBodyStatusUi
import com.gamepad.controller.domain.model.RobotControlState
import com.gamepad.controller.domain.model.SessionDirection
import com.gamepad.controller.domain.model.SpeedUiAvailability
import com.gamepad.controller.domain.model.StopFeedbackState
import com.gamepad.controller.domain.model.TerminalType
import com.gamepad.controller.domain.model.TrustedDevicesState
import com.gamepad.controller.domain.model.VirtualRobotCandidate
import com.gamepad.controller.presentation.AppSessionController
import com.gamepad.controller.presentation.AppSessionPlatform
import com.gamepad.controller.presentation.ConnectionStartResult
import com.gamepad.controller.presentation.RobotControlController
import com.gamepad.controller.presentation.SessionScanOutcome
import com.gamepad.controller.presentation.components.AppShellActions
import com.gamepad.controller.presentation.pairing.PairingPageController
import com.gamepad.controller.presentation.pairing.PairingPageState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

/**
 * 桌面单窗口会话：只做桌面平台适配（虚拟通道/虚拟 trust overlay/假扫描/窗口 profile/
 * Compose 状态桥），会话路由、确认/安全须知、我的设备/信任、开发者/虚拟机器人、
 * 发现/配对公共流程与派生模型全部委托共享 [AppSessionController]。
 */
class DesktopSessionController(
    val session: DesktopWindowSession,
    val profile: WindowProfile,
    private val scope: CoroutineScope,
    val desktopInput: DesktopWindowInput? = null,
    private val hapticsController: DesktopHapticsController = DesktopHapticsController(
        session.logger,
        profile.terminal,
        UnavailableHapticsVibrator()
    )
) : AppShellActions {

    var connectionStatus by mutableStateOf(ConnectionStatus.DISCONNECTED)
        private set
    var connectedHost by mutableStateOf<String?>(null)
        private set
    var bindingRevision by mutableStateOf(0)
        private set
    var controlState by mutableStateOf(RobotControlState())
        private set
    var stopFeedbackState by mutableStateOf(StopFeedbackState())
        private set
    var virtualTelemetry by mutableStateOf(VirtualRobotTelemetry())
        private set

    private val platform = object : AppSessionPlatform {
        override fun terminalType(): TerminalType = profile.terminal
        override fun appVersion(): String = session.appInfo.versionName
        override fun connectionStatus(): ConnectionStatus =
            if (connected) ConnectionStatus.CONNECTED else connectionStatus
        override fun isConnected(): Boolean = session.virtualChannel.isConnected.value
        override fun serverHost(): String = session.settings.serverHost.orEmpty()
        override fun serverPort(): Int = session.settings.serverPort ?: VirtualTargets.DEFAULT_PORT
        override fun connectionError(): String? = null
        override fun displayHost(): String = connectedHost ?: session.settings.serverHost.orEmpty()
        override fun displayPort(): Int =
            connectedBinding()?.port ?: session.settings.serverPort ?: VirtualTargets.DEFAULT_PORT
        override fun activeConnectionHost(): String? = connectedHost?.takeIf { connected }

        override fun bodyStatus(): RobotBodyStatusUi {
            if (!connected) {
                return RobotBodyStatusUi(
                    state = RobotBodyState.UNKNOWN,
                    label = "状态未知",
                    description = "尚未收到机器人本体状态"
                )
            }
            return RobotBodyStateMapper.map(session.virtualChannel.skillState.value)
        }

        override fun batterySocPercent(): Float? = if (connected) {
            virtualTelemetry.battery?.soc?.takeIf { it.isFinite() && it >= 0f }
        } else {
            null
        }

        override fun connectionMode(): String? = if (connected) "虚拟连接" else null
        override fun robotName(): String? = currentDisplayName()
        override fun firmwareVersion(): String? =
            connectedBinding()?.firmwareVersion?.takeIf { it.isNotBlank() }
        override fun identity(): DeviceIdentity? = null
        override fun fullAbout(): FullAbout? = null
        override fun publicAbout(): PublicAbout? = null
        override fun fallbackRobotName(): String = currentDisplayName() ?: "机器人"
        override fun hasGamepad(): Boolean =
            desktopInput?.hasGamepad?.value
                ?: GamepadHardwarePolicy.effectiveHasGamepad(profile.terminal, profile.hasGamepad)
        override fun isConnectBusy(): Boolean =
            connected || connectionStatus == ConnectionStatus.CONNECTING
        override fun apSupported(): Boolean = true
        override fun offlineBindingsShowRobotInfo(): Boolean = true

        override fun applyEndpointConfig(host: String?, port: Int?, clearError: Boolean) {
            session.settings.serverHost = host
            session.settings.serverPort = port
        }

        override fun onEndpointChanged(host: String?, port: Int?) {
            connectedHost = null
            virtualTelemetry = VirtualRobotTelemetry()
        }

        override fun requestConnection(host: String, port: Int): ConnectionStartResult {
            if (!VirtualTargets.isVirtualHost(host)) {
                connectionStatus = ConnectionStatus.FAILED
                this@DesktopSessionController.showToast("桌面预览仅支持虚拟机器人连接", true)
                return ConnectionStartResult.FAILED
            }
            runBlocking {
                session.virtualChannel.connect(host, VirtualTargets.DEFAULT_PORT)
            }
            connectedHost = host
            connectionStatus = ConnectionStatus.CONNECTED
            syncControlStatus()
            return ConnectionStartResult.CONNECTED
        }

        override fun disconnectTransport() {
            val host = connectedHost ?: return
            controlController.onManualDisconnect()
            session.virtualChannel.disconnect()
            connectedHost = null
            connectionStatus = ConnectionStatus.DISCONNECTED
            syncControlStatus()
        }

        override fun onEndpointsSwitchedOffVirtual() = Unit
        override fun handleControlRouteBack() {
            routeBackHome()
        }
        override fun ensureDiscoveryScanOnNavigate(): Boolean = true
        override fun switchEndpointsOffVirtualWhenDisconnected(): Boolean = false
        override fun onControlStateChanged(state: RobotControlState) {
            controlState = state
            syncControlStatus()
        }

        override fun validationIdentity(): DeviceIdentity? =
            session.virtualChannel.identity.value
        override fun validationProtocolVersion(): Int? =
            session.virtualChannel.negotiatedProtocolVersion.value
        override fun validationFeatures(): Set<String> =
            session.virtualChannel.features.value
        override fun validationBinding(): RobotBindingStore.Binding? {
            val host = connectedHost ?: session.settings.serverHost.orEmpty()
            val port = session.settings.serverPort ?: VirtualTargets.DEFAULT_PORT
            return session.bindingStore.bindingFor(host, port) ?: session.bindingStore.load()
        }
        override fun validateStrictOnConnect(): Boolean = false
        override fun enterControlRejectedToastWarning(): Boolean = true
        override fun openConfirmFallbackNavigatesToConfirm(): Boolean = true
        override fun confirmRetryAllowed(): Boolean = connected
        override fun confirmRetryDelayMs(): Long = 0L

        override fun onToast(message: String, warning: Boolean) {
            if (warning) {
                hapticsController.trigger(
                    HapticsEvent.FAIL_OR_BLOCK,
                    sessionController.hapticsEnabled.value
                )
            }
        }

        override fun onHaptic(event: HapticsEvent) {
            hapticsController.trigger(event, sessionController.hapticsEnabled.value)
        }

        override suspend fun scanNetworks(): SessionScanOutcome {
            delay(800L)
            return SessionScanOutcome.Scanned(emptyList(), emptySet())
        }
        override suspend fun connectAccessPoint(
            ssid: String,
            password: String?
        ): WifiConnectOutcome = WifiConnectOutcome.Failed(
            WifiFailureReason.INTERNAL,
            "桌面预览不支持真实 Wi-Fi AP 连接"
        )

        override fun onPairingConnected(
            target: PairingTarget,
            outcome: PairingUseCase.Outcome
        ) {
            this@DesktopSessionController.showToast("已连接 ${target.displayName}（配对成功）")
        }
        override fun onPairedVirtualConnectCompleted(name: String) {
            this@DesktopSessionController.showToast("已连接 $name（历史已配对直连）")
        }
        override fun onBindingConnectCompleted(name: String) {
            this@DesktopSessionController.showToast("已连接 $name")
        }
        override fun onVirtualPairingReturned(wasActive: Boolean, message: String) {
            if (message.isNotBlank()) this@DesktopSessionController.showToast(message)
            if (wasActive) this@DesktopSessionController.showToast("已取消配对")
        }
        override fun onVirtualRobotRenamed(profile: VirtualRobotProfile) {
            this@DesktopSessionController.showToast(
                "已改名 ${VirtualTargets.displayName(profile.name)}"
            )
        }

        override suspend fun listTrustedApps(
            binding: RobotBindingStore.Binding
        ): List<PairedApp> = session.pairingUseCase.listPairedDevices(binding)

        override suspend fun revokeTrustedApp(
            appKeyId: String,
            binding: RobotBindingStore.Binding
        ) {
            session.pairingUseCase.revokePairedDevice(appKeyId, binding)
        }

        override fun trustAppKeyId(): String =
            session.pairingUseCase.appKeyId().ifBlank { VIRTUAL_APP_KEY_ID }

        override fun applyTrustOverlay(
            targetKey: String,
            apps: List<PairedApp>
        ): List<PairedApp> {
            val revoked = session.trustStore.revoked(targetKey)
            return apps.map { app -> if (app.appKeyId in revoked) app.copy(revoked = true) else app }
        }

        override fun recordTrustRevoked(targetKey: String, appKeyId: String) {
            session.trustStore.revoke(targetKey, appKeyId)
        }
    }

    val sessionController: AppSessionController = AppSessionController(
        scope = scope,
        clock = session.clock,
        controlChannel = session.virtualChannel,
        bindingStore = session.bindingStore,
        safetyAcknowledgements = session.safetyAcknowledgements,
        hapticsSettingStore = session.hapticsSettingStore,
        developerController = session.developerController,
        virtualRobots = session.virtualRobots,
        pairingUseCase = session.pairingUseCase,
        pairingSessionCoordinator = session.pairingCoordinator,
        platform = platform
    )

    val controlController: RobotControlController get() = sessionController.controlController
    val pairingPageController: PairingPageController get() = sessionController.pairingPageController

    init {
        controlState = sessionController.controlController.state.value
        scope.launch {
            sessionController.stateRevision.collect { bindingRevision = it.toInt() }
        }
        scope.launch {
            sessionController.controlController.stopFeedback.collect { stopFeedbackState = it }
        }
        scope.launch {
            session.virtualChannel.telemetry.collect {
                virtualTelemetry = it ?: VirtualRobotTelemetry()
            }
        }
    }

    private fun <T> observed(block: () -> T): T {
        @Suppress("UNUSED_VARIABLE")
        val revision = bindingRevision
        return block()
    }

    private fun connectedBinding(): RobotBindingStore.Binding? {
        val host = connectedHost ?: return null
        return session.bindingStore.loadAll().firstOrNull {
            it.host == host || RobotBindingStore.bindingKey(it) == host
        } ?: session.bindingStore.bindingFor(
            host,
            session.settings.serverPort ?: RobotBindingStore.DEFAULT_PORT
        )
    }

    private fun connectedProfile(): VirtualRobotProfile? {
        val host = connectedHost ?: return null
        val id = VirtualTargets.idFromHost(host) ?: return null
        return session.virtualRobots.get(id)
    }

    private fun currentDisplayName(): String? {
        val profile = connectedProfile()
        if (profile != null) return VirtualTargets.displayName(profile.name)
        return connectedBinding()?.hostname?.takeIf { it.isNotBlank() }
    }

    private fun syncControlStatus() {
        connectionStatus = if (session.virtualChannel.isConnected.value) {
            ConnectionStatus.CONNECTED
        } else {
            sessionController.controlController.state.value.connectionStatus
        }
    }

    // ==================== 派生状态（共享模型工厂 + Compose 刷新） ====================

    val sessionState: AppSessionState
        get() = observed { sessionController.sessionState.value }
    val confirmState: ConfirmFlowState
        get() = observed { sessionController.confirmState.value }
    val safetyNotice: com.gamepad.controller.domain.model.SafetyNoticeState
        get() = observed { sessionController.safetyNotice.value }
    val myDevicesDialog: MyDevicesDialogState?
        get() = observed { sessionController.myDevicesDialog.value }
    val myDevicesTrust: TrustedDevicesState
        get() = observed { sessionController.myDevicesTrust.value }
    val profiles: List<VirtualRobotProfile>
        get() = observed { sessionController.profiles.value }
    val debugStates: Map<String, VirtualRobotDebugState>
        get() = observed { sessionController.debugStates.value }
    val developerEnabled: Boolean
        get() = observed { session.developerController.enabled }
    val developerShowVirtualDebug: Boolean
        get() = observed { session.developerController.showVirtualDebug }
    val pairingPage: PairingPageState
        get() = observed { sessionController.pairingPage.value }
    val discoveryState: DiscoveryUiState
        get() = observed { sessionController.discoveryState.value }
    val hapticsOn: Boolean
        get() = observed { sessionController.hapticsEnabled.value }
    val controlIntroToken: Int
        get() = observed { sessionController.controlIntroToken.value }
    val toastMessage: String?
        get() = observed { sessionController.uiToast.value }
    val toastWarning: Boolean
        get() = observed { sessionController.uiToastWarning.value }

    val connected: Boolean get() = session.virtualChannel.isConnected.value

    val batterySocPercent: Float?
        get() = if (connected) {
            virtualTelemetry.battery?.soc?.takeIf { it.isFinite() && it >= 0f }
        } else {
            null
        }

    val bodyStatus: RobotBodyStatusUi
        get() = observed { platform.bodyStatus() }

    val deviceSummary: DeviceSummary
        get() = observed { sessionController.deriveModels().deviceSummary }

    val deviceDetailModel: DeviceDetailModel
        get() = observed { sessionController.deriveModels().deviceDetailModel }

    val myDevicesState: MyDevicesState
        get() = observed { sessionController.deriveModels().myDevicesState }

    val myDevicesPrimary: MyDevicesPrimaryActionUi
        get() = observed { sessionController.deriveModels().myDevicesPrimary }

    val speedAvailability: SpeedUiAvailability
        get() = observed { sessionController.deriveModels().speedAvailability }

    val homeUi: HomeUiModel
        get() = observed { sessionController.deriveModels().homeUi }

    val globalStatus: GlobalStatusUi
        get() = observed { sessionController.deriveModels().globalStatus }

    val developerUiState: DeveloperUiState
        get() = observed { sessionController.deriveModels().developerUiState }

    val showRobotInfoEntry: Boolean
        get() = observed { sessionController.deriveModels().showRobotInfoEntry }

    val candidates: List<VirtualRobotCandidate>
        get() = observed { sessionController.deriveModels().candidates }

    fun syncCandidates() {
        sessionController.syncCandidates()
    }

    fun showToast(message: String, warning: Boolean = false) {
        sessionController.showToast(message, warning)
    }

    // ==================== 路由/确认/安全须知 ====================

    fun applyInitialPage(page: DesktopPage) {
        val route = when (page) {
            DesktopPage.HOME -> AppRoute.HOME
            DesktopPage.SETTINGS -> AppRoute.SETTINGS
            DesktopPage.DISCOVERY -> AppRoute.DISCOVER
        }
        sessionController.applyInitialRoute(route)
    }

    override fun dispatchSession(event: AppSessionEvent, home: HomeUiModel) {
        sessionController.dispatchSession(event, home)
    }

    override fun handleBack(home: HomeUiModel) {
        sessionController.handleBack(home)
    }

    fun routeBackHome() = sessionController.routeBackHome()

    internal fun openConfirmCurrentDevice(): Boolean =
        sessionController.openConfirmCurrentDevice()

    override fun onConfirmBack() = sessionController.onConfirmBack()
    override fun onConfirmPrimary() = sessionController.onConfirmPrimary()
    override fun onConfirmRetry() = sessionController.onConfirmRetry()
    override fun onConfirmDisconnect() = sessionController.onConfirmDisconnect()

    internal fun currentRobotIdForSafety(): String = sessionController.currentRobotIdForSafety()
    internal fun currentRobotNameForSafety(): String = sessionController.currentRobotNameForSafety()

    override fun onSafetyToggle(index: Int) = sessionController.onSafetyToggle(index)
    override fun onSafetyMoveFocus(direction: SessionDirection) =
        sessionController.onSafetyMoveFocus(direction)
    override fun onSafetyActivateFocused() = sessionController.onSafetyActivateFocused()
    override fun onSafetyConfirm() = sessionController.onSafetyConfirm()
    override fun onSafetyCancel() = sessionController.onSafetyCancel()

    // ==================== 虚拟连接/配对/发现 ====================

    override fun startVirtualPairing(id: String) = sessionController.startVirtualPairing(id)

    fun applyDiscovery(event: DiscoveryEvent) = sessionController.applyDiscovery(event)
    fun requestScan() = sessionController.requestScan()
    fun ensureDiscoveryScan() = sessionController.ensureDiscoveryScan()
    fun onDiscoveryBack() = sessionController.onDiscoveryBack()

    // ==================== 设置/开发者/虚拟机器人管理 ====================

    override fun showSettingsToast(message: String, warning: Boolean) =
        sessionController.showSettingsToast(message, warning)

    override fun onAboutVersionTap() = sessionController.onAboutVersionTap()
    override fun onAboutVersionLeft() = sessionController.onAboutVersionLeft()
    override fun setDeveloperModeEnabled(enabled: Boolean) =
        sessionController.setDeveloperModeEnabled(enabled)
    override fun setShowVirtualDebug(enabled: Boolean) =
        sessionController.setShowVirtualDebug(enabled)
    override fun addVirtualRobot(name: String): Boolean = sessionController.addVirtualRobot(name)
    override fun renameVirtualRobot(id: String, name: String): Boolean =
        sessionController.renameVirtualRobot(id, name)
    override fun removeVirtualRobot(id: String) = sessionController.removeVirtualRobot(id)
    override fun clearVirtualRobots() = sessionController.clearVirtualRobots()
    override fun refreshVirtualPrompt(id: String) =
        sessionController.refreshVirtualPrompt(id)

    // ==================== 我的设备/信任列表 ====================

    override fun refreshBindings() = sessionController.refreshBindings()

    override fun onMyDevicesPrimaryAction(action: MyDevicesPrimaryAction) =
        sessionController.onMyDevicesPrimaryAction(action)
    override fun onMyDevicesRequestDisconnect() =
        sessionController.onMyDevicesRequestDisconnect()
    override fun onMyDevicesConnectBinding(ref: String) =
        sessionController.onMyDevicesConnectBinding(ref)
    override fun onMyDevicesDialogPrimary() = sessionController.onMyDevicesDialogPrimary()
    override fun onMyDevicesDialogSecondary() = sessionController.onMyDevicesDialogSecondary()
    override fun dismissMyDevicesDialog() = sessionController.dismissMyDevicesDialog()
    override fun refreshTrust(targetKey: String?) =
        sessionController.refreshTrustDevices(targetKey)
    override fun revokeTrust(appKeyId: String, targetKey: String?) =
        sessionController.revokeTrustedDevice(appKeyId, targetKey)

    // ==================== 其他 ====================

    override fun setHapticsEnabled(enabled: Boolean) =
        sessionController.setHapticsEnabled(enabled)

    override val settingsInputEvents: SharedFlow<RawInput>
        get() = controlController.settingsInputEvents

    override fun setSettingsModalActive(active: Boolean) {
        controlController.setSettingsModalActive(active)
    }

    fun onRawInput(input: RawInput) {
        controlController.handleRawInput(input)
    }

    fun hapticsStatusLine(): String = hapticsController.statusLine()

    fun closeDesktopExtras() {
        desktopInput?.stopListening()
        hapticsController.close()
    }

    override fun onEstop() {
        controlController.triggerEstop()
    }

    fun releaseControl() = controlController.releaseControl()
    fun requestControl() = controlController.requestControl()

    // ==================== 命令行/HTTP 控制入口 ====================

    internal fun commandNavigate(route: AppRoute, settingsTab: String?): UiNavigationSnapshot =
        sessionController.navigateUi(route, settingsTab)

    internal fun commandConnect(host: String?, port: Int?): CommandReply {
        if (connected) {
            val currentHost = connectedHost ?: session.settings.serverHost.orEmpty()
            val currentPort = session.settings.serverPort ?: VirtualTargets.DEFAULT_PORT
            return CommandReply.busy(
                "already connected host=$currentHost port=$currentPort; disconnect first"
            )
        }
        if (host != null || port != null) {
            host?.let { session.settings.serverHost = it }
            port?.let { session.settings.serverPort = it }
        }
        val targetHost = session.settings.serverHost.orEmpty().ifBlank {
            return CommandReply.failed("未配置机器人地址；先 config set server.host <virtual-host>")
        }
        val targetPort = session.settings.serverPort ?: VirtualTargets.DEFAULT_PORT
        if (!VirtualTargets.isVirtualHost(targetHost)) {
            return CommandReply.failed(
                "桌面预览仅支持虚拟机器人连接；当前地址不是虚拟机器人: $targetHost"
            )
        }
        val id = VirtualTargets.idFromHost(targetHost)
        if (id == null || session.virtualRobots.get(id) == null) {
            return CommandReply.failed("虚拟机器人不存在: ${id ?: targetHost}")
        }
        val result = sessionController.connectTo(targetHost, targetPort)
        if (result != ConnectionStartResult.CONNECTED) {
            return CommandReply.failed("虚拟连接未启动: host=$targetHost")
        }
        return CommandReply.ok("connecting host=$targetHost port=$targetPort; poll: status")
    }

    internal fun commandDisconnect(): CommandReply {
        sessionController.disconnectCurrent()
        return CommandReply.ok("disconnecting")
    }

    internal fun resetForConfigRefresh() {
        sessionController.refreshBindings()
        sessionController.syncCandidates()
    }

    companion object {
        private const val VIRTUAL_APP_KEY_ID = "virtual-app-key"
    }
}
