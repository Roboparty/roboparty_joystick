// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation

import com.gamepad.controller.data.auth.PairingUseCase
import com.gamepad.controller.data.auth.RobotBindingStore
import com.gamepad.controller.data.auth.UseCasePairingBackend
import com.gamepad.controller.data.model.enums.ConnectionStatus
import com.gamepad.controller.data.network.WifiConnectOutcome
import com.gamepad.controller.data.network.WifiFailureReason
import com.gamepad.controller.data.settings.HapticsSettingStore
import com.gamepad.controller.data.settings.SafetyAcknowledgementStore
import com.gamepad.controller.domain.model.SettingsGroup
import com.gamepad.controller.data.virtual.VirtualRobotDebugState
import com.gamepad.controller.data.virtual.VirtualRobotManager
import com.gamepad.controller.data.virtual.VirtualRobotProfile
import com.gamepad.controller.data.virtual.VirtualTargets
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
import com.gamepad.controller.domain.model.ConfirmSessionFlowPolicy
import com.gamepad.controller.domain.model.DeveloperModeController
import com.gamepad.controller.domain.model.DeveloperUiState
import com.gamepad.controller.domain.model.DeviceDropdownKind
import com.gamepad.controller.domain.model.DeviceSafetySnapshot
import com.gamepad.controller.domain.model.DeviceSummaryFactory
import com.gamepad.controller.domain.model.DeviceSwitchDecision
import com.gamepad.controller.domain.model.DiscoveryEffect
import com.gamepad.controller.domain.model.DiscoveryEvent
import com.gamepad.controller.domain.model.DiscoveryScanPhase
import com.gamepad.controller.domain.model.DiscoveryScreen
import com.gamepad.controller.domain.model.DiscoveryUiState
import com.gamepad.controller.domain.model.HomeCtaAction
import com.gamepad.controller.domain.model.HomeFocusKey
import com.gamepad.controller.domain.model.HomeUiModel
import com.gamepad.controller.domain.model.HapticsEvent
import com.gamepad.controller.domain.model.MyDevicesDialogAction
import com.gamepad.controller.domain.model.MyDevicesDialogState
import com.gamepad.controller.domain.model.MyDevicesHapticPolicy
import com.gamepad.controller.domain.model.MyDevicesPolicy
import com.gamepad.controller.domain.model.MyDevicesPrimaryAction
import com.gamepad.controller.domain.model.PairingEntryPolicy
import com.gamepad.controller.domain.model.PairingMethod
import com.gamepad.controller.domain.model.PairingPageMode
import com.gamepad.controller.domain.model.PairingTarget
import com.gamepad.controller.domain.model.RobotBodyState
import com.gamepad.controller.domain.model.RobotValidationGate
import com.gamepad.controller.domain.model.SAFETY_NOTICE_VERSION
import com.gamepad.controller.domain.model.SafetyCancelDecision
import com.gamepad.controller.domain.model.SafetyCancelInput
import com.gamepad.controller.domain.model.SafetyFocusAction
import com.gamepad.controller.domain.model.SafetyNoticeCopy
import com.gamepad.controller.domain.model.SafetyNoticeEvent
import com.gamepad.controller.domain.model.SafetyNoticePolicy
import com.gamepad.controller.domain.model.SafetyNoticeReducer
import com.gamepad.controller.domain.model.SafetyNoticeState
import com.gamepad.controller.domain.model.SessionDirection
import com.gamepad.controller.domain.model.SpeedSyncState
import com.gamepad.controller.domain.model.StopSafetyPolicy
import com.gamepad.controller.domain.model.TerminalType
import com.gamepad.controller.domain.model.TrustedDevicesState
import com.gamepad.controller.domain.model.VirtualRobotCandidate
import com.gamepad.controller.domain.model.VirtualRobotPresentation
import com.gamepad.controller.domain.model.bindingKeyFromDropdownKey
import com.gamepad.controller.domain.service.ControlChannel
import com.gamepad.controller.platform.AppClock
import com.gamepad.controller.presentation.pairing.PairingModalAction
import com.gamepad.controller.presentation.pairing.PairingPageController
import com.gamepad.controller.presentation.pairing.PairingPageState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Android 与桌面共用的 App 会话业务编排：
 * 路由/后退/确认页/安全须知、我的设备/信任、开发者/虚拟机器人/端点切换、
 * 发现/配对返回/完成后的公共流程、toast/haptics，以及共享壳派生模型工厂。
 *
 * 平台专属（真实 WSS/WiFi/Keystore/Trust/熄屏 vs 桌面虚拟连接/虚拟 trust overlay/
 * 假扫描/双窗口 profile）通过 [AppSessionPlatform] 注入。
 */
class AppSessionController(
    private val scope: CoroutineScope,
    private val clock: AppClock,
    controlChannel: ControlChannel,
    private val bindingStore: RobotBindingStore,
    private val safetyAcknowledgements: SafetyAcknowledgementStore,
    private val hapticsSettingStore: HapticsSettingStore,
    private val developerController: DeveloperModeController,
    val virtualRobots: VirtualRobotManager,
    private val pairingUseCase: PairingUseCase,
    private val pairingSessionCoordinator: com.gamepad.controller.data.auth.PairingSessionCoordinator,
    private val platform: AppSessionPlatform,
    sendScope: CoroutineScope = scope,
    skillBusy: () -> Boolean = { false },
    onAppBlockedInteraction: () -> Unit = {}
) {
    // ==================== 共享状态 ====================

    private val _sessionState = MutableStateFlow(AppSessionState())
    val sessionState: StateFlow<AppSessionState> = _sessionState.asStateFlow()

    private val _confirmState = MutableStateFlow(ConfirmFlowState())
    val confirmState: StateFlow<ConfirmFlowState> = _confirmState.asStateFlow()

    private val _safetyNotice = MutableStateFlow(SafetyNoticeState())
    val safetyNotice: StateFlow<SafetyNoticeState> = _safetyNotice.asStateFlow()

    private val _controlIntroToken = MutableStateFlow(0)
    val controlIntroToken: StateFlow<Int> = _controlIntroToken.asStateFlow()

    private val _uiToast = MutableStateFlow<String?>(null)
    val uiToast: StateFlow<String?> = _uiToast.asStateFlow()
    private val _uiToastWarning = MutableStateFlow(false)
    val uiToastWarning: StateFlow<Boolean> = _uiToastWarning.asStateFlow()
    private var toastJob: Job? = null

    private val _hapticsEnabled = MutableStateFlow(hapticsSettingStore.enabled)
    val hapticsEnabled: StateFlow<Boolean> = _hapticsEnabled.asStateFlow()

    private val _myDevicesDialog = MutableStateFlow<MyDevicesDialogState?>(null)
    val myDevicesDialog: StateFlow<MyDevicesDialogState?> = _myDevicesDialog.asStateFlow()
    private val _myDevicesTrust = MutableStateFlow(TrustedDevicesState())
    val myDevicesTrust: StateFlow<TrustedDevicesState> = _myDevicesTrust.asStateFlow()
    private var trustTargetKey: String? = null
    private var trustLoadJob: Job? = null
    private var trustRevokeJob: Job? = null

    private val _bindings = MutableStateFlow<List<RobotBindingStore.Binding>>(emptyList())
    val bindings: StateFlow<List<RobotBindingStore.Binding>> = _bindings.asStateFlow()
    private val _robotBinding = MutableStateFlow<RobotBindingStore.Binding?>(null)
    val robotBinding: StateFlow<RobotBindingStore.Binding?> = _robotBinding.asStateFlow()
    // 绑定/选中记录只在 refreshBindings 或绑定变更时从存储重读；派生模型/配对判断不再反复解析。
    private var allBindingsCache: List<RobotBindingStore.Binding> = emptyList()
    private var activeBindingCache: RobotBindingStore.Binding? = null
    private val isPairedPredicate: (VirtualRobotProfile) -> Boolean = { isVirtualPaired(it) }
    private var lastDerivedInput: com.gamepad.controller.domain.model.AppDerivedInput? = null
    private var lastDerivedModels: com.gamepad.controller.domain.model.AppDerivedModels? = null

    private val _profiles = MutableStateFlow(virtualRobots.all())
    val profiles: StateFlow<List<VirtualRobotProfile>> = _profiles.asStateFlow()
    private val _debugStates = MutableStateFlow(virtualRobots.debugStates.value)
    val debugStates: StateFlow<Map<String, VirtualRobotDebugState>> = _debugStates.asStateFlow()
    private val _developerUiState = MutableStateFlow(DeveloperUiState())
    val developerUiStateFlow: StateFlow<DeveloperUiState> = _developerUiState.asStateFlow()

    private val _discoveryState = MutableStateFlow(
        DiscoveryUiState(apSupported = platform.apSupported())
    )
    val discoveryState: StateFlow<DiscoveryUiState> = _discoveryState.asStateFlow()
    private val _pairingNotice = MutableStateFlow<String?>(null)
    val pairingNotice: StateFlow<String?> = _pairingNotice.asStateFlow()

    private val _stateRevision = MutableStateFlow(0L)
    val stateRevision: StateFlow<Long> = _stateRevision.asStateFlow()

    private fun bump() {
        _stateRevision.update { it + 1L }
    }

    val developerModeEnabled: StateFlow<Boolean> = developerController.enabledFlow
    val showVirtualDebug: StateFlow<Boolean> = developerController.showVirtualDebugFlow
    val developerEnabled: Boolean get() = developerController.enabled
    val connected: Boolean get() = platform.isConnected()

    // ==================== 配对页共享编排 ====================

    val pairingPageController = PairingPageController(
        backend = UseCasePairingBackend(pairingUseCase),
        coordinator = pairingSessionCoordinator,
        scope = scope,
        clock = { clock.nowMs() },
        onError = { errorCode ->
            if (errorCode != null && !PairingEntryPolicy.fallbackToCode(errorCode)) {
                platform.onPairingError()
            }
        },
        onConnectRequested = { target, outcome -> completePairingConnect(target, outcome) },
        onReturned = { target, wasActive, message ->
            handlePairingReturned(target, wasActive, message)
        }
    )
    val pairingPage: StateFlow<PairingPageState> = pairingPageController.page

    // ==================== 共享控制编排（唯一实例） ====================

    val controlController: RobotControlController by lazy {
        RobotControlController(
            channel = controlChannel,
            scope = scope,
            sendScope = sendScope,
            clock = clock,
            confirmState = { _confirmState.value },
            updateConfirmState = { next -> _confirmState.value = next },
            onOpenRoute = { route -> navigateRoute(route) },
            isControlRoute = { _sessionState.value.route == AppRoute.CONTROL },
            safetyModalVisible = { _safetyNotice.value.visible },
            inSession = { _confirmState.value.inSession },
            skillBusy = skillBusy,
            onToast = { message, warn -> showToast(message, warn) },
            onHaptic = { event -> platform.onHaptic(event) },
            onAppBlockedInteraction = onAppBlockedInteraction,
            onStateChanged = { state -> platform.onControlStateChanged(state) }
        )
    }

    private var retryJob: Job? = null
    private var lastHandledDeveloperEnabled = developerController.enabled
    private var virtualPairingActive = false
    private var virtualPairingFromDiscovery = false
    private var pairingReturnHost: String? = null
    private var pairingReturnPort: Int? = null
    private var pairingEntryJob: Job? = null
    private var pairingNoticeJob: Job? = null
    private var discoveryScanJob: Job? = null
    private var apConnectJob: Job? = null
    private var lastConnectedSsid: String = ""
    private var lastDiscoverySnapshot: DiscoveryUiState? = null

    init {
        reloadBindingCache()
        _bindings.value = loadVisibleBindings()
        _robotBinding.value = activeVisibleBinding()
        recomputeDeveloperUiState()
        syncDiscoveryCandidates()

        scope.launch {
            developerController.enabledFlow.drop(1).collect { applyDeveloperModeChanged(it) }
        }
        scope.launch {
            developerController.showVirtualDebugFlow.collect { recomputeDeveloperUiState() }
        }
        scope.launch {
            virtualRobots.profiles.collect {
                _profiles.value = it
                recomputeDeveloperUiState()
                syncDiscoveryCandidates()
                bump()
            }
        }
        scope.launch {
            virtualRobots.debugStates.collect {
                _debugStates.value = it
                recomputeDeveloperUiState()
                bump()
            }
        }
        scope.launch {
            pairingPageController.page.collect { bump() }
        }
        scope.launch {
            controlController.state.collect { bump() }
        }
        scope.launch {
            controlController.stopFeedback.collect { bump() }
        }
    }

    // ==================== 公共查询/派生 ====================

    fun currentVirtualCandidates(): List<VirtualRobotCandidate> = VirtualRobotPresentation.candidates(
        developerModeEnabled = developerController.enabled,
        profiles = virtualRobots.all(),
        isPaired = ::isVirtualPaired
    )

    fun isVirtualPaired(profile: VirtualRobotProfile): Boolean {
        val host = VirtualTargets.host(profile.id)
        return allBindingsCache.any { it.virtualId == profile.id || it.host == host }
    }

    private fun reloadBindingCache() {
        allBindingsCache = bindingStore.loadAll()
        activeBindingCache = bindingStore.load()
    }

    private fun loadVisibleBindings(): List<RobotBindingStore.Binding> =
        allBindingsCache.filter {
            developerController.enabled || it.virtualId.isBlank()
        }

    private fun activeVisibleBinding(): RobotBindingStore.Binding? {
        val visible = _bindings.value
        if (visible.isEmpty()) return null
        val activeKey = activeBindingCache?.let { RobotBindingStore.bindingKey(it) }
        return visible.firstOrNull { RobotBindingStore.bindingKey(it) == activeKey }
            ?: visible.first()
    }

    private fun bindingForCached(host: String, port: Int): RobotBindingStore.Binding? {
        if (allBindingsCache.isEmpty()) return null
        return allBindingsCache.firstOrNull { it.host == host && it.port == port }
            ?: allBindingsCache.firstOrNull {
                it.host == host && it.port == RobotBindingStore.DEFAULT_PORT
            }
            ?: activeBindingCache
    }

    private fun connectedBinding(): RobotBindingStore.Binding? {
        val host = platform.activeConnectionHost() ?: return null
        allBindingsCache.firstOrNull {
            it.host == host || RobotBindingStore.bindingKey(it) == host
        }?.let { return it }
        return bindingForCached(host, platform.serverPort())
    }

    private fun currentDeviceBinding(connected: Boolean, inSession: Boolean): RobotBindingStore.Binding? {
        val active = activeVisibleBinding()
        return if (connected || inSession) connectedBinding() ?: active else active
    }

    private fun currentBindingKey(): String? {
        val host = platform.serverHost()
        val port = platform.serverPort()
        val binding = bindingForCached(host, port)
            ?: if (platform.isConnected()) activeBindingCache else null
        return binding?.let { RobotBindingStore.bindingKey(it) }
    }

    private fun findBindingByKey(key: String): RobotBindingStore.Binding? {
        val trimmed = key.trim()
        if (trimmed.isEmpty()) return null
        val visible = _bindings.value
        return visible.firstOrNull { RobotBindingStore.bindingKey(it) == trimmed }
            ?: visible.firstOrNull {
                it.serial == trimmed || it.host == trimmed || "${it.host}:${it.port}" == trimmed
            }
    }

    fun deriveModels(): com.gamepad.controller.domain.model.AppDerivedModels {
        val connected = platform.isConnected()
        val state = _sessionState.value
        val confirm = _confirmState.value
        val binding = currentDeviceBinding(connected, confirm.inSession)
        val input = com.gamepad.controller.domain.model.AppDerivedInput(
            connectionStatus = platform.connectionStatus(),
            connected = connected,
            connectionError = platform.connectionError(),
            displayHost = platform.displayHost(),
            displayPort = platform.displayPort(),
            robotName = platform.robotName(),
            firmwareVersion = platform.firmwareVersion(),
            connectionMode = platform.connectionMode(),
            batterySocPercent = platform.batterySocPercent(),
            bodyStatus = platform.bodyStatus(),
            appVersion = platform.appVersion(),
            terminalType = platform.terminalType(),
            hasGamepad = platform.hasGamepad(),
            detailMode = state.detailMode,
            route = state.route,
            confirmState = confirm,
            controlState = controlController.state.value,
            stopFeedback = controlController.stopFeedback.value,
            robotIdentity = platform.identity(),
            fullAbout = platform.fullAbout(),
            publicAbout = platform.publicAbout(),
            deviceConnectionMode = platform.connectionMode().orEmpty(),
            deviceAppVersion = platform.appVersion(),
            deviceBinding = binding,
            currentBinding = binding,
            visibleBindings = _bindings.value,
            developerEnabled = developerController.enabled,
            showVirtualDebug = developerController.showVirtualDebug,
            profiles = _profiles.value,
            debugStates = _debugStates.value,
            connectedHost = platform.activeConnectionHost(),
            offlineBindingsShowRobotInfo = platform.offlineBindingsShowRobotInfo(),
            isPaired = isPairedPredicate
        )
        val cached = lastDerivedModels
        if (cached != null && input == lastDerivedInput) return cached
        val models = com.gamepad.controller.domain.model.AppShellModelFactory.derive(input)
        lastDerivedInput = input
        lastDerivedModels = models
        return models
    }

    fun currentRobotIdForSafety(): String {
        val summary = deriveModels().deviceSummary
        val binding = _robotBinding.value ?: connectedBinding()
        val host = platform.displayHost()
        val port = platform.displayPort()
        return listOf(
            summary.serial,
            summary.softwareSn,
            summary.machineId,
            binding?.serial.orEmpty(),
            "$host:$port"
        ).firstOrNull { it.isNotBlank() } ?: "robot"
    }

    fun currentRobotNameForSafety(): String {
        val name = deriveModels().deviceSummary.name
        if (name.isNotBlank() && name != DeviceSummaryFactory.UNREPORTED) return name
        return platform.robotName()?.takeIf { it.isNotBlank() } ?: platform.fallbackRobotName()
    }


    // ==================== 提示/振动 ====================

    fun showToast(message: String, warning: Boolean = false) {
        toastJob?.cancel()
        _uiToastWarning.value = warning
        _uiToast.value = message
        platform.onToast(message, warning)
        bump()
        toastJob = scope.launch {
            delay(if (warning) 2800L else 2200L)
            if (_uiToast.value == message) {
                _uiToast.value = null
                bump()
            }
        }
    }

    fun showSettingsToast(message: String, warning: Boolean = false) {
        showToast(message, warning)
    }

    fun setHapticsEnabled(enabled: Boolean) {
        hapticsSettingStore.enabled = enabled
        _hapticsEnabled.value = enabled
        bump()
        showToast(if (enabled) "已开启振动提示" else "已关闭振动提示")
    }

    // ==================== 路由/确认页/安全须知 ====================

    fun applyInitialRoute(route: AppRoute) {
        _sessionState.value = AppSessionReducer.reduce(
            _sessionState.value,
            AppSessionEvent.OpenRoute(route),
            null,
            guideTwoColumns = platform.terminalType() == TerminalType.TABLET
        )
        bump()
    }

    fun navigateRoute(route: AppRoute) {
        _sessionState.value = AppSessionReducer.reduce(
            _sessionState.value,
            AppSessionEvent.OpenRoute(route),
            null,
            guideTwoColumns = platform.terminalType() == TerminalType.TABLET
        )
        bump()
    }

    fun routeBackHome() = navigateRoute(AppRoute.HOME)

    fun navigateUi(
        route: AppRoute,
        settingsTab: String?
    ): com.gamepad.controller.command.UiNavigationSnapshot {
        _sessionState.value = AppSessionReducer.reduce(
            _sessionState.value,
            AppSessionEvent.OpenRoute(route),
            null,
            guideTwoColumns = platform.terminalType() == TerminalType.TABLET
        )
        if (route == AppRoute.SETTINGS && settingsTab != null) {
            _sessionState.value = AppSessionReducer.reduce(
                _sessionState.value,
                AppSessionEvent.SettingsTabChanged(settingsTab),
                null,
                guideTwoColumns = platform.terminalType() == TerminalType.TABLET
            )
        }
        if (route == AppRoute.DISCOVER && platform.ensureDiscoveryScanOnNavigate()) {
            ensureDiscoveryScan()
        }
        bump()
        return com.gamepad.controller.command.UiNavigationSnapshot(
            _sessionState.value.route,
            _sessionState.value.settingsTab
        )
    }

    fun dispatchSession(event: AppSessionEvent, homeUi: HomeUiModel? = null) {
        if (event is AppSessionEvent.DropdownItemClick &&
            event.kind == DeviceDropdownKind.HISTORY
        ) {
            _sessionState.value = AppSessionReducer.reduce(
                _sessionState.value,
                AppSessionEvent.CloseOverlay,
                homeUi
            )
            val ref = bindingKeyFromDropdownKey(event.key)
            if (ref != null) {
                onMyDevicesConnectBinding(ref)
            } else {
                showToast("未找到已配对机器人记录", warning = true)
            }
            bump()
            return
        }
        if (event is AppSessionEvent.DropdownItemClick &&
            event.kind == DeviceDropdownKind.CURRENT &&
            openConfirmCurrentDevice()
        ) {
            return
        }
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
        _sessionState.value = AppSessionReducer.reduce(
            state,
            event,
            homeUi,
            guideTwoColumns = platform.terminalType() == TerminalType.TABLET
        )
        bump()
    }

    fun handleBack(homeUi: HomeUiModel? = null) {
        if (_myDevicesDialog.value != null) {
            _myDevicesDialog.value = null
            bump()
            return
        }
        if (_safetyNotice.value.visible) {
            onSafetyCancel()
            return
        }
        if (_sessionState.value.route == AppRoute.CONTROL) {
            platform.handleControlRouteBack()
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

    fun openConfirmCurrentDevice(): Boolean {
        val state = _confirmState.value
        val connected = platform.isConnected()
        if (!connected && state.failure == null) return false
        if (connected && !state.validated && state.failure == null) {
            runConnectionValidation(
                connected = true,
                request = ConfirmValidationRequest(),
                navigate = false,
                forConnection = true
            )
        }
        _confirmState.update { ConfirmFlowReducer.reduce(it, ConfirmFlowEvent.OpenCurrentDevice) }
        navigateRoute(AppRoute.CONFIRM)
        bump()
        return true
    }

    fun onConfirmBack() {
        val route = if (_confirmState.value.mode == ConfirmPageMode.CURRENT_DEVICE) {
            AppRoute.CONTROL
        } else {
            AppRoute.HOME
        }
        navigateRoute(route)
    }

    fun onConfirmPrimary() {
        when (_confirmState.value.mode) {
            ConfirmPageMode.FIRST_CONFIRM, ConfirmPageMode.SESSION_ENDED -> {
                if (!_confirmState.value.canStartControl) return
                _confirmState.update { ConfirmFlowReducer.reduce(it, ConfirmFlowEvent.StartControl) }
                bump()
                enterControlSession(cinematic = false)
            }
            ConfirmPageMode.CURRENT_DEVICE -> enterControlSession(cinematic = false)
            ConfirmPageMode.VALIDATION_ERROR -> Unit
        }
    }

    fun onConfirmRetry() {
        val state = _confirmState.value
        if (state.mode != ConfirmPageMode.VALIDATION_ERROR ||
            state.failure?.recoverable != true ||
            state.retrying ||
            !platform.confirmRetryAllowed()
        ) {
            return
        }
        _confirmState.update { ConfirmFlowReducer.reduce(it, ConfirmFlowEvent.RetryStarted) }
        bump()
        retryJob?.cancel()
        retryJob = scope.launch {
            val delayMs = platform.confirmRetryDelayMs()
            if (delayMs > 0L) delay(delayMs)
            val result = evaluateValidation(ConfirmValidationRequest(), forConnection = true)
            _confirmState.update { current ->
                ConfirmFlowReducer.reduce(
                    current,
                    ConfirmFlowEvent.ValidationCompleted(
                        connected = platform.isConnected(),
                        failure = result.failure,
                        speedSync = result.speedSync
                    )
                )
            }
            if (result.failure != null) platform.onValidationFailureHaptic()
            bump()
        }
    }

    fun onConfirmDisconnect() {
        disconnectCurrent()
    }

    fun enterControlSession(cinematic: Boolean): Boolean {
        val rejectedWarning = platform.enterControlRejectedToastWarning()
        if (!platform.isConnected()) {
            showToast("当前设备不可进入控制", warning = rejectedWarning)
            return false
        }
        val flow = _confirmState.value
        if (flow.failure != null) {
            navigateRoute(AppRoute.CONFIRM)
            return false
        }
        if (!flow.canStartControl) {
            showToast("当前设备不可进入控制", warning = rejectedWarning)
            return false
        }
        if (!flow.inSession) {
            _confirmState.update { ConfirmFlowReducer.reduce(it, ConfirmFlowEvent.StartControl) }
            bump()
        }
        navigateRoute(AppRoute.CONTROL)
        val robotId = currentRobotIdForSafety()
        if (!safetyAcknowledgements.hasAcknowledged(robotId, SAFETY_NOTICE_VERSION)) {
            _safetyNotice.value = SafetyNoticeReducer.reduce(
                SafetyNoticeState(),
                SafetyNoticeEvent.Open(robotId, currentRobotNameForSafety())
            )
        } else if (cinematic) {
            _controlIntroToken.value = _controlIntroToken.value + 1
        }
        bump()
        return true
    }

    fun onSafetyToggle(index: Int) {
        _safetyNotice.update {
            SafetyNoticeReducer.reduce(it, SafetyNoticeEvent.Toggle(index))
        }
        bump()
    }

    fun onSafetyMoveFocus(direction: SessionDirection) {
        _safetyNotice.update {
            SafetyNoticeReducer.reduce(it, SafetyNoticeEvent.MoveFocus(direction))
        }
        bump()
    }

    fun onSafetyActivateFocused() {
        val state = _safetyNotice.value
        if (!state.visible) return
        when (val action = state.focusedAction) {
            is SafetyFocusAction.Item -> onSafetyToggle(action.index)
            SafetyFocusAction.Cancel -> onSafetyCancel()
            SafetyFocusAction.Confirm -> {
                if (state.canConfirm) {
                    onSafetyConfirm()
                } else {
                    showToast(SafetyNoticeCopy.CONFIRM_DISABLED_TOAST, warning = true)
                }
            }
        }
    }

    fun onSafetyConfirm() {
        val state = _safetyNotice.value
        if (!state.canConfirm) return
        safetyAcknowledgements.acknowledge(state.robotId, SAFETY_NOTICE_VERSION)
        _safetyNotice.value = SafetyNoticeReducer.reduce(state, SafetyNoticeEvent.Confirm)
        _controlIntroToken.value = _controlIntroToken.value + 1
        bump()
        showToast(SafetyNoticeCopy.CONFIRMED_TOAST)
    }

    private fun currentSafetyCancelInput(): SafetyCancelInput {
        val control = controlController.state.value
        return SafetyCancelInput(
            connected = platform.isConnected(),
            bodyState = platform.bodyStatus().state,
            busy = control.isEstopping ||
                control.estopStatus == com.gamepad.controller.domain.model.EstopStatus.SENDING ||
                control.estopStatus == com.gamepad.controller.domain.model.EstopStatus.WAITING,
            protectFailed = control.protectFailed
        )
    }

    fun onSafetyCancel() {
        val state = _safetyNotice.value
        if (!state.visible) return
        val decision = SafetyNoticePolicy.cancelDecision(currentSafetyCancelInput())
        if (decision != SafetyCancelDecision.AllowReturnConfirm) {
            showToast(SafetyNoticePolicy.cancelMessage(decision), warning = true)
            return
        }
        _safetyNotice.value = SafetyNoticeReducer.reduce(
            state,
            SafetyNoticeEvent.Cancel(decision)
        )
        _confirmState.update { ConfirmFlowReducer.reduce(it, ConfirmFlowEvent.CancelSafety) }
        navigateRoute(AppRoute.CONFIRM)
        bump()
        showToast(SafetyNoticeCopy.CANCEL_ALLOWED_TOAST)
    }

    // ==================== 连接与校验 ====================

    private fun evaluateValidation(
        request: ConfirmValidationRequest,
        forConnection: Boolean
    ): ConfirmValidationResult {
        if (forConnection && !platform.validateStrictOnConnect()) {
            return ConfirmValidationResult(null, SpeedSyncState.Unavailable)
        }
        val speedSync = if (request.speedFault) {
            SpeedSyncState.Failed("受控检查：速度同步失败", recoverable = true)
        } else {
            SpeedSyncState.Unavailable
        }
        val identity = platform.validationIdentity()
        val binding = platform.validationBinding()
        val input = ConfirmGateInput(
            bindingPresent = binding != null,
            bindingTlsPin = binding?.tlsSpkiSha256,
            bindingDeviceSpki = binding?.spkiSha256,
            identity = identity,
            protocolVersion = platform.validationProtocolVersion() ?: identity?.protocolVersion,
            features = platform.validationFeatures() + identity?.features.orEmpty(),
            minProtocolVersion = request.minProtocolVersion ?: CONFIRM_MIN_PROTOCOL_VERSION,
            requiredFeatures = CONFIRM_REQUIRED_CONTROL_FEATURES + request.additionalFeatures,
            speedSync = speedSync
        )
        return ConfirmValidationResult(RobotValidationGate.validate(input), speedSync)
    }

    fun runConnectionValidation(
        connected: Boolean,
        request: ConfirmValidationRequest = ConfirmValidationRequest(),
        navigate: Boolean = true,
        forConnection: Boolean = false,
        haptic: Boolean = true
    ): ConfirmGateFailure? {
        val result = evaluateValidation(request, forConnection = forConnection)
        _confirmState.update { current ->
            ConfirmFlowReducer.reduce(
                current,
                ConfirmFlowEvent.ValidationCompleted(
                    connected = connected,
                    failure = result.failure,
                    speedSync = result.speedSync
                )
            )
        }
        if (haptic && result.failure != null) platform.onValidationFailureHaptic()
        if (navigate) navigateRoute(AppRoute.CONFIRM)
        bump()
        return result.failure
    }

    fun resetForNewConnection() {
        retryJob?.cancel()
        retryJob = null
        _confirmState.value = ConfirmFlowState()
        _safetyNotice.value = SafetyNoticeState()
        controlController.resetForNewConnection()
        bump()
    }

    fun notifyConnectionEstablished() {
        val host = platform.serverHost()
        val port = platform.serverPort()
        val serial = platform.identity()?.serial.orEmpty()
        val marked = bindingStore.markUsedForConnection(host, port, serial)
        refreshBindings(markBinding = marked)
        val failure = runConnectionValidation(
            connected = true,
            request = ConfirmValidationRequest(),
            navigate = false,
            forConnection = true,
            haptic = false
        )
        platform.onConnectValidationHaptic(failure)
        val route = _sessionState.value.route
        if (ConfirmSessionFlowPolicy.shouldRouteToConfirmAfterValidation(
                route = route,
                failure = failure,
                state = _confirmState.value
            )
        ) {
            navigateRoute(AppRoute.CONFIRM)
        }
        platform.onConnectionEstablishedHook()
        bump()
    }

    fun notifyConnectionGateFailure(failure: ConfirmGateFailure) {
        _confirmState.value = ConfirmFlowReducer.reduce(
            ConfirmFlowState(),
            ConfirmFlowEvent.ValidationCompleted(
                connected = false,
                failure = failure,
                speedSync = SpeedSyncState.Unavailable
            )
        )
        navigateRoute(AppRoute.CONFIRM)
        bump()
    }

    private fun startNewConnection(host: String, port: Int): ConnectionStartResult {
        resetForNewConnection()
        platform.applyEndpointConfig(host, port, clearError = true)
        platform.onEndpointChanged(host, port)
        refreshBindings()
        val result = platform.requestConnection(host, port)
        if (result == ConnectionStartResult.CONNECTED) {
            notifyConnectionEstablished()
        }
        return result
    }

    fun connectTo(host: String, port: Int): ConnectionStartResult = startNewConnection(host, port)

    fun disconnectCurrent() {
        retryJob?.cancel()
        retryJob = null
        platform.disconnectTransport()
        _confirmState.update { ConfirmFlowReducer.reduce(it, ConfirmFlowEvent.ConnectionBoundary) }
        _safetyNotice.value = SafetyNoticeState()
        if (_sessionState.value.route == AppRoute.CONFIRM ||
            _sessionState.value.route == AppRoute.CONTROL
        ) {
            navigateRoute(AppRoute.HOME)
        }
        bump()
    }

    // ==================== 开发者/虚拟机器人/端点 ====================

    private fun recomputeDeveloperUiState() {
        val connectedHost = if (platform.isConnected()) platform.serverHost() else null
        val debug = _debugStates.value
        _developerUiState.value = VirtualRobotPresentation.developerState(
            developerModeEnabled = developerController.enabled,
            showVirtualDebug = developerController.showVirtualDebug,
            profiles = virtualRobots.all(),
            isPaired = ::isVirtualPaired,
            connectedHost = connectedHost,
            debugState = { id -> debug[id] ?: virtualRobots.debug(id) }
        )
        bump()
    }

    private fun syncDiscoveryCandidates() {
        val transition = com.gamepad.controller.domain.model.DeviceDiscoveryReducer.reduce(
            _discoveryState.value,
            DiscoveryEvent.VirtualCandidatesChanged(currentVirtualCandidates())
        )
        _discoveryState.value = transition.state
        bump()
    }

    fun syncCandidates() {
        syncDiscoveryCandidates()
    }

    fun onAboutVersionTap() {
        val feedback = developerController.onAboutVersionTap()
        feedback.toast?.let { showToast(it, feedback.warning) }
    }

    fun onAboutVersionLeft() {
        developerController.onAboutVersionLeft()
    }

    fun setDeveloperModeEnabled(enabled: Boolean) {
        developerController.setEnabled(enabled)
        applyDeveloperModeChanged(developerController.enabled)
    }

    private fun applyDeveloperModeChanged(enabled: Boolean) {
        if (lastHandledDeveloperEnabled == enabled) return
        lastHandledDeveloperEnabled = enabled
        handleDeveloperModeChanged(enabled)
    }

    fun setShowVirtualDebug(enabled: Boolean) {
        developerController.setShowVirtualDebug(enabled)
    }

    fun addVirtualRobot(name: String): Boolean {
        return try {
            val profile = virtualRobots.add(name.trim())
            showToast("已添加 ${VirtualTargets.displayName(profile.name)}")
            refreshBindings()
            return true
        } catch (e: IllegalArgumentException) {
            showToast(e.message ?: "名称无效", warning = true)
            false
        }
    }

    fun renameVirtualRobot(id: String, name: String): Boolean {
        return try {
            val profile = virtualRobots.rename(id, name) ?: run {
                showToast("虚拟机器人不存在", warning = true)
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
            platform.onVirtualRobotRenamed(profile)
            true
        } catch (e: IllegalArgumentException) {
            showToast(e.message ?: "名称无效", warning = true)
            false
        }
    }

    fun removeVirtualRobot(id: String) {
        val profile = virtualRobots.get(id) ?: return
        val host = VirtualTargets.host(id)
        if (platform.serverHost() == host || platform.activeConnectionHost() == host) {
            disconnectCurrent()
        }
        bindingStore.loadAll()
            .filter { it.virtualId == id || it.host == host }
            .forEach { binding -> bindingStore.remove(RobotBindingStore.bindingKey(binding)) }
        virtualRobots.remove(id)
        if (platform.serverHost() == host) switchEndpointsOffVirtual()
        refreshBindings()
        recomputeDeveloperUiState()
        syncDiscoveryCandidates()
        showToast("已删除 ${VirtualTargets.displayName(profile.name)}")
    }

    fun clearVirtualRobots() {
        val removed = virtualRobots.all()
        if (removed.isEmpty()) return
        val hosts = removed.map { VirtualTargets.host(it.id) }.toSet()
        val connected = platform.activeConnectionHost()
        val serverHost = platform.serverHost()
        if (serverHost in hosts || (connected != null && connected in hosts)) disconnectCurrent()
        bindingStore.removeVirtualBindings()
        virtualRobots.clear()
        if (VirtualTargets.isVirtualHost(serverHost) || serverHost in hosts) {
            switchEndpointsOffVirtual()
        }
        refreshBindings()
        recomputeDeveloperUiState()
        syncDiscoveryCandidates()
        showToast("已清除全部虚拟机器人")
    }

    fun refreshVirtualPrompt(id: String) {
        val profile = virtualRobots.refreshPrompt(id) ?: run {
            showToast("虚拟机器人不存在", warning = true)
            return
        }
        showToast(
            if (profile.pairingMethod == "code") "已刷新虚拟配对码"
            else "已刷新虚拟灯色序列"
        )
        recomputeDeveloperUiState()
    }

    private fun switchEndpointsOffVirtual() {
        val real = allBindingsCache.firstOrNull { it.virtualId.isBlank() }
        if (real != null) {
            val selected = pairingUseCase.selectBinding(RobotBindingStore.bindingKey(real)) ?: real
            platform.applyEndpointConfig(selected.host, selected.port, clearError = true)
        } else {
            platform.applyEndpointConfig(null, null, clearError = true)
        }
        platform.onEndpointChanged(platform.serverHost(), platform.serverPort())
        platform.onEndpointsSwitchedOffVirtual()
        refreshBindings()
    }

    private fun handleDeveloperModeChanged(enabled: Boolean) {
        if (!enabled) {
            developerController.resetGesture()
            val host = platform.serverHost()
            val connectedHost = platform.activeConnectionHost()
            val shouldResetEndpoints =
                (VirtualTargets.isVirtualHost(host) && platform.switchEndpointsOffVirtualWhenDisconnected()) ||
                    (connectedHost != null && VirtualTargets.isVirtualHost(connectedHost))
            if (shouldResetEndpoints) {
                disconnectCurrent()
                switchEndpointsOffVirtual()
            }
        }
        refreshBindings()
        recomputeDeveloperUiState()
        syncDiscoveryCandidates()
        bump()
    }

    fun startVirtualPairing(id: String) {
        startVirtualPairingInternal(id, fromDiscovery = false)
    }

    private fun startVirtualPairingInternal(id: String, fromDiscovery: Boolean): Boolean {
        val profile = virtualRobots.get(id) ?: run {
            showToast("虚拟机器人不存在", warning = true)
            return false
        }
        if (platform.isConnectBusy()) {
            showToast("请先结束控制并断开当前机器人", warning = true)
            return false
        }
        if (pairingPage.value.isFlowVisible) return false
        val host = VirtualTargets.host(id)
        val port = VirtualTargets.DEFAULT_PORT
        pairingReturnHost = platform.serverHost()
        pairingReturnPort = platform.serverPort()
        virtualPairingActive = true
        virtualPairingFromDiscovery = fromDiscovery
        platform.applyEndpointConfig(host, port, clearError = false)
        val target = PairingTarget(
            displayName = VirtualTargets.displayName(profile.name),
            host = host,
            port = port,
            virtual = true
        )
        pairingPageController.startVirtualPairing(target, profile.pairingMethod)
        return true
    }

    private fun restoreVirtualPairingEndpoints() {
        val host = pairingReturnHost
        val port = pairingReturnPort
        pairingReturnHost = null
        pairingReturnPort = null
        if (host != null) {
            platform.applyEndpointConfig(host, port, clearError = true)
        }
        refreshBindings()
    }

    private fun finishVirtualPairingReturn() {
        virtualPairingActive = false
        virtualPairingFromDiscovery = false
        restoreVirtualPairingEndpoints()
        val base = if (_sessionState.value.route == AppRoute.SETTINGS) {
            _sessionState.value
        } else {
            AppSessionReducer.reduce(_sessionState.value, AppSessionEvent.OpenRoute(AppRoute.SETTINGS), null)
        }
        _sessionState.value = AppSessionReducer.reduce(
            base,
            AppSessionEvent.SettingsTabChanged(SettingsGroup.DEVELOPER.storageKey),
            null
        )
        recomputeDeveloperUiState()
        bump()
    }

    private fun finishVirtualPairingReturnToDiscovery() {
        virtualPairingActive = false
        virtualPairingFromDiscovery = false
        restoreVirtualPairingEndpoints()
        restoreDiscoveryList()
        recomputeDeveloperUiState()
        bump()
    }

    // ==================== 我的设备/信任设备 ====================

    fun refreshBindings(markBinding: RobotBindingStore.Binding? = null) {
        reloadBindingCache()
        val visible = loadVisibleBindings()
        _bindings.value = visible
        val host = platform.serverHost()
        val port = platform.serverPort()
        _robotBinding.value = markBinding
            ?: visible.firstOrNull { it.host == host && it.port == port }
            ?: activeVisibleBinding()
        recomputeDeveloperUiState()
        syncDiscoveryCandidates()
        platform.onBindingRefresh()
        bump()
    }

    private fun currentDeviceSafetySnapshot(): DeviceSafetySnapshot {
        val connected = platform.isConnected()
        val body = platform.bodyStatus()
        val stop = controlController.stopFeedback.value
        val control = controlController.state.value
        return DeviceSafetySnapshot(
            connected = connected,
            disconnectedInSession = _confirmState.value.inSession && !connected,
            stateUnknown = control.stateUnknown,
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
                if (!openConfirmCurrentDevice() && platform.openConfirmFallbackNavigatesToConfirm()) {
                    navigateRoute(AppRoute.CONFIRM)
                }
            }
            MyDevicesPrimaryAction.ENTER_CONTROL -> enterControlSession(cinematic = true)
            MyDevicesPrimaryAction.RETURN_CONTROL -> {
                if (!platform.isConnected() && _confirmState.value.inSession) {
                    navigateRoute(AppRoute.CONTROL)
                } else {
                    enterControlSession(cinematic = false)
                }
            }
        }
    }

    fun onMyDevicesRequestDisconnect() {
        val snapshot = currentDeviceSafetySnapshot()
        val decision = MyDevicesPolicy.disconnectDecision(snapshot)
        MyDevicesHapticPolicy.eventFor(decision)?.let {
            platform.onMyDevicesDecisionHaptic(it)
        }
        _myDevicesDialog.value = MyDevicesPolicy.dialogForDisconnect(decision, snapshot.bodyLabel)
        bump()
    }

    fun onMyDevicesConnectBinding(ref: String) {
        val binding = findBindingByKey(ref)
        if (binding == null) {
            refreshBindings()
            showToast("未找到已配对机器人记录", warning = true)
            return
        }
        val connected = platform.isConnected()
        val bindingKey = RobotBindingStore.bindingKey(binding)
        if (connected && (connectedBinding()?.let { RobotBindingStore.bindingKey(it) } == bindingKey ||
                currentBindingKey() == bindingKey)
        ) {
            openConfirmCurrentDevice()
            return
        }
        val snapshot = currentDeviceSafetySnapshot()
        val decision = MyDevicesPolicy.switchDecision(snapshot)
        if (decision == DeviceSwitchDecision.CONNECT) {
            connectBindingNow(binding)
            return
        }
        MyDevicesHapticPolicy.eventFor(decision)?.let {
            platform.onMyDevicesDecisionHaptic(it)
        }
        val targetName = MyDevicesPolicy.recordFromBinding(binding).displayName
        val currentName = if (connected) {
            MyDevicesPolicy.currentRecord(
                summary = deriveModels().deviceSummary,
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
        bump()
    }

    fun onMyDevicesDialogPrimary() {
        val dialog = _myDevicesDialog.value ?: return
        _myDevicesDialog.value = null
        bump()
        when (dialog.primaryAction) {
            MyDevicesDialogAction.DISMISS -> Unit
            MyDevicesDialogAction.CONFIRM_SWITCH -> {
                val binding = dialog.targetKey?.let(::findBindingByKey)
                if (binding != null) {
                    disconnectCurrent()
                    connectBindingNow(binding)
                } else {
                    showToast("未找到已配对机器人记录", warning = true)
                }
            }
            MyDevicesDialogAction.CONFIRM_DISCONNECT -> {
                disconnectCurrent()
                navigateRoute(AppRoute.HOME)
            }
            MyDevicesDialogAction.OPEN_CONTROL -> openControlAfterDeviceGuard()
            MyDevicesDialogAction.PROMPT_EXIT_CONTROL -> {
                _myDevicesDialog.value = MyDevicesPolicy.exitControlConfirmDialog()
                bump()
            }
            MyDevicesDialogAction.CONFIRM_EXIT_CONTROL -> {
                controlController.onControlWorkspaceExitAfterDisconnect()
            }
        }
    }

    fun onMyDevicesDialogSecondary() {
        val dialog = _myDevicesDialog.value ?: return
        _myDevicesDialog.value = null
        bump()
        if (dialog.secondaryAction == MyDevicesDialogAction.OPEN_CONTROL) {
            openControlAfterDeviceGuard()
        }
    }

    fun dismissMyDevicesDialog() {
        _myDevicesDialog.value = null
        bump()
    }

    private fun openControlAfterDeviceGuard() {
        if (!platform.isConnected()) return
        if (_confirmState.value.inSession) {
            enterControlSession(cinematic = false)
        } else if (!openConfirmCurrentDevice()) {
            navigateRoute(AppRoute.CONFIRM)
        }
    }

    private fun connectBindingNow(binding: RobotBindingStore.Binding) {
        val key = RobotBindingStore.bindingKey(binding)
        val selected = pairingUseCase.selectBinding(key) ?: run {
            showToast("未找到已配对机器人记录", warning = true)
            return
        }
        val host = selected.host.ifBlank {
            selected.virtualId.takeIf { it.isNotBlank() }?.let(VirtualTargets::host).orEmpty()
        }
        val port = selected.port
        if (_sessionState.value.route != AppRoute.HOME) {
            navigateRoute(AppRoute.HOME)
        }
        val profile = _profiles.value.firstOrNull { it.id == VirtualTargets.idFromHost(host) }
        val name = profile?.let { VirtualTargets.displayName(it.name) }
            ?: selected.hostname.takeIf { it.isNotBlank() }
            ?: "机器人"
        val result = startNewConnection(host, port)
        if (result == ConnectionStartResult.CONNECTED) {
            platform.onBindingConnectCompleted(name)
        }
    }

    fun refreshTrustDevices(targetKey: String? = null) {
        if (_myDevicesTrust.value.busyAppKeyId != null) return
        val activeKey = activeVisibleBinding()?.let { RobotBindingStore.bindingKey(it) }
        val key = targetKey?.takeIf { it.isNotBlank() }
            ?: trustTargetKey
            ?: currentBindingKey()
            ?: activeKey
            ?: _bindings.value.firstOrNull()?.let { RobotBindingStore.bindingKey(it) }
        if (key == null) {
            _myDevicesTrust.value = TrustedDevicesState()
            bump()
            return
        }
        val binding = findBindingByKey(key)
        if (binding == null) {
            _myDevicesTrust.value = TrustedDevicesState(targetKey = key)
            bump()
            return
        }
        trustTargetKey = key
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
        bump()
        trustLoadJob = scope.launch {
            try {
                val apps = platform.listTrustedApps(binding)
                if (trustTargetKey != key) return@launch
                val mapped = platform.applyTrustOverlay(key, apps)
                _myDevicesTrust.value = MyDevicesPolicy.trustFromApps(
                    apps = mapped,
                    ownAppKeyId = platform.trustAppKeyId(),
                    targetKey = key,
                    targetName = targetName
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (trustTargetKey != key) return@launch
                _myDevicesTrust.value = _myDevicesTrust.value.copy(
                    loading = false,
                    loaded = false,
                    message = null,
                    error = "读取已配对设备失败: ${e.message ?: "未知错误"}"
                )
            }
            bump()
        }
    }

    fun revokeTrustedDevice(appKeyId: String, targetKey: String? = null) {
        if (appKeyId.isBlank() || _myDevicesTrust.value.busyAppKeyId != null) return
        val key = targetKey?.takeIf { it.isNotBlank() } ?: trustTargetKey ?: return
        val binding = findBindingByKey(key) ?: return
        val before = _myDevicesTrust.value
        val targetName = before.targetName ?: MyDevicesPolicy.recordFromBinding(binding).displayName
        trustTargetKey = key
        _myDevicesTrust.value = before.copy(
            targetKey = key,
            targetName = targetName,
            busyAppKeyId = appKeyId,
            error = null,
            items = before.items.map { it.copy(canDelete = false) }
        )
        bump()
        trustRevokeJob?.cancel()
        trustRevokeJob = scope.launch {
            val ownKey = platform.trustAppKeyId()
            try {
                platform.revokeTrustedApp(appKeyId, binding)
                platform.recordTrustRevoked(key, appKeyId)
                showToast(
                    if (appKeyId == ownKey) {
                        "已删除/吊销当前设备密钥 $appKeyId；后续认证将被拒绝"
                    } else {
                        "已删除/吊销设备 $appKeyId"
                    }
                )
                val apps = runCatching { platform.listTrustedApps(binding) }.getOrNull()
                if (apps != null && trustTargetKey == key) {
                    val mapped = platform.applyTrustOverlay(key, apps)
                    _myDevicesTrust.value = MyDevicesPolicy.trustFromApps(
                        apps = mapped,
                        ownAppKeyId = ownKey,
                        targetKey = key,
                        targetName = targetName
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = "删除设备失败: ${e.message ?: "未知错误"}"
                showToast(message, warning = true)
                val apps = runCatching { platform.listTrustedApps(binding) }.getOrNull()
                if (trustTargetKey == key) {
                    _myDevicesTrust.value = if (apps != null) {
                        val mapped = platform.applyTrustOverlay(key, apps)
                        MyDevicesPolicy.trustFromApps(
                            apps = mapped,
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
            bump()
        }
    }

    // ==================== 发现/配对 ====================

    fun prepareDiscovery() {
        discoveryScanJob?.cancel()
        discoveryScanJob = null
        lastDiscoverySnapshot = null
        lastConnectedSsid = ""
        applyDiscovery(
            DiscoveryEvent.Reset(
                apSupported = platform.apSupported(),
                virtualRobots = currentVirtualCandidates()
            )
        )
    }

    fun leaveDiscovery() {
        discoveryScanJob?.cancel()
        discoveryScanJob = null
        apConnectJob?.cancel()
        apConnectJob = null
        pairingEntryJob?.cancel()
        pairingEntryJob = null
        cancelPairingOnLeave()
        platform.onDiscoveryLeft()
        val supported = _discoveryState.value.apSupported
        _discoveryState.value = DiscoveryUiState(apSupported = supported)
        bump()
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
        discoveryScanJob = scope.launch {
            val outcome = platform.scanNetworks()
            when (outcome) {
                is SessionScanOutcome.Scanned -> {
                    applyDiscovery(
                        DiscoveryEvent.ScanFinished(
                            networks = outcome.networks,
                            savedSsids = outcome.savedSsids
                        )
                    )
                }
                is SessionScanOutcome.Failed -> {
                    platform.onHaptic(HapticsEvent.FAIL_OR_BLOCK)
                    applyDiscovery(
                        DiscoveryEvent.ScanFailed(outcome.reason, outcome.detail)
                    )
                }
            }
        }
    }

    fun requestScan() = startDiscoveryScan()

    fun ensureDiscoveryScan() {
        if (_sessionState.value.route == AppRoute.DISCOVER &&
            !pairingPage.value.isFlowVisible &&
            _discoveryState.value.scanPhase == DiscoveryScanPhase.IDLE
        ) {
            startDiscoveryScan()
        }
    }

    fun onDiscoveryPermissionDenied() {
        discoveryScanJob?.cancel()
        discoveryScanJob = null
        platform.onHaptic(HapticsEvent.FAIL_OR_BLOCK)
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

    fun onDiscoverLinkSelect(link: com.gamepad.controller.domain.model.DiscoveryLink) {
        applyDiscovery(DiscoveryEvent.SelectLink(link))
    }

    fun onDiscoverConnect(ssid: String) {
        val saved = platform.savedApPassword(ssid)
        applyDiscovery(
            DiscoveryEvent.ConnectClick(
                ssid = ssid,
                savedPassword = saved,
                robotConnected = platform.isConnected()
            )
        )
    }

    fun onDiscoverRetry() {
        val ssid = _discoveryState.value.connectErrorSsid
            ?: _discoveryState.value.expandedSsid
            ?: return
        val saved = platform.savedApPassword(ssid)
        applyDiscovery(
            DiscoveryEvent.RetryConnect(
                savedPassword = saved,
                robotConnected = platform.isConnected()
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

    fun applyDiscovery(event: DiscoveryEvent) {
        val transition = com.gamepad.controller.domain.model.DeviceDiscoveryReducer.reduce(
            _discoveryState.value,
            event
        )
        _discoveryState.value = transition.state
        bump()
        transition.effects.forEach { handleDiscoveryEffect(it) }
    }

    private fun handleDiscoveryEffect(effect: DiscoveryEffect) {
        when (effect) {
            is DiscoveryEffect.LaunchApConnect -> startApConnect(effect)
            is DiscoveryEffect.PersistPassword -> platform.rememberApPassword(effect.ssid, effect.password)
            is DiscoveryEffect.ForgetPassword -> platform.forgetApPassword(effect.ssid)
            is DiscoveryEffect.LaunchVirtualPairing ->
                startVirtualPairingInternal(effect.robotId, fromDiscovery = true)
            is DiscoveryEffect.LaunchVirtualConnect -> connectPairedVirtual(effect.robotId)
            DiscoveryEffect.FocusPassword -> Unit
            DiscoveryEffect.ProceedAfterLinkEstablished -> platform.onLinkEstablished(lastConnectedSsid)
        }
    }

    private fun startApConnect(effect: DiscoveryEffect.LaunchApConnect) {
        lastConnectedSsid = effect.ssid
        apConnectJob?.cancel()
        apConnectJob = scope.launch {
            val outcome = platform.connectAccessPoint(
                effect.ssid,
                effect.password.ifBlank { null }
            )
            val before = _discoveryState.value
            if (outcome is WifiConnectOutcome.Connected) {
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
            val transition = com.gamepad.controller.domain.model.DeviceDiscoveryReducer.reduce(
                _discoveryState.value,
                DiscoveryEvent.ApConnectResult(effect.ssid, outcome)
            )
            _discoveryState.value = transition.state
            if (outcome !is WifiConnectOutcome.Connected &&
                (transition.state.passwordError != null || transition.state.connectError != null)
            ) {
                platform.onHaptic(HapticsEvent.FAIL_OR_BLOCK)
            }
            bump()
            transition.effects.forEach { handleDiscoveryEffect(it) }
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
            bump()
        } else if (_discoveryState.value.devices.isEmpty()) {
            startDiscoveryScan()
        }
    }

    fun onDiscoveryBack(homeUi: HomeUiModel? = null) {
        handleBack(homeUi ?: deriveModels().homeUi)
    }

    fun connectPairedVirtual(robotId: String): Boolean {
        val profile = virtualRobots.get(robotId) ?: run {
            showToast("虚拟机器人不存在", warning = true)
            return false
        }
        if (platform.isConnectBusy()) {
            showToast("请先结束控制并断开当前机器人", warning = true)
            return false
        }
        if (pairingPage.value.isFlowVisible) return false
        val host = VirtualTargets.host(robotId)
        val port = VirtualTargets.DEFAULT_PORT
        val binding = bindingStore.loadAll().firstOrNull {
            it.virtualId == robotId || it.host == host
        } ?: return startVirtualPairingInternal(robotId, fromDiscovery = true)
        val selected = pairingUseCase.activateBinding(binding, host, port) ?: run {
            showToast("未找到已配对机器人记录", warning = true)
            return false
        }
        bindingStore.markUsed(RobotBindingStore.bindingKey(selected), clock.nowMs())
        pairingPageController.clearPage()
        if (_sessionState.value.route != AppRoute.HOME) navigateRoute(AppRoute.HOME)
        val displayName = VirtualTargets.displayName(profile.name)
        val target = PairingTarget(displayName, host, port, virtual = true)
        platform.onTrustedConnectArmed(target)
        val result = startNewConnection(host, port)
        if (result == ConnectionStartResult.CONNECTED) {
            platform.onPairedVirtualConnectCompleted(displayName)
        }
        return true
    }

    private fun completePairingConnect(target: PairingTarget, outcome: PairingUseCase.Outcome) {
        virtualPairingActive = false
        virtualPairingFromDiscovery = false
        pairingReturnHost = null
        pairingReturnPort = null
        val binding = bindingStore.find(outcome.serial) ?: bindingStore.find(target.host)
        if (binding != null) {
            pairingUseCase.activateBinding(binding, target.host, target.port)
        }
        platform.onTrustedConnectArmed(target)
        platform.applyEndpointConfig(target.host, target.port, clearError = true)
        refreshBindings()
        if (_sessionState.value.route != AppRoute.HOME) navigateRoute(AppRoute.HOME)
        val result = startNewConnection(target.host, target.port)
        if (result == ConnectionStartResult.CONNECTED) {
            platform.onPairingConnected(target, outcome)
        }
    }

    private fun handlePairingReturned(
        target: PairingTarget?,
        wasActive: Boolean,
        message: String
    ) {
        val virtualTarget = target?.virtual == true || virtualPairingActive
        pairingEntryJob?.cancel()
        pairingEntryJob = null
        platform.cancelPairingEntry()
        if (virtualTarget) {
            if (virtualPairingFromDiscovery) {
                finishVirtualPairingReturnToDiscovery()
            } else {
                finishVirtualPairingReturn()
            }
            platform.onVirtualPairingReturned(wasActive, message)
        } else {
            restoreDiscoveryList()
            if (wasActive && message.isNotBlank()) showPairingNotice(message)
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
    fun onPairingReturnToList() = pairingPageController.returnToList()
    fun onPairingModalAction(action: PairingModalAction) =
        pairingPageController.onModalAction(action)

    private fun handlePairingBack(): Boolean {
        val page = pairingPage.value
        return when (page.mode) {
            PairingPageMode.IDLE -> false
            PairingPageMode.CHECKING -> {
                pairingEntryJob?.cancel()
                pairingEntryJob = null
                platform.cancelPairingEntry()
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
        bump()
        pairingNoticeJob = scope.launch {
            delay(4_000L)
            if (_pairingNotice.value == message) {
                _pairingNotice.value = null
                bump()
            }
        }
    }

    fun dismissPairingNotice() {
        pairingNoticeJob?.cancel()
        pairingNoticeJob = null
        _pairingNotice.value = null
        bump()
    }

    // 供 Android 平台专有真实 AP 配对流程调用的公共步骤。
    fun showPairingChecking(target: PairingTarget) {
        pairingPageController.showChecking(target)
    }

    fun showPairingOccupied(
        target: PairingTarget,
        colorSupported: Boolean,
        occupied: com.gamepad.controller.domain.model.PairingOccupiedInfo?
    ) {
        pairingPageController.showOccupied(target, colorSupported, occupied)
    }

    fun clearPairingPage() {
        pairingPageController.clearPage()
    }

    fun launchInitialPairing(target: PairingTarget, colorSupported: Boolean, notice: String?) {
        pairingPageController.launchInitial(target, colorSupported, notice)
    }

    fun applyEndpointFromPlatform(host: String?, port: Int?, clearError: Boolean = true) {
        platform.applyEndpointConfig(host, port, clearError)
        platform.onEndpointChanged(host, port)
    }

    fun refreshBindingsFromPlatform() {
        refreshBindings()
    }

    fun clearPairingNoticeFromPlatform() {
        dismissPairingNotice()
    }

    fun onTrustedConnectOccupied(target: PairingTarget) {
        pairingNoticeJob?.cancel()
        pairingNoticeJob = null
        _pairingNotice.value = null
        showPairingOccupied(
            target = target,
            colorSupported = true,
            occupied = PairingEntryPolicy.occupiedInfo("CONTROL_BUSY", target.displayName)
                ?: com.gamepad.controller.domain.model.PairingOccupiedInfo(
                    target.displayName,
                    PairingEntryPolicy.OCCUPIED_CONTROLLING
                )
        )
        navigateRoute(AppRoute.DISCOVER)
    }
}
