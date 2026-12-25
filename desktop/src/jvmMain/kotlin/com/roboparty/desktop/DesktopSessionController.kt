// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.roboparty.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.gamepad.controller.command.CommandReply
import com.gamepad.controller.command.UiNavigationSnapshot
import com.gamepad.controller.data.auth.RobotBindingStore
import com.gamepad.controller.data.auth.UseCasePairingBackend
import com.gamepad.controller.data.model.enums.ConnectionStatus
import com.gamepad.controller.data.virtual.VirtualRobotDebugState
import com.gamepad.controller.data.virtual.VirtualRobotProfile
import com.gamepad.controller.data.virtual.VirtualRobotTelemetry
import com.gamepad.controller.data.virtual.VirtualTargets
import com.gamepad.controller.domain.model.AppOverlay
import com.gamepad.controller.domain.model.AppRoute
import com.gamepad.controller.domain.model.AppSessionEvent
import com.gamepad.controller.domain.model.AppSessionReducer
import com.gamepad.controller.domain.model.AppSessionState
import com.gamepad.controller.domain.model.ConfirmFlowEvent
import com.gamepad.controller.domain.model.ConfirmFlowReducer
import com.gamepad.controller.domain.model.ConfirmFlowState
import com.gamepad.controller.domain.model.ConfirmPageMode
import com.gamepad.controller.domain.model.ConfirmSessionFlowPolicy
import com.gamepad.controller.domain.model.DeviceDetailModel
import com.gamepad.controller.domain.model.DeviceDetailModelFactory
import com.gamepad.controller.domain.model.DeviceDisconnectDecision
import com.gamepad.controller.domain.model.DeviceInfoInput
import com.gamepad.controller.domain.model.DeviceSafetySnapshot
import com.gamepad.controller.domain.model.DeviceSummary
import com.gamepad.controller.domain.model.DeviceSummaryFactory
import com.gamepad.controller.domain.model.DeviceSwitchDecision
import com.gamepad.controller.domain.model.DiscoveryEffect
import com.gamepad.controller.domain.model.DiscoveryEvent
import com.gamepad.controller.domain.model.DiscoveryScanPhase
import com.gamepad.controller.domain.model.DiscoveryUiState
import com.gamepad.controller.domain.model.GlobalStatusInput
import com.gamepad.controller.domain.model.GamepadHardwarePolicy
import com.gamepad.controller.domain.model.GlobalStatusPolicy
import com.gamepad.controller.domain.model.GlobalStatusUi
import com.gamepad.controller.domain.model.HomeConfirmStatus
import com.gamepad.controller.domain.model.HomeCtaAction
import com.gamepad.controller.domain.model.HomeFocusKey
import com.gamepad.controller.domain.model.HomeInput
import com.gamepad.controller.domain.model.HomeUiModel
import com.gamepad.controller.domain.model.HomeUiModelFactory
import com.gamepad.controller.domain.model.LeaseState
import com.gamepad.controller.domain.model.MyDevicesDialogAction
import com.gamepad.controller.domain.model.MyDevicesDialogState
import com.gamepad.controller.domain.model.MyDevicesPolicy
import com.gamepad.controller.domain.model.MyDevicesPrimaryAction
import com.gamepad.controller.domain.model.MyDevicesPrimaryActionUi
import com.gamepad.controller.domain.model.MyDevicesState
import com.gamepad.controller.domain.model.PairingPageMode
import com.gamepad.controller.domain.model.PairingTarget
import com.gamepad.controller.domain.model.RawInput
import com.gamepad.controller.domain.model.RobotBodyState
import com.gamepad.controller.domain.model.RobotBodyStatusUi
import com.gamepad.controller.domain.model.SafetyCancelDecision
import com.gamepad.controller.domain.model.SafetyCancelInput
import com.gamepad.controller.domain.model.SafetyFocusAction
import com.gamepad.controller.domain.model.SafetyNoticeCopy
import com.gamepad.controller.domain.model.SafetyNoticeEvent
import com.gamepad.controller.domain.model.SafetyNoticePolicy
import com.gamepad.controller.domain.model.SafetyNoticeReducer
import com.gamepad.controller.domain.model.SafetyNoticeState
import com.gamepad.controller.domain.model.SAFETY_NOTICE_VERSION
import com.gamepad.controller.domain.model.SessionDirection
import com.gamepad.controller.domain.model.SettingsCenterPolicy
import com.gamepad.controller.domain.model.SettingsGroup
import com.gamepad.controller.domain.model.SpeedSyncState
import com.gamepad.controller.domain.model.SpeedUiAvailability
import com.gamepad.controller.domain.model.TerminalType
import com.gamepad.controller.domain.model.ControlGlobalStatusFactory
import com.gamepad.controller.domain.model.ControlWorkspacePolicy
import com.gamepad.controller.domain.model.RobotBodyStateMapper
import com.gamepad.controller.domain.model.RobotControlState
import com.gamepad.controller.domain.model.StopFeedbackState
import com.gamepad.controller.presentation.RobotControlController
import com.gamepad.controller.domain.model.TrustedDevicesState
import com.gamepad.controller.domain.model.VirtualRobotPresentation
import com.gamepad.controller.presentation.components.AppShellActions
import com.gamepad.controller.presentation.pairing.PairingPageController
import com.gamepad.controller.presentation.pairing.PairingPageState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch

/**
 * 桌面单窗口会话：每个窗口独立维护路由、连接（虚拟机器人模拟）、确认/安全须知、
 * 设置/开发者状态、我的设备/信任列表与发现/配对状态；与 Android 共用共享模型和 UI。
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

    var sessionState by mutableStateOf(AppSessionState())
        private set
    var connectionStatus by mutableStateOf(ConnectionStatus.DISCONNECTED)
        private set
    var connectedHost by mutableStateOf<String?>(null)
        private set
    var confirmState by mutableStateOf(ConfirmFlowState())
        internal set
    var safetyNotice by mutableStateOf(SafetyNoticeState())
        internal set
    var myDevicesDialog by mutableStateOf<MyDevicesDialogState?>(null)
        private set
    var myDevicesTrust by mutableStateOf(TrustedDevicesState())
        private set
    private var trustTargetKey: String? = null
    private var trustLoadJob: Job? = null
    private var trustRevokeJob: Job? = null

    var bindingRevision by mutableStateOf(0)
        private set
    var profiles by mutableStateOf(session.virtualRobots.all())
        private set
    var debugStates by mutableStateOf(session.virtualRobots.debugStates.value)
        private set
    var developerEnabled by mutableStateOf(session.developerController.enabled)
        private set
    var developerShowVirtualDebug by mutableStateOf(session.developerController.showVirtualDebug)
        private set
    var pairingPage by mutableStateOf(PairingPageState())
        private set
    var discoveryState by mutableStateOf(DiscoveryUiState())
        private set
    var hapticsOn by mutableStateOf(session.hapticsSettingStore.enabled)
        private set
    var controlIntroToken by mutableStateOf(0)
        private set
    var toastMessage by mutableStateOf<String?>(null)
        private set
    var toastWarning by mutableStateOf(false)
        private set
    var controlState by mutableStateOf(RobotControlState())
        private set
    var stopFeedbackState by mutableStateOf(StopFeedbackState())
        private set
    var virtualTelemetry by mutableStateOf(VirtualRobotTelemetry())
        private set

    val controlController: RobotControlController by lazy {
        RobotControlController(
            channel = session.virtualChannel,
            scope = scope,
            clock = session.clock,
            confirmState = { confirmState },
            updateConfirmState = { confirmState = it },
            onOpenRoute = { route -> navigateRoute(route) },
            isControlRoute = { sessionState.route == AppRoute.CONTROL },
            safetyModalVisible = { safetyNotice.visible },
            inSession = { confirmState.inSession },
            skillBusy = { false },
            onToast = { message, warn -> showToast(message, warn) },
            onHaptic = { event -> hapticsController.trigger(event, hapticsOn) },
            onStateChanged = { state ->
                controlState = state
                connectionStatus = state.connectionStatus
            }
        )
    }

    private var toastJob: Job? = null
    private var discoveryScanJob: Job? = null
    private var pairingReturnHost: String? = null
    private var pairingReturnPort: Int? = null
    private var pairingFromDiscovery = false

    val pairingPageController: PairingPageController = PairingPageController(
        backend = UseCasePairingBackend(session.pairingUseCase),
        coordinator = session.pairingCoordinator,
        scope = scope,
        clock = { session.clock.nowMs() },
        onConnectRequested = { target, outcome -> onPairingConnected(target, outcome) },
        onReturned = { _, wasActive, message -> onPairingReturned(wasActive, message) }
    )

    init {
        scope.launch {
            session.developerController.enabledFlow.collect { developerEnabled = it }
        }
        scope.launch {
            session.developerController.showVirtualDebugFlow.collect { developerShowVirtualDebug = it }
        }
        scope.launch {
            session.virtualRobots.profiles.collect { profiles = it }
        }
        scope.launch {
            session.virtualRobots.debugStates.collect { debugStates = it }
        }
        scope.launch {
            pairingPageController.page.collect { pairingPage = it }
        }
        scope.launch {
            controlController.stopFeedback.collect { stopFeedbackState = it }
        }
        scope.launch {
            session.virtualChannel.telemetry.collect {
                virtualTelemetry = it ?: VirtualRobotTelemetry()
            }
        }
    }

    // ==================== 派生状态 ====================

    val connected: Boolean get() = session.virtualChannel.isConnected.value

    /** 虚拟遥测 SOC（仅在已连接时透出；默认无遥测不伪造）。 */
    val batterySocPercent: Float?
        get() = if (connected) {
            virtualTelemetry.battery?.soc?.takeIf { it.isFinite() && it >= 0f }
        } else {
            null
        }

    private fun visibleBindings(): List<RobotBindingStore.Binding> {
        val revision = bindingRevision
        return session.bindingStore.loadAll().filter {
            developerEnabled || it.virtualId.isBlank()
        }
    }

    private fun activeVisibleBinding(): RobotBindingStore.Binding? {
        val visible = visibleBindings()
        if (visible.isEmpty()) return null
        val activeKey = session.bindingStore.load()?.let { RobotBindingStore.bindingKey(it) }
        return visible.firstOrNull { RobotBindingStore.bindingKey(it) == activeKey } ?: visible.first()
    }

    private fun connectedBinding(): RobotBindingStore.Binding? {
        val host = connectedHost ?: return null
        return session.bindingStore.loadAll().firstOrNull {
            it.host == host || RobotBindingStore.bindingKey(it) == host
        } ?: session.bindingStore.bindingFor(host, session.settings.serverPort ?: RobotBindingStore.DEFAULT_PORT)
    }

    private fun connectedProfile(): VirtualRobotProfile? {
        val host = connectedHost ?: return null
        val id = VirtualTargets.idFromHost(host) ?: return null
        return profiles.firstOrNull { it.id == id }
    }

    private fun currentDisplayName(): String? {
        val profile = connectedProfile()
        if (profile != null) return VirtualTargets.displayName(profile.name)
        return connectedBinding()?.hostname?.takeIf { it.isNotBlank() }
    }

    private fun isVirtualPaired(profile: VirtualRobotProfile): Boolean {
        val host = VirtualTargets.host(profile.id)
        return session.bindingStore.loadAll().any { it.virtualId == profile.id || it.host == host }
    }

    val bodyStatus: RobotBodyStatusUi
        get() {
            if (!connected) {
                return RobotBodyStatusUi(
                    state = RobotBodyState.UNKNOWN,
                    label = "状态未知",
                    description = "尚未收到机器人本体状态"
                )
            }
            return RobotBodyStateMapper.map(session.virtualChannel.skillState.value)
        }

    val deviceSummary: DeviceSummary
        get() {
            val revision = bindingRevision
            val binding = connectedBinding()
            val host = connectedHost ?: session.settings.serverHost.orEmpty()
            val port = binding?.port ?: session.settings.serverPort ?: RobotBindingStore.DEFAULT_PORT
            return DeviceSummaryFactory.from(
                DeviceInfoInput(
                    fullAbout = null,
                    publicAbout = null,
                    identity = null,
                    binding = binding,
                    host = host,
                    port = port,
                    connectionMode = if (connected) "虚拟连接" else "",
                    connected = connected,
                    appVersion = session.appInfo.versionName,
                    body = bodyStatus,
                    batterySocPercent = batterySocPercent
                )
            )
        }

    val deviceDetailModel: DeviceDetailModel
        get() = DeviceDetailModelFactory.from(deviceSummary)

    val myDevicesState: MyDevicesState
        get() {
            val revision = bindingRevision
            val visible = visibleBindings()
            val active = activeVisibleBinding()
            val currentBinding = if (connected || confirmState.inSession) {
                connectedBinding() ?: active
            } else {
                active
            }
            return MyDevicesPolicy.buildState(
                connected = connected,
                currentSummary = if (connected || confirmState.inSession) deviceSummary else null,
                currentBinding = currentBinding,
                bindings = visible,
                disconnectedInSession = false
            )
        }

    val myDevicesPrimary: MyDevicesPrimaryActionUi
        get() = MyDevicesPolicy.currentPrimary(
            connected = connected,
            validationError = confirmState.failure != null ||
                confirmState.mode == ConfirmPageMode.VALIDATION_ERROR,
            inSession = confirmState.inSession,
            confirmedInCurrentConnection = confirmState.confirmedInCurrentConnection,
            disconnectedInSession = false
        )

    val speedAvailability: SpeedUiAvailability
        get() = SpeedUiAvailability(
            connected = connected,
            disconnectedInSession = false,
            validationError = confirmState.failure != null ||
                confirmState.mode == ConfirmPageMode.VALIDATION_ERROR
        )

    val homeUi: HomeUiModel
        get() {
            val revision = bindingRevision
            val status = if (connectionStatus == ConnectionStatus.DISCONNECTED && !connected) {
                ConnectionStatus.DISCONNECTED
            } else {
                connectionStatus
            }
            val confirmStatus = if (connected) {
                when {
                    confirmState.failure != null ||
                        confirmState.mode == ConfirmPageMode.VALIDATION_ERROR ->
                        HomeConfirmStatus.VALIDATION_ERROR
                    confirmState.inSession || confirmState.confirmedInCurrentConnection ->
                        HomeConfirmStatus.CONFIRMED
                    else -> HomeConfirmStatus.NOT_CONFIRMED
                }
            } else {
                null
            }
            val host = connectedHost ?: session.settings.serverHost.orEmpty()
            val port = connectedBinding()?.port ?: session.settings.serverPort ?: RobotBindingStore.DEFAULT_PORT
            val hostPortLabel = SettingsCenterPolicy.formatSpeed(SettingsCenterPolicy.SPEED_DEFAULT_TENTHS) +
                "（${SettingsCenterPolicy.EFFECTIVE_UNSYNCED}）"
            return HomeUiModelFactory.derive(
                HomeInput(
                    connectionStatus = status,
                    serverHost = host,
                    serverPort = port,
                    connectionError = null,
                    robotName = currentDisplayName(),
                    firmwareVersion = connectedBinding()?.firmwareVersion?.takeIf { it.isNotBlank() },
                    connectionMode = if (connected) "虚拟连接" else null,
                    speedLimitLabel = if (connected) hostPortLabel else null,
                    batterySoc = batterySocPercent,
                    bodyStatus = bodyStatus,
                    leaseState = if (connected) controlState.leaseState else LeaseState.IDLE,
                    appBlocked = if (connected) controlState.appBlocked else false,
                    appVersion = session.appInfo.versionName,
                    terminalType = profile.terminal,
                    hasGamepad = desktopInput?.hasGamepad?.value
                        ?: GamepadHardwarePolicy.effectiveHasGamepad(profile.terminal, profile.hasGamepad),
                    detailMode = sessionState.detailMode,
                    confirmStatus = confirmStatus,
                    confirmInSession = confirmState.inSession,
                    historyDevices = myDevicesState.history
                )
            )
        }

    val globalStatus: GlobalStatusUi
        get() {
            val validationError = confirmState.failure != null ||
                confirmState.mode == ConfirmPageMode.VALIDATION_ERROR
            val baseState = controlState
            val state = if (connected) {
                baseState.copy(connectionStatus = ConnectionStatus.CONNECTED)
            } else {
                baseState.copy(connectionStatus = ConnectionStatus.DISCONNECTED)
            }
            return GlobalStatusPolicy.derive(
                ControlGlobalStatusFactory.from(
                    state = state,
                    stopFeedback = stopFeedbackState,
                    inSession = confirmState.inSession,
                    validationError = validationError,
                    batterySocPercent = batterySocPercent,
                    onControl = sessionState.route == AppRoute.CONTROL
                )
            )
        }

    val developerUiState get() = VirtualRobotPresentation.developerState(
        developerModeEnabled = developerEnabled,
        showVirtualDebug = developerShowVirtualDebug,
        profiles = profiles,
        isPaired = ::isVirtualPaired,
        connectedHost = connectedHost?.takeIf { connected },
        debugState = { id -> debugStates[id] ?: VirtualRobotDebugState(robotId = id) }
    )

    val showRobotInfoEntry: Boolean
        get() {
            val revision = bindingRevision
            return connected || connectedBinding() != null || visibleBindings().isNotEmpty()
        }

    val candidates: List<com.gamepad.controller.domain.model.VirtualRobotCandidate>
        get() = VirtualRobotPresentation.candidates(
            developerModeEnabled = developerEnabled,
            profiles = profiles,
            isPaired = ::isVirtualPaired
        )

    fun syncCandidates() {
        val transition = com.gamepad.controller.domain.model.DeviceDiscoveryReducer.reduce(
            discoveryState,
            DiscoveryEvent.VirtualCandidatesChanged(candidates)
        )
        discoveryState = transition.state
    }

    // ==================== 提示 ====================

    fun showToast(message: String, warning: Boolean = false) {
        toastJob?.cancel()
        toastWarning = warning
        toastMessage = message
        toastJob = scope.launch {
            delay(if (warning) 2800L else 2200L)
            if (toastMessage == message) toastMessage = null
        }
    }

    // ==================== 路由/确认/安全须知 ====================

    fun applyInitialPage(page: DesktopPage) {
        val route = when (page) {
            DesktopPage.HOME -> AppRoute.HOME
            DesktopPage.SETTINGS -> AppRoute.SETTINGS
            DesktopPage.DISCOVERY -> AppRoute.DISCOVER
        }
        sessionState = AppSessionReducer.reduce(
            sessionState,
            AppSessionEvent.OpenRoute(route),
            null,
            guideTwoColumns = profile.terminal == TerminalType.TABLET
        )
    }

    override fun dispatchSession(event: AppSessionEvent, home: HomeUiModel) {
        if (event is AppSessionEvent.DropdownItemClick &&
            event.kind == com.gamepad.controller.domain.model.DeviceDropdownKind.HISTORY
        ) {
            sessionState = AppSessionReducer.reduce(
                sessionState,
                AppSessionEvent.CloseOverlay,
                home
            )
            val ref = com.gamepad.controller.domain.model.bindingKeyFromDropdownKey(event.key)
            if (ref != null) onMyDevicesConnectBinding(ref) else showToast("未找到已配对机器人记录", true)
            return
        }
        if (event is AppSessionEvent.DropdownItemClick &&
            event.kind == com.gamepad.controller.domain.model.DeviceDropdownKind.CURRENT &&
            openConfirmCurrentDevice()
        ) {
            return
        }
        val state = sessionState
        if (state.route == AppRoute.HOME && state.overlay == AppOverlay.NONE) {
            val action = when {
                event is AppSessionEvent.CtaClick && event.action == HomeCtaAction.OPEN_CONTROL -> true
                event is AppSessionEvent.Confirm &&
                    state.focus == HomeFocusKey.PRIMARY_CTA &&
                    home?.cta?.action == HomeCtaAction.OPEN_CONTROL -> true
                else -> false
            }
            if (action) {
                enterControlSession(cinematic = true)
                return
            }
        }
        sessionState = AppSessionReducer.reduce(
            state,
            event,
            home,
            guideTwoColumns = profile.terminal == TerminalType.TABLET
        )
    }

    override fun handleBack(home: HomeUiModel) {
        if (myDevicesDialog != null) {
            myDevicesDialog = null
            return
        }
        if (safetyNotice.visible) {
            onSafetyCancel()
            return
        }
        if (pairingPage.isFlowVisible && sessionState.route != AppRoute.DISCOVER) {
            if (handlePairingBack()) return
        }
        if (sessionState.route == AppRoute.DISCOVER) {
            if (handlePairingBack()) return
            dispatchSession(AppSessionEvent.Back, home)
            return
        }
        if (sessionState.route == AppRoute.CONFIRM) {
            onConfirmBack()
            return
        }
        if (sessionState.route == AppRoute.CONTROL) {
            routeHome()
            return
        }
        dispatchSession(AppSessionEvent.Back, home)
    }

    private fun navigateRoute(route: AppRoute) {
        sessionState = AppSessionReducer.reduce(
            sessionState,
            AppSessionEvent.OpenRoute(route),
            homeUi,
            guideTwoColumns = profile.terminal == TerminalType.TABLET
        )
    }

    private fun routeHome() = navigateRoute(AppRoute.HOME)

    fun routeBackHome() = routeHome()

    internal fun openConfirmCurrentDevice(): Boolean {
        if (!connected && confirmState.failure == null) return false
        confirmState = ConfirmFlowReducer.reduce(confirmState, ConfirmFlowEvent.OpenCurrentDevice)
        sessionState = AppSessionReducer.reduce(sessionState, AppSessionEvent.OpenRoute(AppRoute.CONFIRM), homeUi)
        return true
    }

    override fun onConfirmBack() {
        val route = if (confirmState.mode == ConfirmPageMode.CURRENT_DEVICE) {
            AppRoute.CONTROL
        } else {
            AppRoute.HOME
        }
        sessionState = AppSessionReducer.reduce(sessionState, AppSessionEvent.OpenRoute(route), homeUi)
    }

    override fun onConfirmPrimary() {
        when (confirmState.mode) {
            ConfirmPageMode.FIRST_CONFIRM, ConfirmPageMode.SESSION_ENDED -> {
                if (!confirmState.canStartControl) return
                confirmState = ConfirmFlowReducer.reduce(confirmState, ConfirmFlowEvent.StartControl)
                enterControlSession(cinematic = false)
            }
            ConfirmPageMode.CURRENT_DEVICE -> enterControlSession(cinematic = false)
            ConfirmPageMode.VALIDATION_ERROR -> Unit
        }
    }

    override fun onConfirmRetry() {
        if (!confirmState.failure?.recoverable.let { it == true }) return
        if (connected) {
            confirmState = ConfirmFlowReducer.reduce(
                ConfirmFlowState(connected = true),
                ConfirmFlowEvent.ValidationCompleted(
                    connected = true,
                    failure = null,
                    speedSync = SpeedSyncState.Unavailable
                )
            )
        }
    }

    override fun onConfirmDisconnect() {
        disconnectCurrent()
    }

    internal fun currentRobotIdForSafety(): String {
        val summary = deviceSummary
        val binding = connectedBinding()
        val host = connectedHost ?: session.settings.serverHost.orEmpty()
        val port = session.settings.serverPort ?: RobotBindingStore.DEFAULT_PORT
        return listOf(
            summary.serial,
            summary.softwareSn,
            summary.machineId,
            binding?.serial.orEmpty(),
            "$host:$port"
        ).firstOrNull { it.isNotBlank() } ?: "robot"
    }

    internal fun currentRobotNameForSafety(): String {
        val name = deviceSummary.name
        if (name.isNotBlank() && name != DeviceSummaryFactory.UNREPORTED) return name
        return connectedHost?.let { VirtualTargets.idFromHost(it)?.let { id ->
            profiles.firstOrNull { it.id == id }?.let { VirtualTargets.displayName(it.name) }
        } } ?: "机器人"
    }

    private fun enterControlSession(cinematic: Boolean): Boolean {
        if (!connected) {
            showToast("当前设备不可进入控制", true)
            return false
        }
        if (confirmState.failure != null) {
            sessionState = AppSessionReducer.reduce(sessionState, AppSessionEvent.OpenRoute(AppRoute.CONFIRM), homeUi)
            return false
        }
        if (!confirmState.canStartControl) {
            showToast("当前设备不可进入控制", true)
            return false
        }
        if (!confirmState.inSession) {
            confirmState = ConfirmFlowReducer.reduce(confirmState, ConfirmFlowEvent.StartControl)
        }
        sessionState = AppSessionReducer.reduce(sessionState, AppSessionEvent.OpenRoute(AppRoute.CONTROL), homeUi)
        val robotId = currentRobotIdForSafety()
        if (!session.safetyAcknowledgements.hasAcknowledged(robotId, SAFETY_NOTICE_VERSION)) {
            safetyNotice = SafetyNoticeReducer.reduce(
                SafetyNoticeState(),
                SafetyNoticeEvent.Open(robotId, currentRobotNameForSafety())
            )
        } else if (cinematic) {
            controlIntroToken += 1
        }
        return true
    }

    override fun onSafetyToggle(index: Int) {
        safetyNotice = SafetyNoticeReducer.reduce(safetyNotice, SafetyNoticeEvent.Toggle(index))
    }

    override fun onSafetyMoveFocus(direction: SessionDirection) {
        safetyNotice = SafetyNoticeReducer.reduce(safetyNotice, SafetyNoticeEvent.MoveFocus(direction))
    }

    override fun onSafetyActivateFocused() {
        val state = safetyNotice
        if (!state.visible) return
        when (val action = state.focusedAction) {
            is SafetyFocusAction.Item -> onSafetyToggle(action.index)
            SafetyFocusAction.Cancel -> onSafetyCancel()
            SafetyFocusAction.Confirm -> if (state.canConfirm) onSafetyConfirm() else {
                showToast(SafetyNoticeCopy.CONFIRM_DISABLED_TOAST, true)
            }
        }
    }

    override fun onSafetyConfirm() {
        val state = safetyNotice
        if (!state.canConfirm) return
        session.safetyAcknowledgements.acknowledge(state.robotId, SAFETY_NOTICE_VERSION)
        safetyNotice = SafetyNoticeReducer.reduce(state, SafetyNoticeEvent.Confirm)
        controlIntroToken += 1
        showToast(SafetyNoticeCopy.CONFIRMED_TOAST)
    }

    override fun onSafetyCancel() {
        val state = safetyNotice
        if (!state.visible) return
        val decision = SafetyNoticePolicy.cancelDecision(
            SafetyCancelInput(
                connected = connected,
                bodyState = bodyStatus.state,
                busy = false,
                protectFailed = false
            )
        )
        if (decision != SafetyCancelDecision.AllowReturnConfirm) {
            showToast(SafetyNoticePolicy.cancelMessage(decision), true)
            return
        }
        safetyNotice = SafetyNoticeReducer.reduce(state, SafetyNoticeEvent.Cancel(decision))
        confirmState = ConfirmFlowReducer.reduce(confirmState, ConfirmFlowEvent.CancelSafety)
        sessionState = AppSessionReducer.reduce(
            sessionState,
            AppSessionEvent.OpenRoute(AppRoute.CONFIRM),
            homeUi
        )
        showToast(SafetyNoticeCopy.CANCEL_ALLOWED_TOAST)
    }

    // ==================== 虚拟连接/配对 ====================

    private fun syncControlState() {
        controlState = controlController.state.value
        stopFeedbackState = controlController.stopFeedback.value
        connectionStatus = if (session.virtualChannel.isConnected.value) {
            ConnectionStatus.CONNECTED
        } else {
            controlController.state.value.connectionStatus
        }
    }

    private fun markConnected(host: String, bodyState: String = "DISABLED") {
        if (!VirtualTargets.isVirtualHost(host)) {
            connectionStatus = ConnectionStatus.FAILED
            showToast("桌面预览仅支持虚拟机器人连接", true)
            return
        }
        controlController.resetForNewConnection()
        kotlinx.coroutines.runBlocking {
            session.virtualChannel.connect(host, VirtualTargets.DEFAULT_PORT)
        }
        connectedHost = host
        connectionStatus = ConnectionStatus.CONNECTED
        confirmState = ConfirmFlowReducer.reduce(
            ConfirmFlowState(),
            ConfirmFlowEvent.ValidationCompleted(
                connected = true,
                failure = null,
                speedSync = SpeedSyncState.Unavailable
            )
        )
        safetyNotice = SafetyNoticeState()
        bindingRevision += 1
        syncControlState()
    }

    private fun clearConnectionInternal() {
        val host = connectedHost ?: return
        controlController.onManualDisconnect()
        session.virtualChannel.disconnect()
        connectedHost = null
        connectionStatus = ConnectionStatus.DISCONNECTED
        confirmState = ConfirmFlowReducer.reduce(confirmState, ConfirmFlowEvent.ConnectionBoundary)
        safetyNotice = SafetyNoticeState()
        syncControlState()
    }

    private fun disconnectCurrent() {
        clearConnectionInternal()
        bindingRevision += 1
        if (sessionState.route == AppRoute.CONFIRM || sessionState.route == AppRoute.CONTROL) {
            routeHome()
        }
    }

    private fun onPairingConnected(target: PairingTarget, outcome: com.gamepad.controller.data.auth.PairingUseCase.Outcome) {
        val binding = session.bindingStore.find(outcome.serial)
            ?: session.bindingStore.find(target.host)
        if (binding != null) {
            session.pairingUseCase.activateBinding(binding, target.host, target.port)
        }
        pairingReturnHost = null
        pairingReturnPort = null
        pairingFromDiscovery = false
        markConnected(target.host)
        sessionState = AppSessionReducer.reduce(
            sessionState,
            AppSessionEvent.OpenRoute(AppRoute.CONFIRM),
            homeUi
        )
        showToast("已连接 ${target.displayName}（配对成功）")
    }

    private fun onPairingReturned(wasActive: Boolean, message: String) {
        pairingFromDiscovery = false
        restoreEndpointsAfterVirtualPairing()
        bindingRevision += 1
        if (message.isNotBlank()) showToast(message)
        if (wasActive) {
            showToast("已取消配对")
        }
    }

    private fun restoreEndpointsAfterVirtualPairing() {
        session.settings.serverHost = pairingReturnHost
        session.settings.serverPort = pairingReturnPort
        pairingReturnHost = null
        pairingReturnPort = null
    }

    private fun startVirtualPairingInternal(id: String, fromDiscovery: Boolean): Boolean {
        val profile = session.virtualRobots.get(id) ?: run {
            showToast("虚拟机器人不存在", true)
            return false
        }
        if (connected || connectionStatus == ConnectionStatus.CONNECTING) {
            showToast("请先结束控制并断开当前机器人", true)
            return false
        }
        if (pairingPage.isFlowVisible) return false
        val host = VirtualTargets.host(id)
        pairingReturnHost = session.settings.serverHost
        pairingReturnPort = session.settings.serverPort
        pairingFromDiscovery = fromDiscovery
        session.settings.serverHost = host
        session.settings.serverPort = VirtualTargets.DEFAULT_PORT
        val target = PairingTarget(
            displayName = VirtualTargets.displayName(profile.name),
            host = host,
            port = VirtualTargets.DEFAULT_PORT,
            virtual = true
        )
        pairingPageController.startVirtualPairing(target, profile.pairingMethod)
        return true
    }

    override fun startVirtualPairing(id: String) {
        startVirtualPairingInternal(id, fromDiscovery = false)
    }

    private fun connectPairedVirtual(robotId: String): Boolean {
        val profile = session.virtualRobots.get(robotId) ?: run {
            showToast("虚拟机器人不存在", true)
            return false
        }
        if (connected || connectionStatus == ConnectionStatus.CONNECTING) {
            showToast("请先结束控制并断开当前机器人", true)
            return false
        }
        if (pairingPage.isFlowVisible) return false
        val host = VirtualTargets.host(robotId)
        val binding = session.bindingStore.loadAll().firstOrNull {
            it.virtualId == robotId || it.host == host
        } ?: return startVirtualPairingInternal(robotId, fromDiscovery = true)
        val selected = session.pairingUseCase.activateBinding(
            binding,
            host,
            VirtualTargets.DEFAULT_PORT
        ) ?: run {
            showToast("未找到已配对机器人记录", true)
            return false
        }
        session.bindingStore.markUsed(
            RobotBindingStore.bindingKey(selected),
            session.clock.nowMs()
        )
        pairingPageController.clearPage()
        sessionState = AppSessionReducer.reduce(
            sessionState,
            AppSessionEvent.OpenRoute(AppRoute.HOME),
            homeUi
        )
        markConnected(host)
        sessionState = AppSessionReducer.reduce(
            sessionState,
            AppSessionEvent.OpenRoute(AppRoute.CONFIRM),
            homeUi
        )
        showToast("已连接 ${VirtualTargets.displayName(profile.name)}（历史已配对直连）")
        return true
    }

    fun applyDiscovery(event: DiscoveryEvent) {
        val transition = com.gamepad.controller.domain.model.DeviceDiscoveryReducer.reduce(
            discoveryState,
            event
        )
        discoveryState = transition.state
        transition.effects.forEach { effect ->
            when (effect) {
                is DiscoveryEffect.LaunchVirtualPairing ->
                    startVirtualPairingInternal(effect.robotId, fromDiscovery = true)
                is DiscoveryEffect.LaunchVirtualConnect -> {
                    if (!connectPairedVirtual(effect.robotId)) {
                        startVirtualPairingInternal(effect.robotId, fromDiscovery = true)
                    }
                }
                else -> Unit
            }
        }
    }

    fun requestScan() {
        discoveryScanJob?.cancel()
        discoveryScanJob = null
        applyDiscovery(DiscoveryEvent.StartScan)
        if (discoveryState.scanPhase != DiscoveryScanPhase.SCANNING) return
        discoveryScanJob = scope.launch {
            delay(800L)
            applyDiscovery(DiscoveryEvent.ScanFinished(emptyList()))
        }
    }

    fun ensureDiscoveryScan() {
        if (sessionState.route == AppRoute.DISCOVER &&
            !pairingPage.isFlowVisible &&
            discoveryState.scanPhase == DiscoveryScanPhase.IDLE
        ) {
            requestScan()
        }
    }

    fun onDiscoveryBack() {
        handleBack(homeUi)
    }

    private fun handlePairingBack(): Boolean {
        val page = pairingPage
        return when (page.mode) {
            PairingPageMode.IDLE -> false
            PairingPageMode.CHECKING, PairingPageMode.OCCUPIED -> {
                pairingPageController.clearPage()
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

    // ==================== 设置/开发者/虚拟机器人管理 ====================

    override fun showSettingsToast(message: String, warning: Boolean) {
        showToast(message, warning)
    }

    override fun onAboutVersionTap() {
        val feedback = session.developerController.onAboutVersionTap()
        feedback.toast?.let { showToast(it, feedback.warning) }
    }

    override fun onAboutVersionLeft() {
        session.developerController.onAboutVersionLeft()
    }

    override fun setDeveloperModeEnabled(enabled: Boolean) {
        session.developerController.setEnabled(enabled)
        if (!enabled) {
            session.developerController.resetGesture()
            val host = connectedHost
            if (host != null && VirtualTargets.isVirtualHost(host)) {
                clearConnectionInternal()
                switchEndpointsOffVirtual()
            }
            bindingRevision += 1
        } else {
            bindingRevision += 1
        }
    }

    override fun setShowVirtualDebug(enabled: Boolean) {
        session.developerController.setShowVirtualDebug(enabled)
    }

    override fun addVirtualRobot(name: String): Boolean = try {
        val added = session.virtualRobots.add(name.trim())
        showToast("已添加 ${VirtualTargets.displayName(added.name)}")
        bindingRevision += 1
        true
    } catch (e: IllegalArgumentException) {
        showToast(e.message ?: "名称无效", true)
        false
    }

    override fun renameVirtualRobot(id: String, name: String): Boolean = try {
        val renamed = session.virtualRobots.rename(id, name)
        if (renamed == null) {
            showToast("虚拟机器人不存在", true)
            false
        } else {
            session.bindingStore.loadAll()
                .filter { it.virtualId == id || it.host == VirtualTargets.host(id) }
                .forEach { binding ->
                    session.bindingStore.updateAbout(
                        ref = RobotBindingStore.bindingKey(binding),
                        hostname = VirtualTargets.displayName(renamed.name),
                        model = renamed.model
                    )
                }
            bindingRevision += 1
            showToast("已改名 ${VirtualTargets.displayName(renamed.name)}")
            true
        }
    } catch (e: IllegalArgumentException) {
        showToast(e.message ?: "名称无效", true)
        false
    }

    override fun removeVirtualRobot(id: String) {
        val profile = session.virtualRobots.get(id) ?: return
        val host = VirtualTargets.host(id)
        session.bindingStore.loadAll()
            .filter { it.virtualId == id || it.host == host }
            .forEach { session.bindingStore.remove(RobotBindingStore.bindingKey(it)) }
        if (connectedHost == host) clearConnectionInternal()
        if (session.settings.serverHost == host) switchEndpointsOffVirtual()
        session.virtualRobots.remove(id)
        bindingRevision += 1
        showToast("已删除 ${VirtualTargets.displayName(profile.name)}")
    }

    override fun clearVirtualRobots() {
        val removed = session.virtualRobots.all()
        if (removed.isEmpty()) return
        val hosts = removed.map { VirtualTargets.host(it.id) }.toSet()
        session.bindingStore.removeVirtualBindings()
        if (connectedHost?.let { it in hosts } == true) clearConnectionInternal()
        if (VirtualTargets.isVirtualHost(session.settings.serverHost)) switchEndpointsOffVirtual()
        session.virtualRobots.clear()
        bindingRevision += 1
        showToast("已清除全部虚拟机器人")
    }

    override fun refreshVirtualPrompt(id: String) {
        val refreshed = session.virtualRobots.refreshPrompt(id) ?: run {
            showToast("虚拟机器人不存在", true)
            return
        }
        showToast(
            if (refreshed.pairingMethod == "code") "已刷新虚拟配对码"
            else "已刷新虚拟灯色序列"
        )
    }

    private fun switchEndpointsOffVirtual() {
        val real = session.bindingStore.loadAll().firstOrNull { it.virtualId.isBlank() }
        session.settings.serverHost = real?.host
        session.settings.serverPort = real?.port
        bindingRevision += 1
    }

    // ==================== 我的设备/信任列表 ====================

    override fun refreshBindings() {
        bindingRevision += 1
    }

    private fun findBindingByKey(key: String): RobotBindingStore.Binding? {
        val trimmed = key.trim()
        if (trimmed.isEmpty()) return null
        val visible = visibleBindings()
        return visible.firstOrNull { RobotBindingStore.bindingKey(it) == trimmed }
            ?: visible.firstOrNull {
                it.serial == trimmed || it.host == trimmed || "${it.host}:${it.port}" == trimmed
            }
    }

    private fun currentDeviceSafetySnapshot(): DeviceSafetySnapshot = DeviceSafetySnapshot(
        connected = connected,
        disconnectedInSession = false,
        stateUnknown = false,
        requestPending = false,
        stopPending = false,
        stopUnconfirmed = false,
        bodyState = bodyStatus.state,
        bodyLabel = bodyStatus.label
    )

    override fun onMyDevicesPrimaryAction(action: MyDevicesPrimaryAction) {
        when (action) {
            MyDevicesPrimaryAction.OPEN_VALIDATION_ERROR,
            MyDevicesPrimaryAction.OPEN_CONFIRM -> {
                if (!openConfirmCurrentDevice()) {
                    sessionState = AppSessionReducer.reduce(
                        sessionState,
                        AppSessionEvent.OpenRoute(AppRoute.CONFIRM),
                        homeUi
                    )
                }
            }
            MyDevicesPrimaryAction.ENTER_CONTROL -> enterControlSession(cinematic = true)
            MyDevicesPrimaryAction.RETURN_CONTROL -> {
                if (!connected && confirmState.inSession) {
                    sessionState = AppSessionReducer.reduce(
                        sessionState,
                        AppSessionEvent.OpenRoute(AppRoute.CONTROL),
                        homeUi
                    )
                } else {
                    enterControlSession(cinematic = false)
                }
            }
        }
    }

    override fun onMyDevicesRequestDisconnect() {
        val snapshot = currentDeviceSafetySnapshot()
        val decision = MyDevicesPolicy.disconnectDecision(snapshot)
        myDevicesDialog = MyDevicesPolicy.dialogForDisconnect(decision, snapshot.bodyLabel)
    }

    override fun onMyDevicesConnectBinding(ref: String) {
        val binding = findBindingByKey(ref)
        if (binding == null) {
            refreshBindings()
            showToast("未找到已配对机器人记录", true)
            return
        }
        val connectedBinding = connectedBinding()
        if (connected && connectedBinding != null &&
            RobotBindingStore.bindingKey(connectedBinding) == RobotBindingStore.bindingKey(binding)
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
        val targetName = MyDevicesPolicy.recordFromBinding(binding).displayName
        val currentName = if (connected) {
            MyDevicesPolicy.currentRecord(
                summary = deviceSummary,
                binding = connectedBinding(),
                connected = true
            ).displayName
        } else {
            "当前机器人"
        }
        myDevicesDialog = MyDevicesPolicy.dialogForSwitch(
            decision = decision,
            targetName = targetName,
            currentName = currentName,
            targetKey = RobotBindingStore.bindingKey(binding),
            bodyLabel = snapshot.bodyLabel
        )
    }

    override fun onMyDevicesDialogPrimary() {
        val dialog = myDevicesDialog ?: return
        myDevicesDialog = null
        when (dialog.primaryAction) {
            MyDevicesDialogAction.DISMISS -> Unit
            MyDevicesDialogAction.CONFIRM_SWITCH -> {
                val binding = dialog.targetKey?.let(::findBindingByKey)
                if (binding != null) {
                    disconnectCurrent()
                    connectBindingNow(binding)
                } else {
                    showToast("未找到已配对机器人记录", true)
                }
            }
            MyDevicesDialogAction.CONFIRM_DISCONNECT -> {
                disconnectCurrent()
                routeHome()
            }
            MyDevicesDialogAction.OPEN_CONTROL -> openControlAfterDeviceGuard()
            MyDevicesDialogAction.PROMPT_EXIT_CONTROL -> {
                myDevicesDialog = MyDevicesPolicy.exitControlConfirmDialog()
            }
            MyDevicesDialogAction.CONFIRM_EXIT_CONTROL -> controlController.onControlWorkspaceExitAfterDisconnect()
        }
    }

    override fun onMyDevicesDialogSecondary() {
        val dialog = myDevicesDialog ?: return
        myDevicesDialog = null
        if (dialog.secondaryAction == MyDevicesDialogAction.OPEN_CONTROL) {
            openControlAfterDeviceGuard()
        }
    }

    override fun dismissMyDevicesDialog() {
        myDevicesDialog = null
    }

    private fun openControlAfterDeviceGuard() {
        if (!connected) return
        if (confirmState.inSession) {
            enterControlSession(cinematic = false)
        } else if (!openConfirmCurrentDevice()) {
            sessionState = AppSessionReducer.reduce(
                sessionState,
                AppSessionEvent.OpenRoute(AppRoute.CONFIRM),
                homeUi
            )
        }
    }

    private fun connectBindingNow(binding: RobotBindingStore.Binding) {
        val key = RobotBindingStore.bindingKey(binding)
        val selected = session.pairingUseCase.selectBinding(key) ?: run {
            showToast("未找到已配对机器人记录", true)
            return
        }
        session.bindingStore.markUsed(key, session.clock.nowMs())
        val host = selected.host.ifBlank {
            selected.virtualId.takeIf { it.isNotBlank() }?.let(VirtualTargets::host).orEmpty()
        }
        if (sessionState.route != AppRoute.HOME) {
            sessionState = AppSessionReducer.reduce(
                sessionState,
                AppSessionEvent.OpenRoute(AppRoute.HOME),
                homeUi
            )
        }
        markConnected(host)
        sessionState = AppSessionReducer.reduce(
            sessionState,
            AppSessionEvent.OpenRoute(AppRoute.CONFIRM),
            homeUi
        )
        val profile = session.virtualRobots.profileForHost(host)
        val name = profile?.let { VirtualTargets.displayName(it.name) }
            ?: selected.hostname.takeIf { it.isNotBlank() }
            ?: "机器人"
        showToast("已连接 $name")
    }

    override fun refreshTrust(targetKey: String?) {
        if (myDevicesTrust.busyAppKeyId != null) return
        val activeKey = activeVisibleBinding()?.let { RobotBindingStore.bindingKey(it) }
        val key = targetKey?.takeIf { it.isNotBlank() } ?: trustTargetKey ?: activeKey
        if (key == null) {
            myDevicesTrust = TrustedDevicesState()
            return
        }
        val binding = findBindingByKey(key)
        if (binding == null) {
            myDevicesTrust = TrustedDevicesState(targetKey = key)
            return
        }
        trustTargetKey = key
        val targetName = MyDevicesPolicy.recordFromBinding(binding).displayName
        trustLoadJob?.cancel()
        myDevicesTrust = TrustedDevicesState(
            targetKey = key,
            targetName = targetName,
            loading = true,
            loaded = false,
            items = if (myDevicesTrust.targetKey == key) myDevicesTrust.items else emptyList(),
            message = "正在读取已配对设备...",
            error = null
        )
        trustLoadJob = scope.launch {
            val apps = runCatching { session.pairingUseCase.listPairedDevices(binding) }
            if (trustTargetKey != key) return@launch
            apps.fold(
                onSuccess = { list ->
                    val revoked = session.trustStore.revoked(key)
                    val mapped = list.map { app ->
                        if (app.appKeyId in revoked) app.copy(revoked = true) else app
                    }
                    val ownKey = session.pairingUseCase.appKeyId().ifBlank { VIRTUAL_APP_KEY_ID }
                    myDevicesTrust = MyDevicesPolicy.trustFromApps(
                        apps = mapped,
                        ownAppKeyId = ownKey,
                        targetKey = key,
                        targetName = targetName
                    )
                },
                onFailure = { error ->
                    myDevicesTrust = myDevicesTrust.copy(
                        loading = false,
                        loaded = false,
                        message = null,
                        error = "读取已配对设备失败: ${error.message ?: "未知错误"}"
                    )
                }
            )
        }
    }

    override fun revokeTrust(appKeyId: String, targetKey: String?) {
        if (appKeyId.isBlank() || myDevicesTrust.busyAppKeyId != null) return
        val key = targetKey?.takeIf { it.isNotBlank() } ?: trustTargetKey ?: return
        val binding = findBindingByKey(key) ?: return
        val before = myDevicesTrust
        val targetName = before.targetName ?: MyDevicesPolicy.recordFromBinding(binding).displayName
        trustTargetKey = key
        myDevicesTrust = before.copy(
            targetKey = key,
            targetName = targetName,
            busyAppKeyId = appKeyId,
            error = null,
            items = before.items.map { it.copy(canDelete = false) }
        )
        trustRevokeJob?.cancel()
        trustRevokeJob = scope.launch {
            val result = runCatching { session.pairingUseCase.revokePairedDevice(appKeyId, binding) }
            if (trustTargetKey != key) return@launch
            if (result.isSuccess) {
                session.trustStore.revoke(key, appKeyId)
                val ownKey = session.pairingUseCase.appKeyId().ifBlank { VIRTUAL_APP_KEY_ID }
                showToast(
                    if (appKeyId == ownKey) "已删除/吊销当前设备密钥 $appKeyId；后续认证将被拒绝"
                    else "已删除/吊销设备 $appKeyId"
                )
                val apps = runCatching { session.pairingUseCase.listPairedDevices(binding) }.getOrNull().orEmpty()
                val revoked = session.trustStore.revoked(key)
                val mapped = apps.map { app ->
                    if (app.appKeyId in revoked) app.copy(revoked = true) else app
                }
                myDevicesTrust = MyDevicesPolicy.trustFromApps(
                    apps = mapped,
                    ownAppKeyId = ownKey,
                    targetKey = key,
                    targetName = targetName
                )
            } else {
                val message = "删除设备失败: ${result.exceptionOrNull()?.message ?: "未知错误"}"
                showToast(message, true)
                myDevicesTrust = before.copy(
                    busyAppKeyId = null,
                    error = message,
                    items = before.items.map { it.copy(canDelete = !it.revoked) }
                )
            }
        }
    }

    // ==================== 其他 ====================

    override fun setHapticsEnabled(enabled: Boolean) {
        session.hapticsSettingStore.enabled = enabled
        hapticsOn = enabled
        showToast(if (enabled) "已开启振动提示" else "已关闭振动提示")
    }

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

    internal fun commandNavigate(route: AppRoute, settingsTab: String?): UiNavigationSnapshot {
        sessionState = AppSessionReducer.reduce(
            sessionState,
            AppSessionEvent.OpenRoute(route),
            homeUi,
            guideTwoColumns = profile.terminal == TerminalType.TABLET
        )
        if (route == AppRoute.SETTINGS && settingsTab != null) {
            sessionState = AppSessionReducer.reduce(
                sessionState,
                AppSessionEvent.SettingsTabChanged(settingsTab),
                homeUi,
                guideTwoColumns = profile.terminal == TerminalType.TABLET
            )
        }
        if (route == AppRoute.DISCOVER) ensureDiscoveryScan()
        return UiNavigationSnapshot(sessionState.route, sessionState.settingsTab)
    }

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
        markConnected(targetHost)
        if (!connected) {
            return CommandReply.failed("虚拟连接未启动: host=$targetHost")
        }
        return CommandReply.ok("connecting host=$targetHost port=$targetPort; poll: status")
    }

    internal fun commandDisconnect(): CommandReply {
        clearConnectionInternal()
        bindingRevision += 1
        if (sessionState.route == AppRoute.CONFIRM || sessionState.route == AppRoute.CONTROL) {
            routeHome()
        }
        return CommandReply.ok("disconnecting")
    }

    internal fun resetForConfigRefresh() {
        bindingRevision += 1
        syncCandidates()
    }

    companion object {
        private const val VIRTUAL_APP_KEY_ID = "virtual-app-key"
    }
}
