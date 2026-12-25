// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.gamepad.controller.data.model.enums.ConnectionStatus
import com.gamepad.controller.domain.model.DeviceSummary
import com.gamepad.controller.domain.model.GlobalStatusTone
import com.gamepad.controller.domain.model.GlobalStatusUi
import com.gamepad.controller.domain.model.HomeUiModel
import com.gamepad.controller.domain.model.MyDeviceRecord
import com.gamepad.controller.domain.model.MyDevicesPolicy
import com.gamepad.controller.domain.model.MyDevicesPrimaryActionUi
import com.gamepad.controller.domain.model.MyDevicesState
import com.gamepad.controller.domain.model.TerminalType
import com.gamepad.controller.domain.model.TrustedDeviceItem
import com.gamepad.controller.domain.model.RawInput
import com.gamepad.controller.domain.model.TrustedDevicesState
import com.gamepad.controller.presentation.components.settings.navigation.NavDirection
import com.gamepad.controller.presentation.components.settings.navigation.NavGestureEvent
import com.gamepad.controller.presentation.components.settings.navigation.SettingsNavGesture
import com.gamepad.controller.presentation.platform.LocalAppClock
import com.gamepad.controller.presentation.platform.LocalRobotFrontPainter
import com.gamepad.controller.presentation.components.rp.DeviceDetailDialog
import com.gamepad.controller.presentation.components.rp.RpActionDialog
import com.gamepad.controller.presentation.components.rp.RpDialogAction
import com.gamepad.controller.presentation.components.rp.RpKeycap
import com.gamepad.controller.presentation.components.rp.RpKeycapHint
import com.gamepad.controller.presentation.components.rp.RpPageBackButton
import com.gamepad.controller.presentation.components.rp.accentColor
import com.gamepad.controller.presentation.theme.RpColors
import com.gamepad.controller.presentation.theme.RpLayoutMetrics
import com.gamepad.controller.presentation.ui.UiTestAction

/**
 * MY-DEVICES 我的设备页（HTML DEV-01）。
 *
 * 当前设备与历史设备严格分离：当前连接来自实时连接/关于/绑定状态；历史设备来自
 * 本机真实绑定记录；信任设备列表来自机器人真实 /api/pairing/apps 并可吊销。
 * 缺失字段显示“未上报”，无数据时显示真实空态，不构造占位假设备。
 */
@Composable
fun MyDevicesRoute(
    state: MyDevicesState,
    trust: TrustedDevicesState,
    primaryAction: MyDevicesPrimaryActionUi,
    currentSummary: DeviceSummary?,
    appVersion: String,
    speedLabel: String,
    metrics: RpLayoutMetrics,
    backFocused: Boolean = false,
    reserveStopHint: Boolean = false,
    onBack: () -> Unit,
    onSearchNew: () -> Unit,
    onPrimaryAction: () -> Unit,
    onRequestDisconnect: () -> Unit,
    onConnectBinding: (String) -> Unit,
    onRefreshBindings: () -> Unit,
    onRefreshTrust: (String?) -> Unit,
    onRevokeTrust: (String, String?) -> Unit,
    settingsInputEvents: kotlinx.coroutines.flow.SharedFlow<RawInput>? = null,
    navFocused: Boolean = false,
    onRequestNavFocus: () -> Unit = {},
    onEstop: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    LaunchedEffect(Unit) { onRefreshBindings() }

    val navController = remember { MyDevicesNavController() }
    val gesture = remember { SettingsNavGesture() }
    val clock = LocalAppClock.current
    val currentNavFocused by rememberUpdatedState(navFocused)
    val currentOnBack by rememberUpdatedState(onBack)
    val currentOnRequestNavFocus by rememberUpdatedState(onRequestNavFocus)
    val currentOnEstop by rememberUpdatedState(onEstop)
    val currentOnRevokeTrust by rememberUpdatedState(onRevokeTrust)
    var detailRecord by remember { mutableStateOf<MyDeviceRecord?>(null) }
    var selectedTrustKey by remember { mutableStateOf<String?>(null) }
    var pendingDelete by remember { mutableStateOf<TrustedDeviceItem?>(null) }
    var localDialogFocus by remember { mutableStateOf(RpDialogAction.SECONDARY) }
    val trustTargetKey = MyDevicesPolicy.resolveTrustTarget(
        records = state.bindings,
        selectedKey = selectedTrustKey,
        currentKey = state.current?.key ?: state.activeKey
    )

    LaunchedEffect(detailRecord, pendingDelete) {
        localDialogFocus = RpDialogAction.SECONDARY
    }

    fun handleEvents(events: List<NavGestureEvent>) {
        if (currentNavFocused) return
        events.forEach { event ->
            if (event == NavGestureEvent.Estop) { currentOnEstop(); return@forEach }
            if (detailRecord != null) {
                when (event) {
                    NavGestureEvent.Confirm, NavGestureEvent.Back -> detailRecord = null
                    else -> Unit
                }
                return@forEach
            }
            val deleteItem = pendingDelete
            if (deleteItem != null) {
                when (event) {
                    is NavGestureEvent.Direction -> when (event.direction) {
                        NavDirection.LEFT, NavDirection.RIGHT -> {
                            localDialogFocus = if (localDialogFocus == RpDialogAction.SECONDARY) {
                                RpDialogAction.PRIMARY
                            } else {
                                RpDialogAction.SECONDARY
                            }
                        }
                        else -> Unit
                    }
                    NavGestureEvent.Confirm -> {
                        if (localDialogFocus == RpDialogAction.SECONDARY) {
                            pendingDelete = null
                        } else {
                            pendingDelete = null
                            currentOnRevokeTrust(deleteItem.appKeyId, trustTargetKey)
                        }
                    }
                    NavGestureEvent.Back -> pendingDelete = null
                    else -> Unit
                }
                return@forEach
            }
            when (event) {
                is NavGestureEvent.Direction -> when (event.direction) {
                    NavDirection.LEFT -> if (!navController.move(NavDirection.LEFT)) {
                        currentOnRequestNavFocus()
                    }
                    NavDirection.UP, NavDirection.DOWN, NavDirection.RIGHT -> navController.move(event.direction)
                }
                NavGestureEvent.Confirm -> navController.confirmFocused()
                NavGestureEvent.Back -> currentOnBack()
                NavGestureEvent.PreviousTab, NavGestureEvent.NextTab -> Unit
                NavGestureEvent.Estop -> Unit
            }
        }
    }

    LaunchedEffect(settingsInputEvents) {
        settingsInputEvents?.collect { input ->
            if (input.isCancelEvent) {
                gesture.reset()
                return@collect
            }
            val now = clock.uptimeMs()
            val events = when {
                input.isButtonEvent && input.button != null ->
                    gesture.onButton(input.button, input.isActionDown, now)
                input.isAxisEvent -> gesture.onAxes(input.axes, now)
                else -> emptyList()
            }
            handleEvents(events)
        }
    }
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(25L)
            handleEvents(gesture.tick(clock.uptimeMs()))
        }
    }

    LaunchedEffect(trustTargetKey, state.bindings) {
        if (trustTargetKey != null) onRefreshTrust(trustTargetKey)
    }

    CompositionLocalProvider(LocalMyDevicesNavController provides navController) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(RpColors.Canvas)
    ) {
        MyDevicesHeader(
            subtitle = state.subtitle,
            metrics = metrics,
            backFocused = backFocused,
            reserveStopHint = reserveStopHint,
            onBack = onBack,
            onSearchNew = onSearchNew
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(
                    horizontal = (metrics.contentPaddingDp * 1.55f).dp,
                    vertical = (metrics.contentPaddingDp * 1.05f).dp
                ),
            verticalArrangement = Arrangement.spacedBy((metrics.contentPaddingDp * 1.65f).dp)
        ) {
            MyDevicesSection(title = "当前设备", metrics = metrics) {
                if (state.current != null) {
                    CurrentDeviceCard(
                        record = state.current,
                        primaryAction = primaryAction,
                        speedLabel = speedLabel,
                        metrics = metrics,
                        onDetail = { detailRecord = state.current },
                        onDisconnect = onRequestDisconnect,
                        onPrimary = onPrimaryAction
                    )
                } else {
                    EmptyCurrentDeviceCard(
                        metrics = metrics,
                        onSearch = onSearchNew
                    )
                }
            }

            MyDevicesSection(title = "历史设备", metrics = metrics) {
                if (state.history.isEmpty()) {
                    HistoryEmptyRow(metrics = metrics)
                } else {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        state.history.forEach { record ->
                            HistoryDeviceRow(
                                record = record,
                                connected = state.connected,
                                metrics = metrics,
                                onDetail = { detailRecord = record },
                                onConnect = { onConnectBinding(record.key) }
                            )
                        }
                    }
                }
            }

            MyDevicesSection(title = "信任设备", metrics = metrics) {
                TrustDevicesSection(
                    state = trust,
                    bindings = state.bindings,
                    targetKey = trustTargetKey,
                    metrics = metrics,
                    onSelectTarget = { key -> selectedTrustKey = key },
                    onRefresh = { onRefreshTrust(trustTargetKey) },
                    onDelete = { item -> pendingDelete = item }
                )
            }
        }
    }

    detailRecord?.let { record ->
        DeviceDetailDialog(
            model = MyDevicesPolicy.detailModel(
                record = record,
                currentSummary = if (record.current) currentSummary else null,
                appVersion = appVersion
            ),
            metrics = metrics,
            focusedAction = RpDialogAction.PRIMARY,
            onClose = { detailRecord = null }
        )
    }

    pendingDelete?.let { item ->
        val dialog = MyDevicesPolicy.trustDeleteDialog(item)
        RpActionDialog(
            title = dialog.title,
            message = dialog.message,
            primaryLabel = dialog.primaryLabel,
            secondaryLabel = dialog.secondaryLabel,
            primaryDanger = true,
            focusedAction = localDialogFocus,
            onPrimary = {
                pendingDelete = null
                onRevokeTrust(item.appKeyId, trustTargetKey)
            },
            onSecondary = { pendingDelete = null },
            onDismiss = { pendingDelete = null },
            metrics = metrics,
            modifier = Modifier.fillMaxSize()
        )
    }
    }
}

@Composable
private fun MyDevicesHeader(
    subtitle: String,
    metrics: RpLayoutMetrics,
    backFocused: Boolean,
    reserveStopHint: Boolean,
    onBack: () -> Unit,
    onSearchNew: () -> Unit
) {
    val navController = LocalMyDevicesNavController.current
    // 返回按钮固定显示 B 键帽但不再是可聚焦/可选中的目标。
    val backFocusedNow = false
    UiTestAction(id = "mydevices.back", text = "返回", onAction = onBack)
    UiTestAction(id = "mydevices.new_device", text = "连接新设备", onAction = onSearchNew)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(RpColors.Sidebar)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy((metrics.contentPaddingDp * 0.85f).dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = (metrics.contentPaddingDp * 1.35f).dp,
                    vertical = (metrics.contentPaddingDp * 0.55f).dp
                )
        ) {
            RpPageBackButton(
                onClick = onBack,
                metrics = metrics,
                contentDescription = "返回首页",
                focused = backFocusedNow
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(1.dp)
            ) {
                Text(
                    text = "我的设备",
                    color = RpColors.TextPrimary,
                    fontSize = (metrics.titleSp + 2f * metrics.scale).sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    color = RpColors.TextSecondary,
                    fontSize = (metrics.smallSp + 1f * metrics.scale).sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            val actionShape = RoundedCornerShape((metrics.cornerRadiusDp * 0.8f).dp)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.4f).dp),
                modifier = Modifier
                    .height((metrics.buttonHeightDp * 0.95f).dp)
                    .clip(actionShape)
                    .background(RpColors.Raise)
                    .border(1.dp, RpColors.Edge, actionShape)
                    .myDevicesNavItem("new_device", onSearchNew, shape = actionShape)
                    .padding(horizontal = (metrics.contentPaddingDp * 0.85f).dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Devices,
                    contentDescription = null,
                    tint = RpColors.BrandText,
                    modifier = Modifier.size((metrics.iconSizeDp * 0.95f).dp)
                )
                Text(
                    text = "连接新设备",
                    color = RpColors.TextPrimary,
                    fontSize = (metrics.smallSp + 1.5f * metrics.scale).sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
                RpKeycapHint(
                    label = "A",
                    metrics = metrics,
                    highlighted = navController?.isFocused("new_device") == true
                )
            }
            if (reserveStopHint) {
                Spacer(Modifier.width((metrics.baseSp * 5.4f).dp))
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(RpColors.Line)
        )
    }
}


@Composable
private fun MyDevicesSection(
    title: String,
    metrics: RpLayoutMetrics,
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.55f).dp)
    ) {
        Text(
            text = title,
            color = RpColors.TextSecondary,
            fontSize = (metrics.baseSp + 1.5f * metrics.scale).sp,
            fontWeight = FontWeight.SemiBold
        )
        content()
    }
}

@Composable
private fun RobotThumb(
    metrics: RpLayoutMetrics,
    modifier: Modifier = Modifier
) {
    val size = (metrics.buttonHeightDp * 1.35f).dp
    val painter = LocalRobotFrontPainter.current
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(metrics.cornerRadiusDp.dp))
            .background(RpColors.Raise),
        contentAlignment = Alignment.Center
    ) {
        if (painter != null) {
            Image(
                painter = painter,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().padding(4.dp)
            )
        } else {
            Icon(
                imageVector = Icons.Filled.Devices,
                contentDescription = null,
                tint = RpColors.TextSecondary,
                modifier = Modifier.size((metrics.iconSizeDp * 1.3f).dp)
            )
        }
    }
}

@Composable
private fun TagPill(
    text: String,
    color: androidx.compose.ui.graphics.Color,
    background: androidx.compose.ui.graphics.Color,
    metrics: RpLayoutMetrics
) {
    Text(
        text = text,
        color = color,
        fontSize = (metrics.smallSp - 0.5f * metrics.scale).sp,
        fontWeight = FontWeight.Medium,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape((metrics.cornerRadiusDp * 0.45f).dp))
            .background(background)
            .padding(horizontal = (metrics.smallSp * 0.55f).dp, vertical = 2.dp)
    )
}

@Composable
private fun CurrentDeviceCard(
    record: MyDeviceRecord,
    primaryAction: MyDevicesPrimaryActionUi,
    speedLabel: String,
    metrics: RpLayoutMetrics,
    onDetail: () -> Unit,
    onDisconnect: () -> Unit,
    onPrimary: () -> Unit
) {
    val shape = RoundedCornerShape((metrics.cornerRadiusDp * 1.2f).dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(RpColors.Surface)
            .border(1.dp, RpColors.Line, shape)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy((metrics.contentPaddingDp * 0.85f).dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = (metrics.contentPaddingDp * 1.15f).dp,
                    vertical = (metrics.contentPaddingDp * 0.95f).dp
                )
        ) {
            RobotThumb(metrics = metrics)
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.3f).dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.5f).dp)
                ) {
                    Text(
                        text = record.displayName,
                        color = RpColors.TextPrimary,
                        fontSize = (metrics.baseSp + 3f * metrics.scale).sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    TagPill(
                        text = record.tag,
                        color = if (record.connected) RpColors.OkFg else RpColors.DangerFg,
                        background = if (record.connected) RpColors.OkSoft else RpColors.DangerSoft,
                        metrics = metrics
                    )
                }
                Text(
                    text = MyDevicesPolicy.currentCardMeta(record, speedLabel),
                    color = RpColors.TextSecondary,
                    fontSize = (metrics.smallSp + 1f * metrics.scale).sp,
                    lineHeight = 1.45.em,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(RpColors.Line)
        )
        Row(modifier = Modifier.fillMaxWidth()) {
            DeviceCardAction(
                id = "current_detail",
                text = "设备详情",
                color = RpColors.TextPrimary,
                metrics = metrics,
                onClick = onDetail,
                modifier = Modifier.weight(1f)
            )
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height((metrics.buttonHeightDp * 1.05f).dp)
                    .background(RpColors.Line)
            )
            DeviceCardAction(
                id = "current_disconnect",
                text = "断开连接",
                color = RpColors.DangerText,
                metrics = metrics,
                onClick = onDisconnect,
                modifier = Modifier.weight(1f)
            )
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height((metrics.buttonHeightDp * 1.05f).dp)
                    .background(RpColors.Line)
            )
            DeviceCardAction(
                id = "current_primary",
                text = primaryAction.label,
                color = RpColors.BrandText,
                metrics = metrics,
                onClick = onPrimary,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun DeviceCardAction(
    id: String,
    text: String,
    color: androidx.compose.ui.graphics.Color,
    metrics: RpLayoutMetrics,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val focused = LocalMyDevicesNavController.current?.focusedId == id
    UiTestAction(
        id = "mydevices.$id",
        text = text,
        onAction = onClick
    )
    Box(
        modifier = modifier
            .height((metrics.buttonHeightDp * 1.05f).dp)
            .myDevicesNavItem(id, onClick, shape = RoundedCornerShape(0.dp))
            .padding(horizontal = (metrics.smallSp * 0.4f).dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.3f).dp)
        ) {
            Text(
                text = text,
                color = color,
                fontSize = (metrics.smallSp + 2f * metrics.scale).sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            RpKeycapHint(label = "A", metrics = metrics, highlighted = focused)
        }
    }
}

@Composable
private fun EmptyCurrentDeviceCard(
    metrics: RpLayoutMetrics,
    onSearch: () -> Unit
) {
    val shape = RoundedCornerShape((metrics.cornerRadiusDp * 1.2f).dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(RpColors.Surface)
            .border(1.dp, RpColors.Edge, shape)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy((metrics.contentPaddingDp * 0.85f).dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = (metrics.contentPaddingDp * 1.15f).dp,
                    vertical = (metrics.contentPaddingDp * 0.95f).dp
                )
        ) {
            Box(
                modifier = Modifier
                    .size((metrics.buttonHeightDp * 1.35f).dp)
                    .clip(RoundedCornerShape(metrics.cornerRadiusDp.dp))
                    .background(RpColors.Raise),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.Devices,
                    contentDescription = null,
                    tint = RpColors.TextMuted,
                    modifier = Modifier.size((metrics.iconSizeDp * 1.5f).dp)
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = "尚未连接机器人",
                    color = RpColors.TextPrimary,
                    fontSize = (metrics.baseSp + 2f * metrics.scale).sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "搜索附近的机器人或从下方历史设备快速连接",
                    color = RpColors.TextSecondary,
                    fontSize = (metrics.smallSp + 1f * metrics.scale).sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(RpColors.Line)
        )
        DeviceCardAction(
            id = "empty_connect",
            text = "连接机器人",
            color = RpColors.BrandText,
            metrics = metrics,
            onClick = onSearch,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun HistoryEmptyRow(metrics: RpLayoutMetrics) {
    val shape = RoundedCornerShape((metrics.cornerRadiusDp * 0.9f).dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(RpColors.Surface)
            .border(1.dp, RpColors.Line, shape)
            .padding(
                horizontal = (metrics.contentPaddingDp * 1.1f).dp,
                vertical = (metrics.contentPaddingDp * 0.9f).dp
            )
    ) {
        Text(
            text = "暂无其他历史设备记录",
            color = RpColors.TextSecondary,
            fontSize = (metrics.smallSp + 1f * metrics.scale).sp
        )
    }
}

@Composable
private fun HistoryDeviceRow(
    record: MyDeviceRecord,
    connected: Boolean,
    metrics: RpLayoutMetrics,
    onDetail: () -> Unit,
    onConnect: () -> Unit
) {
    val shape = RoundedCornerShape((metrics.cornerRadiusDp * 0.9f).dp)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy((metrics.contentPaddingDp * 0.7f).dp),
        modifier = Modifier
            .fillMaxWidth()
            .myDevicesNavItem(
                id = "history_row_${record.key}",
                onClick = onDetail,
                shape = shape,
                rowChildren = listOf("history_detail_${record.key}", "history_connect_${record.key}")
            )
            .padding(
                horizontal = (metrics.smallSp * 0.55f).dp,
                vertical = (metrics.smallSp * 0.55f).dp
            )
    ) {
        RobotThumb(metrics = metrics)
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.45f).dp)
            ) {
                Text(
                    text = record.displayName,
                    color = RpColors.TextPrimary,
                    fontSize = (metrics.baseSp + 1.5f * metrics.scale).sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                TagPill(
                    text = record.tag,
                    color = if (record.isRecent) RpColors.BrandText else RpColors.TextSoft,
                    background = if (record.isRecent) RpColors.BrandSoft else RpColors.Control,
                    metrics = metrics
                )
            }
            Text(
                text = record.metaLine,
                color = RpColors.TextSecondary,
                fontSize = (metrics.smallSp + 0.5f * metrics.scale).sp,
                lineHeight = 1.45.em,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.4f).dp)
        ) {
            HistoryActionButton(
                id = "history_detail_${record.key}",
                text = "详情",
                metrics = metrics,
                filled = false,
                parentId = "history_row_${record.key}",
                onClick = onDetail
            )
            HistoryActionButton(
                id = "history_connect_${record.key}",
                text = if (connected) "切换连接" else "连接",
                metrics = metrics,
                filled = true,
                parentId = "history_row_${record.key}",
                onClick = onConnect
            )
        }
    }
}

@Composable
private fun HistoryActionButton(
    id: String,
    text: String,
    metrics: RpLayoutMetrics,
    filled: Boolean,
    parentId: String? = null,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape((metrics.cornerRadiusDp * 0.7f).dp)
    val focused = LocalMyDevicesNavController.current?.isFocused(id) == true
    Box(
        modifier = Modifier
            .height((metrics.buttonHeightDp * 0.86f).dp)
            .clip(shape)
            .background(if (filled) RpColors.Brand else RpColors.Control)
            .then(if (filled) Modifier else Modifier.border(1.dp, RpColors.Edge, shape))
            .myDevicesNavItem(id, onClick, shape = shape, parentId = parentId)
            .padding(horizontal = (metrics.smallSp * 0.7f).dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.25f).dp)
        ) {
            Text(
                text = text,
                color = if (filled) androidx.compose.ui.graphics.Color.White else RpColors.TextPrimary,
                fontSize = (metrics.smallSp + 1f * metrics.scale).sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
            RpKeycapHint(label = "A", metrics = metrics, highlighted = focused)
        }
    }
}

@Composable
private fun TrustDevicesSection(
    state: TrustedDevicesState,
    bindings: List<MyDeviceRecord>,
    targetKey: String?,
    metrics: RpLayoutMetrics,
    onSelectTarget: (String) -> Unit,
    onRefresh: () -> Unit,
    onDelete: (TrustedDeviceItem) -> Unit
) {
    if (bindings.isEmpty()) {
        HistoryEmptyRow(metrics = metrics)
        return
    }
    UiTestAction(
        id = "mydevices.trust.summary",
        enabled = true,
        text = "loaded=${if (state.loaded) 1 else 0} items=${state.items.size} " +
            "active=${state.items.count { !it.revoked }}",
        kind = "status"
    )
    val shape = RoundedCornerShape((metrics.cornerRadiusDp * 1.05f).dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(RpColors.Surface)
            .border(1.dp, RpColors.Line, shape)
            .padding(
                horizontal = (metrics.contentPaddingDp * 1.05f).dp,
                vertical = (metrics.contentPaddingDp * 0.9f).dp
            ),
        verticalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.55f).dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.5f).dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "机器人已配对设备（信任记录）",
                    color = RpColors.TextPrimary,
                    fontSize = (metrics.baseSp + 0.5f * metrics.scale).sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val targetName = state.targetName
                    ?: bindings.firstOrNull { it.key == targetKey }?.displayName
                    ?: bindings.firstOrNull()?.displayName
                    ?: "机器人"
                Text(
                    text = "目标机器人：$targetName",
                    color = RpColors.TextSecondary,
                    fontSize = (metrics.smallSp + 0.5f * metrics.scale).sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            val refreshShape = RoundedCornerShape((metrics.cornerRadiusDp * 0.65f).dp)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .height((metrics.buttonHeightDp * 0.8f).dp)
                    .clip(refreshShape)
                    .background(RpColors.Control)
                    .border(1.dp, RpColors.Edge, refreshShape)
                    .myDevicesNavItem(
                        "trust_refresh",
                        onRefresh,
                        enabled = !state.loading && state.busyAppKeyId == null,
                        shape = refreshShape
                    )
                    .padding(horizontal = (metrics.smallSp * 0.65f).dp)
            ) {
                if (state.loading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size((metrics.smallSp * 1.1f).dp),
                        color = RpColors.BrandText,
                        strokeWidth = 2.dp
                    )
                } else {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = null,
                        tint = RpColors.TextSoft,
                        modifier = Modifier.size((metrics.iconSizeDp * 0.8f).dp)
                    )
                }
                Text(
                    text = if (state.loading) "读取中" else "刷新",
                    color = RpColors.TextSoft,
                    fontSize = metrics.smallSp.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1
                )
                RpKeycapHint(
                    label = "A",
                    metrics = metrics,
                    highlighted = LocalMyDevicesNavController.current?.isFocused("trust_refresh") == true
                )
            }
        }

        if (bindings.size > 1) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.35f).dp)
            ) {
                bindings.forEach { record ->
                    val selected = record.key == targetKey
                    val chipShape = RoundedCornerShape((metrics.cornerRadiusDp * 0.55f).dp)
                    Box(
                        modifier = Modifier
                            .clip(chipShape)
                            .background(if (selected) RpColors.BrandSoft else RpColors.Sidebar)
                            .border(
                                1.dp,
                                if (selected) RpColors.Brand else RpColors.Line,
                                chipShape
                            )
                            .myDevicesNavItem(
                                "trust_target_${record.key}",
                                { onSelectTarget(record.key) },
                                enabled = state.busyAppKeyId == null,
                                shape = chipShape
                            )
                            .padding(
                                horizontal = (metrics.smallSp * 0.55f).dp,
                                vertical = 3.dp
                            )
                    ) {
                        Text(
                            text = record.displayName,
                            color = if (selected) RpColors.BrandText else RpColors.TextSecondary,
                            fontSize = (metrics.smallSp - 0.5f * metrics.scale).sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        state.error?.let { error ->
            val errShape = RoundedCornerShape((metrics.cornerRadiusDp * 0.7f).dp)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(errShape)
                    .background(RpColors.DangerSoft)
                    .padding(
                        horizontal = (metrics.smallSp * 0.7f).dp,
                        vertical = (metrics.smallSp * 0.5f).dp
                    )
            ) {
                Text(
                    text = error,
                    color = RpColors.DangerFg,
                    fontSize = (metrics.smallSp + 0.5f * metrics.scale).sp,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (!state.error.isNullOrBlank() && state.items.isNotEmpty()) {
            TrustMessageText(state.message, metrics)
        }
        if (state.error == null && state.message != null) {
            TrustMessageText(state.message, metrics)
        }
        if (!state.loading && state.loaded && state.error == null && state.items.isEmpty()) {
            Text(
                text = "机器人暂无已配对设备记录",
                color = RpColors.TextSecondary,
                fontSize = (metrics.smallSp + 1f * metrics.scale).sp
            )
        }
        state.items.forEach { item ->
            TrustDeviceRow(
                item = item,
                enabled = !state.loading && state.busyAppKeyId == null,
                deleting = state.busyAppKeyId == item.appKeyId,
                metrics = metrics,
                onDelete = { onDelete(item) }
            )
        }
    }
}

@Composable
private fun TrustMessageText(message: String?, metrics: RpLayoutMetrics) {
    if (message.isNullOrBlank()) return
    Text(
        text = message,
        color = RpColors.TextSecondary,
        fontSize = (metrics.smallSp + 0.5f * metrics.scale).sp
    )
}

@Composable
private fun TrustDeviceRow(
    item: TrustedDeviceItem,
    enabled: Boolean,
    deleting: Boolean,
    metrics: RpLayoutMetrics,
    onDelete: () -> Unit
) {
    val rowShape = RoundedCornerShape((metrics.cornerRadiusDp * 0.65f).dp)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.5f).dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(rowShape)
            .background(RpColors.Sidebar)
            .border(1.dp, RpColors.Line, rowShape)
            .padding(
                horizontal = (metrics.smallSp * 0.7f).dp,
                vertical = (metrics.smallSp * 0.55f).dp
            )
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.35f).dp)
            ) {
                Text(
                    text = item.name,
                    color = if (item.revoked) RpColors.TextMuted else RpColors.TextPrimary,
                    fontSize = (metrics.smallSp + 1.5f * metrics.scale).sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (item.isCurrentDevice) {
                    TagPill(
                        text = "本机",
                        color = RpColors.BrandText,
                        background = RpColors.BrandSoft,
                        metrics = metrics
                    )
                }
                TagPill(
                    text = item.stateLabel,
                    color = if (item.revoked) RpColors.TextMuted else RpColors.OkFg,
                    background = if (item.revoked) RpColors.Control else RpColors.OkSoft,
                    metrics = metrics
                )
            }
            Text(
                text = "appKeyId: ${item.appKeyId}",
                color = RpColors.TextSecondary,
                fontSize = (metrics.smallSp - 0.5f * metrics.scale).sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (!item.revoked) {
            val btnShape = RoundedCornerShape((metrics.cornerRadiusDp * 0.6f).dp)
            Box(
                modifier = Modifier
                    .height((metrics.buttonHeightDp * 0.78f).dp)
                    .clip(btnShape)
                    .background(RpColors.DangerSoft)
                    .border(1.dp, RpColors.Danger.copy(alpha = 0.35f), btnShape)
                    .myDevicesNavItem(
                        "trust_delete_${item.appKeyId}",
                        onDelete,
                        enabled = enabled && item.canDelete,
                        shape = btnShape
                    )
                    .padding(horizontal = (metrics.smallSp * 0.65f).dp),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.25f).dp)
                ) {
                    Text(
                        text = if (deleting) "删除中…" else "删除/吊销",
                        color = RpColors.DangerFg,
                        fontSize = (metrics.smallSp + 0.5f * metrics.scale).sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                    RpKeycapHint(
                        label = "A",
                        metrics = metrics,
                        highlighted = LocalMyDevicesNavController.current?.isFocused("trust_delete_${item.appKeyId}") == true
                    )
                }
            }
        }
    }
}
