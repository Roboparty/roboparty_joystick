// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.gamepad.controller.BuildConfig
import com.gamepad.controller.R
import com.gamepad.controller.data.model.enums.ConnectionStatus
import com.gamepad.controller.domain.model.AppRoute
import com.gamepad.controller.domain.model.AppSessionEvent
import com.gamepad.controller.domain.model.AppSessionState
import com.gamepad.controller.domain.model.ConfirmPageMode
import com.gamepad.controller.domain.model.DeviceSummaryFactory
import com.gamepad.controller.domain.model.DeviceDetailModelFactory
import com.gamepad.controller.domain.model.DeviceInfoInput
import com.gamepad.controller.domain.model.GlobalStatusInputFactory
import com.gamepad.controller.domain.model.GlobalStatusPolicy
import com.gamepad.controller.domain.model.HomeConfirmStatus
import com.gamepad.controller.domain.model.HomeInput
import com.gamepad.controller.domain.model.HomeUiModelFactory
import com.gamepad.controller.domain.model.MyDevicesDialogAction
import com.gamepad.controller.domain.model.MyDevicesDialogState
import com.gamepad.controller.domain.model.MyDevicesPolicy
import com.gamepad.controller.domain.model.MyDevicesPrimaryAction
import com.gamepad.controller.domain.model.ProtectionState
import com.gamepad.controller.domain.model.RawInput
import com.gamepad.controller.domain.model.RobotBodyStateMapper
import com.gamepad.controller.domain.model.SessionDirection
import com.gamepad.controller.domain.model.SettingsCenterPolicy
import com.gamepad.controller.domain.model.SpeedUiAvailability
import com.gamepad.controller.domain.model.StopSafetyPolicy
import com.gamepad.controller.domain.model.TakeoverOutcome
import com.gamepad.controller.domain.model.TakeoverRequest
import com.gamepad.controller.domain.model.TakeoverStatus
import com.gamepad.controller.domain.model.TerminalType
import com.gamepad.controller.domain.model.UiIntent
import com.gamepad.controller.presentation.RobotControlViewModel
import com.gamepad.controller.presentation.components.rp.RpBanner
import com.gamepad.controller.presentation.components.rp.RpBannerLevel
import com.gamepad.controller.presentation.loadtest.LoadTestController
import com.gamepad.controller.presentation.loadtest.LoadTestScreen
import com.gamepad.controller.presentation.platform.LocalAppClock
import com.gamepad.controller.presentation.platform.LocalRobotFrontPainter
import com.gamepad.controller.presentation.stage.HomeRobotStage
import com.gamepad.controller.presentation.stage.ControlRobotStage
import com.gamepad.controller.presentation.stage.NativeRobotStage
import com.gamepad.controller.presentation.stage.StageDrive
import com.gamepad.controller.presentation.stage.toStageSceneState
import com.gamepad.controller.presentation.stage.RobotStage
import com.gamepad.controller.presentation.theme.RpColors
import com.gamepad.controller.presentation.theme.RpLayout
import kotlinx.coroutines.flow.SharedFlow

/**
 * Android 宿主薄壳：收集 ViewModel 状态、注入 Android 舞台/资源/时钟后交给共享 [AppShell]。
 * 路由/首页/设置/我的设备/引导/确认/安全须知与桌面使用同一套共享页面和路由状态机。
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
    val skillUiState by viewModel.skillUiState.collectAsState()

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
        bodyStatus,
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
                bodyStatus = bodyStatus,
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

    val appShellActions = remember(viewModel) {
        object : AppShellActions {
            override val settingsInputEvents: SharedFlow<RawInput>
                get() = viewModel.settingsInputEvents

            override fun dispatchSession(event: AppSessionEvent, home: com.gamepad.controller.domain.model.HomeUiModel) =
                viewModel.dispatchSession(event, home)
            override fun handleBack(home: com.gamepad.controller.domain.model.HomeUiModel) =
                viewModel.handleBack(home)
            override fun onConfirmBack() = viewModel.onConfirmBack()
            override fun onConfirmPrimary() = viewModel.onConfirmPrimary()
            override fun onConfirmRetry() = viewModel.onConfirmRetry()
            override fun onConfirmDisconnect() = viewModel.onConfirmDisconnect()
            override fun onEstop() = viewModel.sendIntent(UiIntent.Estop)
            override fun onSafetyToggle(index: Int) = viewModel.onSafetyToggle(index)
            override fun onSafetyConfirm() = viewModel.onSafetyConfirm()
            override fun onSafetyCancel() = viewModel.onSafetyCancel()
            override fun onSafetyMoveFocus(direction: SessionDirection) =
                viewModel.onSafetyMoveFocus(direction)
            override fun onSafetyActivateFocused() = viewModel.onSafetyActivateFocused()
            override fun onMyDevicesPrimaryAction(action: MyDevicesPrimaryAction) =
                viewModel.onMyDevicesPrimaryAction(action)
            override fun onMyDevicesRequestDisconnect() = viewModel.onMyDevicesRequestDisconnect()
            override fun onMyDevicesConnectBinding(ref: String) = viewModel.onMyDevicesConnectBinding(ref)
            override fun onMyDevicesDialogPrimary() = viewModel.onMyDevicesDialogPrimary()
            override fun onMyDevicesDialogSecondary() = viewModel.onMyDevicesDialogSecondary()
            override fun dismissMyDevicesDialog() = viewModel.dismissMyDevicesDialog()
            override fun refreshBindings() = viewModel.refreshBindings()
            override fun refreshTrust(targetKey: String?) = viewModel.refreshTrustDevices(targetKey)
            override fun revokeTrust(appKeyId: String, targetKey: String?) =
                viewModel.revokeTrustedDevice(appKeyId, targetKey)
            override fun setHapticsEnabled(enabled: Boolean) = viewModel.setHapticsEnabled(enabled)
            override fun showSettingsToast(message: String, warning: Boolean) =
                viewModel.showSettingsToast(message, warning)
            override fun onAboutVersionTap() = viewModel.onAboutVersionTap()
            override fun onAboutVersionLeft() = viewModel.onAboutVersionLeft()
            override fun setDeveloperModeEnabled(enabled: Boolean) =
                viewModel.setDeveloperModeEnabled(enabled)
            override fun setShowVirtualDebug(enabled: Boolean) = viewModel.setShowVirtualDebug(enabled)
            override fun addVirtualRobot(name: String): Boolean = viewModel.addVirtualRobot(name)
            override fun renameVirtualRobot(id: String, name: String): Boolean =
                viewModel.renameVirtualRobot(id, name)
            override fun removeVirtualRobot(id: String) = viewModel.removeVirtualRobot(id)
            override fun clearVirtualRobots() = viewModel.clearVirtualRobots()
            override fun refreshVirtualPrompt(id: String) = viewModel.refreshVirtualPrompt(id)
            override fun startVirtualPairing(id: String) = viewModel.startVirtualPairing(id)
            override fun setSettingsModalActive(active: Boolean) =
                viewModel.setSettingsModalActive(active)
        }
    }

    val currentUiState = uiState
    val currentSession = session
    val currentMetrics = metrics

    CompositionLocalProvider(
        LocalAppClock provides viewModel.appClock,
        LocalRobotFrontPainter provides painterResource(id = R.drawable.rp1_front)
    ) {
        AppShell(
            terminal = terminal,
            metrics = metrics,
            state = AppShellState(
                session = session,
                home = homeUi,
                globalStatus = globalStatus,
                deviceSummary = deviceSummary,
                deviceDetailModel = deviceDetailModel,
                myDevicesState = myDevicesState,
                myDevicesPrimary = myDevicesPrimary,
                myDevicesTrust = myDevicesTrust,
                myDevicesDialog = myDevicesDialog,
                safetyNotice = safetyNotice,
                confirmState = confirmState,
                bodyStatus = bodyStatus,
                appVersion = appVersion,
                showRobotInfoEntry = SettingsCenterPolicy.hasRobotInfo(
                    connected = uiState.isConnected,
                    hasPublicAbout = aboutState.publicAbout != null,
                    hasFullAbout = aboutState.fullAbout != null
                ),
                speedAvailability = speedAvailability,
                hapticsEnabled = hapticsEnabled,
                developerUiState = developerUiState,
                controlIntroToken = controlIntroToken,
                appBlocked = uiState.appBlocked,
                appBlockHintCount = uiState.appBlockHintCount,
                controlSafetyMaskVisible = controlSafetyMaskVisible,
                pairingFlowVisible = pairingPage.isFlowVisible,
                toastMessage = uiToast,
                toastWarning = uiToastWarning,
                navWidthDp = configuration.screenWidthDp * metrics.navWidthFraction,
                stopBusy = uiState.isEstopping
            ),
            actions = appShellActions,
            stageContent = { detailMode, stageMetrics, centerRequest, rightStickX, rightStickY, onViewChanged, modifier ->
                HomeRobotStage(
                    stage = robotStage,
                    detailMode = detailMode,
                    metrics = stageMetrics,
                    centerRequest = centerRequest,
                    onViewChanged = onViewChanged,
                    rightStickX = rightStickX,
                    rightStickY = rightStickY,
                    modifier = modifier
                )
            },
            discoveryContent = {
                DeviceDiscoveryRoute(
                    viewModel = viewModel,
                    metrics = metrics,
                    stage = robotStage,
                    modifier = Modifier.fillMaxSize()
                )
            },
            controlContent = {
                ControlWorkspaceRoute(
                    controller = viewModel.controlController,
                    home = homeUi,
                    metrics = metrics,
                    safetyNotice = safetyNotice,
                    onSafetyToggle = viewModel::onSafetyToggle,
                    onSafetyConfirm = viewModel::onSafetyConfirm,
                    onSafetyCancel = viewModel::onSafetyCancel,
                    inSession = confirmState.inSession,
                    validationError = validationError,
                    batteryPercent = batterySoc,
                    skillBusy = skillUiState.busy,
                    stageContent = { wsUi, driveX, driveY, driveYaw, stageModifier ->
                        ControlRobotStage(
                            stage = robotStage,
                            sceneState = remember(wsUi) { wsUi.toStageSceneState() },
                            metrics = metrics,
                            modifier = stageModifier,
                            drive = {
                                StageDrive(x = driveX, y = driveY, yaw = driveYaw)
                            }
                        )
                    },
                    modifier = Modifier.fillMaxSize()
                )
            },
            pairingContent = {
                PairingFlowRoute(
                    viewModel = viewModel,
                    metrics = metrics,
                    stage = robotStage,
                    modifier = Modifier.fillMaxSize()
                )
            },
            overlayContent = {
                val activeNotice = if (session.route == AppRoute.CONTROL && controlSafetyMaskVisible) {
                    null
                } else {
                    currentUiState.activeNotice
                }
                val takeoverOutcome = currentUiState.takeoverOutcome
                val takeoverRequest = currentUiState.takeoverRequest
                if (takeoverRequest != null || takeoverOutcome != null || activeNotice != null) {
                    val onControl = currentSession.route == AppRoute.CONTROL
                    val controlOpHeightDp = (configuration.screenHeightDp *
                        if (terminal == TerminalType.HANDHELD) 0.17f else 0.13f)
                        .coerceIn(66f, 112f)
                    Column(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        horizontalAlignment = if (onControl) Alignment.Start else Alignment.CenterHorizontally,
                        modifier = Modifier
                            .align(if (onControl) Alignment.TopStart else Alignment.TopCenter)
                            .padding(
                                start = if (onControl) (currentMetrics.contentPaddingDp * 1.4f).dp else 0.dp,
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

                currentUiState.pendingPairing?.let { identity ->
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
            },
            modifier = Modifier.fillMaxSize()
        )
    }
}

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
