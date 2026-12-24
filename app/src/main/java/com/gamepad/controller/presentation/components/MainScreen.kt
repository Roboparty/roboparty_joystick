// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.components

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.gamepad.controller.BuildConfig
import com.gamepad.controller.data.model.enums.ConnectionStatus
import com.gamepad.controller.domain.model.AppRoute
import com.gamepad.controller.domain.model.AppSessionEvent
import com.gamepad.controller.domain.model.AppSessionState
import com.gamepad.controller.domain.model.ConfirmPageMode
import com.gamepad.controller.domain.model.DeviceDetailModelFactory
import com.gamepad.controller.domain.model.DeviceInfoInput
import com.gamepad.controller.domain.model.DeviceSummaryFactory
import com.gamepad.controller.domain.model.GlobalStatusInputFactory
import com.gamepad.controller.domain.model.GlobalStatusPolicy
import com.gamepad.controller.domain.model.GuideReturnTarget
import com.gamepad.controller.domain.model.GuideTopic
import com.gamepad.controller.domain.model.HomeCalloutAction
import com.gamepad.controller.domain.model.HomeConfirmStatus
import com.gamepad.controller.domain.model.HomeInput
import com.gamepad.controller.domain.model.HomeUiModel
import com.gamepad.controller.domain.model.HomeUiModelFactory
import com.gamepad.controller.domain.model.MyDevicesPolicy
import com.gamepad.controller.domain.model.ProtectionState
import com.gamepad.controller.domain.model.RobotBodyStateMapper
import com.gamepad.controller.domain.model.SettingsCenterPolicy
import com.gamepad.controller.domain.model.SpeedUiAvailability
import com.gamepad.controller.domain.model.StopSafetyPolicy
import com.gamepad.controller.domain.model.TakeoverOutcome
import com.gamepad.controller.domain.model.TakeoverRequest
import com.gamepad.controller.domain.model.TakeoverStatus
import com.gamepad.controller.domain.model.TerminalType
import com.gamepad.controller.domain.model.UiIntent
import com.gamepad.controller.presentation.RobotControlViewModel
import com.gamepad.controller.presentation.components.ControlWorkspaceRoute
import com.gamepad.controller.presentation.components.rp.DeviceDetailDialog
import com.gamepad.controller.presentation.components.rp.RpActionDialog
import com.gamepad.controller.presentation.components.rp.RpBanner
import com.gamepad.controller.presentation.components.rp.RpBannerLevel
import com.gamepad.controller.presentation.components.rp.RpDialogAction
import com.gamepad.controller.presentation.components.rp.RpKeycap
import com.gamepad.controller.presentation.components.rp.RpToast
import com.gamepad.controller.presentation.components.settings.navigation.NavDirection
import com.gamepad.controller.presentation.components.settings.navigation.NavGestureEvent
import com.gamepad.controller.presentation.components.settings.navigation.SettingsNavGesture
import com.gamepad.controller.presentation.loadtest.LoadTestController
import com.gamepad.controller.presentation.loadtest.LoadTestScreen
import com.gamepad.controller.presentation.theme.RpColors
import com.gamepad.controller.presentation.theme.RpLayout
import com.gamepad.controller.presentation.stage.NativeRobotStage
import com.gamepad.controller.presentation.stage.RobotStage
import com.gamepad.controller.presentation.theme.RpLayoutMetrics
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * RP UX/UI V0.1 单一自适应壳层。
 *
 * 首页/路由/覆盖层由纯状态模型 [com.gamepad.controller.domain.model.AppSessionReducer]
 * 驱动；HOME-01/HOME-02、发现/配对/确认/安全须知/控制工作台/我的设备/设置/引导
 * 共用同一套壳层，机器人舞台使用原生 3D [RobotStage]（可注入 fake）。旧调试入口
 * （悬浮球/诊断卡、旧设置子页、输入调试浮层）不再渲染，能力保留在 adb 广播命令。
 */
@Composable
fun MainScreen(
    viewModel: RobotControlViewModel,
    loadTest: LoadTestController,
    stageFactory: () -> RobotStage = { NativeRobotStage() }
) {
    val uiState by viewModel.uiState.collectAsState()
    val session by viewModel.sessionState.collectAsState()
    val telemetry by viewModel.telemetry.collectAsState()
    val skillState by viewModel.skillState.collectAsState()
    val aboutState by viewModel.aboutState.collectAsState()
    val loadTestState by loadTest.state.collectAsState()
    val confirmState by viewModel.confirmState.collectAsState()
    val robotIdentity by viewModel.robotIdentity.collectAsState()
    val robotBinding by viewModel.robotBinding.collectAsState()
    val bindings by viewModel.bindings.collectAsState()
    val myDevicesTrust by viewModel.myDevicesTrust.collectAsState()
    val myDevicesDialog by viewModel.myDevicesDialog.collectAsState()
    val safetyNotice by viewModel.safetyNotice.collectAsState()
    val controlIntroToken by viewModel.controlIntroToken.collectAsState()
    val uiToast by viewModel.uiToast.collectAsState()
    val uiToastWarning by viewModel.uiToastWarning.collectAsState()
    val stopFeedback by viewModel.stopFeedback.collectAsState()
    val hapticsEnabled by viewModel.hapticsEnabled.collectAsState()
    val debugBatterySoc by viewModel.debugBatterySoc.collectAsState()
    val developerUiState by viewModel.developerUiStateFlow.collectAsState()
    val pairingPage by viewModel.pairingPage.collectAsState()

    // 隐藏负载测试页：默认不展示，广播 loadtest start 后才覆盖正常壳层。
    if (loadTestState.visible) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(RpColors.Canvas)
        ) {
            LoadTestScreen(
                controller = loadTest,
                state = loadTestState,
                modifier = Modifier.fillMaxSize()
            )
        }
        return
    }

    val robotStage = remember { stageFactory() }
    DisposableEffect(robotStage) {
        onDispose { robotStage.release() }
    }

    val configuration = LocalConfiguration.current
    val terminal = remember(
        configuration.smallestScreenWidthDp,
        configuration.screenWidthDp
    ) {
        RpLayout.resolveTerminal(
            configuration.smallestScreenWidthDp,
            configuration.screenWidthDp
        )
    }
    val metrics = remember(
        configuration.screenWidthDp,
        configuration.screenHeightDp,
        terminal,
        uiState.hasPhysicalGamepad
    ) {
        RpLayout.resolve(
            configuration.screenWidthDp.toFloat(),
            configuration.screenHeightDp.toFloat(),
            terminal,
            hasGamepad = uiState.hasPhysicalGamepad
        )
    }

    val fullAbout = aboutState.fullAbout
    val publicAbout = aboutState.publicAbout
    val robotName = fullAbout?.identity?.hostname?.takeIf { it.isNotBlank() }
        ?: fullAbout?.identity?.model?.takeIf { it.isNotBlank() }
        ?: publicAbout?.model?.takeIf { it.isNotBlank() }
    val firmwareVersion = fullAbout?.firmwareVersion?.takeIf { it.isNotBlank() }
    val connectionMode = if (uiState.isConnected) {
        aboutState.connectionMode.takeIf { it.isNotBlank() }
    } else {
        null
    }
    val batterySoc = debugBatterySoc
        ?: telemetry.batteryData?.soc?.takeIf { it.isFinite() && it >= 0f }
    val appVersion = aboutState.appVersion.ifBlank { BuildConfig.VERSION_NAME }
    val bodyStatus = remember(skillState) { RobotBodyStateMapper.map(skillState) }
    val homeConfirmStatus = if (uiState.isConnected) {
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

    val deviceSummary = remember(
        aboutState.fullAbout,
        aboutState.publicAbout,
        aboutState.connectionMode,
        aboutState.appVersion,
        robotIdentity,
        robotBinding,
        uiState.serverHost,
        uiState.serverPort,
        uiState.connectionStatus,
        bodyStatus,
        batterySoc,
        appVersion
    ) {
        DeviceSummaryFactory.from(
            DeviceInfoInput(
                fullAbout = aboutState.fullAbout,
                publicAbout = aboutState.publicAbout,
                identity = robotIdentity,
                binding = robotBinding,
                host = uiState.serverHost,
                port = uiState.serverPort,
                connectionMode = if (uiState.isConnected) aboutState.connectionMode else "",
                connected = uiState.isConnected,
                appVersion = appVersion,
                body = bodyStatus,
                batterySocPercent = batterySoc
            )
        )
    }
    val deviceDetailModel = remember(deviceSummary) {
        DeviceDetailModelFactory.from(deviceSummary)
    }

    val validationError = confirmState.failure != null ||
        confirmState.mode == ConfirmPageMode.VALIDATION_ERROR
    val disconnectedInSession = confirmState.inSession && !uiState.isConnected
    val speedAvailability = SpeedUiAvailability(
        connected = uiState.isConnected,
        disconnectedInSession = disconnectedInSession,
        validationError = validationError
    )
    val speedLabel = SettingsCenterPolicy.effectiveSpeedLabel(speedAvailability)
    val homeSpeedLimitLabel = SettingsCenterPolicy.formatSpeed(SettingsCenterPolicy.SPEED_DEFAULT_TENTHS) +
        "（${SettingsCenterPolicy.EFFECTIVE_UNSYNCED}）"
    val myDevicesState = remember(
        uiState.isConnected,
        deviceSummary,
        robotBinding,
        bindings,
        disconnectedInSession
    ) {
        MyDevicesPolicy.buildState(
            connected = uiState.isConnected,
            currentSummary = deviceSummary,
            currentBinding = robotBinding,
            bindings = bindings,
            disconnectedInSession = disconnectedInSession
        )
    }
    val globalStatus = remember(
        uiState,
        stopFeedback,
        skillState,
        confirmState,
        validationError,
        batterySoc,
        session.route
    ) {
        GlobalStatusPolicy.derive(
            GlobalStatusInputFactory.from(
                connected = uiState.isConnected,
                inSession = confirmState.inSession,
                uiState = uiState,
                stopFeedback = stopFeedback,
                skillState = skillState,
                validationError = validationError,
                batterySocPercent = batterySoc,
                onControl = session.route == AppRoute.CONTROL
            )
        )
    }
    val myDevicesPrimary = MyDevicesPolicy.currentPrimary(
        connected = uiState.isConnected,
        validationError = validationError,
        inSession = confirmState.inSession,
        confirmedInCurrentConnection = confirmState.confirmedInCurrentConnection,
        disconnectedInSession = disconnectedInSession
    )

    var showDeviceDetail by remember { mutableStateOf(false) }
    var myDevicesDialogFocus by remember { mutableStateOf(RpDialogAction.SECONDARY) }
    LaunchedEffect(myDevicesDialog) {
        myDevicesDialogFocus = if (myDevicesDialog?.secondaryLabel != null) {
            RpDialogAction.SECONDARY
        } else {
            RpDialogAction.PRIMARY
        }
    }

    val homeUi = remember(
        uiState.connectionStatus,
        uiState.serverHost,
        uiState.serverPort,
        uiState.connectionError,
        robotName,
        firmwareVersion,
        connectionMode,
        homeSpeedLimitLabel,
        uiState.hasPhysicalGamepad,
        batterySoc,
        skillState,
        uiState.leaseState,
        uiState.appBlocked,
        appVersion,
        terminal,
        session.detailMode,
        homeConfirmStatus,
        confirmState.inSession,
        myDevicesState.history
    ) {
        HomeUiModelFactory.derive(
            HomeInput(
                connectionStatus = uiState.connectionStatus,
                serverHost = uiState.serverHost,
                serverPort = uiState.serverPort,
                connectionError = uiState.connectionError,
                robotName = robotName,
                firmwareVersion = firmwareVersion,
                connectionMode = connectionMode,
                speedLimitLabel = if (uiState.isConnected) homeSpeedLimitLabel else null,
                batterySoc = batterySoc,
                skillState = skillState,
                leaseState = uiState.leaseState,
                appBlocked = uiState.appBlocked,
                appVersion = appVersion,
                terminalType = terminal,
                hasGamepad = uiState.hasPhysicalGamepad,
                detailMode = session.detailMode,
                confirmStatus = homeConfirmStatus,
                confirmInSession = confirmState.inSession,
                historyDevices = myDevicesState.history
            )
        )
    }

    val controlInferenceTerminated =
        com.gamepad.controller.domain.model.InferenceProcessPolicy.isTerminated(uiState.inference) &&
            (bodyStatus.state == com.gamepad.controller.domain.model.RobotBodyState.STALE ||
                bodyStatus.state == com.gamepad.controller.domain.model.RobotBodyState.UNKNOWN)
    val controlSafetyMaskVisible = session.route == AppRoute.CONTROL && (
        !uiState.isConnected ||
            stopFeedback.unreachable ||
            StopSafetyPolicy.isPending(stopFeedback) ||
            StopSafetyPolicy.isUnconfirmed(stopFeedback) ||
            stopFeedback.stoppedLocked ||
            uiState.controlStopLatched ||
            uiState.protectionState != ProtectionState.NONE ||
            uiState.stateUnknown ||
            uiState.stateSyncError ||
            controlInferenceTerminated ||
            bodyStatus.state == com.gamepad.controller.domain.model.RobotBodyState.UNKNOWN
        )

    // 控制工作台激活时物理输入进入控制链路（仍在安全门禁下），其他页面/安全须知期间只用于 UI 导航。
    val controlInputActive = session.route == AppRoute.CONTROL && !safetyNotice.visible
    DisposableEffect(controlInputActive) {
        viewModel.setSettingsModalActive(!controlInputActive)
        onDispose { }
    }
    DisposableEffect(Unit) {
        onDispose { viewModel.setSettingsModalActive(false) }
    }

    // 连接建立后读取真实关于信息（固件/型号/连接方式）；失败时首页只隐藏无数据项。
    LaunchedEffect(uiState.connectionStatus, uiState.serverHost, uiState.serverPort) {
        if (uiState.connectionStatus == ConnectionStatus.CONNECTED) {
            viewModel.refreshAbout()
        }
    }

    BackHandler {
        if (showDeviceDetail) {
            showDeviceDetail = false
        } else {
            viewModel.handleBack(homeUi)
        }
    }

    // 手柄插上时自动提示；条件解除就收起。用户关掉后不再自己弹回来，
    // 除非再去碰摇杆（appBlockHintCount 变化）。
    var showPadBlockedDialog by remember { mutableStateOf(false) }
    LaunchedEffect(uiState.appBlocked) {
        showPadBlockedDialog = uiState.appBlocked
    }
    LaunchedEffect(uiState.appBlockHintCount) {
        if (uiState.appBlocked) showPadBlockedDialog = true
    }

    val currentSession by rememberUpdatedState(session)
    val currentHome by rememberUpdatedState(homeUi)
    val currentHasGamepad by rememberUpdatedState(metrics.hasGamepad)
    val currentShowDeviceDetail by rememberUpdatedState(showDeviceDetail)
    var homeRightStickX by remember { mutableStateOf(0f) }
    var homeRightStickY by remember { mutableStateOf(0f) }

    val homeEvent: (AppSessionEvent) -> Unit = { event ->
        when {
            event is AppSessionEvent.CalloutClick &&
                event.action == HomeCalloutAction.OPEN_ABOUT &&
                homeUi.connected -> showDeviceDetail = true
            event is AppSessionEvent.CalloutClick &&
                event.action == HomeCalloutAction.OPEN_GUIDE_CONTROL &&
                !uiState.hasPhysicalGamepad -> {
                viewModel.dispatchSession(
                    AppSessionEvent.OpenGuide(
                        GuideTopic.JOYSTICK,
                        GuideReturnTarget.HOME_SHORTCUT
                    ),
                    homeUi
                )
            }
            else -> viewModel.dispatchSession(event, homeUi)
        }
    }

    // 首页/确认 → 控制转场（HTML camera intro 的 Compose 状态层对应）；仅在进入控制时播放一次。
    val controlIntro = remember { Animatable(1f) }
    LaunchedEffect(controlIntroToken, session.route) {
        if (controlIntroToken > 0 && session.route == AppRoute.CONTROL) {
            controlIntro.snapTo(0f)
            controlIntro.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 620, easing = FastOutSlowInEasing)
            )
        }
    }

    val mainNavGesture = remember { SettingsNavGesture() }
    LaunchedEffect(session.route, session.subpageNavFocused) {
        mainNavGesture.reset()
    }
    // 手柄方向/A/B 导航复用设置页手势解析（方向 + A 确认/B 返回），并复用同一 reducer。
    // A+B 需同时按住满 1s，周期 tick 检查；停止事件优先于弹窗/页面导航。
    LaunchedEffect(Unit) {
        val gesture = mainNavGesture
        suspend fun handleEvents(events: List<NavGestureEvent>) {
            events.forEach { event ->
                if (event == NavGestureEvent.Estop) {
                    viewModel.sendIntent(UiIntent.Estop)
                    return@forEach
                }
                val dialog = viewModel.myDevicesDialog.value
                if (dialog != null) {
                    when (event) {
                        is NavGestureEvent.Direction -> when (event.direction) {
                            NavDirection.LEFT, NavDirection.RIGHT -> {
                                myDevicesDialogFocus = if (myDevicesDialogFocus == RpDialogAction.SECONDARY) {
                                    RpDialogAction.PRIMARY
                                } else {
                                    RpDialogAction.SECONDARY
                                }
                            }
                            else -> Unit
                        }
                        NavGestureEvent.Confirm -> {
                            if (dialog.secondaryLabel != null &&
                                myDevicesDialogFocus == RpDialogAction.SECONDARY
                            ) {
                                viewModel.onMyDevicesDialogSecondary()
                            } else {
                                viewModel.onMyDevicesDialogPrimary()
                            }
                        }
                        NavGestureEvent.Back -> viewModel.dismissMyDevicesDialog()
                        else -> Unit
                    }
                    return@forEach
                }
                if (currentShowDeviceDetail) {
                    when (event) {
                        NavGestureEvent.Confirm, NavGestureEvent.Back -> showDeviceDetail = false
                        else -> Unit
                    }
                    return@forEach
                }
                if (viewModel.safetyNotice.value.visible) {
                    when (event) {
                        is NavGestureEvent.Direction ->
                            viewModel.onSafetyMoveFocus(event.direction.toSessionDirection())
                        NavGestureEvent.Confirm -> viewModel.onSafetyActivateFocused()
                        NavGestureEvent.Back -> viewModel.onSafetyCancel()
                        NavGestureEvent.PreviousTab, NavGestureEvent.NextTab -> Unit
                        NavGestureEvent.Estop -> Unit
                    }
                    return@forEach
                }
                val sessionEvent: AppSessionEvent? = when (event) {
                    is NavGestureEvent.Direction -> AppSessionEvent.MoveFocus(
                        event.direction.toSessionDirection()
                    )
                    NavGestureEvent.Confirm -> AppSessionEvent.Confirm
                    NavGestureEvent.Back -> AppSessionEvent.Back
                    NavGestureEvent.PreviousTab, NavGestureEvent.NextTab -> null
                    NavGestureEvent.Estop -> null
                }
                if (sessionEvent != null) {
                    if (sessionEvent == AppSessionEvent.Back) {
                        if (currentShowDeviceDetail) {
                            showDeviceDetail = false
                        } else {
                            viewModel.handleBack(currentHome)
                        }
                    } else {
                        viewModel.dispatchSession(sessionEvent, currentHome)
                    }
                }
            }
        }
        coroutineScope {
            launch {
                viewModel.settingsInputEvents.collect { input ->
                    if (input.isAxisEvent) {
                        val onHomeStage = currentSession.route == AppRoute.HOME &&
                            currentSession.overlay == com.gamepad.controller.domain.model.AppOverlay.NONE &&
                            !currentSession.detailMode
                        if (onHomeStage) {
                            homeRightStickX = input.axes.rx
                            homeRightStickY = input.axes.ry
                        } else if (homeRightStickX != 0f || homeRightStickY != 0f) {
                            homeRightStickX = 0f
                            homeRightStickY = 0f
                        }
                    }
                    // 始终喂给手势解析器：即使本页面当前不处理输入，也必须消费 UP/回中，
                    // 否则 activeDirection 残留会在焦点切回时被 tick 重放（返回键按左闪回 bug）。
                    val now = SystemClock.uptimeMillis()
                    val events = when {
                        input.isButtonEvent && input.button != null ->
                            gesture.onButton(input.button, input.isActionDown, now)
                        input.isAxisEvent -> gesture.onAxes(input.axes, now)
                        else -> emptyList()
                    }
                    val dialogOpen = viewModel.myDevicesDialog.value != null
                    val discoverOwnsNav = !dialogOpen && currentSession.route == AppRoute.DISCOVER
                    val settingsOwnsNav = !dialogOpen && currentSession.route == AppRoute.SETTINGS &&
                        !currentSession.subpageNavFocused &&
                        currentSession.overlay != com.gamepad.controller.domain.model.AppOverlay.DEVICE_DROPDOWN
                    val myDevicesOwnsNav = !dialogOpen && currentSession.route == AppRoute.MY_DEVICES &&
                        !currentSession.subpageNavFocused &&
                        currentSession.overlay != com.gamepad.controller.domain.model.AppOverlay.DEVICE_DROPDOWN
                    if (discoverOwnsNav || settingsOwnsNav || myDevicesOwnsNav) return@collect
                    if (!currentHasGamepad) {
                        if (NavGestureEvent.Estop in events) viewModel.sendIntent(UiIntent.Estop)
                        return@collect
                    }
                    handleEvents(events)
                }
            }
            launch {
                while (true) {
                    delay(25L)
                    val dialogOpen = viewModel.myDevicesDialog.value != null
                    val discoverOwnsNav = !dialogOpen && currentSession.route == AppRoute.DISCOVER
                    val settingsOwnsNav = !dialogOpen && currentSession.route == AppRoute.SETTINGS &&
                        !currentSession.subpageNavFocused &&
                        currentSession.overlay != com.gamepad.controller.domain.model.AppOverlay.DEVICE_DROPDOWN
                    val myDevicesOwnsNav = !dialogOpen && currentSession.route == AppRoute.MY_DEVICES &&
                        !currentSession.subpageNavFocused &&
                        currentSession.overlay != com.gamepad.controller.domain.model.AppOverlay.DEVICE_DROPDOWN
                    if (discoverOwnsNav || settingsOwnsNav || myDevicesOwnsNav) continue
                    val events = gesture.tick(SystemClock.uptimeMillis())
                    if (!currentHasGamepad) {
                        if (NavGestureEvent.Estop in events) viewModel.sendIntent(UiIntent.Estop)
                        continue
                    }
                    handleEvents(events)
                }
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(RpColors.Canvas)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (session.route == AppRoute.CONTROL) {
                        Modifier.graphicsLayer {
                            alpha = controlIntro.value
                            val scale = 0.96f + 0.04f * controlIntro.value
                            scaleX = scale
                            scaleY = scale
                        }
                    } else {
                        Modifier
                    }
                )
        ) {
        when (session.route) {
            AppRoute.HOME -> HomePage(
                session = session,
                home = homeUi,
                globalStatus = globalStatus,
                metrics = metrics,
                stage = robotStage,
                onEvent = homeEvent,
                rightStickX = homeRightStickX,
                rightStickY = homeRightStickY,
                modifier = Modifier.fillMaxSize()
            )
            AppRoute.SETTINGS -> if (pairingPage.isFlowVisible) {
                PairingFlowRoute(
                    viewModel = viewModel,
                    metrics = metrics,
                    stage = robotStage,
                    modifier = Modifier.fillMaxSize()
                )
            } else RpNavPaneRoute(
                home = homeUi,
                session = session,
                globalStatus = globalStatus,
                metrics = metrics,
                onEvent = homeEvent,
                modifier = Modifier.fillMaxSize()
            ) {
                SettingsCenter(
                    terminal = terminal,
                    metrics = metrics,
                    initialTab = session.settingsTab,
                    speedAvailability = speedAvailability,
                    appVersion = appVersion,
                    showRobotInfoEntry = SettingsCenterPolicy.hasRobotInfo(
                        connected = uiState.isConnected,
                        hasPublicAbout = aboutState.publicAbout != null,
                        hasFullAbout = aboutState.fullAbout != null
                    ),
                    hapticsEnabled = hapticsEnabled,
                    onHapticsChanged = { viewModel.setHapticsEnabled(it) },
                    onBack = { viewModel.dispatchSession(AppSessionEvent.Back, homeUi) },
                    onOpenSafety = {
                        viewModel.dispatchSession(
                            AppSessionEvent.OpenGuide(GuideTopic.SAFETY, GuideReturnTarget.SETTINGS),
                            homeUi
                        )
                    },
                    onOpenRobotInfo = { showDeviceDetail = true },
                    onToast = { message, warning -> viewModel.showSettingsToast(message, warning) },
                    developerModeEnabled = developerUiState.enabled,
                    developerState = developerUiState,
                    onAboutVersionTap = viewModel::onAboutVersionTap,
                    onAboutVersionLeft = viewModel::onAboutVersionLeft,
                    onSetDeveloperMode = viewModel::setDeveloperModeEnabled,
                    onSetShowVirtualDebug = viewModel::setShowVirtualDebug,
                    onAddVirtualRobot = viewModel::addVirtualRobot,
                    onRenameVirtualRobot = viewModel::renameVirtualRobot,
                    onRemoveVirtualRobot = viewModel::removeVirtualRobot,
                    onClearVirtualRobots = viewModel::clearVirtualRobots,
                    onRefreshVirtualPrompt = viewModel::refreshVirtualPrompt,
                    onStartVirtualPairing = viewModel::startVirtualPairing,
                    settingsInputEvents = viewModel.settingsInputEvents,
                    onEstop = { viewModel.sendIntent(UiIntent.Estop) },
                    externalOverlayOpen = showDeviceDetail,
                    onOverlayDismiss = { showDeviceDetail = false },
                    navFocused = session.subpageNavFocused ||
                        session.overlay == com.gamepad.controller.domain.model.AppOverlay.DEVICE_DROPDOWN,
                    onRequestNavFocus = {
                        viewModel.dispatchSession(
                            AppSessionEvent.SetSubpageNavFocus(true),
                            homeUi
                        )
                    },
                    onTabChanged = { tab ->
                        viewModel.dispatchSession(
                            AppSessionEvent.SettingsTabChanged(tab),
                            homeUi
                        )
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
            AppRoute.MY_DEVICES -> RpNavPaneRoute(
                home = homeUi,
                session = session,
                globalStatus = globalStatus,
                metrics = metrics,
                onEvent = homeEvent,
                modifier = Modifier.fillMaxSize()
            ) {
                MyDevicesRoute(
                    state = myDevicesState,
                    trust = myDevicesTrust,
                    primaryAction = myDevicesPrimary,
                    currentSummary = deviceSummary.takeIf { myDevicesState.current != null },
                    appVersion = appVersion,
                    speedLabel = speedLabel,
                    metrics = metrics,
                    backFocused = session.backFocused,
                    reserveStopHint = uiState.isConnected && metrics.hasGamepad,
                    onBack = { viewModel.handleBack(homeUi) },
                    onSearchNew = {
                        viewModel.dispatchSession(AppSessionEvent.OpenRoute(AppRoute.DISCOVER), homeUi)
                    },
                    onPrimaryAction = { viewModel.onMyDevicesPrimaryAction(myDevicesPrimary.action) },
                    onRequestDisconnect = viewModel::onMyDevicesRequestDisconnect,
                    onConnectBinding = viewModel::onMyDevicesConnectBinding,
                    onRefreshBindings = viewModel::refreshBindings,
                    onRefreshTrust = viewModel::refreshTrustDevices,
                    onRevokeTrust = viewModel::revokeTrustedDevice,
                    settingsInputEvents = viewModel.settingsInputEvents,
                    navFocused = session.subpageNavFocused ||
                        session.overlay == com.gamepad.controller.domain.model.AppOverlay.DEVICE_DROPDOWN,
                    onRequestNavFocus = {
                        viewModel.dispatchSession(
                            AppSessionEvent.SetSubpageNavFocus(true),
                            homeUi
                        )
                    },
                    onEstop = { viewModel.sendIntent(UiIntent.Estop) },
                    modifier = Modifier.fillMaxSize()
                )
            }
            AppRoute.GUIDE -> RpNavPaneRoute(
                home = homeUi,
                session = session,
                globalStatus = globalStatus,
                metrics = metrics,
                onEvent = homeEvent,
                modifier = Modifier.fillMaxSize()
            ) {
                GuideRoute(
                    session = session,
                    metrics = metrics,
                    onBack = { viewModel.handleBack(homeUi) },
                    onTopicClick = { topic ->
                        viewModel.dispatchSession(
                            AppSessionEvent.GuideTopicClick(topic),
                            homeUi
                        )
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
            AppRoute.SAFETY -> RpNavPaneRoute(
                home = homeUi,
                session = session,
                globalStatus = globalStatus,
                metrics = metrics,
                onEvent = homeEvent,
                modifier = Modifier.fillMaxSize()
            ) {
                GuideRoute(
                    session = session,
                    metrics = metrics,
                    onBack = { viewModel.handleBack(homeUi) },
                    onTopicClick = { topic ->
                        viewModel.dispatchSession(
                            AppSessionEvent.GuideTopicClick(topic),
                            homeUi
                        )
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
            AppRoute.DISCOVER -> DeviceDiscoveryRoute(
                viewModel = viewModel,
                metrics = metrics,
                stage = robotStage,
                modifier = Modifier.fillMaxSize()
            )
            AppRoute.CONFIRM -> ConfirmRoute(
                viewModel = viewModel,
                confirmState = confirmState,
                bodyStatus = bodyStatus,
                device = deviceSummary,
                stopBusy = uiState.isEstopping,
                metrics = metrics,
                stage = robotStage,
                onOpenDeviceDetail = { showDeviceDetail = true },
                modifier = Modifier.fillMaxSize()
            )
            AppRoute.CONTROL -> ControlWorkspaceRoute(
                viewModel = viewModel,
                home = homeUi,
                metrics = metrics,
                stage = robotStage,
                safetyNotice = safetyNotice,
                onSafetyToggle = viewModel::onSafetyToggle,
                onSafetyConfirm = viewModel::onSafetyConfirm,
                onSafetyCancel = viewModel::onSafetyCancel,
                modifier = Modifier.fillMaxSize()
            )
        }
        }

        // ---- 全局设备下拉菜单（首页与保留左侧导航的子页面共用） ----
        if (session.overlay == com.gamepad.controller.domain.model.AppOverlay.DEVICE_DROPDOWN) {
            DeviceDropdownOverlay(
                home = homeUi,
                session = session,
                metrics = metrics,
                navWidth = (configuration.screenWidthDp * metrics.navWidthFraction).dp,
                onEvent = homeEvent,
                modifier = Modifier.align(Alignment.TopStart)
            )
        }

        // ---- 非控制页右上角 A+B 停止提示（有实体手柄输入且已连接时显示） ----
        if (session.route != AppRoute.CONTROL && uiState.isConnected && metrics.hasGamepad) {
            StopComboHint(
                metrics = metrics,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(
                        end = (metrics.contentPaddingDp * 1.2f).dp,
                        top = (metrics.navPaddingVerticalDp * 1.2f).dp
                    )
                    .zIndex(7f)
            )
        }

        // ---- 机器人通知 / 接管提示（沿用既有业务能力） ----
        val activeNotice = if (session.route == AppRoute.CONTROL && controlSafetyMaskVisible) {
            null
        } else {
            uiState.activeNotice
        }
        val takeoverOutcome = uiState.takeoverOutcome
        val takeoverRequest = uiState.takeoverRequest
        if (takeoverRequest != null || takeoverOutcome != null || activeNotice != null) {
            val onControl = session.route == AppRoute.CONTROL
            val controlOpHeightDp = (configuration.screenHeightDp *
                if (terminal == TerminalType.HANDHELD) 0.17f else 0.13f)
                .coerceIn(66f, 112f)
            Column(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                horizontalAlignment = if (onControl) Alignment.Start else Alignment.CenterHorizontally,
                modifier = Modifier
                    .align(if (onControl) Alignment.TopStart else Alignment.TopCenter)
                    .padding(
                        start = if (onControl) (metrics.contentPaddingDp * 1.4f).dp else 0.dp,
                        top = if (onControl) (controlOpHeightDp + 8f).dp else 10.dp
                    )
                    .widthIn(max = if (onControl) 300.dp else 520.dp)
                    .zIndex(6f)
            ) {
                when {
                    takeoverRequest != null -> TakeoverRequestBanner(
                        request = takeoverRequest,
                        onReject = {
                            viewModel.sendIntent(
                                UiIntent.RespondTakeover(takeoverRequest.requestId, accept = false)
                            )
                        },
                        onAccept = {
                            viewModel.sendIntent(
                                UiIntent.RespondTakeover(takeoverRequest.requestId, accept = true)
                            )
                        }
                    )
                    takeoverOutcome != null -> TakeoverOutcomeBanner(
                        outcome = takeoverOutcome,
                        onRetry = { viewModel.sendIntent(UiIntent.RequestControl) }
                    )
                    activeNotice != null -> NoticeBanner(
                        notice = activeNotice,
                        onDismiss = { id -> viewModel.sendIntent(UiIntent.DismissNotice(id)) }
                    )
                }
            }
        }

        // ---- 手柄占用：掌机输入被接管 ----
        if (showPadBlockedDialog && uiState.appBlocked) {
            AlertDialog(
                onDismissRequest = { showPadBlockedDialog = false },
                title = { Text("掌机控制已暂停") },
                text = { Text("手柄已接入，掌机暂不能控制，请先拔掉手柄") },
                confirmButton = {
                    TextButton(onClick = { showPadBlockedDialog = false }) {
                        Text("知道了")
                    }
                }
            )
        }

        // ---- 首次绑定确认（既有配对业务能力保留） ----
        uiState.pendingPairing?.let { identity ->
            AlertDialog(
                onDismissRequest = { viewModel.rejectPairing() },
                title = { Text("绑定新机器人") },
                text = {
                    Text(
                        "SN: ${identity.serial}\n" +
                            "型号: ${identity.model.ifBlank { "未知" }}\n" +
                            "设备密钥: ${identity.spkiSha256?.take(16) ?: "未提供"}"
                    )
                },
                confirmButton = {
                    TextButton(onClick = { viewModel.confirmPairing() }) {
                        Text("绑定并连接")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { viewModel.rejectPairing() }) {
                        Text("取消")
                    }
                }
            )
        }

        // ---- 设备详情模态：只展示真实 App/机器人/绑定信息（确认页与首页入口共用） ----
        if (showDeviceDetail) {
            DeviceDetailDialog(
                model = deviceDetailModel,
                metrics = metrics,
                onClose = { showDeviceDetail = false },
                focusedAction = RpDialogAction.PRIMARY
            )
        }

        // ---- 我的设备/历史设备切换与断开确认弹窗（首页下拉与我的设备页共用） ----
        myDevicesDialog?.let { dialog ->
            RpActionDialog(
                title = dialog.title,
                message = dialog.message,
                primaryLabel = dialog.primaryLabel,
                secondaryLabel = dialog.secondaryLabel,
                primaryDanger = dialog.primaryDanger,
                focusedAction = myDevicesDialogFocus,
                onPrimary = viewModel::onMyDevicesDialogPrimary,
                onSecondary = viewModel::onMyDevicesDialogSecondary,
                onDismiss = viewModel::dismissMyDevicesDialog,
                metrics = metrics,
                modifier = Modifier.fillMaxSize().zIndex(20f)
            )
        }

        // ---- T-01 首次控制安全须知模态：控制页内绘制在操作栏下方以保持停止按钮可点 ----
        if (session.route != AppRoute.CONTROL) {
            SafetyNoticeModal(
                state = safetyNotice,
                metrics = metrics,
                onToggle = viewModel::onSafetyToggle,
                onConfirm = viewModel::onSafetyConfirm,
                onCancel = viewModel::onSafetyCancel,
                modifier = Modifier.fillMaxSize()
            )
        }

        // ---- 全局轻提示 ----
        // 控制页安全遮罩已说明当前状态时不再叠一层 toast，避免遮住遮罩按钮。
        if (uiToast != null && !controlSafetyMaskVisible) {
            val message = uiToast!!
            val toastModifier = if (session.route == AppRoute.CONTROL) {
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = (metrics.buttonHeightDp * 2.2f).dp)
                    .zIndex(12f)
            } else {
                Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 12.dp)
                    .zIndex(12f)
            }
            RpToast(
                text = message,
                metrics = metrics,
                warning = uiToastWarning,
                modifier = toastModifier
            )
        }
    }
}

private fun NavDirection.toSessionDirection(): com.gamepad.controller.domain.model.SessionDirection =
    when (this) {
        NavDirection.UP -> com.gamepad.controller.domain.model.SessionDirection.UP
        NavDirection.DOWN -> com.gamepad.controller.domain.model.SessionDirection.DOWN
        NavDirection.LEFT -> com.gamepad.controller.domain.model.SessionDirection.LEFT
        NavDirection.RIGHT -> com.gamepad.controller.domain.model.SessionDirection.RIGHT
    }

/**
 * 接管确认紧凑提示条：非模态，不遮罩主界面。
 */
@Composable
private fun TakeoverRequestBanner(
    request: TakeoverRequest,
    onReject: () -> Unit,
    onAccept: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(RpColors.Raise)
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Column(modifier = Modifier.weight(1f, fill = false)) {
            Text(
                text = "接管控制权请求",
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = RpColors.WarnFg
            )
            Text(
                text = "${request.displayName} 请求接管；确认后释放当前控制权，拒绝则继续操控",
                fontSize = 12.sp,
                color = RpColors.TextSecondary
            )
        }
        TextButton(onClick = onReject) {
            Text("拒绝", fontSize = 13.sp, color = RpColors.TextSecondary)
        }
        TextButton(onClick = onAccept) {
            Text("确认让出", fontSize = 13.sp, color = RpColors.BrandText)
        }
    }
}

@Composable
private fun StopComboHint(
    metrics: RpLayoutMetrics,
    modifier: Modifier = Modifier
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.25f).dp),
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(RpColors.Canvas.copy(alpha = 0.62f))
            .padding(
                horizontal = (metrics.smallSp * 0.55f).dp,
                vertical = (metrics.smallSp * 0.28f).dp
            )
    ) {
        RpKeycap(label = "A", sizeDp = metrics.keycapSizeDp * 0.78f)
        Text(
            text = "+",
            color = RpColors.TextSecondary,
            fontSize = (metrics.smallSp + 1f * metrics.scale).sp,
            fontWeight = FontWeight.Medium
        )
        RpKeycap(label = "B", sizeDp = metrics.keycapSizeDp * 0.78f)
        Text(
            text = "停止",
            color = RpColors.TextSecondary,
            fontSize = (metrics.smallSp + 0.5f * metrics.scale).sp,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun TakeoverOutcomeBanner(
    outcome: TakeoverOutcome,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    val retryable = outcome.status in setOf(
        TakeoverStatus.WAITING,
        TakeoverStatus.REJECTED,
        TakeoverStatus.EXPIRED,
        TakeoverStatus.SUPERSEDED,
        TakeoverStatus.CANCELLED
    )
    val level = if (outcome.status in setOf(
            TakeoverStatus.ACCEPTED,
            TakeoverStatus.RELEASED
        )
    ) {
        RpBannerLevel.INFO
    } else {
        RpBannerLevel.WARN
    }
    Column(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
    ) {
        RpBanner(
            text = outcome.displayMessage,
            level = level,
            fontSizeSp = 13f
        )
        if (retryable) {
            TextButton(onClick = onRetry) {
                Text("重试", color = RpColors.BrandText, fontSize = 13.sp)
            }
        }
    }
}
