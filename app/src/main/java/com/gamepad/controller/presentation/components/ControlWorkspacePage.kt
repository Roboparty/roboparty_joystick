// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AccessibilityNew
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DirectionsRun
import androidx.compose.material.icons.filled.DirectionsWalk
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.gamepad.controller.data.model.DeviceProfile
import com.gamepad.controller.domain.model.TerminalType
import com.gamepad.controller.domain.model.ControlCameraView
import com.gamepad.controller.domain.model.ControlConfirmKind
import com.gamepad.controller.domain.model.ControlConfirmRequest
import com.gamepad.controller.domain.model.ControlModeOption
import com.gamepad.controller.domain.model.ControlMotionKind
import com.gamepad.controller.domain.model.ControlStep
import com.gamepad.controller.domain.model.ControlStepperRole
import com.gamepad.controller.domain.model.ControlWorkspaceInput
import com.gamepad.controller.domain.model.ConfirmPageMode
import com.gamepad.controller.domain.model.ControlWorkspacePolicy
import com.gamepad.controller.domain.model.ControlWorkspaceUi
import com.gamepad.controller.domain.model.EndControlState
import com.gamepad.controller.domain.model.EndControlStep
import com.gamepad.controller.domain.model.GlobalStatusInputFactory
import com.gamepad.controller.domain.model.GlobalStatusPolicy
import com.gamepad.controller.domain.model.GlobalStatusTone
import com.gamepad.controller.domain.model.GlobalStatusUi
import com.gamepad.controller.domain.model.HomeUiModel
import com.gamepad.controller.domain.model.InferenceRestartState
import com.gamepad.controller.domain.model.ProtectionState
import com.gamepad.controller.domain.model.ProtectionUi
import com.gamepad.controller.domain.model.SafetyNoticeState
import com.gamepad.controller.domain.model.SkillExecutionPolicy
import com.gamepad.controller.domain.model.StickMath
import com.gamepad.controller.domain.model.StopFeedbackMode
import com.gamepad.controller.domain.model.StopFeedbackState
import com.gamepad.controller.domain.model.StopFeedbackUi
import com.gamepad.controller.domain.model.StopFeedbackUiFactory
import com.gamepad.controller.domain.model.StopSafetyPolicy
import com.gamepad.controller.domain.model.StopStepStatus
import com.gamepad.controller.domain.model.UiIntent
import com.gamepad.controller.presentation.RobotControlViewModel
import com.gamepad.controller.presentation.components.rp.RpKeycap
import com.gamepad.controller.presentation.components.rp.RpPrimaryButton
import com.gamepad.controller.presentation.components.rp.RpSecondaryButton
import com.gamepad.controller.presentation.stage.ControlRobotStage
import com.gamepad.controller.presentation.stage.RobotStage
import com.gamepad.controller.presentation.stage.toStageSceneState
import com.gamepad.controller.presentation.theme.RpColors
import com.gamepad.controller.presentation.theme.RpLayoutMetrics
import kotlin.math.min

/**
 * 控制工作台（T-10/T-10b/T-11b/T-13/T-14 的控制 HUD）。
 *
 * 单一自适应布局：深色全屏 HUD 叠在原生 3D 控制舞台之上；掌机/平板只在
 * 转向控件、模式菜单与键帽提示处做局部差异分支。四态/确认/门禁/3D 冻结与
 * 模式标签全部来自 [ControlWorkspacePolicy] 与真实 deploy 状态快照。
 */
@Composable
fun ControlWorkspaceRoute(
    viewModel: RobotControlViewModel,
    home: HomeUiModel,
    metrics: RpLayoutMetrics,
    stage: RobotStage,
    safetyNotice: SafetyNoticeState,
    onSafetyToggle: (Int) -> Unit,
    onSafetyConfirm: () -> Unit,
    onSafetyCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsState()
    val skillState by viewModel.skillState.collectAsState()
    val confirmState by viewModel.confirmState.collectAsState()
    val skillUiState by viewModel.skillUiState.collectAsState()
    val pending by viewModel.controlWorkspacePending.collectAsState()
    val dialog by viewModel.controlWorkspaceDialog.collectAsState()
    val cameraView by viewModel.controlWorkspaceView.collectAsState()
    val moving by viewModel.controlMoving.collectAsState()
    val stopFeedback by viewModel.stopFeedback.collectAsState()
    val endControl by viewModel.endControlState.collectAsState()
    val connected = uiState.isConnected

    val input = ControlWorkspacePolicy.workspaceInput(
        connected = connected,
        skillState = skillState,
        inference = uiState.inference,
        leaseState = uiState.leaseState,
        stopFeedback = stopFeedback,
        controlStopLatched = uiState.controlStopLatched,
        appBlocked = uiState.appBlocked,
        safetyModalVisible = safetyNotice.visible,
        inSession = confirmState.inSession,
        requestPendingLabel = pending?.label,
        protectFailed = uiState.protectFailed,
        protectionState = uiState.protectionState,
        stateUnknown = uiState.stateUnknown,
        staleSyncError = uiState.stateSyncError,
        skillLocked = SkillExecutionPolicy.isLocked(skillState),
        skillBusy = skillUiState.busy,
        movingInput = moving,
        view = cameraView
    )
    val wsUi = remember(input) { ControlWorkspacePolicy.derive(input) }
    val sceneState = remember(wsUi) { wsUi.toStageSceneState() }
    val stopUi = remember(stopFeedback, connected) {
        StopFeedbackUiFactory.derive(stopFeedback, connected)
    }
    val stopButtonLabel = StopSafetyPolicy.stopButtonLabel(connected, stopFeedback)
    val validationError = confirmState.failure != null ||
        confirmState.mode == ConfirmPageMode.VALIDATION_ERROR
    val globalStatus = remember(
        uiState,
        stopFeedback,
        skillState,
        confirmState,
        validationError,
        home.batteryPercent
    ) {
        GlobalStatusPolicy.derive(
            GlobalStatusInputFactory.from(
                connected = connected,
                inSession = confirmState.inSession,
                uiState = uiState,
                stopFeedback = stopFeedback,
                skillState = skillState,
                validationError = validationError,
                batterySocPercent = home.batteryPercent?.toFloat(),
                onControl = true
            )
        )
    }
    var dismissedProtection by remember(uiState.protectionState) { mutableStateOf(false) }
    val protectionVisible = wsUi.protection != null && !dismissedProtection
    val stateUnknownUi = if (wsUi.stateErrorVisible) {
        val terminated = wsUi.inferenceTerminated
        when {
            terminated != null -> ProtectionUi(
                title = terminated.title,
                description = terminated.description,
                danger = true,
                showResync = false,
                showRestartInference = true
            )
            wsUi.body.state == com.gamepad.controller.domain.model.RobotBodyState.STALE -> ProtectionUi(
                title = "机器人状态过期",
                description = "机器人状态快照已过期，无法确认当前本体状态，已暂停操控并冻结画面。请重新同步当前状态。",
                danger = true,
                showResync = true
            )
            else -> ProtectionUi(
                title = "机器人状态未知",
                description = "未收到机器人确认返回，已暂停操控并冻结画面。请重新同步当前状态，禁止本地清除未知标志。",
                danger = true,
                showResync = true
            )
        }
    } else null
    val stopMaskVisible = !safetyNotice.visible && (
        !connected || stopUi.unreachable ||
            stopUi.activePending || stopUi.unconfirmed ||
            protectionVisible ||
            wsUi.stateErrorVisible ||
            (pending != null && stopUi.mode == com.gamepad.controller.domain.model.StopFeedbackMode.NONE) ||
            wsUi.input.stoppedLocked
        )

    LaunchedEffect(wsUi.canDrive) {
        if (!wsUi.canDrive) {
            viewModel.onJoystickTouchRelease()
            viewModel.onTurnLeftTouch(false)
            viewModel.onTurnRightTouch(false)
            viewModel.onYawStickRelease()
        }
    }
    DisposableEffect(Unit) {
        onDispose { viewModel.onControlWorkspaceLeft() }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(RpColors.Canvas)
    ) {
        val handheld = metrics.terminal == TerminalType.HANDHELD
        val opHeight = (maxHeight.value * if (handheld) 0.17f else 0.13f)
            .coerceIn(66f, 112f)
            .dp
        val stickSize = min(
            min(maxWidth.value * 0.23f, maxHeight.value * 0.40f),
            if (handheld) 164f else 224f
        ).coerceAtLeast(116f).dp
        val horizontalPad = (metrics.contentPaddingDp * 1.4f).dp
        val bottomPad = (metrics.contentPaddingDp * 1.5f).dp
        val alertMaxWidth = maxWidth * 0.6f

        // ---- 3D 控制舞台（全屏背景） ----
        ControlRobotStage(
            stage = stage,
            sceneState = sceneState,
            metrics = metrics,
            modifier = Modifier.fillMaxSize()
        )
        // 顶部/底部渐变压暗，保证深色 HUD 可读。
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height((opHeight.value + 28f).dp)
                .align(Alignment.TopCenter)
                .background(
                    Brush.verticalGradient(
                        listOf(RpColors.Canvas.copy(alpha = 0.82f), Color.Transparent)
                    )
                )
        )

        // ---- 工作区浮层控件 ----
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = opHeight)
        ) {
            // 左侧移动摇杆
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = horizontalPad, bottom = bottomPad),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                JoystickDisc(
                    stickX = { viewModel.sticks.leftX },
                    stickY = { viewModel.sticks.leftY },
                    onMove = { x, y -> viewModel.onJoystickTouchMove(x, y) },
                    onRelease = { viewModel.onJoystickTouchRelease() },
                    modifier = Modifier.size(stickSize),
                    label = "control_move",
                    enabled = wsUi.canDrive,
                    onBlockedInteraction = { viewModel.onControlJoystickBlocked() },
                    darkTheme = true
                )
            }

            // 右侧转向控件：掌机 LT/RT 按住按钮 / 平板水平虚拟转向摇杆
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = horizontalPad, bottom = bottomPad)
            ) {
                if (handheld) {
                    HandheldTurnPad(
                        enabled = wsUi.canDrive,
                        metrics = metrics,
                        stickSize = stickSize,
                        onLeftChange = { viewModel.onTurnLeftTouch(it) },
                        onRightChange = { viewModel.onTurnRightTouch(it) }
                    )
                } else {
                    HorizontalYawStick(
                        enabled = wsUi.canDrive,
                        widthDp = (stickSize.value * 1.25f).dp,
                        heightDp = (stickSize.value * 0.50f).dp,
                        onYaw = { viewModel.onYawStickTouch(it) },
                        onRelease = { viewModel.onYawStickRelease() }
                    )
                }
            }

            // 顶部中央模式/策略显示 + 全局告警：同一纵向流式布局，避免互相遮挡。
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.42f).dp),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = (metrics.contentPaddingDp * 0.7f).dp)
                    .zIndex(12f)
            ) {
                if (handheld) {
                    HandheldModeBar(
                        mode = wsUi.mode,
                        metrics = metrics,
                        onOptionClick = viewModel::onControlWorkspaceModeClick
                    )
                } else {
                    TabletModeMenu(
                        mode = wsUi.mode,
                        metrics = metrics,
                        onOptionClick = viewModel::onControlWorkspaceModeClick
                    )
                }
                val statusAlert = globalStatus.alert
                val alertText = statusAlert?.text ?: wsUi.alert
                if (alertText != null) {
                    val fallbackTone = if (
                        wsUi.alert?.contains("失败") == true ||
                        wsUi.alert?.contains("未知") == true ||
                        wsUi.alert?.contains("中断") == true
                    ) {
                        GlobalStatusTone.DANGER
                    } else {
                        GlobalStatusTone.WARN
                    }
                    GsbAlertBanner(
                        text = alertText,
                        tone = statusAlert?.tone ?: fallbackTone,
                        metrics = metrics,
                        modifier = Modifier.widthIn(max = alertMaxWidth)
                    )
                }
            }

            // 右上角状态示意与运动标签
            ViewStatus(
                wsUi = wsUi,
                metrics = metrics,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(
                        top = (metrics.contentPaddingDp * 0.65f).dp,
                        end = horizontalPad
                    )
            )

            if (wsUi.rejectReason != null && !wsUi.canDrive && !wsUi.stateUnknown &&
                dialog == null && pending == null && !safetyNotice.visible &&
                !stopMaskVisible
            ) {
                // 门禁提示只作为底部小标签显示，不遮挡摇杆/转向控件；触摸被禁用时另有 toast。
                Text(
                    text = wsUi.rejectReason.orEmpty(),
                    color = RpColors.TextSoft,
                    fontSize = (metrics.smallSp - 0.5f).sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = (bottomPad.value + metrics.buttonHeightDp * 0.92f + 8f).dp)
                        .clip(RoundedCornerShape(50))
                        .background(RpColors.Canvas.copy(alpha = 0.72f))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }

        // ---- 顶部操作栏（常驻停止/返回/视角/状态步骤条/全局状态栏） ----
        ControlTopBar(
            wsUi = wsUi,
            home = home,
            globalStatus = globalStatus,
            pending = pending,
            dialog = dialog,
            safetyVisible = safetyNotice.visible,
            stopLabel = stopButtonLabel,
            stopUnreachable = (!connected || stopUi.unreachable) &&
                stopUi.mode != StopFeedbackMode.CONFIRMED,
            stopInProgress = stopUi.activePending || uiState.isEstopping,
            metrics = metrics,
            opHeight = opHeight,
            onBackHome = viewModel::onControlWorkspaceReturnHome,
            onViewSelect = viewModel::onControlWorkspaceToggleView,
            onStepClick = viewModel::onControlWorkspaceStateClick,
            onStop = viewModel::onControlWorkspaceStopMotion,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .zIndex(10f)
        )

        // ---- 等待机器人确认遮罩（位于停止按钮下方） ----
        if (pending != null && !safetyNotice.visible) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = opHeight)
                    .background(Color(0x66070A12))
                    .zIndex(4f),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy((metrics.baseSp * 0.6f).dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape((metrics.cornerRadiusDp * 1.2f).dp))
                        .background(RpColors.Surface)
                        .border(
                            1.dp,
                            RpColors.Edge,
                            RoundedCornerShape((metrics.cornerRadiusDp * 1.2f).dp)
                        )
                        .padding(
                            horizontal = (metrics.contentPaddingDp * 1.5f).dp,
                            vertical = (metrics.contentPaddingDp * 1.1f).dp
                        )
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size((metrics.baseSp * 1.5f).dp),
                        color = RpColors.BrandText,
                        strokeWidth = 2.dp
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "正在等待机器人确认",
                            color = RpColors.TextPrimary,
                            fontSize = (metrics.baseSp + 1f).sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "正在处理「${pending?.label.orEmpty()}」请求，请稍候。",
                            color = RpColors.TextSecondary,
                            fontSize = metrics.smallSp.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // ---- 停止/断连/保护/状态未知/已停止 状态遮罩（始终位于 topbar 停止按钮下方） ----
        if (stopMaskVisible) {
            ControlSafetyStatusMask(
                connected = connected,
                stopUi = stopUi,
                protection = if (protectionVisible) wsUi.protection else null,
                stateUnknown = stateUnknownUi,
                endControl = endControl,
                pending = pending,
                stoppedLocked = wsUi.input.stoppedLocked,
                stopRequested = stopFeedback.stage != com.gamepad.controller.domain.model.StopStage.IDLE,
                metrics = metrics,
                onRetryStop = viewModel::onControlWorkspaceStopMotion,
                onResync = viewModel::onControlWorkspaceResync,
                onRestartInference = { viewModel.sendIntent(UiIntent.RestartInference) },
                restartInferencePending = uiState.inferenceRestartState == InferenceRestartState.REQUESTED,
                onUnlockStop = viewModel::onControlWorkspaceUnlockStop,
                onEndControl = viewModel::onControlWorkspaceEndControl,
                onExitAfterDisconnect = viewModel::onControlWorkspaceExitAfterDisconnect,
                onDismissProtection = { dismissedProtection = true },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = opHeight)
                    .zIndex(4f)
            )
        }

        // ---- 正常/结束控制入口（底部中央，不遮挡左右操控控件） ----
        if (!stopMaskVisible && !safetyNotice.visible && dialog == null && pending == null) {
            EndControlEntryButton(
                enabled = connected && confirmState.inSession,
                metrics = metrics,
                onClick = viewModel::onControlWorkspaceEndControl,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = bottomPad)
                    .zIndex(8f)
            )
        }

        // ---- 结束控制：吊绳确认弹窗（位于停止按钮下方；停止按钮仍可点） ----
        if (endControl.awaitingHoistConfirm && !safetyNotice.visible && dialog == null) {
            EndControlHoistOverlay(
                metrics = metrics,
                onConfirm = viewModel::onEndControlHoistConfirm,
                onCancel = viewModel::onEndControlCancel,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = opHeight)
                    .zIndex(7f)
            )
        }

        // ---- 状态切换确认弹窗（位于停止按钮下方，与 HTML 层级一致） ----
        dialog?.let { request ->
            ControlConfirmOverlay(
                request = request,
                metrics = metrics,
                onConfirm = viewModel::onControlWorkspaceDialogConfirm,
                onCancel = viewModel::onControlWorkspaceDialogCancel,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = opHeight)
                    .zIndex(6f)
            )
        }

        // ---- T-01 安全须知：在控制页内绘制于操作栏下方，保持停止按钮可点 ----
        if (safetyNotice.visible) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = opHeight)
                    .zIndex(5f)
            ) {
                SafetyNoticeModal(
                    state = safetyNotice,
                    metrics = metrics,
                    onToggle = onSafetyToggle,
                    onConfirm = onSafetyConfirm,
                    onCancel = onSafetyCancel,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}

@Composable
private fun ControlTopBar(
    wsUi: ControlWorkspaceUi,
    home: HomeUiModel,
    globalStatus: GlobalStatusUi,
    pending: com.gamepad.controller.domain.model.ControlPendingRequest?,
    dialog: ControlConfirmRequest?,
    safetyVisible: Boolean,
    stopLabel: String,
    stopUnreachable: Boolean,
    stopInProgress: Boolean,
    metrics: RpLayoutMetrics,
    opHeight: androidx.compose.ui.unit.Dp,
    onBackHome: () -> Unit,
    onViewSelect: (ControlCameraView) -> Unit,
    onStepClick: (ControlStep) -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier
) {
    val controlsHeight = (opHeight.value * 0.46f).dp
    val clickableOp = dialog == null && pending == null && !safetyVisible
    Row(
        modifier = modifier
            .height(opHeight)
            .background(RpColors.Sidebar.copy(alpha = 0.90f))
            .padding(horizontal = (metrics.contentPaddingDp * 0.85f).dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
            verticalArrangement = Arrangement.Center
        ) {
            ControlStatusBar(
                wsUi = wsUi,
                home = home,
                globalStatus = globalStatus,
                metrics = metrics,
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.35f).dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                BackHomeButton(
                    enabled = wsUi.canReturnHome && clickableOp,
                    metrics = metrics,
                    heightDp = controlsHeight,
                    onClick = onBackHome
                )
                ViewSwitch(
                    selected = wsUi.input.view,
                    enabled = wsUi.viewSwitchEnabled && clickableOp,
                    metrics = metrics,
                    heightDp = controlsHeight,
                    onSelect = onViewSelect
                )
            }
        }

        Box(
            modifier = Modifier
                .padding(horizontal = (metrics.smallSp * 0.45f).dp)
                .alpha(if (clickableOp) 1f else 0.5f)
        ) {
            StateStepper(
                wsUi = wsUi,
                metrics = metrics,
                opHeight = opHeight,
                enabled = clickableOp,
                onStepClick = onStepClick
            )
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
            contentAlignment = Alignment.CenterEnd
        ) {
            StopMotionButton(
                label = stopLabel,
                unreachable = stopUnreachable,
                inProgress = stopInProgress,
                metrics = metrics,
                heightDp = (opHeight.value * 0.68f).dp,
                onClick = onStop
            )
        }
    }
}

@Composable
private fun ControlStatusBar(
    wsUi: ControlWorkspaceUi,
    home: HomeUiModel,
    globalStatus: GlobalStatusUi,
    metrics: RpLayoutMetrics,
    modifier: Modifier = Modifier
) {
    val connected = wsUi.input.connected
    val dotColor = when {
        !connected -> RpColors.DangerHover
        globalStatus.stateFault || wsUi.stateErrorVisible || wsUi.input.protectFailed -> RpColors.DangerHover
        wsUi.body.state == com.gamepad.controller.domain.model.RobotBodyState.ENABLED ||
            wsUi.body.state == com.gamepad.controller.domain.model.RobotBodyState.INFERENCE ->
            RpColors.OkFg
        else -> RpColors.TextMuted
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.32f).dp),
        modifier = modifier
    ) {
        Box(
            modifier = Modifier
                .size((metrics.smallSp * 0.55f).dp)
                .clip(CircleShape)
                .background(dotColor)
        )
        Text(
            text = if (connected) home.deviceTitle else "未连接",
            color = RpColors.TextPrimary,
            fontSize = (metrics.smallSp + 0.5f * metrics.scale).sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false)
        )
        if (connected) {
            Text(
                text = home.linkLabel,
                color = RpColors.TextSecondary,
                fontSize = metrics.smallSp.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(0.9f, fill = false)
            )
            globalStatus.battery?.let { battery ->
                GsbBatteryPill(
                    percent = battery.percent,
                    level = battery.level,
                    metrics = metrics
                )
            }
        }
        Text(
            text = globalStatus.stateLabelOverride
                ?: if (wsUi.staleSyncing) "正在同步状态…" else wsUi.body.label,
            color = if (globalStatus.stateFault || wsUi.stateErrorVisible) RpColors.DangerFg else RpColors.TextSoft,
            fontSize = metrics.smallSp.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(0.8f, fill = false)
        )
    }
}

@Composable
private fun BackHomeButton(
    enabled: Boolean,
    metrics: RpLayoutMetrics,
    heightDp: androidx.compose.ui.unit.Dp,
    onClick: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .height(heightDp)
            .clip(RoundedCornerShape((metrics.cornerRadiusDp * 0.7f).dp))
            .background(Color(0x16FFFFFF))
            .clickable(enabled = enabled, onClick = onClick)
            .alpha(if (enabled) 1f else 0.4f)
            .padding(horizontal = 7.dp)
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
            contentDescription = "返回首页",
            tint = RpColors.TextPrimary,
            modifier = Modifier.size((metrics.smallSp + 4f * metrics.scale).dp)
        )
        Text(
            text = "首页",
            color = RpColors.TextPrimary,
            fontSize = (metrics.smallSp + 1.5f * metrics.scale).sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1
        )
    }
}

@Composable
private fun ViewSwitch(
    selected: ControlCameraView,
    enabled: Boolean,
    metrics: RpLayoutMetrics,
    heightDp: androidx.compose.ui.unit.Dp,
    onSelect: (ControlCameraView) -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .height(heightDp)
            .clip(RoundedCornerShape((metrics.cornerRadiusDp * 0.8f).dp))
            .background(Color(0xD9111317))
            .padding(2.dp)
            .alpha(if (enabled) 1f else 0.5f)
    ) {
        ControlCameraView.entries.forEach { view ->
            val active = view == selected
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                modifier = Modifier
                    .fillMaxHeight()
                    .clip(RoundedCornerShape((metrics.cornerRadiusDp * 0.65f).dp))
                    .background(if (active) Color(0xFF464B52) else Color.Transparent)
                    .clickable(enabled = enabled) { onSelect(view) }
                    .padding(horizontal = 6.dp)
            ) {
                Icon(
                    imageVector = if (view == ControlCameraView.THIRD) {
                        Icons.Filled.AccessibilityNew
                    } else {
                        Icons.Filled.Videocam
                    },
                    contentDescription = null,
                    tint = if (active) Color.White else RpColors.TextSoft,
                    modifier = Modifier.size((metrics.smallSp + 2f * metrics.scale).dp)
                )
                Text(
                    text = view.label,
                    color = if (active) Color.White else RpColors.TextSoft,
                    fontSize = maxOf(metrics.smallSp - 0.5f * metrics.scale, 9f).sp,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun StateStepper(
    wsUi: ControlWorkspaceUi,
    metrics: RpLayoutMetrics,
    opHeight: androidx.compose.ui.unit.Dp,
    enabled: Boolean,
    onStepClick: (ControlStep) -> Unit,
    modifier: Modifier = Modifier
) {
    val handheld = metrics.terminal == TerminalType.HANDHELD
    val pillHeight = (opHeight.value * 0.66f).dp
    val pillShape = RoundedCornerShape((metrics.cornerRadiusDp * 0.9f).dp)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        modifier = modifier
            .height((opHeight.value * 0.78f).dp)
            .clip(RoundedCornerShape((metrics.cornerRadiusDp * 1.05f).dp))
            .background(Color(0xFF111214))
            .padding(3.dp)
    ) {
        ControlStep.entries.forEach { step ->
            val role = wsUi.roleOf(step)
            val active = role == ControlStepperRole.ACTIVE
            val bg = when {
                active -> when (step) {
                    ControlStep.DISABLED -> Color(0xFF273245)
                    ControlStep.ENABLED -> Color(0xFF234B66)
                    ControlStep.RESET -> Color(0xFF51401F)
                    ControlStep.INFERENCE -> RpColors.Brand
                }
                role == ControlStepperRole.NEXT -> RpColors.BrandSoft
                role == ControlStepperRole.BACK -> Color(0x14FFFFFF)
                else -> Color.Transparent
            }
            val fg = when {
                active -> when (step) {
                    ControlStep.DISABLED -> Color(0xFFE2E8F0)
                    ControlStep.ENABLED -> Color(0xFF7DD3FC)
                    ControlStep.RESET -> Color(0xFFFCD34D)
                    ControlStep.INFERENCE -> Color.White
                }
                role == ControlStepperRole.NEXT -> RpColors.BrandText
                role == ControlStepperRole.BACK -> RpColors.TextSoft
                else -> RpColors.TextMuted
            }
            val keycap = when (step) {
                wsUi.keycapA -> "A"
                wsUi.keycapB -> "B"
                else -> null
            }
            val borderColor = when {
                active -> Color.White.copy(alpha = 0.12f)
                role == ControlStepperRole.NEXT -> RpColors.Brand.copy(alpha = 0.7f)
                else -> Color.Transparent
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                modifier = Modifier
                    .height(pillHeight)
                    .clip(pillShape)
                    .background(bg)
                    .border(1.dp, borderColor, pillShape)
                    .clickable(enabled = enabled) { onStepClick(step) }
                    .alpha(if (role == ControlStepperRole.LOCKED) 0.55f else 1f)
                    .padding(horizontal = if (handheld) 7.dp else 10.dp)
            ) {
                if (active && (step == ControlStep.ENABLED || step == ControlStep.INFERENCE)) {
                    Box(
                        modifier = Modifier
                            .size((metrics.smallSp * 0.5f).dp)
                            .clip(CircleShape)
                            .background(if (step == ControlStep.INFERENCE) RpColors.Ok else RpColors.OkFg)
                    )
                    Spacer(Modifier.width(4.dp))
                }
                Text(
                    text = step.label,
                    color = fg,
                    fontSize = (metrics.smallSp + 2.5f * metrics.scale).sp,
                    fontWeight = if (active || role == ControlStepperRole.NEXT) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1
                )
                if (metrics.hasGamepad && keycap != null) {
                    Spacer(Modifier.width(4.dp))
                    RpKeycap(
                        label = keycap,
                        sizeDp = metrics.keycapSizeDp * 0.82f,
                        highlighted = keycap == "A" && role != ControlStepperRole.LOCKED,
                        modifier = Modifier.alpha(
                            if (role == ControlStepperRole.LOCKED) 0.45f else 1f
                        )
                    )
                }
            }
        }
    }
}

@Composable
private fun StopMotionButton(
    label: String,
    unreachable: Boolean,
    inProgress: Boolean,
    metrics: RpLayoutMetrics,
    heightDp: androidx.compose.ui.unit.Dp,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape((metrics.cornerRadiusDp * 0.9f).dp)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        modifier = Modifier
            .height(heightDp)
            .clip(shape)
            .background(
                if (!unreachable) {
                    Brush.verticalGradient(listOf(Color(0xFFE03131), Color(0xFFC92222)))
                } else {
                    Brush.verticalGradient(listOf(Color(0xFF7F1D1D), Color(0xFF5B1414)))
                }
            )
            .border(1.dp, Color(0x44FFA8A8), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = (metrics.smallSp * 0.95f).dp)
    ) {
        Icon(
            imageVector = Icons.Filled.Stop,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size((metrics.smallSp + 3f * metrics.scale).dp)
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = label,
            color = Color.White,
            fontSize = (metrics.smallSp + 3f * metrics.scale).sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}

@Composable
private fun ViewStatus(
    wsUi: ControlWorkspaceUi,
    metrics: RpLayoutMetrics,
    modifier: Modifier = Modifier
) {
    Column(
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = modifier
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(Color(0xD914171D))
                .border(1.dp, RpColors.Edge.copy(alpha = 0.6f), RoundedCornerShape(50))
                .padding(horizontal = 10.dp, vertical = 4.dp)
        ) {
            Text(
                text = "状态示意",
                color = RpColors.TextSoft,
                fontSize = (metrics.smallSp + 0.5f * metrics.scale).sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1
            )
            if (wsUi.stage.anomaly) {
                Text(
                    text = "异常冻结",
                    color = RpColors.DangerFg,
                    fontSize = (metrics.smallSp - 0.5f * metrics.scale).sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
            }
        }
        if (wsUi.stage.motionActive) {
            Text(
                text = "${wsUi.mode.label}中",
                color = Color.White,
                fontSize = metrics.smallSp.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Color(0xDB2563EB))
                    .border(1.dp, Color(0x5C93C5FD), RoundedCornerShape(50))
                    .padding(horizontal = 9.dp, vertical = 3.dp)
            )
        }
    }
}

@Composable
private fun modeIcon(kind: ControlMotionKind?): ImageVector = when (kind) {
    ControlMotionKind.RUN -> Icons.Filled.DirectionsRun
    ControlMotionKind.FOLLOW -> Icons.Filled.FavoriteBorder
    else -> Icons.Filled.DirectionsWalk
}

@Composable
private fun HandheldModeBar(
    mode: com.gamepad.controller.domain.model.ControlModeUi,
    metrics: RpLayoutMetrics,
    onOptionClick: (ControlModeOption) -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier
                .clip(RoundedCornerShape((metrics.cornerRadiusDp * 1.1f).dp))
                .background(Color(0xE6232427))
                .border(1.dp, RpColors.Edge.copy(alpha = 0.45f), RoundedCornerShape((metrics.cornerRadiusDp * 1.1f).dp))
                .padding(4.dp)
        ) {
            if (mode.options.isEmpty()) {
                Text(
                    text = "策略未上报",
                    color = RpColors.TextSecondary,
                    fontSize = (metrics.smallSp + 1.5f * metrics.scale).sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            } else {
                mode.options.forEach { option ->
                    val selected = option.selected
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (selected) RpColors.Brand else Color(0x12FFFFFF))
                            .border(
                                1.dp,
                                if (selected) RpColors.BrandText.copy(alpha = 0.6f) else Color.Transparent,
                                RoundedCornerShape(50)
                            )
                            .clickable { onOptionClick(option) }
                            .alpha(if (selected) 1f else 0.72f)
                            .padding(horizontal = 11.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            imageVector = modeIcon(ControlMotionKind.fromPolicy(option.policy)),
                            contentDescription = null,
                            tint = if (selected) Color.White else RpColors.TextSecondary,
                            modifier = Modifier.size((metrics.smallSp + 3f * metrics.scale).dp)
                        )
                        Text(
                            text = option.label,
                            color = if (selected) Color.White else RpColors.TextSecondary,
                            fontSize = (metrics.smallSp + 2f * metrics.scale).sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1
                        )
                        if (option.known && option.label != option.policy) {
                            Text(
                                text = option.policy,
                                color = if (selected) Color.White.copy(alpha = 0.78f) else RpColors.TextMuted,
                                fontSize = maxOf(metrics.smallSp - 1f * metrics.scale, 8f).sp,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
        Text(
            text = "策略 ${mode.strategyText} · 由 deploy 上报",
            color = RpColors.TextSecondary.copy(alpha = 0.85f),
            fontSize = maxOf(metrics.smallSp - 1f * metrics.scale, 8f).sp,
            maxLines = 1,
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(RpColors.Canvas.copy(alpha = 0.62f))
                .padding(horizontal = 8.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun TabletModeMenu(
    mode: com.gamepad.controller.domain.model.ControlModeUi,
    metrics: RpLayoutMetrics,
    onOptionClick: (ControlModeOption) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val triggerHeight = (metrics.buttonHeightDp * 0.86f).dp
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.4f).dp),
            modifier = Modifier
                .height(triggerHeight)
                .clip(RoundedCornerShape(50))
                .background(Color(0xE61E2228))
                .border(
                    1.dp,
                    if (expanded) RpColors.Brand.copy(alpha = 0.8f) else RpColors.Edge.copy(alpha = 0.65f),
                    RoundedCornerShape(50)
                )
                .clickable { expanded = !expanded }
                .padding(horizontal = (metrics.smallSp * 0.9f).dp)
        ) {
            Box(
                modifier = Modifier
                    .size((metrics.smallSp * 0.55f).dp)
                    .clip(CircleShape)
                    .background(if (mode.hasMode) RpColors.BrandText else RpColors.TextMuted)
            )
            Icon(
                imageVector = modeIcon(mode.motion),
                contentDescription = null,
                tint = RpColors.TextSoft,
                modifier = Modifier.size((metrics.smallSp + 4f * metrics.scale).dp)
            )
            Text(
                text = mode.label,
                color = RpColors.TextPrimary,
                fontSize = (metrics.baseSp + 0.5f * metrics.scale).sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
            if (mode.activePolicy.isNotBlank()) {
                Text(
                    text = mode.strategyText,
                    color = RpColors.TextSecondary,
                    fontSize = maxOf(metrics.smallSp - 0.5f * metrics.scale, 9f).sp,
                    maxLines = 1
                )
            }
            Icon(
                imageVector = Icons.Filled.ExpandMore,
                contentDescription = "运动模式菜单",
                tint = RpColors.TextSecondary,
                modifier = Modifier
                    .size((metrics.smallSp + 4f * metrics.scale).dp)
                    .alpha(if (expanded) 0.55f else 1f)
            )
        }
        if (expanded) {
            Spacer(Modifier.height(6.dp))
            Column(
                verticalArrangement = Arrangement.spacedBy(3.dp),
                modifier = Modifier
                    .width((metrics.baseSp * 12f).dp)
                    .clip(RoundedCornerShape((metrics.cornerRadiusDp * 1.2f).dp))
                    .background(Color(0xF2121826))
                    .border(1.dp, RpColors.Edge, RoundedCornerShape((metrics.cornerRadiusDp * 1.2f).dp))
                    .padding(6.dp)
            ) {
                if (mode.options.isEmpty()) {
                    Text(
                        text = "策略未上报",
                        color = RpColors.TextSecondary,
                        fontSize = metrics.baseSp.sp,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                    )
                } else {
                    mode.options.forEach { option ->
                        val selected = option.selected
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape((metrics.cornerRadiusDp * 0.8f).dp))
                                .background(if (selected) RpColors.BrandSoft else Color.Transparent)
                                .clickable {
                                    if (selected) {
                                        expanded = false
                                    } else {
                                        onOptionClick(option)
                                        expanded = false
                                    }
                                }
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            Icon(
                                imageVector = modeIcon(ControlMotionKind.fromPolicy(option.policy)),
                                contentDescription = null,
                                tint = if (selected) RpColors.BrandText else RpColors.TextSecondary,
                                modifier = Modifier.size((metrics.smallSp + 4f * metrics.scale).dp)
                            )
                            Text(
                                text = option.label,
                                color = if (selected) Color.White else RpColors.TextPrimary,
                                fontSize = metrics.baseSp.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                modifier = Modifier.weight(1f)
                            )
                            if (option.label != option.policy) {
                                Text(
                                    text = option.policy,
                                    color = RpColors.TextSecondary,
                                    fontSize = (metrics.smallSp - 0.5f * metrics.scale).sp,
                                    maxLines = 1
                                )
                            }
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Filled.Check,
                                    contentDescription = null,
                                    tint = RpColors.BrandText,
                                    modifier = Modifier.size((metrics.smallSp + 3f * metrics.scale).dp)
                                )
                            }
                        }
                    }
                }
                Text(
                    text = "模式由 deploy 上报，仅展示当前真实状态",
                    color = RpColors.TextSecondary,
                    fontSize = maxOf(metrics.smallSp - 1f * metrics.scale, 9f).sp,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun HandheldTurnPad(
    enabled: Boolean,
    metrics: RpLayoutMetrics,
    stickSize: androidx.compose.ui.unit.Dp,
    onLeftChange: (Boolean) -> Unit,
    onRightChange: (Boolean) -> Unit
) {
    var leftPressed by remember { mutableStateOf(false) }
    var rightPressed by remember { mutableStateOf(false) }
    LaunchedEffect(enabled) {
        if (!enabled) {
            leftPressed = false
            rightPressed = false
        }
    }
    val buttonWidth = (stickSize.value * 0.78f).dp
    val buttonHeight = (stickSize.value * 0.62f).dp
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.7f).dp)
    ) {
        TurnButton(
            label = "左转",
            keycap = "LT",
            icon = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
            enabled = enabled,
            pressed = leftPressed,
            widthDp = buttonWidth,
            heightDp = buttonHeight,
            metrics = metrics,
            onPressedChange = {
                leftPressed = it
                onLeftChange(it)
            }
        )
        TurnButton(
            label = "右转",
            keycap = "RT",
            icon = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            enabled = enabled,
            pressed = rightPressed,
            widthDp = buttonWidth,
            heightDp = buttonHeight,
            metrics = metrics,
            onPressedChange = {
                rightPressed = it
                onRightChange(it)
            }
        )
    }
}

@Composable
private fun TurnButton(
    label: String,
    keycap: String,
    icon: ImageVector,
    enabled: Boolean,
    pressed: Boolean,
    widthDp: androidx.compose.ui.unit.Dp,
    heightDp: androidx.compose.ui.unit.Dp,
    metrics: RpLayoutMetrics,
    onPressedChange: (Boolean) -> Unit
) {
    val shape = RoundedCornerShape((metrics.cornerRadiusDp * 1.5f).dp)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .width(widthDp)
            .height(heightDp)
            .clip(shape)
            .background(
                if (pressed && enabled) {
                    Brush.verticalGradient(listOf(Color(0xFF2563EB), Color(0xFF1D4ED8)))
                } else {
                    Brush.verticalGradient(listOf(Color(0x593B82F6), Color(0xEB172544)))
                }
            )
            .border(
                2.dp,
                if (pressed && enabled) Color(0xFF93C5FD) else Color(0x6B3B82F6),
                shape
            )
            .alpha(if (enabled) 1f else 0.5f)
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    onPressedChange(true)
                    try {
                        waitForUpOrCancellation()
                    } finally {
                        onPressedChange(false)
                    }
                }
            }
            .padding(vertical = 8.dp, horizontal = 8.dp)
    ) {
        TriggerKeycap(
            label = keycap,
            enabled = enabled,
            metrics = metrics
        )
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (pressed && enabled) Color.White else Color(0xFFBFDBFE),
            modifier = Modifier.size((metrics.iconSizeDp * 1.7f).dp)
        )
        Text(
            text = label,
            color = RpColors.TextPrimary,
            fontSize = (metrics.smallSp + 2.5f * metrics.scale).sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}

@Composable
private fun TriggerKeycap(
    label: String,
    enabled: Boolean,
    metrics: RpLayoutMetrics
) {
    val shape = RoundedCornerShape((metrics.cornerRadiusDp * 0.45f).dp)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .height((metrics.keycapSizeDp * 0.82f).dp)
            .widthIn(min = (metrics.keycapSizeDp * 1.15f).dp)
            .clip(shape)
            .background(Color(0x26FFFFFF))
            .border(1.dp, Color(0x55FFFFFF), shape)
            .alpha(if (enabled) 1f else 0.45f)
            .padding(horizontal = 5.dp)
    ) {
        Text(
            text = label,
            color = RpColors.TextPrimary,
            fontSize = maxOf(metrics.smallSp - 0.5f * metrics.scale, 9f).sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}

@Composable
private fun HorizontalYawStick(
    enabled: Boolean,
    widthDp: androidx.compose.ui.unit.Dp,
    heightDp: androidx.compose.ui.unit.Dp,
    onYaw: (Float) -> Unit,
    onRelease: () -> Unit
) {
    var dragX by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(enabled) {
        if (!enabled) dragX = 0f
    }
    val activeColor = Color(0xFF60A5FA)
    val trackColor = Color.White.copy(alpha = 0.14f)
    Canvas(
        modifier = Modifier
            .width(widthDp)
            .height(heightDp)
            .alpha(if (enabled) 1f else 0.42f)
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                val halfSpan = size.width * 0.42f
                val cx = size.width / 2f
                detectDragGestures(
                    onDragStart = { offset ->
                        val raw = ((offset.x - cx) / halfSpan).coerceIn(-1f, 1f)
                        val (shaped, _) = StickMath.shape(raw, 0f, DeviceProfile.DEFAULT_DEADZONE)
                        dragX = shaped
                        onYaw(dragX)
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        val raw = ((change.position.x - cx) / halfSpan).coerceIn(-1f, 1f)
                        val (shaped, _) = StickMath.shape(raw, 0f, DeviceProfile.DEFAULT_DEADZONE)
                        dragX = shaped
                        onYaw(dragX)
                    },
                    onDragEnd = {
                        dragX = 0f
                        onRelease()
                    },
                    onDragCancel = {
                        dragX = 0f
                        onRelease()
                    }
                )
            }
    ) {
        val w = size.width
        val h = size.height
        val cx = w / 2f
        val cy = h / 2f
        val railH = h * 0.34f
        val railLeft = w * 0.09f
        val railRight = w * 0.91f
        val railRadius = railH / 2f
        drawRoundRect(
            color = Color(0xAD080C14),
            topLeft = Offset(railLeft, cy - railRadius),
            size = androidx.compose.ui.geometry.Size(railRight - railLeft, railH),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(railRadius, railRadius)
        )
        drawLine(
            color = trackColor,
            start = Offset(cx, cy - railH * 0.35f),
            end = Offset(cx, cy + railH * 0.35f),
            strokeWidth = 1.5.dp.toPx(),
            cap = StrokeCap.Round
        )
        val halfSpan = w * 0.36f
        val knobX = cx + dragX * halfSpan
        if (dragX != 0f) {
            drawLine(
                color = activeColor.copy(alpha = 0.55f),
                start = Offset(cx, cy),
                end = Offset(knobX, cy),
                strokeWidth = 4.dp.toPx(),
                cap = StrokeCap.Round
            )
        }
        val knobR = h * 0.30f
        drawCircle(
            color = Color.Black.copy(alpha = 0.35f),
            radius = knobR + 2.dp.toPx(),
            center = Offset(knobX, cy + 2.dp.toPx())
        )
        drawCircle(
            brush = Brush.radialGradient(
                listOf(Color(0xFF394865), Color(0xFF202B3F)),
                center = Offset(knobX, cy - knobR * 0.25f),
                radius = knobR
            ),
            radius = knobR,
            center = Offset(knobX, cy)
        )
        drawCircle(
            color = activeColor.copy(alpha = if (dragX != 0f) 0.8f else 0.35f),
            radius = knobR,
            center = Offset(knobX, cy),
            style = Stroke(width = 1.5.dp.toPx())
        )
        // 左右方向指示
        val arrowAlpha = if (dragX < -0.1f) 1f else 0.35f
        drawLine(
            color = activeColor.copy(alpha = arrowAlpha),
            start = Offset(railLeft - 2.dp.toPx(), cy),
            end = Offset(railRight + 2.dp.toPx(), cy),
            strokeWidth = 1.dp.toPx(),
            cap = StrokeCap.Round
        )
    }
}

@Composable
private fun ControlConfirmOverlay(
    request: ControlConfirmRequest,
    metrics: RpLayoutMetrics,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape((metrics.cornerRadiusDp * 1.4f).dp)
    Box(
        modifier = modifier
            .background(RpColors.Scrim)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {}
            ),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .padding(horizontal = (metrics.contentPaddingDp * 2.2f).dp)
                .widthIn(max = (metrics.baseSp * 28f).dp)
                .fillMaxWidth()
                .clip(shape)
                .background(RpColors.Surface)
                .border(1.dp, RpColors.Edge, shape)
                .padding(
                    horizontal = (metrics.contentPaddingDp * 1.5f).dp,
                    vertical = (metrics.contentPaddingDp * 1.25f).dp
                ),
            verticalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.65f).dp)
        ) {
            Text(
                text = request.kind.title,
                color = RpColors.TextPrimary,
                fontSize = (metrics.titleSp + 1f * metrics.scale).sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = request.kind.body,
                color = RpColors.TextSoft,
                fontSize = (metrics.smallSp + 1.5f * metrics.scale).sp,
                lineHeight = ((metrics.smallSp + 1.5f) * 1.5f).sp
            )
            Spacer(Modifier.height((metrics.smallSp * 0.15f).dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.55f).dp)
            ) {
                RpSecondaryButton(
                    text = "取消",
                    onClick = onCancel,
                    metrics = metrics,
                    modifier = Modifier.weight(0.42f),
                    keycap = if (metrics.hasGamepad) "B" else null,
                    heightDp = metrics.buttonHeightDp * 0.95f
                )
                Box(
                    modifier = Modifier.weight(0.58f)
                ) {
                    val danger = request.kind != com.gamepad.controller.domain.model.ControlConfirmKind.RESET_CLEAR
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height((metrics.buttonHeightDp * 0.95f).dp)
                            .clip(RoundedCornerShape(metrics.cornerRadiusDp.dp))
                            .background(if (danger) RpColors.Danger else RpColors.Brand)
                            .clickable(onClick = onConfirm)
                            .padding(horizontal = (metrics.contentPaddingDp * 0.9f).dp)
                    ) {
                        if (metrics.hasGamepad) {
                            RpKeycap(
                                label = "A",
                                sizeDp = metrics.keycapSizeDp * 0.82f,
                                highlighted = true
                            )
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(
                            text = request.kind.confirmLabel,
                            color = Color.White,
                            fontSize = (metrics.baseSp).sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}


private enum class ControlMaskKind {
    DISCONNECTED,
    STOP_PENDING,
    STOP_UNCONFIRMED,
    PROTECTION,
    STATE_UNKNOWN,
    REQUEST_PENDING,
    STOPPED_LOCKED
}

@Composable
private fun ControlSafetyStatusMask(
    connected: Boolean,
    stopUi: StopFeedbackUi,
    protection: ProtectionUi?,
    stateUnknown: ProtectionUi?,
    endControl: EndControlState,
    pending: com.gamepad.controller.domain.model.ControlPendingRequest?,
    stoppedLocked: Boolean,
    stopRequested: Boolean,
    metrics: RpLayoutMetrics,
    onRetryStop: () -> Unit,
    onResync: () -> Unit,
    onRestartInference: () -> Unit,
    restartInferencePending: Boolean,
    onUnlockStop: () -> Unit,
    onEndControl: () -> Unit,
    onExitAfterDisconnect: () -> Unit,
    onDismissProtection: () -> Unit,
    modifier: Modifier = Modifier
) {
    val confirmedStop = stopUi.mode == StopFeedbackMode.CONFIRMED
    val kind = when {
        (!connected || stopUi.unreachable) && !confirmedStop -> ControlMaskKind.DISCONNECTED
        stopUi.activePending -> ControlMaskKind.STOP_PENDING
        stopUi.unconfirmed -> ControlMaskKind.STOP_UNCONFIRMED
        protection != null -> ControlMaskKind.PROTECTION
        stoppedLocked || confirmedStop -> ControlMaskKind.STOPPED_LOCKED
        stateUnknown != null -> ControlMaskKind.STATE_UNKNOWN
        pending != null -> ControlMaskKind.REQUEST_PENDING
        else -> null
    } ?: return
    val handheld = metrics.terminal == TerminalType.HANDHELD
    val shape = RoundedCornerShape((metrics.cornerRadiusDp * 1.25f).dp)
    Box(
        modifier = modifier
            .background(Color(0x99070A12))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {}
            ),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .padding(horizontal = (metrics.contentPaddingDp * 1.8f).dp)
                .widthIn(max = (metrics.baseSp * 31f).dp)
                .fillMaxWidth()
                .clip(shape)
                .background(RpColors.Surface)
                .border(1.dp, RpColors.Edge, shape)
                .padding(
                    horizontal = (metrics.contentPaddingDp * 1.25f).dp,
                    vertical = (metrics.contentPaddingDp * 1.0f).dp
                ),
            verticalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.55f).dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            val danger = when (kind) {
                ControlMaskKind.DISCONNECTED,
                ControlMaskKind.STOP_UNCONFIRMED,
                ControlMaskKind.STATE_UNKNOWN -> true
                ControlMaskKind.PROTECTION -> protection?.danger == true
                else -> false
            }
            if (kind == ControlMaskKind.REQUEST_PENDING) {
                CircularProgressIndicator(
                    modifier = Modifier.size((metrics.baseSp * 1.45f).dp),
                    color = RpColors.BrandText,
                    strokeWidth = 2.dp
                )
            } else if (kind == ControlMaskKind.STOP_PENDING) {
                CircularProgressIndicator(
                    modifier = Modifier.size((metrics.baseSp * 1.35f).dp),
                    color = RpColors.BrandText,
                    strokeWidth = 2.dp
                )
            } else {
                Icon(
                    imageVector = if (danger) Icons.Filled.Warning else Icons.Filled.CheckCircle,
                    contentDescription = null,
                    tint = if (danger) RpColors.DangerFg else RpColors.OkFg,
                    modifier = Modifier.size((metrics.iconSizeDp * 1.25f).dp)
                )
            }
            val title: String
            val description: String
            when (kind) {
                ControlMaskKind.DISCONNECTED -> {
                    title = "连接已中断 · 状态未知"
                    description = "通信已中断，停止请求无法送达机器人，画面已暂停更新。" +
                        "请立即使用现场独立硬件急停或吊绳确保安全。\n" +
                        "退出本地控制页仅关闭当前界面，不代表机器人已停止、已失能或已释放控制权。"
                }
                ControlMaskKind.STOP_PENDING -> {
                    title = if (endControl.active && endControl.step == EndControlStep.STOPPING) {
                        "结束控制 · 正在等待机器人停止确认"
                    } else {
                        stopUi.title ?: "正在等待机器人停止确认"
                    }
                    description = if (endControl.active && endControl.step == EndControlStep.STOPPING) {
                        "停止请求已发出，等待机器人确认停止后再进行吊绳确认与失能。操控输入已归零并锁定。"
                    } else {
                        stopUi.description ?: "停止请求已发出，等待机器人确认。"
                    }
                }
                ControlMaskKind.STOP_UNCONFIRMED -> {
                    title = stopUi.title ?: "未收到停止确认"
                    description = stopUi.description
                        ?: "停止请求超时或失败未获确认，请立即使用现场独立硬件急停或吊绳确保安全。"
                }
                ControlMaskKind.PROTECTION -> {
                    title = protection!!.title
                    description = protection.description
                }
                ControlMaskKind.STATE_UNKNOWN -> {
                    title = stateUnknown!!.title
                    description = stateUnknown.description
                }
                ControlMaskKind.REQUEST_PENDING -> {
                    title = "正在等待机器人确认"
                    description = "正在处理「${pending?.label.orEmpty()}」请求，请稍候。"
                }
                ControlMaskKind.STOPPED_LOCKED -> {
                    title = if (stopUi.confirmed) "机器人已确认停止" else "已停止 · 操控已锁定"
                    description = when {
                        stopUi.confirmed && stopUi.connectionInterrupted ->
                            "机器人已确认软件停止；当前连接已中断，无法继续获取实时状态或发送解除/失能请求。"
                        stopUi.confirmed ->
                            "机器人已确认停止（软件停止），请确认现场安全后解除停止或结束控制。"
                        else ->
                            "机器人已确认停止（软件停止），请确认现场安全后解除停止或结束控制。"
                    }
                }
            }
            Text(
                text = title,
                color = if (danger) RpColors.DangerFg else RpColors.TextPrimary,
                fontSize = (metrics.baseSp + 1.5f * metrics.scale).sp,
                fontWeight = FontWeight.Bold,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
            Text(
                text = description,
                color = RpColors.TextSoft,
                fontSize = (metrics.smallSp + 1.0f * metrics.scale).sp,
                lineHeight = ((metrics.smallSp + 1.0f) * 1.45f).sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
            if (kind == ControlMaskKind.STOPPED_LOCKED && stopUi.connectionInterrupted) {
                ConnectionInterruptedNotice(metrics = metrics)
            }
            if ((kind == ControlMaskKind.STOP_PENDING ||
                    kind == ControlMaskKind.STOP_UNCONFIRMED ||
                    kind == ControlMaskKind.DISCONNECTED ||
                    kind == ControlMaskKind.STOPPED_LOCKED) && stopRequested
            ) {
                StopStepsRow(steps = stopUi.steps, metrics = metrics)
            }
            when (kind) {
                ControlMaskKind.DISCONNECTED -> {
                    RpSecondaryButton(
                        text = "退出控制页（不代表停止/失能）",
                        onClick = onExitAfterDisconnect,
                        metrics = metrics,
                        modifier = Modifier.fillMaxWidth(),
                        heightDp = metrics.buttonHeightDp * 0.95f
                    )
                }
                ControlMaskKind.STOP_PENDING -> {
                    if (endControl.active) {
                        EndControlStepsHint(endControl, metrics)
                    }
                }
                ControlMaskKind.STOP_UNCONFIRMED -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.5f).dp)
                    ) {
                        RpPrimaryButton(
                            text = "再次发送停止",
                            onClick = onRetryStop,
                            metrics = metrics,
                            modifier = Modifier.weight(1.1f),
                            heightDp = metrics.buttonHeightDp * 0.95f
                        )
                        RpSecondaryButton(
                            text = "同步状态",
                            onClick = onResync,
                            metrics = metrics,
                            modifier = Modifier.weight(0.9f),
                            heightDp = metrics.buttonHeightDp * 0.95f
                        )
                    }
                }
                ControlMaskKind.PROTECTION -> {
                    val p = protection!!
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.5f).dp)
                    ) {
                        if (!p.danger) {
                            RpSecondaryButton(
                                text = "知道了",
                                onClick = onDismissProtection,
                                metrics = metrics,
                                modifier = Modifier.weight(1f),
                                heightDp = metrics.buttonHeightDp * 0.95f
                            )
                        }
                        if (p.showRestartInference) {
                            RpPrimaryButton(
                                text = if (restartInferencePending) "正在重新启动推理进程…" else "重新启动推理进程",
                                onClick = onRestartInference,
                                metrics = metrics,
                                modifier = Modifier.weight(1.15f),
                                heightDp = metrics.buttonHeightDp * 0.95f,
                                enabled = !restartInferencePending,
                                loading = restartInferencePending
                            )
                        } else if (p.showResync || p.danger) {
                            RpPrimaryButton(
                                text = "重新同步状态",
                                onClick = onResync,
                                metrics = metrics,
                                modifier = Modifier.weight(1.15f),
                                heightDp = metrics.buttonHeightDp * 0.95f
                            )
                        }
                    }
                    if (p.title.contains("已失能")) {
                        RpSecondaryButton(
                            text = "结束控制",
                            onClick = onEndControl,
                            metrics = metrics,
                            modifier = Modifier.fillMaxWidth(),
                            heightDp = metrics.buttonHeightDp * 0.9f
                        )
                    }
                }
                ControlMaskKind.STATE_UNKNOWN -> {
                    if (stateUnknown?.showRestartInference == true) {
                        RpPrimaryButton(
                            text = if (restartInferencePending) {
                                "正在重新启动推理进程…"
                            } else {
                                "重新启动推理进程"
                            },
                            onClick = onRestartInference,
                            metrics = metrics,
                            modifier = Modifier.fillMaxWidth(),
                            heightDp = metrics.buttonHeightDp * 0.95f,
                            enabled = !restartInferencePending,
                            loading = restartInferencePending
                        )
                    } else {
                        RpPrimaryButton(
                            text = "重新同步状态",
                            onClick = onResync,
                            metrics = metrics,
                            modifier = Modifier.fillMaxWidth(),
                            heightDp = metrics.buttonHeightDp * 0.95f
                        )
                    }
                }
                ControlMaskKind.REQUEST_PENDING -> {
                    if (endControl.active) {
                        EndControlStepsHint(endControl, metrics)
                    }
                }
                ControlMaskKind.STOPPED_LOCKED -> {
                    if (stopUi.connectionInterrupted) {
                        RpSecondaryButton(
                            text = "退出控制页（不代表停止/失能）",
                            onClick = onExitAfterDisconnect,
                            metrics = metrics,
                            modifier = Modifier.fillMaxWidth(),
                            heightDp = metrics.buttonHeightDp * 0.95f
                        )
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.5f).dp)
                        ) {
                            RpPrimaryButton(
                                text = "解除停止",
                                onClick = onUnlockStop,
                                metrics = metrics,
                                modifier = Modifier.weight(1f),
                                heightDp = metrics.buttonHeightDp * 0.95f
                            )
                            RpSecondaryButton(
                                text = "结束控制",
                                onClick = onEndControl,
                                metrics = metrics,
                                modifier = Modifier.weight(1f),
                                heightDp = metrics.buttonHeightDp * 0.95f
                            )
                        }
                        Text(
                            text = "解除停止会清除服务端停止锁存并重新同步真实状态；当前状态保持以机器人上报为准。",
                            color = RpColors.TextMuted,
                            fontSize = (metrics.smallSp - 0.5f * metrics.scale).sp,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                    }
                }
            }
            if (!handheld) {
                // 平板同样复用同一布局；此处仅保留统一的停止优先级说明。
            }
        }
    }
}

@Composable
private fun ConnectionInterruptedNotice(metrics: RpLayoutMetrics) {
    val shape = RoundedCornerShape((metrics.cornerRadiusDp * 0.75f).dp)
    Row(
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.55f).dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(RpColors.DangerSoft)
            .border(1.dp, RpColors.Danger.copy(alpha = 0.45f), shape)
            .padding(horizontal = (metrics.smallSp * 0.65f).dp, vertical = (metrics.smallSp * 0.5f).dp)
    ) {
        Icon(
            imageVector = Icons.Filled.Warning,
            contentDescription = null,
            tint = RpColors.DangerFg,
            modifier = Modifier.size((metrics.smallSp + 4f * metrics.scale).dp)
        )
        Text(
            text = "连接已中断：无法继续确认机器人当前状态，也无法发送解除停止/失能请求。" +
                "此前已确认的软件停止仍然有效；这不代表机器人已失能或已释放控制权，" +
                "请使用现场独立硬件急停或吊绳确认安全。",
            color = RpColors.DangerFg,
            fontSize = (metrics.smallSp - 0.5f * metrics.scale).sp,
            lineHeight = ((metrics.smallSp - 0.5f) * 1.4f).sp
        )
    }
}

@Composable
private fun StopStepsRow(
    steps: List<com.gamepad.controller.domain.model.StopStep>,
    metrics: RpLayoutMetrics
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape((metrics.cornerRadiusDp * 0.8f).dp))
            .background(RpColors.Canvas.copy(alpha = 0.55f))
            .padding(horizontal = 4.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        steps.forEach { step ->
            val (color, icon) = when (step.status) {
                StopStepStatus.DONE -> RpColors.OkFg to Icons.Filled.CheckCircle
                StopStepStatus.ACTIVE -> RpColors.BrandText to Icons.Filled.RadioButtonUnchecked
                StopStepStatus.ERROR -> RpColors.DangerFg to Icons.Filled.ErrorOutline
                StopStepStatus.PENDING -> RpColors.TextMuted to Icons.Filled.RadioButtonUnchecked
            }
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = color,
                    modifier = Modifier.size((metrics.smallSp + 3f * metrics.scale).dp)
                )
                Text(
                    text = step.label,
                    color = if (step.status == StopStepStatus.PENDING) RpColors.TextMuted else color,
                    fontSize = maxOf(metrics.smallSp - 1.5f * metrics.scale, 8.5f).sp,
                    fontWeight = if (step.status == StopStepStatus.PENDING) FontWeight.Normal
                    else FontWeight.SemiBold,
                    maxLines = 2,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
            }
        }
    }
}

@Composable
private fun EndControlStepsHint(
    endControl: EndControlState,
    metrics: RpLayoutMetrics
) {
    val text = when (endControl.step) {
        EndControlStep.STOPPING -> "结束控制流程：等待停止确认 → 吊绳确认 → 失能 → 控制结束"
        EndControlStep.AWAIT_HOIST_CONFIRM -> "下一步：确认已挂好吊绳"
        EndControlStep.DISABLING, EndControlStep.AWAIT_DISABLE_CONFIRM ->
            "正在发送失能请求并等待机器人确认"
        else -> "结束控制流程进行中"
    }
    Text(
        text = text,
        color = RpColors.TextSoft,
        fontSize = (metrics.smallSp - 0.5f * metrics.scale).sp,
        textAlign = androidx.compose.ui.text.style.TextAlign.Center
    )
}

@Composable
private fun EndControlEntryButton(
    enabled: Boolean,
    metrics: RpLayoutMetrics,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(50)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        modifier = modifier
            .height((metrics.buttonHeightDp * 0.72f).dp)
            .clip(shape)
            .background(Color(0xD91B1D22))
            .border(1.dp, RpColors.Warn.copy(alpha = 0.55f), shape)
            .clickable(enabled = enabled, onClick = onClick)
            .alpha(if (enabled) 1f else 0.45f)
            .padding(horizontal = (metrics.smallSp * 1.0f).dp)
    ) {
        Icon(
            imageVector = Icons.Filled.Warning,
            contentDescription = null,
            tint = RpColors.WarnFg,
            modifier = Modifier.size((metrics.smallSp + 2f * metrics.scale).dp)
        )
        Text(
            text = "结束控制",
            color = RpColors.WarnFg,
            fontSize = (metrics.smallSp + 1.5f * metrics.scale).sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

@Composable
private fun EndControlHoistOverlay(
    metrics: RpLayoutMetrics,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape((metrics.cornerRadiusDp * 1.4f).dp)
    Box(
        modifier = modifier
            .background(RpColors.Scrim)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {}
            ),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .padding(horizontal = (metrics.contentPaddingDp * 2.2f).dp)
                .widthIn(max = (metrics.baseSp * 28f).dp)
                .fillMaxWidth()
                .clip(shape)
                .background(RpColors.Surface)
                .border(1.dp, RpColors.Edge, shape)
                .padding(
                    horizontal = (metrics.contentPaddingDp * 1.5f).dp,
                    vertical = (metrics.contentPaddingDp * 1.25f).dp
                ),
            verticalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.65f).dp)
        ) {
            Text(
                text = "结束控制 · 确认已挂好吊绳",
                color = RpColors.TextPrimary,
                fontSize = (metrics.titleSp + 1f * metrics.scale).sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = ControlConfirmKind.DISABLE_HANG_SUPPORT.body,
                color = RpColors.TextSoft,
                fontSize = (metrics.smallSp + 1.5f * metrics.scale).sp,
                lineHeight = ((metrics.smallSp + 1.5f) * 1.5f).sp
            )
            Text(
                text = "确认后将发送失能请求，只有机器人真实确认失能后才进入「控制已结束」。",
                color = RpColors.TextMuted,
                fontSize = (metrics.smallSp - 0.5f * metrics.scale).sp
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.55f).dp)
            ) {
                RpSecondaryButton(
                    text = "取消",
                    onClick = onCancel,
                    metrics = metrics,
                    modifier = Modifier.weight(0.42f),
                    keycap = if (metrics.hasGamepad) "B" else null,
                    heightDp = metrics.buttonHeightDp * 0.95f
                )
                Box(modifier = Modifier.weight(0.58f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height((metrics.buttonHeightDp * 0.95f).dp)
                            .clip(RoundedCornerShape(metrics.cornerRadiusDp.dp))
                            .background(RpColors.Danger)
                            .clickable(onClick = onConfirm)
                            .padding(horizontal = (metrics.contentPaddingDp * 0.7f).dp)
                    ) {
                        if (metrics.hasGamepad) {
                            RpKeycap(
                                label = "A",
                                sizeDp = metrics.keycapSizeDp * 0.82f,
                                highlighted = true
                            )
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(
                            text = ControlConfirmKind.DISABLE_HANG_SUPPORT.confirmLabel,
                            color = Color.White,
                            fontSize = metrics.baseSp.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}
