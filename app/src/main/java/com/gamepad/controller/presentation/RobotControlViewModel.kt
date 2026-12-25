// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation

import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gamepad.controller.command.BatteryCommandSnapshot
import com.gamepad.controller.command.CommandBus
import com.gamepad.controller.command.CommandReply
import com.gamepad.controller.command.ConfirmCommandSnapshot
import com.gamepad.controller.command.DiagnosticCommandSnapshot
import com.gamepad.controller.command.InjectedInput
import com.gamepad.controller.command.LiveSession
import com.gamepad.controller.command.UiNavigationSnapshot
import com.gamepad.controller.presentation.ui.UiActionNode
import com.gamepad.controller.presentation.ui.UiActionRegistry
import com.gamepad.controller.presentation.ui.UiActionResult
import com.gamepad.controller.command.SafetyCommandSnapshot
import com.gamepad.controller.command.StopCommandSnapshot
import com.gamepad.controller.data.auth.PairingSessionCoordinator
import com.gamepad.controller.data.auth.PairingUseCase
import com.gamepad.controller.data.auth.RobotAboutClient
import com.gamepad.controller.data.auth.RobotBindingStore
import com.gamepad.controller.data.auth.UseCasePairingBackend
import com.gamepad.controller.data.config.ConnectionConfig
import com.gamepad.controller.data.haptics.HapticsController
import com.gamepad.controller.data.model.BatteryData
import com.gamepad.controller.data.model.DeviceIdentity
import com.gamepad.controller.data.model.DeviceProfile
import com.gamepad.controller.data.model.FullAbout
import com.gamepad.controller.data.model.ImuData
import com.gamepad.controller.data.model.MotorStatusResponse
import com.gamepad.controller.data.model.PublicAbout
import com.gamepad.controller.data.model.enums.ConnectionStatus
import com.gamepad.controller.data.model.enums.GamepadButton
import com.gamepad.controller.data.model.packet.AxesState
import com.gamepad.controller.data.model.packet.ControlPacket
import com.gamepad.controller.data.network.GatewayLookup
import com.gamepad.controller.data.network.WifiConnectRequest
import com.gamepad.controller.data.network.WifiConnector
import com.gamepad.controller.data.network.WifiFailureReason
import com.gamepad.controller.data.network.WifiScanOutcome
import com.gamepad.controller.data.network.WifiStatusFormatter
import com.gamepad.controller.data.service.GamepadInputManager
import com.gamepad.controller.data.service.OtaManager
import com.gamepad.controller.data.service.RoutedControlChannel
import com.gamepad.controller.data.service.StickLatencyProbe
import com.gamepad.controller.data.service.VirtualControlChannel
import com.gamepad.controller.data.service.WssControlChannel
import com.gamepad.controller.data.settings.DeveloperModeStore
import com.gamepad.controller.data.settings.EndpointStore
import com.gamepad.controller.data.settings.HapticsSettingStore
import com.gamepad.controller.data.settings.SafetyAcknowledgementStore
import com.gamepad.controller.data.settings.SavedApPasswordStore
import com.gamepad.controller.data.settings.SystemScreenTimeout
import com.gamepad.controller.data.virtual.VirtualRobotManager
import com.gamepad.controller.data.virtual.VirtualTargets
import com.gamepad.controller.platform.AppClock
import com.gamepad.controller.platform.AppInfo
import com.gamepad.controller.domain.model.AboutState
import com.gamepad.controller.domain.model.AppOverlay
import com.gamepad.controller.domain.model.AppRoute
import com.gamepad.controller.domain.model.AppSessionEvent
import com.gamepad.controller.domain.model.AppSessionReducer
import com.gamepad.controller.domain.model.AppSessionState
import com.gamepad.controller.domain.model.CONFIRM_MIN_PROTOCOL_VERSION
import com.gamepad.controller.domain.model.CONFIRM_REQUIRED_CONTROL_FEATURES
import com.gamepad.controller.domain.model.ConfirmFlowEvent
import com.gamepad.controller.domain.model.ConfirmFlowReducer
import com.gamepad.controller.domain.model.ConfirmFlowState
import com.gamepad.controller.domain.model.ConfirmGateFailure
import com.gamepad.controller.domain.model.ConfirmGateInput
import com.gamepad.controller.domain.model.ConfirmPageMode
import com.gamepad.controller.domain.model.ConfirmUiModelFactory
import com.gamepad.controller.domain.model.ControlCameraView
import com.gamepad.controller.domain.model.ControlConfirmRequest
import com.gamepad.controller.domain.model.ControlModeOption
import com.gamepad.controller.domain.model.ControlPendingRequest
import com.gamepad.controller.domain.model.ControlSnapshot
import com.gamepad.controller.domain.model.ControlStep
import com.gamepad.controller.domain.model.ControlStepperRole
import com.gamepad.controller.domain.model.ControlWorkspaceInput
import com.gamepad.controller.domain.model.ControlWorkspacePolicy
import com.gamepad.controller.domain.model.ControlWorkspaceUi
import com.gamepad.controller.domain.model.DeviceDiscoveryReducer
import com.gamepad.controller.domain.model.DeviceDropdownKind
import com.gamepad.controller.domain.model.DeveloperModeController
import com.gamepad.controller.domain.model.DeveloperUiState
import com.gamepad.controller.domain.model.DeviceInfoInput
import com.gamepad.controller.domain.model.DeviceSafetySnapshot
import com.gamepad.controller.domain.model.DeviceSwitchDecision
import com.gamepad.controller.domain.model.MyDevicesDialogAction
import com.gamepad.controller.domain.model.MyDevicesDialogState
import com.gamepad.controller.domain.model.MyDevicesHapticPolicy
import com.gamepad.controller.domain.model.MyDevicesPolicy
import com.gamepad.controller.domain.model.MyDevicesPrimaryAction
import com.gamepad.controller.domain.model.OtaState
import com.gamepad.controller.domain.model.TrustedDevicesState
import com.gamepad.controller.domain.model.bindingKeyFromDropdownKey
import com.gamepad.controller.domain.model.DeviceSummary
import com.gamepad.controller.domain.model.DeviceSummaryFactory
import com.gamepad.controller.domain.model.ConfirmSessionFlowPolicy
import com.gamepad.controller.domain.model.EndControlDecision
import com.gamepad.controller.domain.model.EndControlSessionPolicy
import com.gamepad.controller.domain.model.InferenceProcessPolicy
import com.gamepad.controller.domain.model.RobotBodyState
import com.gamepad.controller.domain.model.RobotBodyStateMapper
import com.gamepad.controller.domain.model.RobotBodyStatusUi
import com.gamepad.controller.domain.model.SAFETY_NOTICE_VERSION
import com.gamepad.controller.domain.model.SafetyCancelDecision
import com.gamepad.controller.domain.model.SafetyCancelInput
import com.gamepad.controller.domain.model.SafetyNoticeCopy
import com.gamepad.controller.domain.model.SafetyNoticeEvent
import com.gamepad.controller.domain.model.SafetyNoticePolicy
import com.gamepad.controller.domain.model.SafetyNoticeReducer
import com.gamepad.controller.domain.model.SafetyNoticeState
import com.gamepad.controller.domain.model.toSafetyCancelInput
import com.gamepad.controller.domain.model.RobotGateException
import com.gamepad.controller.domain.model.SessionDirection
import com.gamepad.controller.domain.model.SettingsGroup
import com.gamepad.controller.domain.model.RobotValidationGate
import com.gamepad.controller.domain.model.SpeedSyncState
import com.gamepad.controller.domain.model.DiscoveryEffect
import com.gamepad.controller.domain.model.DiscoveryEvent
import com.gamepad.controller.domain.model.DiscoveryLink
import com.gamepad.controller.domain.model.DiscoveryScanPhase
import com.gamepad.controller.domain.model.DiscoveryScreen
import com.gamepad.controller.domain.model.DiscoveryUiState
import com.gamepad.controller.domain.model.FieldGroup
import com.gamepad.controller.domain.model.HomeCtaAction
import com.gamepad.controller.domain.model.HapticsEvent
import com.gamepad.controller.domain.model.HomeFocusKey
import com.gamepad.controller.domain.model.HomeUiModel
import com.gamepad.controller.domain.model.InputMerger
import com.gamepad.controller.domain.model.InputSourceId
import com.gamepad.controller.domain.model.AbComboArbiter
import com.gamepad.controller.domain.model.AbComboEvent
import com.gamepad.controller.domain.model.AbComboHoldUi
import com.gamepad.controller.domain.model.ControlInputSafetyPolicy
import com.gamepad.controller.domain.model.EndControlEffect
import com.gamepad.controller.domain.model.EndControlEvent
import com.gamepad.controller.domain.model.EndControlReducer
import com.gamepad.controller.domain.model.EndControlState
import com.gamepad.controller.domain.model.EndControlStep
import com.gamepad.controller.domain.model.EstopStatus
import com.gamepad.controller.domain.model.InferenceRestartState
import com.gamepad.controller.domain.model.InputLossCause
import com.gamepad.controller.domain.model.InputRecenterGate
import com.gamepad.controller.domain.model.ProtectionState
import com.gamepad.controller.domain.model.ProtectionStatePolicy
import com.gamepad.controller.domain.model.StopEvent
import com.gamepad.controller.domain.model.StopFeedbackState
import com.gamepad.controller.domain.model.StopFeedbackUi
import com.gamepad.controller.domain.model.StopFeedbackUiFactory
import com.gamepad.controller.domain.model.StopSafetyPolicy
import com.gamepad.controller.domain.model.StopSafetyReducer
import com.gamepad.controller.domain.model.StopSource
import com.gamepad.controller.domain.model.StateUnknownPolicy
import com.gamepad.controller.domain.model.StopStage
import com.gamepad.controller.domain.model.PairingEntryPolicy
import com.gamepad.controller.domain.model.PairingMethod
import com.gamepad.controller.domain.model.PairingOccupiedInfo
import com.gamepad.controller.domain.model.PairingPageMode
import com.gamepad.controller.domain.model.PairingTarget
import com.gamepad.controller.domain.model.TrustedConnectBusyDecision
import com.gamepad.controller.domain.model.TrustedConnectBusyGate
import com.gamepad.controller.domain.model.PostureMode
import com.gamepad.controller.domain.model.RawInput
import com.gamepad.controller.domain.model.SkillActionPhase
import com.gamepad.controller.domain.model.SkillEventMapper
import com.gamepad.controller.domain.model.SkillExecutionPolicy
import com.gamepad.controller.domain.model.SkillItem
import com.gamepad.controller.domain.model.SkillUiState
import com.gamepad.controller.domain.model.StickMath
import com.gamepad.controller.domain.model.TakeoverOutcome
import com.gamepad.controller.domain.model.TakeoverRequest
import com.gamepad.controller.domain.model.TelemetryState
import com.gamepad.controller.domain.model.TerminalType
import com.gamepad.controller.domain.model.UiIntent
import com.gamepad.controller.domain.model.UiState
import com.gamepad.controller.domain.model.VirtualRobotCandidate
import com.gamepad.controller.domain.model.VirtualRobotPresentation
import com.gamepad.controller.domain.service.ControlChannel
import com.gamepad.controller.domain.service.StopReceipt
import com.gamepad.controller.domain.service.StopReceiptStage
import com.gamepad.controller.domain.service.GamepadInputService
import com.gamepad.controller.presentation.pairing.PairingModalAction
import com.gamepad.controller.presentation.pairing.PairingPageController
import com.gamepad.controller.presentation.pairing.PairingPageState
import com.gamepad.controller.presentation.state.StickState
import com.gamepad.controller.presentation.RobotControlController
import com.gamepad.controller.domain.model.RobotControlState
import com.gamepad.controller.presentation.theme.RpLayout
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import roboparty.v1.Skill.SkillCatalog
import roboparty.v1.Skill.SkillState
import roboparty.v1.Status.InferenceStatus
import roboparty.v1.Status.Notice
import roboparty.v1.Status.RouteState
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference
import java.util.Locale

/**
 * 机器人控制 ViewModel
 *
 * MVI 架构核心：
 * - UiState 唯一可信源（StateFlow）
 * - 输入 → 按键状态跟踪 → 节流 → WSS/JSON 发送
 * - Fail-safe：后台 → 急停
 */
@OptIn(FlowPreview::class)
class RobotControlViewModel(
    private val appContext: Context,
    private val controlChannel: ControlChannel,
    private val gamepadInputService: GamepadInputService,
    private val config: ConnectionConfig,
    private val systemScreenTimeout: SystemScreenTimeout,
    private val endpoints: EndpointStore,
    private val gatewayLookup: GatewayLookup,
    private val commandBus: CommandBus,
    private val wifiConnector: WifiConnector,
    private val savedApPasswords: SavedApPasswordStore,
    private val pairingUseCase: PairingUseCase,
    private val pairingSessionCoordinator: PairingSessionCoordinator,
    private val hapticsSettingStore: HapticsSettingStore,
    private val hapticsController: HapticsController,
    private val virtualRobots: VirtualRobotManager,
    private val developerModeStore: DeveloperModeStore,
    private val clock: AppClock,
    private val appInfo: AppInfo
) : ViewModel() {

    /** 共享 UI 手势计时读取的平台时钟。 */
    val appClock: AppClock get() = clock

    /** 本应用会话独立的 UI 语义动作注册表（不绘制、不占布局）。 */
    val uiActionRegistry = UiActionRegistry()

    companion object {
        private const val TAG = "RobotControlVM"
        private const val DISCOVERY_SCAN_TIMEOUT_SECONDS = 10
        private const val AP_CONNECT_TIMEOUT_SECONDS = 20
        private const val AP_NETWORK_BIND_SETTLE_MS = 800L
        private const val RECONNECT_BASE_MS = 1_000L
        private const val RECONNECT_MAX_MS = 30_000L
        private const val RECONNECT_MAX_SHIFT = 5  // 1s<<5 = 32s，已超上限，仅防溢出
        private const val STABLE_CONNECTION_MS = 10_000L
        // 比服务端 ready_timeout_s 长：否则服务端还在等就绪，掌机先报"启动失败"。
        private const val INFERENCE_RESTART_TIMEOUT_MS = 60_000L
        // 返回请求被机器人受理后，等 5Hz 状态快照确认 active_skill 清空。
        private const val SKILL_ABORT_CONFIRM_TIMEOUT_MS = 5_000L
        // 状态过期后后台静默重同步的间隔，以及持续失效多久才弹错误遮罩。
        private const val SILENT_RESYNC_INTERVAL_MS = 2_000L
        private const val SILENT_RESYNC_ERROR_DELAY_MS = 5_000L
    }

    // ==================== UI 状态 ====================

    private val _uiState = MutableStateFlow(
        UiState(
            serverHost = endpoints.serverHost,
            serverPort = endpoints.serverPort
        ).withScreenTimeout()
    )
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    /** 会话/路由纯状态模型：页面与后续广播命令共用同一套转换。 */
    private val _sessionState = MutableStateFlow(AppSessionState())
    val sessionState: StateFlow<AppSessionState> = _sessionState.asStateFlow()

    // ==================== T-03/T-03x/T-03s/T-23 确认页 / 门禁 ====================

    private val bindingStore = RobotBindingStore(appContext)
    private val _robotBinding = MutableStateFlow<RobotBindingStore.Binding?>(loadVisibleActiveBinding())
    val robotBinding: StateFlow<RobotBindingStore.Binding?> = _robotBinding.asStateFlow()
    private val _bindings = MutableStateFlow(loadVisibleBindings())
    val bindings: StateFlow<List<RobotBindingStore.Binding>> = _bindings.asStateFlow()
    val robotIdentity: StateFlow<DeviceIdentity?> = controlChannel.identity

    // ==================== 开发者模式 / 虚拟机器人 ====================

    private val developerController = DeveloperModeController(developerModeStore, clock)
    private val _developerUiState = MutableStateFlow(DeveloperUiState())
    val developerUiStateFlow: StateFlow<DeveloperUiState> = _developerUiState.asStateFlow()
    val developerModeEnabled: StateFlow<Boolean> = developerController.enabledFlow
    val showVirtualDebug: StateFlow<Boolean> = developerController.showVirtualDebugFlow
    private var virtualPairingActive = false
    private var virtualPairingFromDiscovery = false
    private var virtualPairingReturnHost: String? = null
    private var virtualPairingReturnPort: Int? = null

    private fun currentVirtualCandidates(): List<VirtualRobotCandidate> {
        val bindings = bindingStore.loadAll()
        return VirtualRobotPresentation.candidates(
            developerModeEnabled = developerModeStore.enabled,
            profiles = virtualRobots.all(),
            isPaired = { profile ->
                val host = VirtualTargets.host(profile.id)
                bindings.any { it.virtualId == profile.id || it.host == host }
            }
        )
    }

    /** 开发者页增删改名/开关变化时同步 T-02 搜索列表里的虚拟项（不依赖 Wi-Fi 扫描）。 */
    private fun syncVirtualDiscovery() {
        applyDiscovery(DiscoveryEvent.VirtualCandidatesChanged(currentVirtualCandidates()))
    }

    private fun loadVisibleBindings(): List<RobotBindingStore.Binding> =
        bindingStore.loadAll().filter {
            developerModeStore.enabled || it.virtualId.isBlank()
        }

    private fun loadVisibleActiveBinding(): RobotBindingStore.Binding? {
        val visible = loadVisibleBindings()
        if (visible.isEmpty()) return null
        val activeKey = bindingStore.load()?.let { RobotBindingStore.bindingKey(it) }
        return visible.firstOrNull { RobotBindingStore.bindingKey(it) == activeKey }
            ?: visible.first()
    }

    // ==================== 我的设备 / 信任设备管理 ====================

    private val _myDevicesDialog = MutableStateFlow<MyDevicesDialogState?>(null)
    val myDevicesDialog: StateFlow<MyDevicesDialogState?> = _myDevicesDialog.asStateFlow()

    private val _myDevicesTrust = MutableStateFlow(TrustedDevicesState())
    val myDevicesTrust: StateFlow<TrustedDevicesState> = _myDevicesTrust.asStateFlow()
    private var trustLoadJob: Job? = null
    private var trustRevokeJob: Job? = null
    private var myDevicesTrustTargetKey: String? = null

    private val _confirmState = MutableStateFlow(ConfirmFlowState())
    val confirmState: StateFlow<ConfirmFlowState> = _confirmState.asStateFlow()
    private var confirmRetryJob: Job? = null

    // ==================== 首次控制安全须知 & 全局过渡/提示 ====================

    private val safetyAcknowledgements = SafetyAcknowledgementStore(appContext)
    private val _safetyNotice = MutableStateFlow(SafetyNoticeState())
    val safetyNotice: StateFlow<SafetyNoticeState> = _safetyNotice.asStateFlow()

    private val _controlIntroToken = MutableStateFlow(0)
    val controlIntroToken: StateFlow<Int> = _controlIntroToken.asStateFlow()

    private val _uiToast = MutableStateFlow<String?>(null)
    val uiToast: StateFlow<String?> = _uiToast.asStateFlow()
    private val _uiToastWarning = MutableStateFlow(false)
    val uiToastWarning: StateFlow<Boolean> = _uiToastWarning.asStateFlow()
    private var uiToastJob: Job? = null

    // ==================== 手柄设置（振动提示开关偏好） ====================

    private val _hapticsEnabled = MutableStateFlow(hapticsSettingStore.enabled)
    val hapticsEnabled: StateFlow<Boolean> = _hapticsEnabled.asStateFlow()

    fun setHapticsEnabled(enabled: Boolean) {
        hapticsSettingStore.enabled = enabled
        _hapticsEnabled.value = enabled
        showUiToast(if (enabled) "已开启振动提示" else "已关闭振动提示")
    }

    // ==================== 开发者模式 / 虚拟机器人操作 ====================

    fun onAboutVersionTap() {
        val feedback = developerController.onAboutVersionTap()
        feedback.toast?.let { showUiToast(it, feedback.warning) }
    }

    fun onAboutVersionLeft() {
        developerController.onAboutVersionLeft()
    }

    fun setDeveloperModeEnabled(enabled: Boolean) {
        developerController.setEnabled(enabled)
    }

    fun setShowVirtualDebug(enabled: Boolean) {
        developerController.setShowVirtualDebug(enabled)
    }

    fun addVirtualRobot(name: String): Boolean {
        return try {
            val profile = virtualRobots.add(name.trim())
            showUiToast("已添加 ${VirtualTargets.displayName(profile.name)}")
            recomputeDeveloperUiState()
            syncVirtualDiscovery()
            true
        } catch (e: IllegalArgumentException) {
            showUiToast(e.message ?: "名称无效", warn = true)
            false
        }
    }

    fun renameVirtualRobot(id: String, name: String): Boolean {
        return try {
            val profile = virtualRobots.rename(id, name) ?: run {
                showUiToast("虚拟机器人不存在", warn = true)
                return false
            }
            val displayName = VirtualTargets.displayName(profile.name)
            bindingStore.loadAll()
                .filter { it.virtualId == id || it.host == VirtualTargets.host(id) }
                .forEach { binding ->
                    bindingStore.updateAbout(
                        ref = RobotBindingStore.bindingKey(binding),
                        hostname = displayName,
                        model = profile.model
                    )
                }
            refreshBindings()
            if (VirtualTargets.isVirtualHost(_uiState.value.serverHost)) refreshAbout()
            recomputeDeveloperUiState()
            syncVirtualDiscovery()
            true
        } catch (e: IllegalArgumentException) {
            showUiToast(e.message ?: "名称无效", warn = true)
            false
        }
    }

    fun removeVirtualRobot(id: String) {
        val profile = virtualRobots.get(id) ?: return
        val host = VirtualTargets.host(profile.id)
        val currentHost = _uiState.value.serverHost
        if (currentHost == host) disconnectRobot()
        bindingStore.loadAll()
            .filter { it.virtualId == id || it.host == host }
            .forEach { bindingStore.remove(RobotBindingStore.bindingKey(it)) }
        virtualRobots.remove(id)
        if (VirtualTargets.isVirtualHost(currentHost)) switchEndpointsOffVirtual()
        refreshBindings()
        recomputeDeveloperUiState()
        syncVirtualDiscovery()
        showUiToast("已删除 ${VirtualTargets.displayName(profile.name)}")
    }

    fun clearVirtualRobots() {
        val removed = virtualRobots.all()
        if (removed.isEmpty()) return
        val hosts = removed.map { VirtualTargets.host(it.id) }.toSet()
        val currentHost = _uiState.value.serverHost
        if (VirtualTargets.isVirtualHost(currentHost) && currentHost in hosts) {
            disconnectRobot()
        }
        bindingStore.removeVirtualBindings()
        virtualRobots.clear()
        if (VirtualTargets.isVirtualHost(currentHost)) switchEndpointsOffVirtual()
        refreshBindings()
        recomputeDeveloperUiState()
        syncVirtualDiscovery()
        showUiToast("已清除全部虚拟机器人")
    }

    fun refreshVirtualPrompt(id: String) {
        val profile = virtualRobots.refreshPrompt(id) ?: run {
            showUiToast("虚拟机器人不存在", warn = true)
            return
        }
        showUiToast(
            if (profile.pairingMethod == "code") "已刷新虚拟配对码"
            else "已刷新虚拟灯色序列"
        )
        recomputeDeveloperUiState()
    }

    fun startVirtualPairing(id: String) {
        startVirtualPairingInternal(id, fromDiscovery = false)
    }

    private fun startVirtualPairingFromDiscovery(id: String): Boolean {
        return startVirtualPairingInternal(id, fromDiscovery = true)
    }

    /** T-02 点已配对虚拟项：复用本机绑定直接连接，不再进入配对页。 */
    private fun startVirtualConnectFromDiscovery(id: String): Boolean {
        val profile = virtualRobots.get(id) ?: run {
            showUiToast("虚拟机器人不存在", warn = true)
            return false
        }
        val ui = _uiState.value
        if (ui.connectionStatus == ConnectionStatus.CONNECTED ||
            ui.connectionStatus == ConnectionStatus.CONNECTING ||
            reconnecting.get()
        ) {
            showUiToast("请先结束控制并断开当前机器人", warn = true)
            return false
        }
        if (pairingPage.value.isFlowVisible) return false
        val host = VirtualTargets.host(id)
        val port = VirtualTargets.DEFAULT_PORT
        val binding = bindingStore.loadAll().firstOrNull {
            it.virtualId == id || it.host == host
        } ?: return startVirtualPairingInternal(id, fromDiscovery = true)
        val selected = pairingUseCase.activateBinding(binding, host, port) ?: run {
            showUiToast("未找到已配对机器人记录", warn = true)
            return false
        }
        _aboutState.value = AboutState(appVersion = currentAppVersion())
        _uiState.update {
            it.copy(
                serverHost = host,
                serverPort = port,
                connectionStatus = ConnectionStatus.CONNECTING,
                connectionError = null
            )
        }
        pairingPageController.clearPage()
        refreshBindings()
        _robotBinding.value = selected
        val target = PairingTarget(
            displayName = VirtualTargets.displayName(profile.name),
            host = host,
            port = port,
            virtual = true
        )
        dispatchSession(AppSessionEvent.OpenRoute(AppRoute.HOME))
        trustedConnectBusyGate.arm(target)
        connectRobot()
        return true
    }

    private fun startVirtualPairingInternal(id: String, fromDiscovery: Boolean): Boolean {
        val profile = virtualRobots.get(id) ?: run {
            showUiToast("虚拟机器人不存在", warn = true)
            return false
        }
        val ui = _uiState.value
        if (ui.connectionStatus == ConnectionStatus.CONNECTED ||
            ui.connectionStatus == ConnectionStatus.CONNECTING ||
            reconnecting.get()
        ) {
            showUiToast("请先结束控制并断开当前机器人", warn = true)
            return false
        }
        if (pairingPage.value.isFlowVisible) return false
        val host = VirtualTargets.host(id)
        val port = VirtualTargets.DEFAULT_PORT
        virtualPairingReturnHost = endpoints.serverHost
        virtualPairingReturnPort = endpoints.serverPort
        virtualPairingActive = true
        virtualPairingFromDiscovery = fromDiscovery
        endpoints.setServerHost(host)
        endpoints.setServerPort(port)
        _uiState.update { it.copy(serverHost = host, serverPort = port) }
        val target = PairingTarget(
            displayName = VirtualTargets.displayName(profile.name),
            host = host,
            port = port,
            virtual = true
        )
        pairingPageController.startVirtualPairing(target, profile.pairingMethod)
        return true
    }

    private fun switchEndpointsOffVirtual() {
        val real = bindingStore.loadAll().firstOrNull { it.virtualId.isBlank() }
        if (real != null) {
            val selected = pairingUseCase.selectBinding(RobotBindingStore.bindingKey(real)) ?: real
            endpoints.setServerHost(selected.host)
            endpoints.setServerPort(selected.port)
        } else {
            endpoints.setServerHost(null)
            endpoints.setServerPort(null)
        }
        _uiState.update {
            it.copy(
                serverHost = endpoints.serverHost,
                serverPort = endpoints.serverPort,
                connectionError = null
            )
        }
        _aboutState.value = AboutState(appVersion = currentAppVersion())
        _robotBinding.value = loadVisibleActiveBinding()
    }

    private fun restoreVirtualPairingEndpoints() {
        val host = virtualPairingReturnHost
        val port = virtualPairingReturnPort
        virtualPairingReturnHost = null
        virtualPairingReturnPort = null
        if (host != null) endpoints.setServerHost(host)
        if (port != null) endpoints.setServerPort(port)
        _uiState.update {
            it.copy(
                serverHost = endpoints.serverHost,
                serverPort = endpoints.serverPort,
                connectionError = null
            )
        }
        refreshBindings()
    }

    private fun finishVirtualPairingReturn() {
        virtualPairingActive = false
        virtualPairingFromDiscovery = false
        restoreVirtualPairingEndpoints()
        _sessionState.update { state ->
            val base = if (state.route == AppRoute.SETTINGS) state
            else AppSessionReducer.reduce(state, AppSessionEvent.OpenRoute(AppRoute.SETTINGS), null)
            AppSessionReducer.reduce(
                base,
                AppSessionEvent.SettingsTabChanged(SettingsGroup.DEVELOPER.storageKey),
                null
            )
        }
        recomputeDeveloperUiState()
    }

    /** 从 T-02 搜索列表发起的虚拟配对取消/返回时回到搜索列表，而不是开发者页。 */
    private fun finishVirtualPairingReturnToDiscovery() {
        virtualPairingActive = false
        virtualPairingFromDiscovery = false
        restoreVirtualPairingEndpoints()
        restoreDiscoveryList()
        recomputeDeveloperUiState()
    }

    private fun handleDeveloperModeChanged(enabled: Boolean) {
        if (!enabled) {
            developerController.resetGesture()
            val host = _uiState.value.serverHost
            if (VirtualTargets.isVirtualHost(host)) {
                disconnectRobot()
                switchEndpointsOffVirtual()
            }
            refreshBindings()
        } else {
            refreshBindings()
        }
        recomputeDeveloperUiState()
        syncVirtualDiscovery()
    }

    private fun observeDeveloperState() {
        viewModelScope.launch {
            developerModeStore.enabledFlow.drop(1).collect { handleDeveloperModeChanged(it) }
        }
        viewModelScope.launch {
            developerModeStore.showVirtualDebugFlow.collect { recomputeDeveloperUiState() }
        }
        viewModelScope.launch {
            virtualRobots.profiles.collect {
                recomputeDeveloperUiState()
                syncVirtualDiscovery()
            }
        }
        viewModelScope.launch {
            virtualRobots.debugStates.collect { recomputeDeveloperUiState() }
        }
        viewModelScope.launch {
            _bindings.collect {
                recomputeDeveloperUiState()
                syncVirtualDiscovery()
            }
        }
        viewModelScope.launch {
            _uiState.collect { recomputeDeveloperUiState() }
        }
        recomputeDeveloperUiState()
        syncVirtualDiscovery()
    }

    private fun recomputeDeveloperUiState() {
        val enabled = developerModeStore.enabled
        val showDebug = developerModeStore.showVirtualDebug
        val bindings = _bindings.value
        val ui = _uiState.value
        val connectedHost = ui.serverHost.takeIf {
            ui.connectionStatus == ConnectionStatus.CONNECTED
        }
        _developerUiState.value = VirtualRobotPresentation.developerState(
            developerModeEnabled = enabled,
            showVirtualDebug = showDebug,
            profiles = virtualRobots.all(),
            isPaired = { profile ->
                val host = VirtualTargets.host(profile.id)
                bindings.any { it.virtualId == profile.id || it.host == host }
            },
            connectedHost = connectedHost,
            debugState = { id -> virtualRobots.debug(id) }
        )
    }

    private fun currentTerminalType(): TerminalType {
        val configuration = appContext.resources.configuration
        return RpLayout.resolveTerminal(
            configuration.smallestScreenWidthDp,
            configuration.screenWidthDp
        )
    }

    private fun triggerHaptic(event: HapticsEvent) {
        hapticsController.trigger(
            event = event,
            enabled = _hapticsEnabled.value,
            terminal = currentTerminalType()
        )
    }

    private val _debugBatterySoc = MutableStateFlow<Float?>(null)
    val debugBatterySoc: StateFlow<Float?> = _debugBatterySoc.asStateFlow()

    private fun effectiveBatterySoc(): Float? = _debugBatterySoc.value ?: _telemetry.value.batteryData
        ?.soc
        ?.takeIf { it.isFinite() && it >= 0f }

    /** 设置中心界面提示复用全局 toast。 */
    fun showSettingsToast(message: String, warning: Boolean = false) {
        showUiToast(message, warning)
    }

    // ==================== 共享控制编排 ====================

    val controlController: RobotControlController by lazy {
        RobotControlController(
            channel = controlChannel,
            scope = viewModelScope,
            sendScope = controlScope,
            clock = clock,
            confirmState = { _confirmState.value },
            updateConfirmState = { _confirmState.value = it },
            onOpenRoute = { route -> dispatchSession(AppSessionEvent.OpenRoute(route)) },
            isControlRoute = { _sessionState.value.route == AppRoute.CONTROL },
            safetyModalVisible = { _safetyNotice.value.visible },
            inSession = { _confirmState.value.inSession },
            skillBusy = { skillBusyBlocked || _skillUiState.value.busy },
            onToast = { message, warn -> showUiToast(message, warn) },
            onHaptic = { event -> triggerHaptic(event) },
            onAppBlockedInteraction = {
                _uiState.update { it.copy(appBlockHintCount = it.appBlockHintCount + 1) }
            },
            onStateChanged = { state -> syncUiStateFromController(state) }
        )
    }

    private fun syncUiStateFromController(s: RobotControlState) {
        _uiState.update { current ->
            current.copy(
                connectionStatus = s.connectionStatus,
                isEstopping = s.isEstopping,
                estopStatus = s.estopStatus,
                route = s.route,
                inference = s.inference,
                notices = s.notices,
                activeNotice = s.activeNotice,
                inferenceRestartState = s.inferenceRestartState,
                inferenceReady = s.inferenceReady,
                protectFailed = s.protectFailed,
                protectionState = s.protectionState,
                stateUnknown = s.stateUnknown,
                stateSyncError = s.stateSyncError,
                controlStopLatched = s.controlStopLatched,
                leaseState = s.leaseState,
                takeoverRequest = s.takeoverRequest,
                takeoverOutcome = s.takeoverOutcome,
                pressedButtons = s.pressedButtons
            )
        }
    }

    val controlWorkspacePending: StateFlow<ControlPendingRequest?>
        get() = controlController.controlWorkspacePending
    val controlWorkspaceDialog: StateFlow<ControlConfirmRequest?>
        get() = controlController.controlWorkspaceDialog
    val controlWorkspaceView: StateFlow<ControlCameraView>
        get() = controlController.controlWorkspaceView
    val controlMoving: StateFlow<Boolean>
        get() = controlController.controlMoving
    val stopFeedback: StateFlow<StopFeedbackState>
        get() = controlController.stopFeedback
    val endControlState: StateFlow<EndControlState>
        get() = controlController.endControlState
    val abComboHold: StateFlow<AbComboHoldUi>
        get() = controlController.abComboHold

    private data class ConfirmGateOverrides(
        val minProtocolVersion: Int? = null,
        val additionalFeatures: Set<String> = emptySet(),
        val speedFault: Boolean = false
    )

    fun dispatchSession(event: AppSessionEvent, homeUi: HomeUiModel? = null) {
        // 首页下拉历史/已配对设备：关闭菜单后按真实绑定、连接与安全门禁处理。
        if (event is AppSessionEvent.DropdownItemClick &&
            event.kind == DeviceDropdownKind.HISTORY
        ) {
            _sessionState.update { AppSessionReducer.reduce(it, AppSessionEvent.CloseOverlay, homeUi) }
            val ref = bindingKeyFromDropdownKey(event.key)
            if (ref != null) {
                onMyDevicesConnectBinding(ref)
            } else {
                showUiToast("未找到已配对机器人记录", warn = true)
            }
            return
        }
        // 首页下拉「当前连接」按 HTML 规则进入确认族对应状态（T-03x/T-03s/T-23/T-03）；
        // 未连接时代码不拦截，保持纯 reducer 的默认路由。
        if (event is AppSessionEvent.DropdownItemClick &&
            event.kind == DeviceDropdownKind.CURRENT &&
            openConfirmCurrentDevice()
        ) {
            return
        }
        // 进入控制前先走安全须知门禁（触屏按钮与手柄 A 走同一入口）。
        val state = _sessionState.value
        if (state.route == AppRoute.HOME && state.overlay == AppOverlay.NONE) {
            val action = when {
                event is AppSessionEvent.CtaClick && event.action == HomeCtaAction.OPEN_CONTROL -> true
                event is AppSessionEvent.Confirm &&
                    state.focus == HomeFocusKey.PRIMARY_CTA &&
                    homeUi?.cta?.action == HomeCtaAction.OPEN_CONTROL -> true
                else -> false
            }
            if (action) {
                enterControlSession(cinematic = true)
                return
            }
        }
        val guideTwoColumns = currentTerminalType() == TerminalType.TABLET
        _sessionState.update {
            AppSessionReducer.reduce(it, event, homeUi, guideTwoColumns = guideTwoColumns)
        }
    }

    /** 统一返回：安全须知 / 确认页 / T-02 搜索页先处理各自子状态，再退回会话路由。 */
    fun handleBack(homeUi: HomeUiModel? = null) {
        if (_myDevicesDialog.value != null) {
            _myDevicesDialog.value = null
            return
        }
        if (_safetyNotice.value.visible) {
            onSafetyCancel()
            return
        }
        if (_sessionState.value.route == AppRoute.CONTROL) {
            if (controlController.controlWorkspaceDialog.value != null) {
                onControlWorkspaceDialogCancel()
            } else {
                onControlWorkspaceReturnHome()
            }
            return
        }
        if (_sessionState.value.route == AppRoute.CONFIRM) {
            onConfirmBack()
            return
        }
        if (pairingPage.value.isFlowVisible && _sessionState.value.route != AppRoute.DISCOVER) {
            if (handlePairingBack()) return
        }
        if (_sessionState.value.route == AppRoute.DISCOVER) {
            if (handlePairingBack()) return
            if (handleDiscoveryBack()) return
        }
        dispatchSession(AppSessionEvent.Back, homeUi)
    }

    fun onConfirmBack() {
        val route = if (_confirmState.value.mode == ConfirmPageMode.CURRENT_DEVICE) {
            AppRoute.CONTROL
        } else {
            AppRoute.HOME
        }
        dispatchSession(AppSessionEvent.OpenRoute(route))
    }

    fun onConfirmPrimary() {
        val state = _confirmState.value
        when (state.mode) {
            ConfirmPageMode.FIRST_CONFIRM, ConfirmPageMode.SESSION_ENDED -> {
                if (!state.canStartControl) return
                _confirmState.update { ConfirmFlowReducer.reduce(it, ConfirmFlowEvent.StartControl) }
                enterControlSession(cinematic = false)
            }
            ConfirmPageMode.CURRENT_DEVICE -> {
                enterControlSession(cinematic = false)
            }
            ConfirmPageMode.VALIDATION_ERROR -> Unit
        }
    }

    // ==================== 首次控制安全须知 ====================

    private fun currentRobotIdForSafety(): String {
        val summary = currentDeviceSummary()
        val ui = _uiState.value
        return listOf(
            summary.serial,
            summary.softwareSn,
            summary.machineId,
            _robotBinding.value?.serial.orEmpty(),
            "${ui.serverHost}:${ui.serverPort}"
        ).firstOrNull { it.isNotBlank() } ?: "robot"
    }

    private fun currentRobotNameForSafety(): String {
        val name = currentDeviceSummary().name
        if (name.isNotBlank() && name != DeviceSummaryFactory.UNREPORTED) return name
        return _uiState.value.serverHost.ifBlank { "机器人" }
    }

    /** 进入控制会话统一入口：首次未确认安全须知时先弹 T-01；确认后按需播放转场。 */
    private fun enterControlSession(cinematic: Boolean): Boolean {
        val ui = _uiState.value
        if (ui.connectionStatus != ConnectionStatus.CONNECTED) {
            showUiToast("当前设备不可进入控制")
            return false
        }
        val flow = _confirmState.value
        if (flow.failure != null) {
            dispatchSession(AppSessionEvent.OpenRoute(AppRoute.CONFIRM))
            return false
        }
        if (!flow.canStartControl) {
            showUiToast("当前设备不可进入控制")
            return false
        }
        if (!flow.inSession) {
            _confirmState.update { ConfirmFlowReducer.reduce(it, ConfirmFlowEvent.StartControl) }
        }
        dispatchSession(AppSessionEvent.OpenRoute(AppRoute.CONTROL))
        val robotId = currentRobotIdForSafety()
        if (!safetyAcknowledgements.hasAcknowledged(robotId, SAFETY_NOTICE_VERSION)) {
            _safetyNotice.value = SafetyNoticeReducer.reduce(
                SafetyNoticeState(),
                SafetyNoticeEvent.Open(robotId, currentRobotNameForSafety())
            )
        } else if (cinematic) {
            _controlIntroToken.value = _controlIntroToken.value + 1
        }
        return true
    }

    fun onSafetyToggle(index: Int) {
        _safetyNotice.update {
            SafetyNoticeReducer.reduce(it, SafetyNoticeEvent.Toggle(index))
        }
    }

    fun onSafetyMoveFocus(direction: SessionDirection) {
        _safetyNotice.update {
            SafetyNoticeReducer.reduce(it, SafetyNoticeEvent.MoveFocus(direction))
        }
    }

    fun onSafetyActivateFocused() {
        val state = _safetyNotice.value
        if (!state.visible) return
        when (val action = state.focusedAction) {
            is com.gamepad.controller.domain.model.SafetyFocusAction.Item -> onSafetyToggle(action.index)
            com.gamepad.controller.domain.model.SafetyFocusAction.Cancel -> onSafetyCancel()
            com.gamepad.controller.domain.model.SafetyFocusAction.Confirm -> {
                if (state.canConfirm) {
                    onSafetyConfirm()
                } else {
                    showUiToast(SafetyNoticeCopy.CONFIRM_DISABLED_TOAST, warn = true)
                }
            }
        }
    }

    fun onSafetyConfirm() {
        val state = _safetyNotice.value
        if (!state.canConfirm) return
        safetyAcknowledgements.acknowledge(state.robotId, SAFETY_NOTICE_VERSION)
        _safetyNotice.value = SafetyNoticeReducer.reduce(state, SafetyNoticeEvent.Confirm)
        // 安全须知确认后进入控制并播放首页→控制转场（HTML pendingHomeCinematic 路径）。
        _controlIntroToken.value = _controlIntroToken.value + 1
        showUiToast(SafetyNoticeCopy.CONFIRMED_TOAST)
    }

    private fun currentSafetyCancelInput(): SafetyCancelInput =
        _uiState.value.toSafetyCancelInput(currentBodyStatus().state)

    fun onSafetyCancel() {
        val state = _safetyNotice.value
        if (!state.visible) return
        val decision = SafetyNoticePolicy.cancelDecision(currentSafetyCancelInput())
        if (decision != SafetyCancelDecision.AllowReturnConfirm) {
            showUiToast(SafetyNoticePolicy.cancelMessage(decision), warn = true)
            return
        }
        _safetyNotice.value = SafetyNoticeReducer.reduce(
            state,
            SafetyNoticeEvent.Cancel(decision)
        )
        _confirmState.update {
            ConfirmFlowReducer.reduce(it, ConfirmFlowEvent.CancelSafety)
        }
        dispatchSession(AppSessionEvent.OpenRoute(AppRoute.CONFIRM))
        showUiToast(SafetyNoticeCopy.CANCEL_ALLOWED_TOAST)
    }

    // ==================== 控制工作台状态请求与输入 ====================

    private fun isControlWorkspaceRoute(): Boolean =
        _sessionState.value.route == AppRoute.CONTROL

    private fun controlDriveAllowedNow(): Boolean =
        !isControlWorkspaceRoute() || ControlWorkspacePolicy.canDrive(controlController.workspaceInputNow())

    fun onControlWorkspaceReturnHome() = controlController.onControlWorkspaceReturnHome()
    fun onControlWorkspaceDialogCancel() = controlController.onControlWorkspaceDialogCancel()
    fun onControlWorkspaceEndControl() = controlController.onControlWorkspaceEndControl()
    fun onEndControlHoistConfirm() = controlController.onEndControlHoistConfirm()
    fun onEndControlCancel() = controlController.onEndControlCancel()
    fun onControlWorkspaceLeft() = controlController.onControlWorkspaceLeft()
    fun onControlWorkspaceExitAfterDisconnect() = controlController.onControlWorkspaceExitAfterDisconnect()

    fun onJoystickTouchMove(x: Float, y: Float) = controlController.onJoystickTouchMove(x, y)
    fun onJoystickTouchRelease() = controlController.onJoystickTouchRelease()
    fun onRightJoystickTouchMove(x: Float, y: Float) = controlController.onRightJoystickTouchMove(x, y)
    fun onRightJoystickTouchRelease() = controlController.onRightJoystickTouchRelease()
    fun onTurnLeftTouch(pressed: Boolean) = controlController.onTurnLeftTouch(pressed)
    fun onTurnRightTouch(pressed: Boolean) = controlController.onTurnRightTouch(pressed)
    fun onYawStickTouch(x: Float) = controlController.onYawStickTouch(x)
    fun onYawStickRelease() = controlController.onYawStickRelease()
    fun onAppBlockedInteraction() = controlController.notifyAppBlocked()

    private fun showUiToast(message: String, warn: Boolean = false) {
        if (warn) triggerHaptic(HapticsEvent.FAIL_OR_BLOCK)
        uiToastJob?.cancel()
        _uiToastWarning.value = warn
        _uiToast.value = message
        uiToastJob = viewModelScope.launch {
            delay(if (warn) 2800L else 2200L)
            if (_uiToast.value == message) _uiToast.value = null
        }
    }

    fun onConfirmRetry() = retryConnectionValidation()

    fun onConfirmDisconnect() {
        disconnectRobot()
    }

    fun openConfirmCurrentDevice(): Boolean {
        val connected = _uiState.value.connectionStatus == ConnectionStatus.CONNECTED
        val state = _confirmState.value
        if (!connected && state.failure == null) return false
        if (connected && !state.validated && state.failure == null) {
            runConnectionValidation(connected = true, navigate = false)
        }
        _confirmState.update { ConfirmFlowReducer.reduce(it, ConfirmFlowEvent.OpenCurrentDevice) }
        dispatchSession(AppSessionEvent.OpenRoute(AppRoute.CONFIRM))
        return true
    }

    private fun retryConnectionValidation() {
        val state = _confirmState.value
        if (state.mode != ConfirmPageMode.VALIDATION_ERROR ||
            state.failure?.recoverable != true ||
            state.retrying
        ) {
            return
        }
        _confirmState.update { ConfirmFlowReducer.reduce(it, ConfirmFlowEvent.RetryStarted) }
        confirmRetryJob?.cancel()
        confirmRetryJob = viewModelScope.launch {
            delay(320L)
            val connected = _uiState.value.connectionStatus == ConnectionStatus.CONNECTED
            val (failure, speed) = evaluateConnectionGate(ConfirmGateOverrides())
            _confirmState.update { current ->
                ConfirmFlowReducer.reduce(
                    current,
                    ConfirmFlowEvent.ValidationCompleted(
                        connected = connected,
                        failure = failure,
                        speedSync = speed
                    )
                )
            }
            if (failure != null) triggerHaptic(HapticsEvent.FAIL_OR_BLOCK)
        }
    }

    fun endControlSession(): Boolean = controlController.endControlSession()

    private fun protectionBlocksEndControl(): Boolean {
        val ui = _uiState.value
        return ui.protectFailed || ProtectionStatePolicy.blocksMotion(ui.protectionState)
    }

    private fun evaluateConnectionGate(
        overrides: ConfirmGateOverrides
    ): Pair<ConfirmGateFailure?, SpeedSyncState> {
        val ui = _uiState.value
        val binding = bindingStore.bindingFor(ui.serverHost, ui.serverPort) ?: bindingStore.load()
        val identity = controlChannel.identity.value
        val negotiated = controlChannel.negotiatedProtocolVersion.value
        val features = controlChannel.features.value + identity?.features.orEmpty()
        val speedSync = if (overrides.speedFault) {
            SpeedSyncState.Failed("受控检查：速度同步失败", recoverable = true)
        } else {
            SpeedSyncState.Unavailable
        }
        val input = ConfirmGateInput(
            bindingPresent = binding != null,
            bindingTlsPin = binding?.tlsSpkiSha256,
            bindingDeviceSpki = binding?.spkiSha256,
            identity = identity,
            protocolVersion = negotiated ?: identity?.protocolVersion,
            features = features,
            minProtocolVersion = overrides.minProtocolVersion ?: CONFIRM_MIN_PROTOCOL_VERSION,
            requiredFeatures = CONFIRM_REQUIRED_CONTROL_FEATURES + overrides.additionalFeatures,
            speedSync = speedSync
        )
        return RobotValidationGate.validate(input) to speedSync
    }

    private fun runConnectionValidation(
        connected: Boolean,
        overrides: ConfirmGateOverrides = ConfirmGateOverrides(),
        navigate: Boolean = true
    ): ConfirmGateFailure? {
        val (failure, speed) = evaluateConnectionGate(overrides)
        _confirmState.update { current ->
            ConfirmFlowReducer.reduce(
                current,
                ConfirmFlowEvent.ValidationCompleted(
                    connected = connected,
                    failure = failure,
                    speedSync = speed
                )
            )
        }
        if (failure != null && !reconnecting.get()) triggerHaptic(HapticsEvent.FAIL_OR_BLOCK)
        if (navigate) {
            dispatchSession(AppSessionEvent.OpenRoute(AppRoute.CONFIRM))
        }
        return failure
    }

    private fun onConnectionEstablished() {
        val ui = _uiState.value
        val identity = controlChannel.identity.value
        val marked = bindingStore.markUsedForConnection(
            host = ui.serverHost,
            port = ui.serverPort,
            serial = identity?.serial.orEmpty()
        )
        _bindings.value = loadVisibleBindings()
        _robotBinding.value = marked ?: bindingStore.bindingFor(ui.serverHost, ui.serverPort)
        val route = _sessionState.value.route
        val failure = runConnectionValidation(connected = true, navigate = false)
        if (failure == null) triggerHaptic(HapticsEvent.CONNECT_SUCCESS)
        val shouldRoute = ConfirmSessionFlowPolicy.shouldRouteToConfirmAfterValidation(
            route = route,
            failure = failure,
            state = _confirmState.value
        )
        if (shouldRoute) {
            dispatchSession(AppSessionEvent.OpenRoute(AppRoute.CONFIRM))
        }
        refreshAbout()
    }

    private fun currentBodyStatus(): RobotBodyStatusUi =
        RobotBodyStateMapper.map(controlChannel.skillState.value)

    private fun currentDeviceSummary(): DeviceSummary {
        val ui = _uiState.value
        val about = _aboutState.value
        return DeviceSummaryFactory.from(
            DeviceInfoInput(
                fullAbout = about.fullAbout,
                publicAbout = about.publicAbout,
                identity = controlChannel.identity.value,
                binding = bindingStore.bindingFor(ui.serverHost, ui.serverPort)
                    ?: loadVisibleActiveBinding(),
                host = ui.serverHost,
                port = ui.serverPort,
                connectionMode = about.connectionMode,
                connected = ui.connectionStatus == ConnectionStatus.CONNECTED,
                appVersion = about.appVersion.ifBlank { currentAppVersion() },
                body = currentBodyStatus(),
                batterySocPercent = _telemetry.value.batteryData?.soc
            )
        )
    }

    // ==================== 我的设备 / 历史设备 / 信任设备 ====================

    /** 从本机绑定存储重新读取列表（配对/命令/连接后同步 UI）。 */
    fun refreshBindings() {
        _bindings.value = loadVisibleBindings()
        val ui = _uiState.value
        _robotBinding.value = _bindings.value.firstOrNull {
            it.host == ui.serverHost && it.port == ui.serverPort
        } ?: loadVisibleActiveBinding()
        recomputeDeveloperUiState()
    }

    private fun currentBindingKey(): String? {
        val ui = _uiState.value
        val binding = bindingStore.bindingFor(ui.serverHost, ui.serverPort)
            ?: if (ui.isConnected) bindingStore.load() else null
        return binding?.let { RobotBindingStore.bindingKey(it) }
    }

    private fun findBindingByKey(key: String): RobotBindingStore.Binding? {
        val trimmed = key.trim()
        if (trimmed.isEmpty()) return null
        val visible = loadVisibleBindings()
        return visible.firstOrNull { RobotBindingStore.bindingKey(it) == trimmed }
            ?: visible.firstOrNull {
                it.serial == trimmed || it.host == trimmed || "${it.host}:${it.port}" == trimmed
            }
    }

    private fun currentDeviceSafetySnapshot(): DeviceSafetySnapshot {
        val ui = _uiState.value
        val connected = ui.connectionStatus == ConnectionStatus.CONNECTED
        val body = currentBodyStatus()
        val stop = controlController.stopFeedback.value
        return DeviceSafetySnapshot(
            connected = connected,
            disconnectedInSession = _confirmState.value.inSession && !connected,
            stateUnknown = ui.stateUnknown,
            requestPending = controlController.controlWorkspacePending.value != null,
            stopPending = StopSafetyPolicy.isPending(stop),
            stopUnconfirmed = StopSafetyPolicy.isUnconfirmed(stop),
            bodyState = body.state,
            bodyLabel = body.label
        )
    }

    fun onMyDevicesPrimaryAction(action: MyDevicesPrimaryAction) {
        when (action) {
            MyDevicesPrimaryAction.OPEN_VALIDATION_ERROR,
            MyDevicesPrimaryAction.OPEN_CONFIRM -> {
                openConfirmCurrentDevice()
            }
            MyDevicesPrimaryAction.ENTER_CONTROL -> {
                enterControlSession(cinematic = true)
            }
            MyDevicesPrimaryAction.RETURN_CONTROL -> {
                val ui = _uiState.value
                val state = _confirmState.value
                if (!ui.isConnected && state.inSession) {
                    // 连接中断但会话仍存在：直接回控制页查看安全遮罩/退出入口，不伪造重连或清除会话。
                    dispatchSession(AppSessionEvent.OpenRoute(AppRoute.CONTROL))
                } else {
                    enterControlSession(cinematic = false)
                }
            }
        }
    }

    fun onMyDevicesRequestDisconnect() {
        val snapshot = currentDeviceSafetySnapshot()
        val decision = MyDevicesPolicy.disconnectDecision(snapshot)
        MyDevicesHapticPolicy.eventFor(decision)?.let { triggerHaptic(it) }
        _myDevicesDialog.value = MyDevicesPolicy.dialogForDisconnect(decision, snapshot.bodyLabel)
    }

    fun onMyDevicesConnectBinding(ref: String) {
        val binding = findBindingByKey(ref)
        if (binding == null) {
            refreshBindings()
            showUiToast("未找到已配对机器人记录", warn = true)
            return
        }
        val ui = _uiState.value
        val connected = ui.connectionStatus == ConnectionStatus.CONNECTED
        val bindingKey = RobotBindingStore.bindingKey(binding)
        if (connected && currentBindingKey() == bindingKey) {
            openConfirmCurrentDevice()
            return
        }
        val snapshot = currentDeviceSafetySnapshot()
        val decision = MyDevicesPolicy.switchDecision(snapshot)
        if (decision == DeviceSwitchDecision.CONNECT) {
            connectBindingNow(binding)
            return
        }
        MyDevicesHapticPolicy.eventFor(decision)?.let { triggerHaptic(it) }
        val targetName = MyDevicesPolicy.recordFromBinding(binding).displayName
        val currentName = if (connected) {
            MyDevicesPolicy.currentRecord(
                summary = currentDeviceSummary(),
                binding = _robotBinding.value,
                connected = true
            ).displayName
        } else {
            "当前机器人"
        }
        _myDevicesDialog.value = MyDevicesPolicy.dialogForSwitch(
            decision = decision,
            targetName = targetName,
            currentName = currentName,
            targetKey = bindingKey,
            bodyLabel = snapshot.bodyLabel
        )
    }

    fun onMyDevicesDialogPrimary() {
        val dialog = _myDevicesDialog.value ?: return
        _myDevicesDialog.value = null
        when (dialog.primaryAction) {
            MyDevicesDialogAction.DISMISS -> Unit
            MyDevicesDialogAction.CONFIRM_SWITCH -> confirmSwitchToBinding(dialog.targetKey)
            MyDevicesDialogAction.CONFIRM_DISCONNECT -> {
                disconnectRobot()
                dispatchSession(AppSessionEvent.OpenRoute(AppRoute.HOME))
            }
            MyDevicesDialogAction.OPEN_CONTROL -> openControlAfterDeviceGuard()
            MyDevicesDialogAction.PROMPT_EXIT_CONTROL -> {
                _myDevicesDialog.value = MyDevicesPolicy.exitControlConfirmDialog()
            }
            MyDevicesDialogAction.CONFIRM_EXIT_CONTROL -> {
                // 复用票 09 的安全退出控制页流程：仅退出本地页面，不宣称已停止/失能/释放控制权。
                onControlWorkspaceExitAfterDisconnect()
            }
        }
    }

    fun onMyDevicesDialogSecondary() {
        val dialog = _myDevicesDialog.value ?: return
        _myDevicesDialog.value = null
        if (dialog.secondaryAction == MyDevicesDialogAction.OPEN_CONTROL) {
            openControlAfterDeviceGuard()
        }
    }

    fun dismissMyDevicesDialog() {
        _myDevicesDialog.value = null
    }

    private fun openControlAfterDeviceGuard() {
        val connected = _uiState.value.connectionStatus == ConnectionStatus.CONNECTED
        if (!connected) return
        if (_confirmState.value.inSession) {
            enterControlSession(cinematic = false)
        } else if (!openConfirmCurrentDevice()) {
            dispatchSession(AppSessionEvent.OpenRoute(AppRoute.CONFIRM))
        }
    }

    private fun confirmSwitchToBinding(targetKey: String?) {
        val binding = targetKey?.let { findBindingByKey(it) } ?: run {
            showUiToast("未找到已配对机器人记录", warn = true)
            return
        }
        // 先断开当前连接并释放控制权（disconnectRobot 会把真实断开协程排在 connect 之前）。
        disconnectRobot()
        connectBindingNow(binding)
    }

    private fun connectBindingNow(binding: RobotBindingStore.Binding) {
        val key = RobotBindingStore.bindingKey(binding)
        val selected = pairingUseCase.selectBinding(key) ?: run {
            showUiToast("未找到已配对机器人记录", warn = true)
            return
        }
        _aboutState.value = AboutState(appVersion = currentAppVersion())
        _uiState.update {
            it.copy(
                serverHost = selected.host,
                serverPort = selected.port,
                connectionError = null
            )
        }
        refreshBindings()
        _robotBinding.value = selected
        // 已知绑定的历史设备直接走真实 WSS 连接 + 确认校验门禁（成功/失败都进入 CONFIRM 族）。
        if (_sessionState.value.route != AppRoute.HOME) {
            _sessionState.update { AppSessionReducer.reduce(it, AppSessionEvent.OpenRoute(AppRoute.HOME), null) }
        }
        connectRobot()
    }

    /** 读取某台（默认当前/最近）机器人上的真实信任设备列表。 */
    fun refreshTrustDevices(targetKey: String? = null) {
        if (_myDevicesTrust.value.busyAppKeyId != null) return
        val key = targetKey?.takeIf { it.isNotBlank() }
            ?: myDevicesTrustTargetKey
            ?: currentBindingKey()
            ?: _bindings.value.firstOrNull()?.let { RobotBindingStore.bindingKey(it) }
        if (key == null) {
            _myDevicesTrust.value = TrustedDevicesState()
            return
        }
        val binding = findBindingByKey(key)
        if (binding == null) {
            _myDevicesTrust.value = TrustedDevicesState(targetKey = key)
            return
        }
        myDevicesTrustTargetKey = key
        val targetName = MyDevicesPolicy.recordFromBinding(binding).displayName
        trustLoadJob?.cancel()
        _myDevicesTrust.value = TrustedDevicesState(
            targetKey = key,
            targetName = targetName,
            loading = true,
            loaded = false,
            items = if (_myDevicesTrust.value.targetKey == key) _myDevicesTrust.value.items else emptyList(),
            message = "正在读取已配对设备...",
            error = null
        )
        trustLoadJob = viewModelScope.launch {
            try {
                val apps = pairingUseCase.listPairedDevices(binding)
                if (myDevicesTrustTargetKey != key) return@launch
                _myDevicesTrust.value = MyDevicesPolicy.trustFromApps(
                    apps = apps,
                    ownAppKeyId = pairingUseCase.appKeyId(),
                    targetKey = key,
                    targetName = targetName
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (myDevicesTrustTargetKey != key) return@launch
                _myDevicesTrust.value = _myDevicesTrust.value.copy(
                    loading = false,
                    loaded = false,
                    message = null,
                    error = "读取已配对设备失败: ${e.message ?: "未知错误"}"
                )
            }
        }
    }

    /** 真实吊销机器人上的一条信任记录并刷新列表；不伪造成功。 */
    fun revokeTrustedDevice(appKeyId: String, targetKey: String? = null) {
        if (appKeyId.isBlank() || _myDevicesTrust.value.busyAppKeyId != null) return
        val key = targetKey?.takeIf { it.isNotBlank() } ?: myDevicesTrustTargetKey ?: return
        val binding = findBindingByKey(key) ?: return
        val before = _myDevicesTrust.value
        val targetName = before.targetName ?: MyDevicesPolicy.recordFromBinding(binding).displayName
        myDevicesTrustTargetKey = key
        _myDevicesTrust.value = before.copy(
            targetKey = key,
            targetName = targetName,
            busyAppKeyId = appKeyId,
            error = null,
            items = before.items.map { it.copy(canDelete = false) }
        )
        trustRevokeJob?.cancel()
        trustRevokeJob = viewModelScope.launch {
            val ownKey = pairingUseCase.appKeyId()
            try {
                pairingUseCase.revokePairedDevice(appKeyId, binding)
                showUiToast(
                    if (appKeyId == ownKey) {
                        "已删除/吊销当前设备密钥 $appKeyId；后续认证将被拒绝"
                    } else {
                        "已删除/吊销设备 $appKeyId"
                    }
                )
                val apps = pairingUseCase.listPairedDevices(binding)
                if (myDevicesTrustTargetKey == key) {
                    _myDevicesTrust.value = MyDevicesPolicy.trustFromApps(
                        apps = apps,
                        ownAppKeyId = ownKey,
                        targetKey = key,
                        targetName = targetName
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = "删除设备失败: ${e.message ?: "未知错误"}"
                showUiToast(message, warn = true)
                val apps = runCatching { pairingUseCase.listPairedDevices(binding) }.getOrNull()
                if (myDevicesTrustTargetKey == key) {
                    _myDevicesTrust.value = if (apps != null) {
                        MyDevicesPolicy.trustFromApps(
                            apps = apps,
                            ownAppKeyId = ownKey,
                            targetKey = key,
                            targetName = targetName
                        ).copy(error = message)
                    } else {
                        before.copy(
                            busyAppKeyId = null,
                            error = message,
                            items = before.items.map { it.copy(canDelete = !it.revoked) }
                        )
                    }
                }
            }
        }
    }

    // ==================== T-02 设备搜索 / T-03a AP 密码 / T-03c 配对 / T-04 占用 ====================

    private val _discoveryState = MutableStateFlow(DiscoveryUiState())
    val discoveryState: StateFlow<DiscoveryUiState> = _discoveryState.asStateFlow()

    val pairingPageController = PairingPageController(
        backend = UseCasePairingBackend(pairingUseCase),
        coordinator = pairingSessionCoordinator,
        scope = viewModelScope,
        clock = { clock.nowMs() },
        onError = { errorCode ->
            if (errorCode != null && !PairingEntryPolicy.fallbackToCode(errorCode)) {
                triggerHaptic(HapticsEvent.FAIL_OR_BLOCK)
            }
        },
        onConnectRequested = { target, _ -> completePairingConnect(target) },
        onReturned = { target, wasActive, message ->
            handlePairingReturned(target, wasActive, message)
        }
    )
    val pairingPage: StateFlow<PairingPageState> = pairingPageController.page
    private val _pairingNotice = MutableStateFlow<String?>(null)
    val pairingNotice: StateFlow<String?> = _pairingNotice.asStateFlow()
    private var pairingEntryJob: Job? = null
    private var pairingNoticeJob: Job? = null
    private var lastConnectedSsid: String = ""
    private var lastDiscoverySnapshot: DiscoveryUiState? = null
    private val trustedConnectBusyGate = TrustedConnectBusyGate()

    /** 进入 T-02 页时重置一次搜索状态；Wi-Fi 能力按真实设备声明。 */
    fun prepareDiscovery() {
        discoveryScanJob?.cancel()
        discoveryScanJob = null
        lastDiscoverySnapshot = null
        val wifiSupported = appContext.packageManager.hasSystemFeature(PackageManager.FEATURE_WIFI)
        applyDiscovery(
            DiscoveryEvent.Reset(
                apSupported = wifiSupported,
                virtualRobots = currentVirtualCandidates()
            )
        )
    }

    /** 离开 T-02/T-03a/T-03c/T-04 路由时停止扫描并清掉本次流程内存状态。 */
    fun leaveDiscovery() {
        discoveryScanJob?.cancel()
        discoveryScanJob = null
        apConnectJob?.cancel()
        apConnectJob = null
        pairingEntryJob?.cancel()
        pairingEntryJob = null
        cancelPairingOnLeave()
        val supported = _discoveryState.value.apSupported
        _discoveryState.value = DiscoveryUiState(apSupported = supported)
    }

    private fun cancelPairingOnLeave() {
        pairingPageController.leaveAndReset()
        pairingNoticeJob?.cancel()
        pairingNoticeJob = null
        _pairingNotice.value = null
    }

    fun startDiscoveryScan() {
        val current = _discoveryState.value
        if (!current.apSupported || current.screen != DiscoveryScreen.LIST || current.busyConnecting) {
            applyDiscovery(DiscoveryEvent.StartScan)
            return
        }
        applyDiscovery(DiscoveryEvent.StartScan)
        if (!_discoveryState.value.apSupported ||
            _discoveryState.value.scanPhase != DiscoveryScanPhase.SCANNING
        ) {
            return
        }
        discoveryScanJob?.cancel()
        discoveryScanJob = viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                wifiConnector.scan(DISCOVERY_SCAN_TIMEOUT_SECONDS)
            }
            if (!isActive) return@launch
            val event = when (outcome) {
                is WifiScanOutcome.Scanned -> DiscoveryEvent.ScanFinished(
                    networks = outcome.networks,
                    savedSsids = savedApPasswords.savedSsids()
                )
                is WifiScanOutcome.Failed -> {
                    triggerHaptic(HapticsEvent.FAIL_OR_BLOCK)
                    DiscoveryEvent.ScanFailed(outcome.reason, outcome.detail)
                }
            }
            applyDiscovery(event)
        }
    }

    fun onDiscoveryPermissionDenied() {
        discoveryScanJob?.cancel()
        discoveryScanJob = null
        triggerHaptic(HapticsEvent.FAIL_OR_BLOCK)
        applyDiscovery(
            DiscoveryEvent.ScanFailed(
                WifiFailureReason.PERMISSION_DENIED,
                "未获得 Wi-Fi 扫描/连接所需权限"
            )
        )
    }

    fun onDiscoverCardClick(ssid: String) {
        applyDiscovery(DiscoveryEvent.CardClick(ssid))
    }

    fun onDiscoverLinkSelect(link: DiscoveryLink) {
        applyDiscovery(DiscoveryEvent.SelectLink(link))
    }

    fun onDiscoverConnect(ssid: String) {
        val saved = savedApPasswords.passwordFor(ssid)
        applyDiscovery(
            DiscoveryEvent.ConnectClick(
                ssid = ssid,
                savedPassword = saved,
                robotConnected = _uiState.value.isConnected
            )
        )
    }

    fun onDiscoverRetry() {
        val ssid = _discoveryState.value.connectErrorSsid ?: _discoveryState.value.expandedSsid ?: return
        val saved = savedApPasswords.passwordFor(ssid)
        applyDiscovery(
            DiscoveryEvent.RetryConnect(
                savedPassword = saved,
                robotConnected = _uiState.value.isConnected
            )
        )
    }

    fun onApPasswordChanged(value: String) {
        applyDiscovery(DiscoveryEvent.PasswordChanged(value))
    }

    fun onApPasswordVisibilityToggle() {
        applyDiscovery(DiscoveryEvent.TogglePasswordVisibility)
    }

    fun onApRememberChanged(checked: Boolean) {
        applyDiscovery(DiscoveryEvent.RememberPasswordChanged(checked))
    }

    fun onApPasswordSubmit() {
        applyDiscovery(DiscoveryEvent.SubmitPassword)
    }

    fun onApPasswordCancel() {
        applyDiscovery(DiscoveryEvent.CancelPassword)
    }

    /** T-02/T-03a 返回：AP 密码页回列表，连接中拦截；列表页返回 false 交给会话路由回首页。 */
    fun handleDiscoveryBack(): Boolean {
        val current = _discoveryState.value
        return when {
            current.screen == DiscoveryScreen.AP_PASSWORD -> {
                if (current.passwordConnecting) true
                else {
                    applyDiscovery(DiscoveryEvent.CancelPassword)
                    true
                }
            }
            current.connectingSsid != null -> true
            else -> false
        }
    }

    private fun applyDiscovery(event: DiscoveryEvent) {
        val transition = DeviceDiscoveryReducer.reduce(_discoveryState.value, event)
        _discoveryState.value = transition.state
        transition.effects.forEach { handleDiscoveryEffect(it) }
    }

    private fun handleDiscoveryEffect(effect: DiscoveryEffect) {
        when (effect) {
            is DiscoveryEffect.LaunchApConnect -> startApConnect(effect)
            is DiscoveryEffect.PersistPassword -> savedApPasswords.remember(effect.ssid, effect.password)
            is DiscoveryEffect.ForgetPassword -> savedApPasswords.forget(effect.ssid)
            is DiscoveryEffect.LaunchVirtualPairing -> startVirtualPairingFromDiscovery(effect.robotId)
            is DiscoveryEffect.LaunchVirtualConnect -> startVirtualConnectFromDiscovery(effect.robotId)
            DiscoveryEffect.FocusPassword -> Unit // UI 通过 passwordFocusRequest 触发聚焦并全选
            DiscoveryEffect.ProceedAfterLinkEstablished -> startLinkEstablishedFlow()
        }
    }

    private fun startApConnect(effect: DiscoveryEffect.LaunchApConnect) {
        lastConnectedSsid = effect.ssid
        apConnectJob?.cancel()
        apConnectJob = viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                wifiConnector.connect(
                    WifiConnectRequest(
                        ssid = effect.ssid,
                        password = effect.password.ifBlank { null },
                        timeoutSeconds = AP_CONNECT_TIMEOUT_SECONDS
                    )
                )
            }
            val before = _discoveryState.value
            if (outcome is com.gamepad.controller.data.network.WifiConnectOutcome.Connected) {
                lastDiscoverySnapshot = before.copy(
                    screen = DiscoveryScreen.LIST,
                    scanPhase = if (before.devices.none { !it.isVirtual }) before.scanPhase
                    else DiscoveryScanPhase.DONE,
                    connectingSsid = null,
                    connectErrorSsid = null,
                    connectError = null,
                    passwordTargetSsid = null,
                    password = "",
                    passwordVisible = false,
                    rememberPassword = true,
                    passwordError = null,
                    passwordFocusRequest = 0,
                    passwordConnecting = false
                )
            }
            val transition = DeviceDiscoveryReducer.reduce(
                _discoveryState.value,
                DiscoveryEvent.ApConnectResult(effect.ssid, outcome)
            )
            _discoveryState.value = transition.state
            if (outcome !is com.gamepad.controller.data.network.WifiConnectOutcome.Connected &&
                (transition.state.passwordError != null || transition.state.connectError != null)
            ) {
                triggerHaptic(HapticsEvent.FAIL_OR_BLOCK)
            }
            transition.effects.forEach { handleDiscoveryEffect(it) }
        }
    }

    /** AP 关联成功后：先判断本机是否已信任该机器人，未信任则进入 T-03c/6 位码配对。 */
    private fun startLinkEstablishedFlow() {
        pairingEntryJob?.cancel()
        trustedConnectBusyGate.clear()
        val port = endpoints.serverPort
        val display = lastConnectedSsid.takeIf { it.isNotBlank() }
            ?: endpoints.serverHost.takeIf { it.isNotBlank() }
            ?: "机器人"
        _pairingNotice.value = null
        pairingPageController.showChecking(PairingTarget(display, endpoints.serverHost, port))
        pairingEntryJob = viewModelScope.launch {
            // AP 关联成功后 ConnectivityManager 绑定进程网络需要一点时间；
            // 立刻探测会撞上 ENONET，先等待再检查目标。
            delay(AP_NETWORK_BIND_SETTLE_MS)
            val candidates = listOfNotNull(
                gatewayLookup.currentGatewayHost()?.takeIf { it.isNotBlank() },
                endpoints.serverHost.takeIf { it.isNotBlank() }
            ).distinct()
            var reachableHost: String? = null
            var publicAbout: PublicAbout? = null
            for (candidate in candidates) {
                try {
                    val about = aboutClient.fetchPublic(candidate, port)
                    reachableHost = candidate
                    publicAbout = about
                    break
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.d(TAG, "pairing target probe failed at $candidate:$port: ${e.message}")
                }
            }
            if (pairingPage.value.mode != PairingPageMode.CHECKING) return@launch
            if (reachableHost == null || publicAbout == null) {
                // 与既有流程一致：回首页发起控制连接并展示真实错误。
                pairingPageController.clearPage()
                dispatchSession(AppSessionEvent.OpenRoute(AppRoute.HOME))
                _uiState.update {
                    it.copy(connectionStatus = ConnectionStatus.CONNECTING, connectionError = null)
                }
                connectRobot()
                return@launch
            }
            val targetName = lastConnectedSsid.takeIf { it.isNotBlank() }
                ?: publicAbout.model.takeIf { it.isNotBlank() }
                ?: reachableHost
            val target = PairingTarget(targetName, reachableHost, port)
            val trusted = pairingUseCase.probeTrustedBinding(reachableHost, port)
            if (trusted != null) {
                pairingUseCase.activateBinding(trusted, reachableHost, port)
                _bindings.value = loadVisibleBindings()
                _robotBinding.value = bindingStore.bindingFor(reachableHost, port) ?: trusted
                endpoints.setServerHost(reachableHost)
                endpoints.setServerPort(port)
                _uiState.update {
                    it.copy(
                        serverHost = reachableHost,
                        serverPort = port,
                        connectionStatus = ConnectionStatus.CONNECTING,
                        connectionError = null
                    )
                }
                pairingPageController.clearPage()
                dispatchSession(AppSessionEvent.OpenRoute(AppRoute.HOME))
                trustedConnectBusyGate.arm(target)
                connectRobot()
                return@launch
            }
            val colorSupported = PairingEntryPolicy.colorSupported(publicAbout.features)
            endpoints.setServerHost(reachableHost)
            endpoints.setServerPort(port)
            _uiState.update { it.copy(serverHost = reachableHost, serverPort = port) }
            val notice = if (colorSupported) {
                null
            } else {
                "机器人未检测到灯板或未声明灯色配对能力，已切换到 6 位配对码。"
            }
            pairingPageController.launchInitial(target, colorSupported, notice = notice)
        }
    }

    fun pairingNowMs(): Long = pairingPageController.nowMs()

    fun onPairingColorClick(color: String) = pairingPageController.onColorClick(color)

    fun onPairingUndo() = pairingPageController.onUndo()

    fun onPairingClear() = pairingPageController.onClear()

    fun onPairingReflash() = pairingPageController.onReflash()

    fun onPairingCodeChanged(raw: String) = pairingPageController.onCodeChanged(raw)

    fun onPairingSubmit() = pairingPageController.onSubmit()

    fun onPairingSwitchMethod(method: PairingMethod) = pairingPageController.onSwitchMethod(method)

    fun onPairingTimeoutCheck() = pairingPageController.onTimeoutCheck()

    fun onPairingCompleteAndConnect() = pairingPageController.completePairingSuccess()

    private fun completePairingConnect(target: PairingTarget) {
        virtualPairingActive = false
        virtualPairingFromDiscovery = false
        virtualPairingReturnHost = null
        virtualPairingReturnPort = null
        endpoints.setServerHost(target.host)
        endpoints.setServerPort(target.port)
        _bindings.value = loadVisibleBindings()
        _robotBinding.value = bindingStore.bindingFor(target.host, target.port)
            ?: loadVisibleActiveBinding()
        _uiState.update {
            it.copy(
                serverHost = target.host,
                serverPort = target.port,
                connectionStatus = ConnectionStatus.CONNECTING,
                connectionError = null
            )
        }
        dispatchSession(AppSessionEvent.OpenRoute(AppRoute.HOME))
        trustedConnectBusyGate.arm(target)
        connectRobot()
    }

    fun onPairingReturnToList() = pairingPageController.returnToList()

    private fun handlePairingReturned(
        target: PairingTarget?,
        wasActive: Boolean,
        message: String
    ) {
        val virtualTarget = target?.virtual == true || virtualPairingActive
        pairingEntryJob?.cancel()
        pairingEntryJob = null
        if (virtualTarget) {
            if (virtualPairingFromDiscovery) {
                finishVirtualPairingReturnToDiscovery()
            } else {
                finishVirtualPairingReturn()
            }
        } else {
            restoreDiscoveryList()
        }
        if (!virtualTarget && wasActive && message.isNotBlank()) {
            showPairingNotice(message)
        }
    }

    private fun restoreDiscoveryList() {
        if (_discoveryState.value.screen != DiscoveryScreen.LIST) {
            _discoveryState.value = _discoveryState.value.copy(
                screen = DiscoveryScreen.LIST,
                connectErrorSsid = null,
                connectError = null
            )
        }
        val snapshot = lastDiscoverySnapshot
        if (snapshot != null) {
            _discoveryState.value = snapshot.copy(
                screen = DiscoveryScreen.LIST,
                scanPhase = if (snapshot.devices.none { !it.isVirtual }) snapshot.scanPhase
                else DiscoveryScanPhase.DONE
            )
        } else if (_discoveryState.value.devices.isEmpty()) {
            startDiscoveryScan()
        }
    }

    fun onPairingModalAction(action: PairingModalAction) =
        pairingPageController.onModalAction(action)

    private fun handlePairingBack(): Boolean {
        val page = pairingPage.value
        return when (page.mode) {
            PairingPageMode.IDLE -> false
            PairingPageMode.CHECKING -> {
                pairingEntryJob?.cancel()
                pairingEntryJob = null
                pairingPageController.clearPage()
                restoreDiscoveryList()
                true
            }
            PairingPageMode.OCCUPIED -> {
                pairingPageController.clearPage()
                restoreDiscoveryList()
                true
            }
            PairingPageMode.COLOR, PairingPageMode.CODE -> {
                if (page.activeSuccessOutcome != null) {
                    pairingPageController.completePairingSuccess()
                } else {
                    pairingPageController.returnToList()
                }
                true
            }
        }
    }

    private fun showPairingNotice(message: String) {
        if (message.isBlank()) return
        pairingNoticeJob?.cancel()
        _pairingNotice.value = message
        pairingNoticeJob = viewModelScope.launch {
            delay(4_000L)
            if (_pairingNotice.value == message) _pairingNotice.value = null
        }
    }

    fun dismissPairingNotice() {
        pairingNoticeJob?.cancel()
        pairingNoticeJob = null
        _pairingNotice.value = null
    }

    private fun UiState.withScreenTimeout(): UiState = copy(
        screenOffTimeoutMs = systemScreenTimeout.currentMs(),
        screenTimeoutWritable = systemScreenTimeout.canWrite()
    )

    /** 摇杆实时位置：UI 在绘制阶段直读，更新不触发重组 */
    val sticks: StickState get() = controlController.sticks

    private val _telemetry = MutableStateFlow(TelemetryState())
    val telemetry: StateFlow<TelemetryState> = _telemetry.asStateFlow()

    // ==================== 设置页导航输入 ====================

    /**
     * 设置页打开期间的原始输入流。
     *
     * 此时设备输入只进 UI 导航层，不再进入 InputMerger 下发给机器人；
     * 关闭设置页后要等摇杆回中才恢复设备控制。
     */
    val settingsInputEvents: SharedFlow<RawInput>
        get() = controlController.settingsInputEvents

    fun setSettingsModalActive(active: Boolean) = controlController.setSettingsModalActive(active)

    /** 电机是否处于使能/运行态，只在重启推理的确认框里用；放在 UiState 外面免得 10Hz 重组整屏。 */
    private val _motorsEnabled = MutableStateFlow(false)
    val motorsEnabled: StateFlow<Boolean> = _motorsEnabled.asStateFlow()

    // ==================== 内部状态 ====================

    @Volatile
    private var skillBusyBlocked = false

    /** 广播入口交给正在运行的界面进程执行的那部分命令。 */
    private val liveSession = object : LiveSession {

        override fun refreshConfig() {
            _uiState.value = _uiState.value.copy(
                serverHost = endpoints.serverHost,
                serverPort = endpoints.serverPort
            ).withScreenTimeout()
            refreshBindings()
            recomputeDeveloperUiState()
        }

        override fun connect(host: String?, port: Int?): CommandReply {
            val state = _uiState.value
            if (state.connectionStatus == ConnectionStatus.CONNECTED) {
                return CommandReply.busy(
                    "already connected host=${state.serverHost} port=${state.serverPort}; disconnect first"
                )
            }
            if (state.connectionStatus == ConnectionStatus.CONNECTING || reconnecting.get()) {
                return CommandReply.busy("connect already in progress")
            }
            if (host != null || port != null) {
                handleServerConfigChanged(
                    UiIntent.ServerConfigChanged(
                        host ?: state.serverHost,
                        port ?: state.serverPort
                    )
                )
            }
            connectRobot()
            return CommandReply.ok(
                "connecting host=${_uiState.value.serverHost} port=${_uiState.value.serverPort}; poll: status"
            )
        }

        override fun disconnect(): CommandReply {
            disconnectRobot()
            return CommandReply.ok("disconnecting")
        }

        override fun hapticsSnapshot(): Boolean = _hapticsEnabled.value

        override fun setHapticsEnabled(enabled: Boolean) {
            this@RobotControlViewModel.setHapticsEnabled(enabled)
        }

        override fun batterySnapshot(): BatteryCommandSnapshot = BatteryCommandSnapshot(
            realSoc = _telemetry.value.batteryData?.soc,
            injectedSoc = _debugBatterySoc.value,
            effectiveSoc = effectiveBatterySoc()
        )

        override fun setDebugBatterySoc(percent: Float) {
            _debugBatterySoc.value = percent
        }

        override fun clearDebugBatterySoc() {
            _debugBatterySoc.value = null
        }

        override fun discoverState(): DiscoveryUiState = _discoveryState.value

        override fun discoverScan(): CommandReply {
            val current = _discoveryState.value
            if (current.busyConnecting) {
                return CommandReply.busy("discovery connect in progress; poll: discover status")
            }
            if (current.screen != DiscoveryScreen.LIST) {
                return CommandReply.busy("AP password step active; run: discover cancel")
            }
            if (current.scanPhase == DiscoveryScanPhase.SCANNING) {
                return CommandReply.busy("discover scan already running; poll: discover status")
            }
            prepareDiscovery()
            startDiscoveryScan()
            val next = _discoveryState.value
            return when {
                next.apSupported && next.scanPhase == DiscoveryScanPhase.SCANNING ->
                    CommandReply.ok("scanning; poll: discover status")
                else -> CommandReply.failed(
                    "discover scan failed: ${next.scanMessage ?: "unavailable"}"
                )
            }
        }

        override fun discoverSelect(ssid: String): CommandReply {
            val current = _discoveryState.value
            if (current.busyConnecting) {
                return CommandReply.busy("discovery connect in progress; poll: discover status")
            }
            if (current.screen != DiscoveryScreen.LIST) {
                return CommandReply.busy("AP password step active; run: discover cancel")
            }
            if (current.findDevice(ssid) == null) {
                return CommandReply.badArgs("候选机器人不存在: $ssid；先 discover scan")
            }
            onDiscoverCardClick(ssid)
            val next = _discoveryState.value
            return CommandReply.ok(
                "expanded=${WifiStatusFormatter.quote(next.selectedDevice?.ssid ?: next.expandedSsid.orEmpty())}"
            )
        }

        override fun discoverConnect(
            ssid: String,
            password: String?,
            remember: Boolean?
        ): CommandReply {
            val current = _discoveryState.value
            if (current.busyConnecting) {
                return CommandReply.busy("discovery connect in progress; poll: discover status")
            }
            if (current.screen != DiscoveryScreen.LIST) {
                return CommandReply.busy("AP password step active; use discover password or cancel")
            }
            if (_uiState.value.connectionStatus == ConnectionStatus.CONNECTED) {
                val state = _uiState.value
                return CommandReply.busy(
                    "already connected host=${state.serverHost} port=${state.serverPort}; disconnect first"
                )
            }
            val targetDevice = current.findDevice(ssid)
            if (targetDevice == null) {
                return CommandReply.badArgs("候选机器人不存在: $ssid；先 discover scan")
            }
            if (targetDevice.isVirtual) {
                if (password != null) {
                    return CommandReply.badArgs("虚拟机器人不走 Wi-Fi AP 密码，请省略 --password")
                }
                val robotId = targetDevice.virtualId.orEmpty()
                onDiscoverConnect(targetDevice.key)
                val pairing = pairingPage.value
                val ui = _uiState.value
                return when {
                    pairing.isFlowVisible -> CommandReply.ok(
                        "pairing=virtual id=$robotId method=${pairing.mode.name.lowercase(Locale.ROOT)}; " +
                            "prompt 在 设置 → 开发者 页；poll: pair status"
                    )
                    ui.connectionStatus == ConnectionStatus.CONNECTING &&
                        ui.serverHost == VirtualTargets.host(robotId) -> CommandReply.ok(
                        "connecting=virtual id=$robotId paired=1; poll: status"
                    )
                    else -> CommandReply.failed("虚拟连接未启动: 当前已连接机器人或已有配对进行中")
                }
            }
            if (password != null) {
                // 与界面无保存密码路径共用同一 reducer：打开 T-03a → 写入密码/记住选项 → 提交。
                applyDiscovery(
                    DiscoveryEvent.ConnectClick(
                        ssid = ssid,
                        savedPassword = null,
                        robotConnected = false
                    )
                )
                val opened = _discoveryState.value
                if (opened.screen != DiscoveryScreen.AP_PASSWORD) {
                    return CommandReply.failed(
                        "failed to open AP password step: ${opened.connectError ?: "unknown"}"
                    )
                }
                onApPasswordChanged(password)
                if (remember != null) onApRememberChanged(remember)
                onApPasswordSubmit()
                val next = _discoveryState.value
                return if (next.passwordError != null) {
                    CommandReply.failed("password rejected: ${next.passwordError}")
                } else {
                    CommandReply.ok(
                        "connecting ssid=${WifiStatusFormatter.quote(ssid)} remember=${if (next.rememberPassword) 1 else 0}; poll: discover status"
                    )
                }
            }
            onDiscoverCardClick(ssid)
            onDiscoverConnect(ssid)
            val next = _discoveryState.value
            return when {
                next.screen == DiscoveryScreen.AP_PASSWORD -> CommandReply.ok(
                    "screen=ap_password target=${WifiStatusFormatter.quote(ssid)}; next: discover password --password <pw>"
                )
                next.connectingSsid == ssid -> CommandReply.ok(
                    "connecting ssid=${WifiStatusFormatter.quote(ssid)} saved_password=1; poll: discover status"
                )
                next.connectError != null ->
                    CommandReply.failed("connect rejected: ${next.connectError}")
                else -> CommandReply.failed("connect did not start")
            }
        }

        override fun discoverPassword(password: String, remember: Boolean?): CommandReply {
            val current = _discoveryState.value
            if (current.passwordConnecting || current.connectingSsid != null) {
                return CommandReply.busy("connect in progress; poll: discover status")
            }
            if (current.screen != DiscoveryScreen.AP_PASSWORD) {
                return CommandReply.badArgs("没有进行中的 AP 密码步骤；先 discover connect <ssid>")
            }
            onApPasswordChanged(password)
            if (remember != null) onApRememberChanged(remember)
            onApPasswordSubmit()
            val next = _discoveryState.value
            return if (next.passwordError != null) {
                CommandReply.failed("password rejected: ${next.passwordError}")
            } else {
                CommandReply.ok(
                    "connecting ssid=${WifiStatusFormatter.quote(next.passwordTargetSsid.orEmpty())} " +
                        "remember=${if (next.rememberPassword) 1 else 0}; poll: discover status"
                )
            }
        }

        override fun discoverCancelPassword(): CommandReply {
            val current = _discoveryState.value
            if (current.busyConnecting) {
                return CommandReply.busy("connect in progress; poll: discover status")
            }
            if (current.screen != DiscoveryScreen.AP_PASSWORD) {
                return CommandReply.ok("already at list")
            }
            onApPasswordCancel()
            return CommandReply.ok("screen=list")
        }

        override fun confirmSnapshot(): ConfirmCommandSnapshot? {
            val flow = _confirmState.value
            val body = currentBodyStatus()
            return ConfirmCommandSnapshot(
                flow = flow,
                ui = ConfirmUiModelFactory.derive(flow, body),
                device = currentDeviceSummary(),
                host = _uiState.value.serverHost,
                port = _uiState.value.serverPort,
                connectionStatus = _uiState.value.connectionStatus
            )
        }

        override fun confirmStart(): CommandReply {
            val state = _confirmState.value
            if (!state.canStartControl) {
                return CommandReply.notReady(
                    "当前不可开始控制" +
                        (state.failure?.let { "：${it.title}" } ?: "")
                )
            }
            if (state.inSession) {
                return CommandReply.ok("already in control session; poll: confirm status")
            }
            _confirmState.update { ConfirmFlowReducer.reduce(it, ConfirmFlowEvent.StartControl) }
            enterControlSession(cinematic = false)
            val modal = if (_safetyNotice.value.visible) 1 else 0
            return CommandReply.ok(
                "control session started safety_modal=$modal; poll: confirm/safety status"
            )
        }

        override fun confirmRetry(): CommandReply {
            val state = _confirmState.value
            if (state.mode != ConfirmPageMode.VALIDATION_ERROR ||
                state.failure?.recoverable != true
            ) {
                return CommandReply.notReady("当前没有可恢复的校验异常")
            }
            retryConnectionValidation()
            return CommandReply.ok("retrying validation; poll: confirm status")
        }

        override fun confirmOpenCurrent(): CommandReply {
            if (!openConfirmCurrentDevice()) {
                return CommandReply.notReady("当前未连接机器人，无法打开确认页")
            }
            return CommandReply.ok("screen=confirm mode=${_confirmState.value.mode.name.lowercase()}")
        }

        override fun confirmEnd(): CommandReply {
            val before = _confirmState.value
            val body = currentBodyStatus()
            val ui = _uiState.value
            if (ui.connectionStatus != ConnectionStatus.CONNECTED) {
                return CommandReply.notReady(EndControlReducer.BLOCK_DISCONNECTED)
            }
            if (before.failure != null || before.mode == ConfirmPageMode.VALIDATION_ERROR) {
                return CommandReply.notReady(EndControlReducer.BLOCK_VALIDATION)
            }
            if (!before.inSession) {
                return CommandReply.notReady(EndControlReducer.BLOCK_NOT_SESSION)
            }
            val stop = controlController.stopFeedback.value
            val stopConfirmed = StopSafetyPolicy.isConfirmed(stop)
            if (!stopConfirmed &&
                (body.state == RobotBodyState.UNKNOWN || body.state == RobotBodyState.STALE ||
                    ui.stateUnknown)
            ) {
                return CommandReply.notReady(EndControlReducer.BLOCK_UNKNOWN)
            }
            if (protectionBlocksEndControl()) {
                return CommandReply.notReady(EndControlReducer.BLOCK_PROTECT_FAILED)
            }
            if (StopSafetyPolicy.isUnconfirmed(stop)) {
                return CommandReply.notReady(EndControlReducer.BLOCK_STOP_UNCONFIRMED)
            }
            if (body.state == RobotBodyState.DISABLED && !stopConfirmed) {
                if (!endControlSession()) {
                    return CommandReply.notReady("当前没有进行中的控制会话")
                }
                return CommandReply.ok("session ended; poll: confirm status")
            }
            onControlWorkspaceEndControl()
            val state = controlController.endControlState.value
            if (state.step == EndControlStep.BLOCKED) {
                return CommandReply.notReady(state.blockReason ?: "无法结束控制")
            }
            if (state.step == EndControlStep.COMPLETED || _confirmState.value.sessionEnded) {
                return CommandReply.ok("session ended; poll: confirm status")
            }
            return CommandReply.ok(
                "end control started step=${state.step.name.lowercase()}; " +
                    "wait stop confirmation; poll: stop status/confirm status"
            )
        }

        override fun stopSnapshot(): StopCommandSnapshot {
            val ui = _uiState.value
            val stop = controlController.stopFeedback.value
            return StopCommandSnapshot(
                connected = ui.connectionStatus == ConnectionStatus.CONNECTED,
                leaseState = ui.leaseState,
                bodyState = currentBodyStatus().state,
                stop = stop,
                endControl = controlController.endControlState.value,
                protectionState = ui.protectionState,
                protectFailed = ui.protectFailed,
                stateUnknown = ui.stateUnknown,
                resyncPending = controlController.isResyncPending,
                foreground = controlController.foreground,
                requiresRecenter = controlController.requiresRecenter,
                serverStopLatched = ui.controlStopLatched
            )
        }

        override fun stopRequest(): CommandReply {
            if (_uiState.value.connectionStatus != ConnectionStatus.CONNECTED) {
                return CommandReply.failed("not connected; stop request cannot be delivered; use hardware e-stop/hoist")
            }
            if (StopSafetyPolicy.isPending(controlController.stopFeedback.value)) {
                return CommandReply.busy("stop request already pending")
            }
            val sent = controlController.requestExternalStop()
            val stage = controlController.stopFeedback.value.stage.name.lowercase()
            return if (sent) {
                CommandReply.ok("stop requested request_id=${controlController.stopFeedback.value.requestId ?: "?"} stage=$stage; poll: stop status")
            } else {
                CommandReply.failed("stop request failed stage=$stage request_id=${controlController.stopFeedback.value.requestId ?: "?"}")
            }
        }

        override fun stopResync(): CommandReply {
            if (_uiState.value.connectionStatus != ConnectionStatus.CONNECTED) {
                return CommandReply.notReady("not connected; cannot resync")
            }
            if (!controlController.requestStateResync(manual = false)) {
                return CommandReply.failed("resync request send failed")
            }
            return CommandReply.ok("resync requested; poll: stop status")
        }

        override fun stopClear(): CommandReply {
            if (_uiState.value.connectionStatus != ConnectionStatus.CONNECTED) {
                return CommandReply.notReady("not connected; cannot clear stop latch")
            }
            if (!controlController.stopFeedback.value.stoppedLocked &&
                !StopSafetyPolicy.isUnconfirmed(controlController.stopFeedback.value) &&
                _uiState.value.estopStatus != EstopStatus.CONFIRMED &&
                !_uiState.value.controlStopLatched
            ) {
                return CommandReply.notReady("no latched stop to clear")
            }
            controlController.releaseEstop()
            return CommandReply.ok("stop clear requested; poll: stop status")
        }

        override fun stopEnd(): CommandReply {
            val before = _confirmState.value
            val body = currentBodyStatus()
            val ui = _uiState.value
            if (ui.connectionStatus != ConnectionStatus.CONNECTED) {
                return CommandReply.notReady(EndControlReducer.BLOCK_DISCONNECTED)
            }
            if (before.failure != null || before.mode == ConfirmPageMode.VALIDATION_ERROR) {
                return CommandReply.notReady(EndControlReducer.BLOCK_VALIDATION)
            }
            if (!before.inSession) {
                return CommandReply.notReady(EndControlReducer.BLOCK_NOT_SESSION)
            }
            val stop = controlController.stopFeedback.value
            val stopConfirmed = StopSafetyPolicy.isConfirmed(stop)
            if (!stopConfirmed &&
                (body.state == RobotBodyState.UNKNOWN || body.state == RobotBodyState.STALE ||
                    ui.stateUnknown)
            ) {
                return CommandReply.notReady(EndControlReducer.BLOCK_UNKNOWN)
            }
            if (protectionBlocksEndControl()) {
                return CommandReply.notReady(EndControlReducer.BLOCK_PROTECT_FAILED)
            }
            if (StopSafetyPolicy.isUnconfirmed(stop)) {
                return CommandReply.notReady(EndControlReducer.BLOCK_STOP_UNCONFIRMED)
            }
            if (body.state == RobotBodyState.DISABLED && !stopConfirmed) {
                if (!endControlSession()) {
                    return CommandReply.notReady("当前没有进行中的控制会话")
                }
                return CommandReply.ok("session ended; poll: confirm status")
            }
            onControlWorkspaceEndControl()
            val state = controlController.endControlState.value
            return if (state.step == EndControlStep.BLOCKED) {
                CommandReply.notReady(state.blockReason ?: "end control blocked")
            } else if (state.step == EndControlStep.COMPLETED || _confirmState.value.sessionEnded) {
                CommandReply.ok("session ended; poll: confirm status")
            } else {
                CommandReply.ok("end control step=${state.step.name.lowercase()}; poll: stop status")
            }
        }

        override fun stopEndConfirm(): CommandReply {
            val state = controlController.endControlState.value
            if (!state.awaitingHoistConfirm) {
                return CommandReply.notReady("no hoist confirmation pending")
            }
            onEndControlHoistConfirm()
            val next = controlController.endControlState.value
            return CommandReply.ok("hoist confirmed step=${next.step.name.lowercase()}; poll: stop status")
        }

        override fun stopAbHold(holdMs: Long): CommandReply {
            if (_uiState.value.connectionStatus != ConnectionStatus.CONNECTED) {
                return CommandReply.notReady("not connected; A+B stop not delivered")
            }
            val deviceId = 99001
            viewModelScope.launch {
                handleRawInput(RawInput(deviceId = deviceId, button = GamepadButton.A, isActionDown = true))
                handleRawInput(RawInput(deviceId = deviceId, button = GamepadButton.B, isActionDown = true))
                delay(holdMs)
                handleRawInput(RawInput(deviceId = deviceId, button = GamepadButton.B, isActionDown = false))
                handleRawInput(RawInput(deviceId = deviceId, button = GamepadButton.A, isActionDown = false))
            }
            return CommandReply.ok("A+B injected hold_ms=$holdMs; poll: stop status")
        }

        override fun diagnosticSnapshot(): DiagnosticCommandSnapshot {
            val ui = _uiState.value
            val status = controlChannel.status.value
            val inference = status?.inference
            val notice = ui.activeNotice ?: ui.notices.firstOrNull()
            val sticks = this@RobotControlViewModel.sticks
            val source = when (val inputSource = sticks.inputSource) {
                null -> null
                InputSourceId.Virtual -> "virtual"
                InputSourceId.Command -> "command"
                is InputSourceId.Device -> "device:${inputSource.id}"
            }
            return DiagnosticCommandSnapshot(
                connected = ui.connectionStatus == ConnectionStatus.CONNECTED,
                route = status?.route?.name?.removePrefix("ROUTE_STATE_"),
                inference = inference?.let { current ->
                    current.state.name.removePrefix("STATE_") +
                        if (current.policy.isNotBlank()) "/${current.policy}" else ""
                },
                battery = _telemetry.value.batteryData,
                imu = _telemetry.value.imuData,
                motors = _telemetry.value.motors,
                motorCount = _telemetry.value.motorCount,
                notices = ui.notices.size,
                activeNotice = notice?.code,
                inputSource = source,
                deviceName = ui.deviceName,
                pressedButtons = ui.pressedButtons.map { it.name }.sorted(),
                leftX = sticks.leftX,
                leftY = sticks.leftY,
                rightX = sticks.rightX,
                rightY = sticks.rightY,
                leftTrigger = sticks.leftTrigger,
                rightTrigger = sticks.rightTrigger
            )
        }

        override fun otaSnapshot(): OtaState = otaState.value

        override fun otaCheck() {
            checkOtaUpdate()
        }

        override fun otaDownload() {
            downloadOtaApk()
        }

        override fun otaInstall() {
            installOtaApk()
        }

        override fun safetySnapshot(): SafetyCommandSnapshot {
            val ui = _uiState.value
            val modal = _safetyNotice.value
            val cancelInput = currentSafetyCancelInput()
            return SafetyCommandSnapshot(
                version = SAFETY_NOTICE_VERSION,
                robotId = if (modal.visible) modal.robotId else currentRobotIdForSafety(),
                robotName = if (modal.visible) modal.robotName else currentRobotNameForSafety(),
                acknowledged = safetyAcknowledgements.hasAcknowledged(
                    currentRobotIdForSafety(),
                    SAFETY_NOTICE_VERSION
                ),
                modalVisible = modal.visible,
                checkedCount = modal.checked.size,
                canConfirm = modal.canConfirm,
                focus = modal.focused,
                connected = ui.connectionStatus == ConnectionStatus.CONNECTED,
                bodyState = currentBodyStatus().state,
                busy = cancelInput.busy,
                protectFailed = cancelInput.protectFailed
            )
        }

        override fun safetyReset(): CommandReply {
            safetyAcknowledgements.clearAll()
            return CommandReply.ok(
                "safety acknowledgements cleared; modal_visible=${if (_safetyNotice.value.visible) 1 else 0}"
            )
        }

        override fun confirmCheck(
            minProtocolVersion: Int?,
            additionalRequiredFeature: String?,
            speedFault: Boolean
        ): CommandReply {
            if (_uiState.value.connectionStatus != ConnectionStatus.CONNECTED) {
                return CommandReply.notReady("not connected; run: connect")
            }
            val failure = runConnectionValidation(
                connected = true,
                overrides = ConfirmGateOverrides(
                    minProtocolVersion = minProtocolVersion,
                    additionalFeatures = listOfNotNull(additionalRequiredFeature).toSet(),
                    speedFault = speedFault
                ),
                navigate = true
            )
            val state = _confirmState.value
            return CommandReply.ok(
                buildString {
                    append("checked mode=").append(state.mode.name.lowercase())
                    append(" failure=").append(
                        failure?.kind?.name?.lowercase() ?: "none"
                    )
                    append(" recoverable=").append(
                        if (failure?.recoverable == true) 1 else 0
                    )
                }
            )
        }

        override fun inferenceStart(policy: String): CommandReply {
            if (_uiState.value.connectionStatus != ConnectionStatus.CONNECTED) {
                return CommandReply.notReady("not connected; run: connect")
            }
            controlController.restartInference(policy)
            return CommandReply.ok("requested policy=${policy.ifBlank { "(robot default)" }}; poll: status")
        }

        override fun refreshAbout() {
            this@RobotControlViewModel.refreshAbout()
        }

        override fun aboutSummary(): CommandReply {
            val about = _aboutState.value
            val base = buildString {
                append("loading=${if (about.isLoading) 1 else 0}")
                append(" verified=${if (about.verified) 1 else 0}")
                append(" app=${about.appVersion.ifBlank { "?" }}")
                append(" conn=${about.connectionMode.ifBlank { "?" }}")
                about.error?.let { append(" error=$it") }
                about.warning?.let { append(" warning=$it") }
            }
            val full = about.fullAbout
            val publicInfo = about.publicAbout
            return CommandReply.ok(
                when {
                    full != null -> buildString {
                        append(base)
                        append(" server=${full.serverVersion}")
                        append(" protocol=${full.protocolVersion ?: "?"}")
                        append(" model=${full.identity.model.ifBlank { "-" }}")
                        append(" hostname=${full.identity.hostname.ifBlank { "-" }}")
                        append(" software_sn=${full.identity.softwareSn.ifBlank { "-" }}")
                        append(" serial=${full.identity.serial.ifBlank { "-" }}")
                        append(" machine_id=${full.identity.machineId.ifBlank { "-" }}")
                        append(" firmware=${full.firmwareVersion?.ifBlank { null } ?: "-"}")
                        append(" deb_status=${full.debPackagesStatus}")
                        append(" deb_pkgs=")
                        append(full.debPackages.joinToString(",") {
                            "${it.name}:${it.version.ifBlank { "?" }}"
                        }.ifBlank { "-" })
                        append(" hardware_ready=${if (full.hardware.ready) 1 else 0}")
                        append(" product=${full.product?.toString() ?: "-"}")
                    }
                    publicInfo != null -> buildString {
                        append(base)
                        append(" public=1 server=${publicInfo.serverVersion}")
                        append(" protocol=${publicInfo.protocolVersion ?: "?"}")
                        append(" model=${publicInfo.model.ifBlank { "-" }}")
                    }
                    else -> base
                }
            )
        }

        override fun inject(input: InjectedInput): CommandReply {
            if (input == InjectedInput.Reset) {
                clearInjectedInput()
                return CommandReply.ok("reset")
            }
            if (_uiState.value.connectionStatus != ConnectionStatus.CONNECTED) {
                return CommandReply.notReady("not connected; run: connect")
            }
            applyInjected(input)
            val lease = if (controlChannel.hasLease) 1 else 0
            val detail = when (input) {
                is InjectedInput.Key -> "key=${input.button.name} hold_ms=${input.holdMs}"
                is InjectedInput.Stick ->
                    "stick=${input.group.name} x=${input.x} y=${input.y} hold_ms=${input.holdMs}" +
                        if (input.group == FieldGroup.RIGHT_STICK) " note=right_stick_not_on_wire" else ""
                is InjectedInput.Trigger ->
                    "lt=${input.lt ?: "-"} rt=${input.rt ?: "-"} hold_ms=${input.holdMs}"
                InjectedInput.Reset -> "reset"
            }
            val leaseNote = if (lease == 0) " note=no_lease_frames_dropped" else ""
            return CommandReply.ok("$detail lease=$lease$leaseNote")
        }

        override fun uiSnapshot(): UiNavigationSnapshot? =
            _sessionState.value.let { UiNavigationSnapshot(it.route, it.settingsTab) }

        override fun navigateUi(route: AppRoute, settingsTab: String?): UiNavigationSnapshot? {
            dispatchSession(AppSessionEvent.OpenRoute(route))
            if (route == AppRoute.SETTINGS && settingsTab != null) {
                dispatchSession(AppSessionEvent.SettingsTabChanged(settingsTab))
            }
            val state = _sessionState.value
            return UiNavigationSnapshot(state.route, state.settingsTab)
        }

        override fun uiNodes(prefix: String?): List<UiActionNode> = uiActionRegistry.nodes(prefix)

        override fun uiClick(id: String): UiActionResult = uiActionRegistry.click(id)

        override fun uiInput(id: String, text: String): UiActionResult = uiActionRegistry.input(id, text)
    }

    init {
        gamepadInputService.setDeviceChangeListener { deviceId ->
            controlController.onInputDeviceLost(deviceId)
        }
        commandBus.register(liveSession)
    }

    /**
     * 控制线程：组包、JSON 编码、WSS 发送离开主线程（共享控制器复用）。
     */
    private val controlDispatcher = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "robot-control").apply { priority = Thread.NORM_PRIORITY + 1 }
    }.asCoroutineDispatcher()

    private val controlScope = CoroutineScope(SupervisorJob() + controlDispatcher)

    private val reconnecting = AtomicBoolean(false)
    private var reconnectJob: Job? = null
    private var connectJob: Job? = null
    private var imuExpiry: Job? = null
    private var discoveryScanJob: Job? = null
    private var apConnectJob: Job? = null
    private var reconnectAttempt = 0
    private var connectedSinceElapsed = 0L

    // ==================== 技能库 ====================

    /** 当前连接协商到的服务端能力；技能库以 `skill-direct-v1` 为开关。 */
    val serverFeatures: StateFlow<Set<String>> = controlChannel.features

    /** 机器人当前的真实技能目录（服务端已筛为 motion 条目）。 */
    val skillCatalog: StateFlow<SkillCatalog?> = controlChannel.skillCatalog

    /** 机器人当前裁剪后的技能状态快照；按钮链路与直达链路共用这一份。 */
    val skillState: StateFlow<SkillState?> = controlChannel.skillState

    private val _skillUiState = MutableStateFlow(SkillUiState())
    val skillUiState: StateFlow<SkillUiState> = _skillUiState.asStateFlow()

    fun requestSkillExecute(item: SkillItem) {
        val current = _skillUiState.value
        if (current.busy) return
        val reason = SkillExecutionPolicy.disabledReason(controlChannel.skillState.value, item.id)
        if (reason != null) {
            _skillUiState.update {
                it.copy(confirmingSkill = null, message = reason, errorCode = null)
            }
            return
        }
        _skillUiState.update {
            it.copy(confirmingSkill = item, message = null, errorCode = null)
        }
    }

    fun cancelSkillConfirm() {
        _skillUiState.update { it.copy(confirmingSkill = null) }
    }

    fun clearSkillMessage() {
        _skillUiState.update { it.copy(message = null, errorCode = null) }
    }

    fun confirmSkillExecute() {
        val item = _skillUiState.value.confirmingSkill ?: return
        if (_skillUiState.value.busy) return
        val reason = SkillExecutionPolicy.disabledReason(controlChannel.skillState.value, item.id)
        if (reason != null) {
            _skillUiState.update {
                it.copy(confirmingSkill = null, message = reason, errorCode = null)
            }
            return
        }
        _skillUiState.update {
            it.copy(
                confirmingSkill = null,
                phase = SkillActionPhase.EXECUTING,
                message = "正在发送执行请求…",
                errorCode = null
            )
        }
        skillBusyBlocked = true
        viewModelScope.launch {
            val result = controlChannel.executeSkill(item.id)
            skillBusyBlocked = false
            if (result == null) {
                _skillUiState.update {
                    it.copy(
                        phase = SkillActionPhase.IDLE,
                        message = "失败（错误码 22：桥不可用或状态过期）：未收到机器人响应",
                        errorCode = 22
                    )
                }
                return@launch
            }
            if (result.accepted && result.code == 0) {
                _skillUiState.update {
                    it.copy(
                        phase = SkillActionPhase.IDLE,
                        message = SkillExecutionPolicy.resultMessage(result),
                        errorCode = null
                    )
                }
            } else {
                _skillUiState.update {
                    it.copy(
                        phase = SkillActionPhase.IDLE,
                        message = SkillExecutionPolicy.resultMessage(result),
                        errorCode = result.code
                    )
                }
            }
        }
    }

    fun requestSkillAbort() {
        if (_skillUiState.value.busy) return
        val state = controlChannel.skillState.value
        val reason = SkillExecutionPolicy.abortDisabledReason(state)
        if (reason != null) {
            _skillUiState.update {
                it.copy(
                    confirmingSkill = null,
                    message = reason,
                    errorCode = if (state?.stale == true) 22 else null
                )
            }
            return
        }
        _skillUiState.update {
            it.copy(
                confirmingSkill = null,
                phase = SkillActionPhase.ABORTING,
                message = "正在返回初始策略…",
                errorCode = null
            )
        }
        skillBusyBlocked = true
        viewModelScope.launch {
            val result = controlChannel.abortSkill()
            if (result == null) {
                skillBusyBlocked = false
                _skillUiState.update {
                    it.copy(
                        phase = SkillActionPhase.IDLE,
                        message = "失败（错误码 22：桥不可用或状态过期）：未收到机器人响应",
                        errorCode = 22
                    )
                }
                return@launch
            }
            if (!result.accepted || result.code != 0) {
                skillBusyBlocked = false
                _skillUiState.update {
                    it.copy(
                        phase = SkillActionPhase.IDLE,
                        message = SkillExecutionPolicy.resultMessage(result),
                        errorCode = result.code
                    )
                }
                return@launch
            }
            _skillUiState.update {
                it.copy(phase = SkillActionPhase.AWAITING_CLEAR, message = "正在返回初始策略…")
            }
            val cleared = withTimeoutOrNull(SKILL_ABORT_CONFIRM_TIMEOUT_MS) {
                controlChannel.skillState.first { state ->
                    state != null && state.activeSkill.isBlank()
                }
            }
            skillBusyBlocked = false
            if (cleared != null) {
                _skillUiState.update {
                    it.copy(
                        phase = SkillActionPhase.IDLE,
                        message = "已返回初始策略",
                        errorCode = null
                    )
                }
            } else {
                _skillUiState.update {
                    it.copy(
                        phase = SkillActionPhase.IDLE,
                        message = "等待状态确认超时（错误码 6：超时）；请重试返回",
                        errorCode = 6
                    )
                }
            }
        }
    }

    // ==================== OTA 更新 ====================

    val otaManager = OtaManager(
        context = appContext,
        config = config,
        endpoints = endpoints
    )

    /** OTA 状态 */
    val otaState = otaManager.otaState

    // ==================== 关于设备 ====================

    private val aboutClient = RobotAboutClient(virtualRobots = virtualRobots)
    private val _aboutState = MutableStateFlow(AboutState(appVersion = currentAppVersion()))
    val aboutState: StateFlow<AboutState> = _aboutState.asStateFlow()
    private var aboutJob: Job? = null

    private fun currentAppVersion(): String = appInfo.versionName

    /**
     * 读取当前机器人的关于信息：
     * - 已连接且 token/绑定 pin 可用：请求带鉴权的 /api/about；
     * - 否则（或完整信息失败）：请求无 pin 的 /public/about，仅作未验证展示。
     */
    fun refreshAbout() {
        if (aboutJob?.isActive == true) return
        aboutJob = viewModelScope.launch {
            val current = _aboutState.value
            _aboutState.value = current.copy(isLoading = true, error = null, warning = null)
            val state = _uiState.value
            val host = state.serverHost
            val port = state.serverPort
            val connected = state.connectionStatus == ConnectionStatus.CONNECTED
            val gateway = gatewayLookup.currentGatewayHost()
            val connectionMode = if (connected) {
                when {
                    VirtualTargets.isVirtualHost(host) -> virtualRobots.connectionModeLabel()
                    !gateway.isNullOrBlank() && gateway == host -> "AP"
                    else -> "WiFi 局域网"
                }
            } else {
                state.connectionStatus.displayName
            }
            val token = controlChannel.token.value
            val binding = bindingStore.bindingFor(host, port)
            _robotBinding.value = binding ?: loadVisibleActiveBinding()
            val pin = binding?.tlsSpkiSha256.orEmpty()
            var full: FullAbout? = null
            var publicInfo: PublicAbout? = null
            var warning: String? = null
            var error: String? = null
            if (connected && !token.isNullOrBlank() && pin.isNotBlank()) {
                try {
                    full = aboutClient.fetchFull(host, port, pin, token)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "fetch /api/about failed: ${e.message}")
                    warning = "完整信息获取失败：${e.message}"
                }
            }
            if (full == null) {
                try {
                    publicInfo = aboutClient.fetchPublic(host, port)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "fetch /public/about failed: ${e.message}")
                    error = if (warning == null) {
                        "获取机器人信息失败：${e.message}"
                    } else {
                        "$warning；公开信息获取失败：${e.message}"
                    }
                }
            }
            _aboutState.value = AboutState(
                isLoading = false,
                publicAbout = publicInfo,
                fullAbout = full,
                verified = full != null,
                error = error,
                warning = if (error != null) null else warning,
                appVersion = current.appVersion.ifBlank { currentAppVersion() },
                connectionMode = connectionMode,
                fetchedAtMs = System.currentTimeMillis()
            )
            if (full != null) {
                val ref = binding?.let { RobotBindingStore.bindingKey(it) }
                    ?: bindingStore.bindingFor(host, port)?.let { RobotBindingStore.bindingKey(it) }
                    ?: "$host:$port"
                bindingStore.updateAbout(
                    ref = ref,
                    hostname = full.identity.hostname.takeIf { it.isNotBlank() },
                    model = full.identity.model.takeIf { it.isNotBlank() } ?: publicInfo?.model,
                    firmwareVersion = full.firmwareVersion
                )
                _bindings.value = loadVisibleBindings()
                _robotBinding.value = bindingStore.bindingFor(host, port) ?: loadVisibleActiveBinding()
            }
        }
    }

    /**
     * 检查 OTA 更新
     */
    fun checkOtaUpdate() {
        viewModelScope.launch {
            otaManager.checkForUpdate()
        }
    }

    /**
     * 下载 OTA APK
     */
    fun downloadOtaApk() {
        viewModelScope.launch {
            otaManager.downloadApk()
        }
    }

    /**
     * 安装 OTA APK
     */
    fun installOtaApk() {
        otaManager.installApk()
    }

    /**
     * 处理电池数据
     */
    fun handleBatteryData(batteryData: BatteryData) {
        _telemetry.update { it.copy(batteryData = batteryData) }
        Log.d(TAG, "Battery data: voltage=${batteryData.voltage}V, soc=${batteryData.soc}%, temp=${batteryData.temp}°C")
    }

    fun handleImuData(imuData: ImuData) {
        viewModelScope.launch {
            if (!controlChannel.isConnected.value) return@launch
            imuExpiry?.cancel()
            _telemetry.update { it.copy(imuData = imuData) }
            // 暂停推理时 /imu 静默，但 WebSocket 仍保持连接。
            imuExpiry = launch {
                delay(1_000L)
                _telemetry.update { it.copy(imuData = null) }
            }
        }
    }

    /**
     * 处理电机数据
     */
    fun handleMotorData(motorResponse: MotorStatusResponse) {
        val motors = motorResponse.toMotorStatusList()
        _telemetry.update {
            it.copy(motors = motors, motorCount = motorResponse.motorCount)
        }
        // mode 0 = 待机，其余（运行/校准）都算使能。
        _motorsEnabled.value = motors.any { it.mode != 0 }
        Log.d(TAG, "Motor data: ${motorResponse.motorCount} motors")
    }

    // ==================== 初始化 ====================

    init {
        controlController
        setupInputListener()
        observeConnectionStatus()
        observePendingPairing()
        observeActiveDevice()
        observeTokenValidity()
        observeSkillState()
        observeSkillEvents()
        observeDeveloperState()
        setupChannelCallbacks()
        setupVirtualTelemetry()
    }

    /**
     * 虚拟机器人遥测只由共享虚拟通道的显式调试注入产生；真实 WSS 回调保持不变。
     * 仅当虚拟通道处于连接态时才发布遥测（默认 none，不伪造）。
     */
    private fun setupVirtualTelemetry() {
        val virtualChannel = when (val current = controlChannel) {
            is RoutedControlChannel -> current.virtualChannel
            is VirtualControlChannel -> current
            else -> null
        } ?: return
        viewModelScope.launch {
            virtualChannel.telemetry.collect { telemetry ->
                _telemetry.value = TelemetryState(
                    batteryData = telemetry?.battery,
                    imuData = telemetry?.imu,
                    motors = telemetry?.motors.orEmpty(),
                    motorCount = telemetry?.motorCount ?: 0
                )
                _motorsEnabled.value = telemetry?.motors.orEmpty().any { it.mode != 0 }
            }
        }
    }

    /**
     * 设置通道回调
     */
    private fun setupChannelCallbacks() {
        // 电池数据回调
        val batteryCallback: (BatteryData) -> Unit = { batteryData ->
            handleBatteryData(batteryData)
        }

        // IMU 数据回调
        val imuCallback: (ImuData) -> Unit = { imuData ->
            handleImuData(imuData)
        }

        // 电机数据回调
        val motorCallback: (MotorStatusResponse) -> Unit = { motorResponse ->
            handleMotorData(motorResponse)
        }

        // 设置 WSS 通道回调
        val realChannel = when (controlChannel) {
            is RoutedControlChannel -> controlChannel.realChannel
            else -> controlChannel
        }
        (realChannel as? WssControlChannel)?.let { wss ->
            wss.onBatteryDataReceived = batteryCallback
            wss.onImuDataReceived = imuCallback
            wss.onMotorDataReceived = motorCallback
            // 会话建立后任何非用户主动的断开都由这里兜底重连。
            wss.onSessionLost = { reconnectRobot() }
        }
    }

    private fun setupInputListener() {
        // 使用回调方式保证同步性，避免与 Flow 订阅重复处理
        (gamepadInputService as? GamepadInputManager)?.setInputCallback { input ->
            handleRawInput(input)
        }
    }

    private fun observeConnectionStatus() {
        viewModelScope.launch {
            controlChannel.connectionStatus.collect { status ->
                val previous = _uiState.value.connectionStatus
                if (status == ConnectionStatus.CONNECTED) {
                    connectedSinceElapsed = SystemClock.elapsedRealtime()
                } else if (status == ConnectionStatus.DISCONNECTED || status == ConnectionStatus.FAILED) {
                    imuExpiry?.cancel()
                    _telemetry.update { it.copy(imuData = null) }
                    skillBusyBlocked = false
                    _skillUiState.value = SkillUiState()
                    if (connectedSinceElapsed > 0
                        && SystemClock.elapsedRealtime() - connectedSinceElapsed >= STABLE_CONNECTION_MS) {
                        reconnectAttempt = 0
                    }
                    connectedSinceElapsed = 0L
                }
                _uiState.value = _uiState.value.copy(
                    connectionStatus = status,
                    connectionError = if (status == ConnectionStatus.CONNECTED) {
                        null
                    } else {
                        _uiState.value.connectionError
                    }
                )
                if (status == ConnectionStatus.CONNECTED) {
                    val ui = _uiState.value
                    _robotBinding.value = _bindings.value.firstOrNull {
                        it.host == ui.serverHost && it.port == ui.serverPort
                    } ?: loadVisibleActiveBinding()
                    refreshAbout()
                    handleTrustedConnectBusyState()
                }
            }
        }
    }

    private fun observePendingPairing() {
        viewModelScope.launch {
            controlChannel.pendingPairing.collect { identity ->
                _uiState.value = _uiState.value.copy(pendingPairing = identity)
            }
        }
    }

    private fun observeActiveDevice() {
        viewModelScope.launch {
            gamepadInputService.activeDevice.collect { device ->
                _uiState.value = _uiState.value.copy(
                    activeDeviceId = device?.deviceId ?: -1,
                    deviceName = device?.name ?: ""
                )
            }
        }
        viewModelScope.launch {
            gamepadInputService.hasGamepad.collect { present ->
                _uiState.value = _uiState.value.copy(hasPhysicalGamepad = present)
            }
        }
    }

    private fun observeTokenValidity() {
        viewModelScope.launch {
            controlChannel.isTokenValid.collect { isValid ->
                _uiState.value = _uiState.value.copy(isTokenValid = isValid)
                if (!isValid && controlChannel.isConnected.value) {
                    Log.w(TAG, "Token expired or invalid, attempting reconnection")
                    // 续期没赶上：在服务端 1008 关闭前主动重连
                    reconnectRobot()
                }
            }
        }
    }

    /**
     * 已信任/已配对设备直连时，若服务端在 WSS/租约握手后确认控制权被其他终端占用，
     * 断开当前未获控制的连接并进入 T-04 占用页（不显示假的接管/重试）。
     */
    private fun handleTrustedConnectBusyState() {
        val decision = trustedConnectBusyGate.onLeaseState(
            leaseState = controlChannel.leaseState.value,
            connected = controlChannel.connectionStatus.value == ConnectionStatus.CONNECTED,
            takeoverOutcome = controlChannel.takeoverOutcome.value
        )
        if (decision is TrustedConnectBusyDecision.Occupied) {
            routeTrustedConnectOccupied(decision.target)
        }
    }

    private fun routeTrustedConnectOccupied(target: PairingTarget) {
        Log.w(TAG, "trusted connect occupied at ${target.host}:${target.port}; showing T-04")
        disconnectRobot()
        _pairingNotice.value = null
        pairingPageController.showOccupied(
            target = target,
            colorSupported = true,
            occupied = PairingEntryPolicy.occupiedInfo("CONTROL_BUSY", target.displayName)
                ?: PairingOccupiedInfo(target.displayName, PairingEntryPolicy.OCCUPIED_CONTROLLING)
        )
        dispatchSession(AppSessionEvent.OpenRoute(AppRoute.DISCOVER))
    }

    private fun observeSkillState() {
        viewModelScope.launch {
            controlChannel.skillState.collect { state ->
                val locked = SkillExecutionPolicy.isLocked(state)
                val stale = SkillExecutionPolicy.isStale(state)
                if (_skillUiState.value.locked != locked || _skillUiState.value.stale != stale) {
                    _skillUiState.update {
                        it.copy(
                            locked = locked,
                            stale = stale,
                            confirmingSkill = if (stale) null else it.confirmingSkill
                        )
                    }
                }
            }
        }
    }

    /**
     * 消费机器人 /robot_events 过滤后的异步失败/超时/取消提示。
     *
     * 只更新提示文案与错误码，不覆盖 active/进度/锁定/stale——这些始终由
     * SkillState 快照推导（事件与状态冲突时以快照为准）。
     */
    private fun observeSkillEvents() {
        viewModelScope.launch {
            controlChannel.skillEvents.collect { event ->
                val notice = SkillEventMapper.map(event) ?: return@collect
                _skillUiState.update {
                    it.copy(message = notice.message, errorCode = notice.code)
                }
            }
        }
    }

    /**
     * 重新连接机器人
     */
    private fun reconnectRobot() {
        if (!reconnecting.compareAndSet(false, true)) return
        reconnectJob = viewModelScope.launch {
            try {
                while (isActive) {
                    Log.i(TAG, "Reconnecting (attempt ${reconnectAttempt + 1})")
                    controlChannel.disconnect()
                    val waitMs = (RECONNECT_BASE_MS shl minOf(reconnectAttempt, RECONNECT_MAX_SHIFT))
                        .coerceAtMost(RECONNECT_MAX_MS)
                    reconnectAttempt++
                    delay(waitMs)
                    // Child of this job: cancelling the reconnect also cancels
                    // an attempt that is still dialling.
                    connectRobotInternal(this@launch, preserveSession = true).join()
                    if (_uiState.value.connectionStatus == ConnectionStatus.CONNECTED) {
                        return@launch
                    }
                }
            } finally {
                reconnectJob = null
                reconnecting.set(false)
            }
        }
    }

    // ==================== Intent 分发 ====================

    fun sendIntent(intent: UiIntent) {
        when (intent) {
            is UiIntent.ConnectRobot -> connectRobot()
            is UiIntent.DisconnectRobot -> disconnectRobot()
            is UiIntent.DeviceChanged -> handleDeviceChanged(intent)
            is UiIntent.Estop -> controlController.triggerEstop()
            is UiIntent.EstopRelease -> controlController.releaseEstop()
            is UiIntent.PostureChanged -> handlePostureChanged(intent)
            is UiIntent.ServerConfigChanged -> handleServerConfigChanged(intent)
            is UiIntent.ScreenTimeoutChanged -> handleScreenTimeoutChanged(intent)
            is UiIntent.DismissNotice -> dismissNotice(intent.id)
            is UiIntent.RestartInference -> controlController.restartInference()
            is UiIntent.ReleaseControl -> controlController.releaseControl()
            is UiIntent.RequestControl -> controlController.requestControl()
            is UiIntent.RespondTakeover -> controlController.respondTakeover(intent.requestId, intent.accept)
        }
    }

    // ==================== Intent 处理 ====================

    private fun handleRawInput(input: RawInput) {
        controlController.handleRawInput(input)
    }

    private fun handleDeviceChanged(intent: UiIntent.DeviceChanged) {
        if (!intent.isConnected && intent.deviceId == _uiState.value.activeDeviceId) {
            Log.w(TAG, "Active input device disconnected!")
        }
    }

    private fun handlePostureChanged(intent: UiIntent.PostureChanged) {
        _uiState.value = _uiState.value.copy(posture = intent.posture)
        Log.i(TAG, "Posture changed: ${intent.posture.label}")
    }

    private fun handleServerConfigChanged(intent: UiIntent.ServerConfigChanged) {
        // 界面和 adb 改的是同一份持久化配置；配对、OTA、控制通道都读它。
        endpoints.setServerHost(intent.host)
        endpoints.setServerPort(intent.port)
        _uiState.value = _uiState.value.copy(
            serverHost = intent.host,
            serverPort = intent.port
        )
        Log.i(TAG, "Server config changed: ${intent.host}:${intent.port}")
    }

    private fun handleScreenTimeoutChanged(intent: UiIntent.ScreenTimeoutChanged) {
        if (!systemScreenTimeout.applyMs(intent.timeoutMs)) {
            Log.w(TAG, "Screen timeout change rejected: WRITE_SETTINGS not granted")
            _uiState.value = _uiState.value.copy(screenTimeoutWritable = false)
            return
        }
        _uiState.value = _uiState.value.withScreenTimeout()
        Log.i(TAG, "Screen timeout changed: ${intent.timeoutMs}ms")
    }

    private fun dismissNotice(id: Long) = controlController.dismissNotice(id)

    /** 注入与虚拟摇杆走同一条路：同样的死区/限幅，同样的字段组合并规则。 */
    private fun applyInjected(input: InjectedInput) {
        when (input) {
            is InjectedInput.Key -> controlController.injectKey(input.button, input.holdMs)
            is InjectedInput.Stick -> controlController.injectStick(
                input.group, input.x, input.y, input.holdMs
            )
            is InjectedInput.Trigger -> controlController.injectTrigger(input.lt, input.rt, input.holdMs)
            InjectedInput.Reset -> controlController.clearInjectedInput()
        }
    }

    private fun clearInjectedInput() = controlController.clearInjectedInput()

    // ==================== 连接管理 ====================

    fun connectRobot() {
        if (connectJob?.isActive == true || reconnectJob?.isActive == true) return
        controlController.onConnectRequested()
        connectJob = connectRobotInternal()
    }

    /** 只做选择，不改配置。 */
    private suspend fun discoverHost(configuredHost: String, port: Int): String {
        if (controlChannel.probe(configuredHost, port)) return configuredHost
        val gateway = gatewayLookup.currentGatewayHost()
        if (gateway.isNullOrBlank() || gateway == configuredHost) return configuredHost
        Log.i(TAG, "host $configuredHost unreachable; probing gateway $gateway")
        if (!controlChannel.probe(gateway, port)) return configuredHost
        Log.i(TAG, "robot answered at gateway $gateway")
        return gateway
    }

    /** 连接成功后才落盘。 */
    private fun persistDiscoveredHost(host: String) {
        endpoints.setServerHost(host)
    }

    private fun connectRobotInternal(
        parent: CoroutineScope = viewModelScope,
        preserveSession: Boolean = false
    ): Job = parent.launch {
        val thisJob = coroutineContext[Job]
        // 每次连接都从持久化配置重读：界面和 adb 改的是同一份。
        val configuredHost = endpoints.serverHost
        val port = endpoints.serverPort
        if (!preserveSession) {
            confirmRetryJob?.cancel()
            confirmRetryJob = null
            _confirmState.value = ConfirmFlowState()
            _safetyNotice.value = SafetyNoticeState()
            controlController.resetForNewConnection()
        }
        // 先置 CONNECTING：探测可能挂起，期间不能再放第二个 connect 进来。
        _uiState.value = _uiState.value.copy(
            serverHost = configuredHost,
            serverPort = port,
            connectionStatus = ConnectionStatus.CONNECTING,
            connectionError = null
        )
        try {
            var host = discoverHost(configuredHost, port)
            try {
                controlChannel.connect(host, port)
            } catch (e: CancellationException) {
                throw e
            } catch (e: RobotGateException) {
                throw e
            } catch (e: Exception) {
                // /identity 通了但 /ws 不通时，也回退一次网关。
                val gateway = gatewayLookup.currentGatewayHost()
                if (host != configuredHost || gateway.isNullOrBlank() || gateway == host) throw e
                Log.i(TAG, "connect to $host failed; retrying gateway $gateway")
                if (!controlChannel.probe(gateway, port)) throw e
                controlChannel.connect(gateway, port)
                host = gateway
            }
            // The user may have disconnected while the socket was dialling;
            // connect() flips the status before this coroutine resumes.
            ensureActive()
            if (host != configuredHost) {
                persistDiscoveredHost(host)
                _uiState.value = _uiState.value.copy(serverHost = host)
            }
            Log.i(TAG, "Connected to robot at $host:$port")
            onConnectionEstablished()
        } catch (e: CancellationException) {
            // 只有仍是当前连接时才收尾：旧任务不能把新连接断掉。
            if (connectJob === thisJob) {
                controlChannel.disconnect()
                _uiState.value = _uiState.value.copy(connectionStatus = ConnectionStatus.DISCONNECTED)
            }
            throw e
        } catch (e: RobotGateException) {
            trustedConnectBusyGate.clear()
            if (!preserveSession) triggerHaptic(HapticsEvent.FAIL_OR_BLOCK)
            Log.w(TAG, "Connection gate failed: ${e.failure.title}")
            _uiState.value = _uiState.value.copy(
                connectionStatus = ConnectionStatus.FAILED,
                connectionError = "${e.failure.title}: ${e.failure.description}"
            )
            _confirmState.value = ConfirmFlowReducer.reduce(
                ConfirmFlowState(),
                ConfirmFlowEvent.ValidationCompleted(
                    connected = false,
                    failure = e.failure,
                    speedSync = SpeedSyncState.Unavailable
                )
            )
            dispatchSession(AppSessionEvent.OpenRoute(AppRoute.CONFIRM))
        } catch (e: Exception) {
            trustedConnectBusyGate.clear()
            if (!preserveSession) triggerHaptic(HapticsEvent.FAIL_OR_BLOCK)
            Log.e(TAG, "Connect failed: ${e.message}")
            _uiState.value = _uiState.value.copy(
                connectionStatus = ConnectionStatus.FAILED,
                connectionError = e.message
            )
        }
    }

    fun confirmPairing() {
        if (controlChannel.confirmPairing()) {
            _uiState.value = _uiState.value.copy(pendingPairing = null)
            connectRobot()
        }
    }

    fun rejectPairing() {
        controlChannel.rejectPairing()
        _uiState.value = _uiState.value.copy(pendingPairing = null)
    }

    fun disconnectRobot() {
        trustedConnectBusyGate.clear()
        controlController.onManualDisconnect()
        reconnectJob?.cancel()
        reconnectJob = null
        connectJob?.cancel()
        connectJob = null
        confirmRetryJob?.cancel()
        confirmRetryJob = null
        _confirmState.value = ConfirmFlowReducer.reduce(
            _confirmState.value,
            ConfirmFlowEvent.ConnectionBoundary
        )
        _safetyNotice.value = SafetyNoticeState()
        if (_sessionState.value.route == AppRoute.CONFIRM || _sessionState.value.route == AppRoute.CONTROL) {
            dispatchSession(AppSessionEvent.OpenRoute(AppRoute.HOME))
        }
        viewModelScope.launch {
            controlChannel.disconnect()
        }
    }

    // ==================== 生命周期 ====================

    fun onPause() {
        Log.i(TAG, "lifecycle pause: zero inputs and stop sending control")
        controlController.onPause()
    }

    fun onResume() {
        Log.i(TAG, "lifecycle resume: zero inputs, require neutral recenter")
        controlController.onResume()
        gamepadInputService.startListening()
        _uiState.value = _uiState.value.withScreenTimeout()
    }

    override fun onCleared() {
        super.onCleared()
        confirmRetryJob?.cancel()
        uiToastJob?.cancel()
        commandBus.unregister(liveSession)
        controlController.close()
        controlScope.cancel()
        controlDispatcher.close()
        controlChannel.disconnect()
        // 解除单例持有的 ViewModel 引用，防止内存泄漏
        (gamepadInputService as? GamepadInputManager)?.setInputCallback(null)
        gamepadInputService.setDeviceChangeListener(null)
        gamepadInputService.stopListening()
    }
}
