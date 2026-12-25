// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.gamepad.controller.domain.model.AppOverlay
import com.gamepad.controller.domain.model.AppRoute
import com.gamepad.controller.domain.model.AppSessionEvent
import com.gamepad.controller.domain.model.AppSessionState
import com.gamepad.controller.domain.model.ConfirmFlowState
import com.gamepad.controller.domain.model.ConfirmPageMode
import com.gamepad.controller.domain.model.DeveloperUiState
import com.gamepad.controller.domain.model.DeviceDetailModel
import com.gamepad.controller.domain.model.DeviceSummary
import com.gamepad.controller.domain.model.GlobalStatusUi
import com.gamepad.controller.domain.model.GuideReturnTarget
import com.gamepad.controller.domain.model.GuideTopic
import com.gamepad.controller.domain.model.HomeCalloutAction
import com.gamepad.controller.domain.model.HomeUiModel
import com.gamepad.controller.domain.model.MyDevicesDialogAction
import com.gamepad.controller.domain.model.MyDevicesDialogState
import com.gamepad.controller.domain.model.MyDevicesPrimaryAction
import com.gamepad.controller.domain.model.MyDevicesPrimaryActionUi
import com.gamepad.controller.domain.model.MyDevicesState
import com.gamepad.controller.domain.model.RawInput
import com.gamepad.controller.domain.model.RawInputOrigin
import com.gamepad.controller.domain.model.RobotBodyStatusUi
import com.gamepad.controller.domain.model.SafetyNoticeState
import com.gamepad.controller.domain.model.SessionDirection
import com.gamepad.controller.domain.model.SettingsCenterPolicy
import com.gamepad.controller.domain.model.SpeedUiAvailability
import com.gamepad.controller.domain.model.TrustedDevicesState
import com.gamepad.controller.presentation.components.rp.DeviceDetailDialog
import com.gamepad.controller.presentation.components.rp.RpActionDialog
import com.gamepad.controller.presentation.components.rp.RpDialogAction
import com.gamepad.controller.presentation.components.rp.RpKeycap
import com.gamepad.controller.presentation.components.rp.RpToast
import com.gamepad.controller.presentation.components.settings.navigation.NavDirection
import com.gamepad.controller.presentation.components.settings.navigation.NavGestureEvent
import com.gamepad.controller.presentation.components.settings.navigation.SettingsNavGesture
import com.gamepad.controller.presentation.platform.LocalAppClock
import com.gamepad.controller.presentation.platform.PlatformBackHandler
import com.gamepad.controller.presentation.stage.StageView
import com.gamepad.controller.presentation.theme.RpColors
import com.gamepad.controller.presentation.theme.RpLayoutMetrics
import com.gamepad.controller.presentation.ui.UiTestAction
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch

/** 共享应用壳渲染所需的一次性状态快照（Android ViewModel 与桌面会话统一映射）。 */
data class AppShellState(
    val session: AppSessionState,
    val home: HomeUiModel,
    val globalStatus: GlobalStatusUi,
    val deviceSummary: DeviceSummary,
    val deviceDetailModel: DeviceDetailModel,
    val myDevicesState: MyDevicesState,
    val myDevicesPrimary: MyDevicesPrimaryActionUi,
    val myDevicesTrust: TrustedDevicesState,
    val myDevicesDialog: MyDevicesDialogState?,
    val safetyNotice: SafetyNoticeState,
    val confirmState: ConfirmFlowState,
    val bodyStatus: RobotBodyStatusUi,
    val appVersion: String,
    val showRobotInfoEntry: Boolean,
    val speedAvailability: SpeedUiAvailability,
    val hapticsEnabled: Boolean,
    val developerUiState: DeveloperUiState,
    val controlIntroToken: Int = 0,
    val appBlocked: Boolean = false,
    val appBlockHintCount: Int = 0,
    val controlSafetyMaskVisible: Boolean = false,
    val pairingFlowVisible: Boolean = false,
    val toastMessage: String? = null,
    val toastWarning: Boolean = false,
    val navWidthDp: Float = 0f,
    val stopBusy: Boolean = false,
    val controlHandlesSafety: Boolean = true
)

/** 共享应用壳向外发出的动作；默认空实现便于桌面只覆写已接入业务。 */
interface AppShellActions {
    val settingsInputEvents: SharedFlow<RawInput>? get() = null

    fun dispatchSession(event: AppSessionEvent, home: HomeUiModel) {}
    fun handleBack(home: HomeUiModel) {}
    fun onConfirmBack() {}
    fun onConfirmPrimary() {}
    fun onConfirmRetry() {}
    fun onConfirmDisconnect() {}
    fun onEstop() {}
    fun onSafetyToggle(index: Int) {}
    fun onSafetyConfirm() {}
    fun onSafetyCancel() {}
    fun onSafetyMoveFocus(direction: SessionDirection) {}
    fun onSafetyActivateFocused() {}
    fun onMyDevicesPrimaryAction(action: MyDevicesPrimaryAction) {}
    fun onMyDevicesRequestDisconnect() {}
    fun onMyDevicesConnectBinding(ref: String) {}
    fun onMyDevicesDialogPrimary() {}
    fun onMyDevicesDialogSecondary() {}
    fun dismissMyDevicesDialog() {}
    fun refreshBindings() {}
    fun refreshTrust(targetKey: String?) {}
    fun revokeTrust(appKeyId: String, targetKey: String?) {}
    fun setHapticsEnabled(enabled: Boolean) {}
    fun showSettingsToast(message: String, warning: Boolean) {}
    fun onAboutVersionTap() {}
    fun onAboutVersionLeft() {}
    fun setDeveloperModeEnabled(enabled: Boolean) {}
    fun setShowVirtualDebug(enabled: Boolean) {}
    fun addVirtualRobot(name: String): Boolean = false
    fun renameVirtualRobot(id: String, name: String): Boolean = false
    fun removeVirtualRobot(id: String) {}
    fun clearVirtualRobots() {}
    fun refreshVirtualPrompt(id: String) {}
    fun startVirtualPairing(id: String) {}
    fun setSettingsModalActive(active: Boolean) {}
}

/**
 * 共享应用壳：首页/设置/我的设备/引导/安全须知/确认/发现/控制路由与全局覆盖层。
 * Android 与桌面共用同一套路由和页面；平台差异通过 stage/discovery/control 插槽注入。
 */
@Composable
fun AppShell(
    terminal: com.gamepad.controller.domain.model.TerminalType,
    metrics: RpLayoutMetrics,
    state: AppShellState,
    actions: AppShellActions,
    stageContent: @Composable (
        detailMode: Boolean,
        metrics: RpLayoutMetrics,
        centerRequest: Int,
        rightStickX: Float,
        rightStickY: Float,
        onViewChanged: (StageView) -> Unit,
        modifier: Modifier
    ) -> Unit,
    discoveryContent: @Composable () -> Unit,
    controlContent: @Composable () -> Unit,
    pairingContent: (@Composable () -> Unit)? = null,
    overlayContent: @Composable BoxScope.() -> Unit = {},
    modifier: Modifier = Modifier
) {
    val session = state.session
    val homeUi = state.home
    val deviceSummary = state.deviceSummary
    val appVersion = state.appVersion
    val metricsHasGamepad = metrics.hasGamepad
    val clock = LocalAppClock.current

    var showDeviceDetail by remember { mutableStateOf(false) }
    var myDevicesDialogFocus by remember { mutableStateOf(RpDialogAction.SECONDARY) }
    LaunchedEffect(state.myDevicesDialog) {
        myDevicesDialogFocus = if (state.myDevicesDialog?.secondaryLabel != null) {
            RpDialogAction.SECONDARY
        } else {
            RpDialogAction.PRIMARY
        }
    }

    val controlInputActive = session.route == AppRoute.CONTROL && !state.safetyNotice.visible
    DisposableEffect(controlInputActive) {
        actions.setSettingsModalActive(!controlInputActive)
        onDispose { }
    }
    DisposableEffect(Unit) {
        onDispose { actions.setSettingsModalActive(false) }
    }

    PlatformBackHandler {
        if (showDeviceDetail) {
            showDeviceDetail = false
        } else {
            actions.handleBack(homeUi)
        }
    }

    var showPadBlockedDialog by remember { mutableStateOf(false) }
    LaunchedEffect(state.appBlocked) {
        showPadBlockedDialog = state.appBlocked
    }
    LaunchedEffect(state.appBlockHintCount) {
        if (state.appBlocked) showPadBlockedDialog = true
    }

    val currentSession by rememberUpdatedState(session)
    val currentHome by rememberUpdatedState(homeUi)
    val currentHasGamepad by rememberUpdatedState(metricsHasGamepad)
    val currentShowDeviceDetail by rememberUpdatedState(showDeviceDetail)
    val currentMyDevicesDialog by rememberUpdatedState(state.myDevicesDialog)
    val currentSafetyNotice by rememberUpdatedState(state.safetyNotice)
    var homeRightStickX by remember { mutableStateOf(0f) }
    var homeRightStickY by remember { mutableStateOf(0f) }

    val homeEvent: (AppSessionEvent) -> Unit = { event ->
        when {
            event is AppSessionEvent.CalloutClick &&
                event.action == HomeCalloutAction.OPEN_ABOUT &&
                homeUi.connected -> showDeviceDetail = true
            event is AppSessionEvent.CalloutClick &&
                event.action == HomeCalloutAction.OPEN_GUIDE_CONTROL &&
                !metricsHasGamepad -> {
                actions.dispatchSession(
                    AppSessionEvent.OpenGuide(
                        GuideTopic.JOYSTICK,
                        GuideReturnTarget.HOME_SHORTCUT
                    ),
                    homeUi
                )
            }
            else -> actions.dispatchSession(event, homeUi)
        }
    }

    val controlIntro = remember { Animatable(1f) }
    LaunchedEffect(state.controlIntroToken, session.route) {
        if (state.controlIntroToken > 0 && session.route == AppRoute.CONTROL) {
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
    val inputFlow = actions.settingsInputEvents
    LaunchedEffect(inputFlow) {
        if (inputFlow == null) return@LaunchedEffect
        suspend fun handleEvents(events: List<NavGestureEvent>) {
            events.forEach { event ->
                if (event == NavGestureEvent.Estop) {
                    actions.onEstop()
                    return@forEach
                }
                val dialog = currentMyDevicesDialog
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
                                actions.onMyDevicesDialogSecondary()
                            } else {
                                actions.onMyDevicesDialogPrimary()
                            }
                        }
                        NavGestureEvent.Back -> actions.dismissMyDevicesDialog()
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
                if (currentSafetyNotice.visible) {
                    when (event) {
                        is NavGestureEvent.Direction ->
                            actions.onSafetyMoveFocus(event.direction.toSessionDirection())
                        NavGestureEvent.Confirm -> actions.onSafetyActivateFocused()
                        NavGestureEvent.Back -> actions.onSafetyCancel()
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
                            actions.handleBack(currentHome)
                        }
                    } else {
                        actions.dispatchSession(sessionEvent, currentHome)
                    }
                }
            }
        }
        coroutineScope {
            launch {
                inputFlow.collect { input ->
                    if (input.isCancelEvent) {
                        mainNavGesture.reset()
                        homeRightStickX = 0f
                        homeRightStickY = 0f
                        return@collect
                    }
                    if (input.isAxisEvent) {
                        val onHomeStage = currentSession.route == AppRoute.HOME &&
                            currentSession.overlay == AppOverlay.NONE &&
                            !currentSession.detailMode
                        if (onHomeStage) {
                            homeRightStickX = input.axes.rx
                            homeRightStickY = input.axes.ry
                        } else if (homeRightStickX != 0f || homeRightStickY != 0f) {
                            homeRightStickX = 0f
                            homeRightStickY = 0f
                        }
                    }
                    val now = clock.uptimeMs()
                    val events = when {
                        input.isButtonEvent && input.button != null ->
                            mainNavGesture.onButton(input.button, input.isActionDown, now)
                        input.isAxisEvent -> mainNavGesture.onAxes(input.axes, now)
                        else -> emptyList()
                    }
                    val dialogOpen = currentMyDevicesDialog != null
                    val discoverOwnsNav = !dialogOpen && currentSession.route == AppRoute.DISCOVER
                    val settingsOwnsNav = !dialogOpen && currentSession.route == AppRoute.SETTINGS &&
                        !currentSession.subpageNavFocused &&
                        currentSession.overlay != AppOverlay.DEVICE_DROPDOWN
                    val myDevicesOwnsNav = !dialogOpen && currentSession.route == AppRoute.MY_DEVICES &&
                        !currentSession.subpageNavFocused &&
                        currentSession.overlay != AppOverlay.DEVICE_DROPDOWN
                    if (discoverOwnsNav || settingsOwnsNav || myDevicesOwnsNav) return@collect
                    val allowNavigation = currentHasGamepad ||
                        input.origin == RawInputOrigin.KEYBOARD
                    if (!allowNavigation) {
                        if (NavGestureEvent.Estop in events) actions.onEstop()
                        return@collect
                    }
                    handleEvents(events)
                }
            }
            launch {
                while (true) {
                    delay(25L)
                    val dialogOpen = currentMyDevicesDialog != null
                    val discoverOwnsNav = !dialogOpen && currentSession.route == AppRoute.DISCOVER
                    val settingsOwnsNav = !dialogOpen && currentSession.route == AppRoute.SETTINGS &&
                        !currentSession.subpageNavFocused &&
                        currentSession.overlay != AppOverlay.DEVICE_DROPDOWN
                    val myDevicesOwnsNav = !dialogOpen && currentSession.route == AppRoute.MY_DEVICES &&
                        !currentSession.subpageNavFocused &&
                        currentSession.overlay != AppOverlay.DEVICE_DROPDOWN
                    if (discoverOwnsNav || settingsOwnsNav || myDevicesOwnsNav) continue
                    val events = mainNavGesture.tick(clock.uptimeMs())
                    handleEvents(events)
                }
            }
        }
    }

    Box(
        modifier = modifier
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
                    globalStatus = state.globalStatus,
                    metrics = metrics,
                    stage = stageContent,
                    onEvent = homeEvent,
                    rightStickX = homeRightStickX,
                    rightStickY = homeRightStickY,
                    modifier = Modifier.fillMaxSize()
                )
                AppRoute.SETTINGS -> if (state.pairingFlowVisible && pairingContent != null) {
                    pairingContent()
                } else RpNavPaneRoute(
                    home = homeUi,
                    session = session,
                    globalStatus = state.globalStatus,
                    metrics = metrics,
                    onEvent = homeEvent,
                    modifier = Modifier.fillMaxSize()
                ) {
                    SettingsCenter(
                        terminal = terminal,
                        metrics = metrics,
                        initialTab = session.settingsTab,
                        speedAvailability = state.speedAvailability,
                        appVersion = appVersion,
                        showRobotInfoEntry = state.showRobotInfoEntry,
                        hapticsEnabled = state.hapticsEnabled,
                        onHapticsChanged = actions::setHapticsEnabled,
                        onBack = { actions.dispatchSession(AppSessionEvent.Back, homeUi) },
                        onOpenSafety = {
                            actions.dispatchSession(
                                AppSessionEvent.OpenGuide(GuideTopic.SAFETY, GuideReturnTarget.SETTINGS),
                                homeUi
                            )
                        },
                        onOpenRobotInfo = { showDeviceDetail = true },
                        onToast = actions::showSettingsToast,
                        developerModeEnabled = state.developerUiState.enabled,
                        developerState = state.developerUiState,
                        onAboutVersionTap = actions::onAboutVersionTap,
                        onAboutVersionLeft = actions::onAboutVersionLeft,
                        onSetDeveloperMode = actions::setDeveloperModeEnabled,
                        onSetShowVirtualDebug = actions::setShowVirtualDebug,
                        onAddVirtualRobot = actions::addVirtualRobot,
                        onRenameVirtualRobot = actions::renameVirtualRobot,
                        onRemoveVirtualRobot = actions::removeVirtualRobot,
                        onClearVirtualRobots = actions::clearVirtualRobots,
                        onRefreshVirtualPrompt = actions::refreshVirtualPrompt,
                        onStartVirtualPairing = actions::startVirtualPairing,
                        settingsInputEvents = actions.settingsInputEvents,
                        onEstop = actions::onEstop,
                        externalOverlayOpen = showDeviceDetail,
                        onOverlayDismiss = { showDeviceDetail = false },
                        navFocused = session.subpageNavFocused ||
                            session.overlay == AppOverlay.DEVICE_DROPDOWN,
                        onRequestNavFocus = {
                            actions.dispatchSession(
                                AppSessionEvent.SetSubpageNavFocus(true),
                                homeUi
                            )
                        },
                        onTabChanged = { tab ->
                            actions.dispatchSession(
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
                    globalStatus = state.globalStatus,
                    metrics = metrics,
                    onEvent = homeEvent,
                    modifier = Modifier.fillMaxSize()
                ) {
                    MyDevicesRoute(
                        state = state.myDevicesState,
                        trust = state.myDevicesTrust,
                        primaryAction = state.myDevicesPrimary,
                        currentSummary = deviceSummary.takeIf { state.myDevicesState.current != null },
                        appVersion = appVersion,
                        speedLabel = SettingsCenterPolicy.effectiveSpeedLabel(state.speedAvailability),
                        metrics = metrics,
                        backFocused = session.backFocused,
                        reserveStopHint = homeUi.connected && metricsHasGamepad,
                        onBack = { actions.handleBack(homeUi) },
                        onSearchNew = {
                            actions.dispatchSession(AppSessionEvent.OpenRoute(AppRoute.DISCOVER), homeUi)
                        },
                        onPrimaryAction = {
                            actions.onMyDevicesPrimaryAction(state.myDevicesPrimary.action)
                        },
                        onRequestDisconnect = actions::onMyDevicesRequestDisconnect,
                        onConnectBinding = actions::onMyDevicesConnectBinding,
                        onRefreshBindings = actions::refreshBindings,
                        onRefreshTrust = actions::refreshTrust,
                        onRevokeTrust = actions::revokeTrust,
                        settingsInputEvents = actions.settingsInputEvents,
                        navFocused = session.subpageNavFocused ||
                            session.overlay == AppOverlay.DEVICE_DROPDOWN,
                        onRequestNavFocus = {
                            actions.dispatchSession(
                                AppSessionEvent.SetSubpageNavFocus(true),
                                homeUi
                            )
                        },
                        onEstop = actions::onEstop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                AppRoute.GUIDE, AppRoute.SAFETY -> RpNavPaneRoute(
                    home = homeUi,
                    session = session,
                    globalStatus = state.globalStatus,
                    metrics = metrics,
                    onEvent = homeEvent,
                    modifier = Modifier.fillMaxSize()
                ) {
                    GuideRoute(
                        session = session,
                        metrics = metrics,
                        onBack = { actions.handleBack(homeUi) },
                        onTopicClick = { topic ->
                            actions.dispatchSession(
                                AppSessionEvent.GuideTopicClick(topic),
                                homeUi
                            )
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }
                AppRoute.DISCOVER -> discoveryContent()
                AppRoute.CONFIRM -> ConfirmRoute(
                    confirmState = state.confirmState,
                    bodyStatus = state.bodyStatus,
                    device = deviceSummary,
                    stopBusy = state.stopBusy,
                    metrics = metrics,
                    stage = { _, stageModifier ->
                        stageContent(
                            false,
                            metrics,
                            0,
                            0f,
                            0f,
                            {},
                            stageModifier
                        )
                    },
                    onOpenDeviceDetail = { showDeviceDetail = true },
                    onBack = actions::onConfirmBack,
                    onPrimary = actions::onConfirmPrimary,
                    onRetry = actions::onConfirmRetry,
                    onDisconnect = actions::onConfirmDisconnect,
                    onEstop = actions::onEstop,
                    modifier = Modifier.fillMaxSize()
                )
                AppRoute.CONTROL -> controlContent()
            }
        }

        if (session.overlay == AppOverlay.DEVICE_DROPDOWN) {
            DeviceDropdownOverlay(
                home = homeUi,
                session = session,
                metrics = metrics,
                navWidth = state.navWidthDp.dp,
                onEvent = homeEvent,
                modifier = Modifier.align(Alignment.TopStart)
            )
        }

        if (session.route != AppRoute.CONTROL && homeUi.connected && metricsHasGamepad) {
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

        overlayContent()

        if (showPadBlockedDialog && state.appBlocked) {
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

        if (showDeviceDetail) {
            DeviceDetailDialog(
                model = state.deviceDetailModel,
                metrics = metrics,
                onClose = { showDeviceDetail = false },
                focusedAction = RpDialogAction.PRIMARY
            )
        }

        state.myDevicesDialog?.let { dialog ->
            RpActionDialog(
                title = dialog.title,
                message = dialog.message,
                primaryLabel = dialog.primaryLabel,
                secondaryLabel = dialog.secondaryLabel,
                primaryDanger = dialog.primaryDanger,
                focusedAction = myDevicesDialogFocus,
                onPrimary = actions::onMyDevicesDialogPrimary,
                onSecondary = actions::onMyDevicesDialogSecondary,
                onDismiss = actions::dismissMyDevicesDialog,
                metrics = metrics,
                modifier = Modifier.fillMaxSize().zIndex(20f)
            )
        }

        if (session.route != AppRoute.CONTROL || !state.controlHandlesSafety) {
            SafetyNoticeModal(
                state = state.safetyNotice,
                metrics = metrics,
                onToggle = actions::onSafetyToggle,
                onConfirm = actions::onSafetyConfirm,
                onCancel = actions::onSafetyCancel,
                modifier = Modifier.fillMaxSize()
            )
        }

        if (state.toastMessage != null && !state.controlSafetyMaskVisible) {
            UiTestAction(
                id = "app.toast",
                enabled = false,
                text = state.toastMessage,
                kind = "status"
            )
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
                text = state.toastMessage,
                metrics = metrics,
                warning = state.toastWarning,
                modifier = toastModifier
            )
        }
    }
}

private fun NavDirection.toSessionDirection(): SessionDirection = when (this) {
    NavDirection.UP -> SessionDirection.UP
    NavDirection.DOWN -> SessionDirection.DOWN
    NavDirection.LEFT -> SessionDirection.LEFT
    NavDirection.RIGHT -> SessionDirection.RIGHT
}

@Composable
private fun StopComboHint(
    metrics: RpLayoutMetrics,
    modifier: Modifier = Modifier
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(
            (metrics.smallSp * 0.25f).dp
        ),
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
