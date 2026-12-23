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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gamepad.controller.R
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
import com.gamepad.controller.domain.model.TrustedDevicesState
import com.gamepad.controller.presentation.components.rp.DeviceDetailDialog
import com.gamepad.controller.presentation.components.rp.RpActionDialog
import com.gamepad.controller.presentation.components.rp.RpKeycap
import com.gamepad.controller.presentation.components.rp.accentColor
import com.gamepad.controller.presentation.theme.RpColors
import com.gamepad.controller.presentation.theme.RpLayoutMetrics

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
    globalStatus: GlobalStatusUi,
    home: HomeUiModel,
    speedLabel: String,
    metrics: RpLayoutMetrics,
    onBack: () -> Unit,
    onSearchNew: () -> Unit,
    onPrimaryAction: () -> Unit,
    onRequestDisconnect: () -> Unit,
    onConnectBinding: (String) -> Unit,
    onRefreshBindings: () -> Unit,
    onRefreshTrust: (String?) -> Unit,
    onRevokeTrust: (String, String?) -> Unit,
    modifier: Modifier = Modifier
) {
    LaunchedEffect(Unit) { onRefreshBindings() }

    var detailRecord by remember { mutableStateOf<MyDeviceRecord?>(null) }
    var selectedTrustKey by remember { mutableStateOf<String?>(null) }
    var pendingDelete by remember { mutableStateOf<TrustedDeviceItem?>(null) }

    val trustTargetKey = MyDevicesPolicy.resolveTrustTarget(
        records = state.bindings,
        selectedKey = selectedTrustKey,
        currentKey = state.current?.key ?: state.activeKey
    )
    LaunchedEffect(trustTargetKey, state.bindings) {
        if (trustTargetKey != null) onRefreshTrust(trustTargetKey)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(RpColors.Canvas)
    ) {
        MyDevicesHeader(
            subtitle = state.subtitle,
            globalStatus = globalStatus,
            home = home,
            current = state.current,
            connected = state.connected,
            disconnectedInSession = state.disconnectedInSession,
            metrics = metrics,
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

@Composable
private fun MyDevicesHeader(
    subtitle: String,
    globalStatus: GlobalStatusUi,
    home: HomeUiModel,
    current: MyDeviceRecord?,
    connected: Boolean,
    disconnectedInSession: Boolean,
    metrics: RpLayoutMetrics,
    onBack: () -> Unit,
    onSearchNew: () -> Unit
) {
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
            val backShape = RoundedCornerShape((metrics.cornerRadiusDp * 0.75f).dp)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .height(metrics.buttonHeightDp.dp)
                    .clip(backShape)
                    .background(RpColors.Control)
                    .border(1.dp, RpColors.Edge, backShape)
                    .clickable(onClick = onBack)
                    .padding(horizontal = (metrics.baseSp * 0.45f).dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "返回首页",
                    tint = RpColors.TextPrimary,
                    modifier = Modifier.size((metrics.iconSizeDp * 1.05f).dp)
                )
                if (metrics.terminal == TerminalType.HANDHELD) {
                    RpKeycap(label = "B", sizeDp = metrics.keycapSizeDp * 0.78f)
                }
            }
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
                    .clickable(onClick = onSearchNew)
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
            }
        }
        MyDevicesGlobalStatusBar(
            globalStatus = globalStatus,
            home = home,
            current = current,
            connected = connected,
            disconnectedInSession = disconnectedInSession,
            metrics = metrics,
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = (metrics.contentPaddingDp * 1.45f).dp,
                    end = (metrics.contentPaddingDp * 1.45f).dp,
                    bottom = (metrics.contentPaddingDp * 0.5f).dp
                )
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(RpColors.Line)
        )
    }
}

@Composable
private fun MyDevicesGlobalStatusBar(
    globalStatus: GlobalStatusUi,
    home: HomeUiModel,
    current: MyDeviceRecord?,
    connected: Boolean,
    disconnectedInSession: Boolean,
    metrics: RpLayoutMetrics,
    modifier: Modifier = Modifier
) {
    val alert = globalStatus.alert
    val fallbackAlert = home.alert
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.3f).dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.42f).dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            val dotColor = when {
                disconnectedInSession || globalStatus.stateFault -> RpColors.DangerHover
                connected -> RpColors.OkFg
                else -> RpColors.TextMuted
            }
            GsbStatusDot(color = dotColor, sizeDp = (6f * metrics.scale).coerceAtLeast(5f))
            when {
                connected -> {
                    Text(
                        text = home.deviceTitle,
                        color = RpColors.TextPrimary,
                        fontSize = (metrics.smallSp + 0.5f * metrics.scale).sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = home.linkLabel,
                        color = RpColors.TextSecondary,
                        fontSize = metrics.smallSp.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    globalStatus.battery?.let { battery ->
                        GsbBatteryPill(
                            percent = battery.percent,
                            level = battery.level,
                            metrics = metrics
                        )
                    }
                    Text(
                        text = globalStatus.stateLabelOverride ?: home.bodyLabel,
                        color = if (globalStatus.stateFault) RpColors.DangerFg else home.bodyState.accentColor(),
                        fontSize = metrics.smallSp.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                disconnectedInSession -> {
                    Text(
                        text = current?.displayName ?: home.deviceTitle,
                        color = RpColors.TextPrimary,
                        fontSize = (metrics.smallSp + 0.5f * metrics.scale).sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "连接已中断",
                        color = RpColors.DangerFg,
                        fontSize = metrics.smallSp.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1
                    )
                    Text(
                        text = globalStatus.stateLabelOverride ?: home.bodyLabel,
                        color = RpColors.DangerFg,
                        fontSize = metrics.smallSp.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                else -> {
                    Text(
                        text = "未连接设备",
                        color = RpColors.TextSecondary,
                        fontSize = metrics.smallSp.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1
                    )
                }
            }
        }
        if (alert != null || fallbackAlert != null) {
            val fallbackTone = if (home.connectionStatus == ConnectionStatus.CONNECTED) {
                GlobalStatusTone.WARN
            } else {
                GlobalStatusTone.DANGER
            }
            if (alert != null) {
                GsbAlertBanner(
                    alert = alert,
                    metrics = metrics,
                    modifier = Modifier.fillMaxWidth()
                )
            } else {
                GsbAlertBanner(
                    text = fallbackAlert.orEmpty(),
                    tone = fallbackTone,
                    metrics = metrics,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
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
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(metrics.cornerRadiusDp.dp))
            .background(RpColors.Raise),
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = painterResource(id = R.drawable.rp1_front),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize().padding(4.dp)
        )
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
                    lineHeight = ((metrics.smallSp + 1f) * 1.4f * metrics.scale).sp,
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
    text: String,
    color: androidx.compose.ui.graphics.Color,
    metrics: RpLayoutMetrics,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .height((metrics.buttonHeightDp * 1.05f).dp)
            .clickable(onClick = onClick)
            .padding(horizontal = (metrics.smallSp * 0.4f).dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = color,
            fontSize = (metrics.smallSp + 2f * metrics.scale).sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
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
            .clip(shape)
            .clickable(onClick = onDetail)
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
                lineHeight = ((metrics.smallSp + 0.5f) * 1.35f * metrics.scale).sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.4f).dp)
        ) {
            HistoryActionButton(
                text = "详情",
                metrics = metrics,
                filled = false,
                onClick = onDetail
            )
            HistoryActionButton(
                text = if (connected) "切换连接" else "连接",
                metrics = metrics,
                filled = true,
                onClick = onConnect
            )
        }
    }
}

@Composable
private fun HistoryActionButton(
    text: String,
    metrics: RpLayoutMetrics,
    filled: Boolean,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape((metrics.cornerRadiusDp * 0.7f).dp)
    Box(
        modifier = Modifier
            .height((metrics.buttonHeightDp * 0.86f).dp)
            .clip(shape)
            .background(if (filled) RpColors.Brand else RpColors.Control)
            .then(if (filled) Modifier else Modifier.border(1.dp, RpColors.Edge, shape))
            .clickable(onClick = onClick)
            .padding(horizontal = (metrics.smallSp * 0.7f).dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = if (filled) androidx.compose.ui.graphics.Color.White else RpColors.TextPrimary,
            fontSize = (metrics.smallSp + 1f * metrics.scale).sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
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
                    .clickable(enabled = !state.loading && state.busyAppKeyId == null, onClick = onRefresh)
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
                            .clickable(enabled = state.busyAppKeyId == null) {
                                onSelectTarget(record.key)
                            }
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
                    .clickable(enabled = enabled && item.canDelete, onClick = onDelete)
                    .padding(horizontal = (metrics.smallSp * 0.65f).dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (deleting) "删除中…" else "删除/吊销",
                    color = RpColors.DangerFg,
                    fontSize = (metrics.smallSp + 0.5f * metrics.scale).sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
            }
        }
    }
}
