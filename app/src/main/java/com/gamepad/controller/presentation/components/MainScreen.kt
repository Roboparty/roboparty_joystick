// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gamepad.controller.R
import com.gamepad.controller.data.model.enums.ConnectionStatus
import com.gamepad.controller.domain.model.LeaseState
import com.gamepad.controller.domain.model.SkillCatalogMapper
import com.gamepad.controller.domain.model.TakeoverRequest
import com.gamepad.controller.domain.model.TakeoverStatus
import com.gamepad.controller.domain.model.UiIntent
import com.gamepad.controller.presentation.RobotControlViewModel
import roboparty.v1.Status.NoticeSeverity

/**
 * 主屏幕 — 1920×1080 布局
 *
 * ┌──────────────────────────────────────────────┐
 * │              StatusBar (40px)                │
 * │           TopNavBar (紧贴状态栏)              │
 * │                                              │
 * │ ┌──────────┐                ┌──────────────┐ │
 * │ │ 姿态切换  │   Robot Lottie │ SideControl  │ │
 * │ │ 站/坐/待 │                │  全部技能     │ │
 * │ └──────────┘                └──────────────┘ │
 * │                                              │
 * │ ┌────────────┐                               │
 * │ │ JoystickDisc│                              │
 * │ │  (400px)   │                               │
 * │ └────────────┘                               │
 * └──────────────────────────────────────────────┘
 */
@Composable
fun MainScreen(viewModel: RobotControlViewModel) {
    val uiState by viewModel.uiState.collectAsState()
    val skillUiState by viewModel.skillUiState.collectAsState()
    val motorsEnabled by viewModel.motorsEnabled.collectAsState()
    // 技能活动（播放中/完成保持末帧）与请求等待期间锁定普通操控；急停/停止入口不受影响。
    val controlsEnabled = !uiState.appBlocked && !skillUiState.locked && !skillUiState.busy
    var showCard by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var showNotification by remember { mutableStateOf(false) }
    var showSkillLibrary by remember { mutableStateOf(false) }
    var showConnectionDialog by remember { mutableStateOf(false) }
    var showPadBlockedDialog by remember { mutableStateOf(false) }

    // 手柄插上时自动提示；条件解除就收起。用户关掉后不再自己弹回来，
    // 除非再去碰摇杆（appBlockHintCount 变化）。
    LaunchedEffect(uiState.appBlocked) {
        showPadBlockedDialog = uiState.appBlocked
    }
    LaunchedEffect(uiState.appBlockHintCount) {
        if (uiState.appBlocked) showPadBlockedDialog = true
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFFFFFFFF))
    ) {
        // 背景图片 — 铺满全屏含状态栏区域
        Image(
            painter = painterResource(id = R.drawable.background),
            contentDescription = null,
            modifier = Modifier.fillMaxSize().graphicsLayer(),
            contentScale = ContentScale.Crop
        )

        // ---- 主内容（卡片弹出时才挂模糊层，平时不建离屏图层） ----
        Box(
            modifier = if (showCard) {
                Modifier.fillMaxSize().blur(20.dp)
            } else {
                Modifier.fillMaxSize()
            }
        ) {
            // 设置页打开时主界面被面板遮住，直接不绘制，减少 GPU 叠层开销
            if (!showSettings) {
                // 主内容列
                Column(
                    modifier = Modifier.fillMaxSize().graphicsLayer(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // 顶部信号栏
                    StatusBar()

                    // 顶部导航栏 — 紧贴状态栏
                    TopNavBar(
                        selectedIndex = when {
                            showSkillLibrary -> 0
                            showSettings -> 3
                            showNotification -> 2
                            else -> 1
                        },
                        onNavClick = { index ->
                            // 互斥：打开一个面板时关闭另一个
                            showSkillLibrary = index == 0
                            showSettings = index == 3
                            showNotification = index == 2
                        }
                    )

                    // 连接状态指示器 / 连接按钮
                    ConnectionStatusButton(
                        status = uiState.connectionStatus,
                        serverHost = uiState.serverHost,
                        serverPort = uiState.serverPort,
                        onClick = {
                            if (uiState.isConnected) {
                                viewModel.disconnectRobot()
                            } else {
                                showConnectionDialog = true
                            }
                        }
                    )

                    // 手动取消操控 / 重新请求操控
                    if (uiState.isConnected) {
                        when (uiState.leaseState) {
                            LeaseState.HELD -> StatusBanner(
                                text = "正在操控机器人",
                                severity = NoticeSeverity.NOTICE_SEVERITY_INFO,
                                actionLabel = "取消操控",
                                onAction = { viewModel.sendIntent(UiIntent.ReleaseControl) }
                            )
                            LeaseState.IDLE -> StatusBanner(
                                text = "未持有控制权",
                                severity = NoticeSeverity.NOTICE_SEVERITY_WARNING,
                                actionLabel = "请求操控",
                                onAction = { viewModel.sendIntent(UiIntent.RequestControl) }
                            )
                            else -> Unit
                        }
                    }

                    // 机器人通知 / 控制权提示
                    val activeNotice = uiState.activeNotice
                    val takeoverOutcome = uiState.takeoverOutcome
                    when {
                        takeoverOutcome != null -> {
                            val retryable = takeoverOutcome.status in setOf(
                                TakeoverStatus.WAITING,
                                TakeoverStatus.REJECTED,
                                TakeoverStatus.EXPIRED,
                                TakeoverStatus.SUPERSEDED,
                                TakeoverStatus.CANCELLED
                            )
                            StatusBanner(
                                text = takeoverOutcome.displayMessage,
                                severity = if (takeoverOutcome.status in setOf(
                                        TakeoverStatus.ACCEPTED,
                                        TakeoverStatus.RELEASED
                                    )
                                ) NoticeSeverity.NOTICE_SEVERITY_INFO
                                else NoticeSeverity.NOTICE_SEVERITY_WARNING,
                                actionLabel = if (retryable) "重试" else null,
                                onAction = if (retryable) {
                                    { viewModel.sendIntent(UiIntent.RequestControl) }
                                } else null
                            )
                        }
                        activeNotice != null -> NoticeBanner(
                            notice = activeNotice,
                            onDismiss = { id -> viewModel.sendIntent(UiIntent.DismissNotice(id)) }
                        )
                        uiState.controlLost -> StatusBanner(
                            text = "已失去控制权",
                            severity = NoticeSeverity.NOTICE_SEVERITY_WARNING
                        )
                        // 手柄占用时租约也是 busy，但那由手柄提示表达，别再说"其他控制端"。
                        uiState.controlBusy && !uiState.appBlocked -> StatusBanner(
                            text = "控制权被其他控制端占用，请先在上一个掌机上手动取消操控或断连后再重试",
                            severity = NoticeSeverity.NOTICE_SEVERITY_WARNING,
                            actionLabel = "重试",
                            onAction = { viewModel.sendIntent(UiIntent.RequestControl) }
                        )
                    }

                    // 接管确认请求：紧凑小提示条（非模态，不遮挡/不阻断当前操控）
                    uiState.takeoverRequest?.let { request ->
                        TakeoverRequestBanner(
                            request = request,
                            onReject = {
                                viewModel.sendIntent(
                                    UiIntent.RespondTakeover(request.requestId, accept = false)
                                )
                            },
                            onAccept = {
                                viewModel.sendIntent(
                                    UiIntent.RespondTakeover(request.requestId, accept = true)
                                )
                            }
                        )
                    }

                    // 推理状态
                    InferenceCard(
                        inference = uiState.inference,
                        restartState = uiState.inferenceRestartState,
                        motorsEnabled = motorsEnabled,
                        inferenceReady = uiState.inferenceReady,
                        onRestart = { viewModel.sendIntent(UiIntent.RestartInference) },
                        modifier = Modifier.padding(top = 8.dp)
                    )

                    // 机器人 Lottie — 填满剩余空间；设置面板打开时暂停动画，避免和滚动动画抢帧
                    RobotViewer(
                        modifier = Modifier.weight(1f),
                        playing = !showSettings
                    )
                }

                // ---- 左侧上部：姿态切换 ----
                PostureSwitcher(
                    currentPosture = uiState.posture,
                    onPostureChanged = { posture ->
                        viewModel.sendIntent(UiIntent.PostureChanged(posture))
                    },
                    enabled = controlsEnabled,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(start = 24.dp, top = 120.dp)
                )

                // ---- 左下角：左摇杆圆盘（触屏 + 手柄双向） ----
                JoystickDisc(
                    stickX = { viewModel.sticks.leftX },
                    stickY = { viewModel.sticks.leftY },
                    onMove = { x, y -> viewModel.onJoystickTouchMove(x, y) },
                    onRelease = { viewModel.onJoystickTouchRelease() },
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 24.dp, bottom = 24.dp)
                        .size(200.dp),
                    label = "L",
                    enabled = controlsEnabled,
                    onBlockedInteraction = { viewModel.onAppBlockedInteraction() }
                )

                // ---- 右侧上部：全部技能 ----
                SideControlBar(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(end = 16.dp, top = 120.dp),
                    enabled = controlsEnabled
                )

                // ---- 右下角：右摇杆圆盘 ----
                JoystickDisc(
                    stickX = { viewModel.sticks.rightX },
                    stickY = { viewModel.sticks.rightY },
                    onMove = { x, y -> viewModel.onRightJoystickTouchMove(x, y) },
                    onRelease = { viewModel.onRightJoystickTouchRelease() },
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 24.dp, bottom = 24.dp)
                        .size(120.dp),
                    label = "R",
                    enabled = controlsEnabled,
                    onBlockedInteraction = { viewModel.onAppBlockedInteraction() }
                )

                // ---- 右下角：悬浮球 ----
                FloatingBall(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 156.dp, bottom = 60.dp),
                    onClick = { showCard = !showCard }
                )
            }

            // ---- 设置面板（屏幕下半部分） ----
            if (showSettings) {
                val otaState by viewModel.otaState.collectAsState()
                val aboutState by viewModel.aboutState.collectAsState()
                SettingsPanel(
                    onBack = { showSettings = false },
                    isEstopping = uiState.isEstopping,
                    estopStatus = uiState.estopStatus,
                    onEstopChanged = { enabled ->
                        if (enabled) viewModel.sendIntent(UiIntent.Estop)
                        else viewModel.sendIntent(UiIntent.EstopRelease)
                    },
                    serverHost = uiState.serverHost,
                    serverPort = uiState.serverPort,
                    onServerConfigChanged = { host, port ->
                        viewModel.sendIntent(UiIntent.ServerConfigChanged(host, port))
                    },
                    connectionStatus = uiState.connectionStatus,
                    aboutState = aboutState,
                    onRefreshAbout = { viewModel.refreshAbout() },
                    otaState = otaState,
                    onCheckOtaUpdate = { viewModel.checkOtaUpdate() },
                    onDownloadOta = { viewModel.downloadOtaApk() },
                    onInstallOta = { viewModel.installOtaApk() },
                    screenOffTimeoutMs = uiState.screenOffTimeoutMs,
                    onScreenOffTimeoutChanged = { timeoutMs ->
                        viewModel.sendIntent(UiIntent.ScreenTimeoutChanged(timeoutMs))
                    },
                    settingsInputEvents = viewModel.settingsInputEvents,
                    onSettingsModalActiveChanged = { active ->
                        viewModel.setSettingsModalActive(active)
                    },
                    onEstop = { viewModel.sendIntent(UiIntent.Estop) },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 19.dp)
                )
            }

            // ---- 通知面板（屏幕下半部分） ----
            if (showNotification) {
                val telemetry by viewModel.telemetry.collectAsState()
                NotificationPanel(
                    onBack = { showNotification = false },
                    onRefresh = { /* TODO: 请求最新的电池数据 */ },
                    batteryData = telemetry.batteryData,
                    imuData = telemetry.imuData,
                    motors = telemetry.motors,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 19.dp)
                )
            }

            // ---- 技能库面板（屏幕下半部分） ----
            if (showSkillLibrary) {
                val features by viewModel.serverFeatures.collectAsState()
                val catalog by viewModel.skillCatalog.collectAsState()
                val state by viewModel.skillState.collectAsState()

                SkillLibraryPanel(
                    catalog = catalog,
                    state = state,
                    skillUi = skillUiState,
                    supported = SkillCatalogMapper.supportsSkillDirect(features),
                    onBack = { showSkillLibrary = false },
                    onSkillClick = { item -> viewModel.requestSkillExecute(item) },
                    onConfirmSkill = { viewModel.confirmSkillExecute() },
                    onCancelConfirm = { viewModel.cancelSkillConfirm() },
                    onAbortSkill = { viewModel.requestSkillAbort() },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 19.dp)
                )
            }

            // ---- 输入调试浮层（不遮挡设置/技能等面板） ----
            if (!showSettings && !showNotification && !showSkillLibrary && !showCard && !showConnectionDialog) {
                DebugInputOverlay(
                    uiState = uiState,
                    sticks = viewModel.sticks,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 16.dp)
                )
            }
        }

        // ---- 弹出卡片（全屏遮罩 + 模糊背景） ----
        if (showCard) {
            val telemetry by viewModel.telemetry.collectAsState()
            FloatingCard(
                onDismiss = { showCard = false },
                isEstopping = uiState.isEstopping,
                estopStatus = uiState.estopStatus,
                onEstopChanged = { enabled ->
                    if (enabled) viewModel.sendIntent(UiIntent.Estop)
                    else viewModel.sendIntent(UiIntent.EstopRelease)
                },
                motors = telemetry.motors,
                imuData = telemetry.imuData
            )
        }

        // ---- 手柄占用：掌机输入被接管 ----
        if (showPadBlockedDialog && uiState.appBlocked) {
            AlertDialog(
                onDismissRequest = { showPadBlockedDialog = false },
                title = { Text("掌机控制已暂停") },
                text = {
                    Text("手柄已接入，掌机暂不能控制，请先拔掉手柄")
                },
                confirmButton = {
                    TextButton(onClick = { showPadBlockedDialog = false }) {
                        Text("知道了")
                    }
                }
            )
        }

        // ---- 首次绑定确认 ----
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

        // ---- 连接对话框 ----
        if (showConnectionDialog) {
            ConnectionDialog(
                serverHost = uiState.serverHost,
                serverPort = uiState.serverPort,
                connectionStatus = uiState.connectionStatus,
                connectionError = uiState.connectionError,
                controlNotice = uiState.takeoverOutcome?.displayMessage
                    ?: if (uiState.controlBusy && !uiState.appBlocked) {
                        "控制权被其他控制端占用，请先在上一个掌机上手动取消操控或断连后再重试"
                    } else null,
                onDismiss = { showConnectionDialog = false },
                onConnect = { host, port ->
                    viewModel.sendIntent(UiIntent.ServerConfigChanged(host, port))
                    viewModel.connectRobot()
                },
                onDisconnect = {
                    viewModel.disconnectRobot()
                }
            )
        }
    }
}

/**
 * 接管确认紧凑提示条：非模态，不遮罩主界面，摇杆/控制帧照常工作。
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
            .padding(top = 8.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFFFFF8E1))
            .padding(horizontal = 14.dp, vertical = 6.dp)
    ) {
        Column(modifier = Modifier.weight(1f, fill = false)) {
            Text(
                text = "接管控制权请求",
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = Color(0xFFB45309)
            )
            Text(
                text = "${request.displayName} 请求接管；确认后释放当前控制权，拒绝则继续操控",
                fontSize = 12.sp,
                color = Color(0xFFB45309)
            )
        }
        TextButton(onClick = onReject) {
            Text("拒绝", fontSize = 13.sp, color = Color(0xFFB45309))
        }
        TextButton(onClick = onAccept) {
            Text("确认让出", fontSize = 13.sp, color = Color(0xFF2D7FF9))
        }
    }
}

/**
 * 连接状态按钮
 *
 * - 未连接/失败：显示"连接"按钮
 * - 连接中：显示加载状态
 * - 已连接：显示绿色状态点（点击断开）
 */
@Composable
private fun ConnectionStatusButton(
    status: ConnectionStatus,
    @Suppress("UNUSED_PARAMETER") serverHost: String,
    @Suppress("UNUSED_PARAMETER") serverPort: Int,
    onClick: () -> Unit
) {
    when (status) {
        ConnectionStatus.CONNECTED -> {
            // 已连接：绿色小点，点击断开
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .padding(top = 8.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFFE8F5E9))
                    .clickable { onClick() }
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF3FB950))
                )
                Text(
                    text = "已连接",
                    fontSize = 12.sp,
                    color = Color(0xFF3FB950)
                )
            }
        }

        ConnectionStatus.CONNECTING -> {
            // 连接中：显示加载状态
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .padding(top = 8.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFFFFF8E1))
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(12.dp),
                    color = Color(0xFFF59E0B),
                    strokeWidth = 2.dp
                )
                Text(
                    text = "连接中...",
                    fontSize = 12.sp,
                    color = Color(0xFFF59E0B)
                )
            }
        }

        else -> {
            // 未连接/失败：显示连接按钮
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .padding(top = 8.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(
                        if (status == ConnectionStatus.FAILED)
                            Color(0xFFFFEBEE) else Color(0xFFF0F4FF)
                    )
                    .clickable { onClick() }
                    .padding(horizontal = 14.dp, vertical = 6.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.WifiOff,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = if (status == ConnectionStatus.FAILED)
                        Color(0xFFEF4444) else Color(0xFF2D7FF9)
                )
                Text(
                    text = if (status == ConnectionStatus.FAILED) "重试连接" else "连接",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (status == ConnectionStatus.FAILED)
                        Color(0xFFEF4444) else Color(0xFF2D7FF9)
                )
            }
        }
    }
}
