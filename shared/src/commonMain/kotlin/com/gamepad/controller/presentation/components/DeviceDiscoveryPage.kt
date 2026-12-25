// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gamepad.controller.domain.model.DiscoveredAp
import com.gamepad.controller.domain.model.DiscoveryCopy
import com.gamepad.controller.domain.model.DiscoveryLink
import com.gamepad.controller.domain.model.DiscoveryScanPhase
import com.gamepad.controller.domain.model.DiscoveryUiState
import com.gamepad.controller.presentation.components.rp.RpFlowScaffold
import com.gamepad.controller.presentation.components.rp.RpKeycapHint
import com.gamepad.controller.presentation.components.rp.RpPrimaryButton
import com.gamepad.controller.presentation.components.rp.RpSecondaryButton
import com.gamepad.controller.presentation.components.rp.RpSignalBars
import com.gamepad.controller.presentation.components.rp.RpTag
import com.gamepad.controller.presentation.theme.RpColors
import com.gamepad.controller.presentation.theme.RpLayoutMetrics
import com.gamepad.controller.presentation.ui.UiTestAction

@Composable
fun DeviceDiscoveryPage(
    state: DiscoveryUiState,
    metrics: RpLayoutMetrics,
    background: @Composable () -> Unit,
    onBack: () -> Unit,
    onRescan: () -> Unit,
    onCardClick: (String) -> Unit,
    onLinkSelect: (DiscoveryLink) -> Unit,
    onConnect: (String) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scanning = state.scanPhase == DiscoveryScanPhase.SCANNING ||
        state.scanPhase == DiscoveryScanPhase.IDLE
    val connecting = state.connectingSsid != null
    val status = DiscoveryCopy.scanStatus(state.scanPhase, state.devices.size)
    val virtualDevices = state.devices.filter { it.isVirtual }
    val realDevices = state.devices.filterNot { it.isVirtual }
    val expanded = state.selectedDevice
        ?.takeIf { it.isVirtual || (!scanning && state.scanPhase == DiscoveryScanPhase.DONE) }
    val nav = LocalMyDevicesNavController.current

    RpFlowScaffold(
        title = DiscoveryCopy.TITLE,
        subtitle = status,
        metrics = metrics,
        onBack = onBack,
        showBackKeycap = true,
        backEnabled = !connecting,
        backTestId = "discover.back",
        background = background,
        modifier = modifier,
        rightContentTopAlign = true,
        rightContent = { rightModifier ->
            if (expanded != null) {
                ExpandedDeviceControls(
                    device = expanded,
                    state = state,
                    metrics = metrics,
                    onLinkSelect = onLinkSelect,
                    onConnect = onConnect,
                    onRetry = onRetry,
                    modifier = rightModifier
                )
            }
        },
        footer = {
            if (state.apSupported) {
                val rescanFocused = LocalMyDevicesNavController.current?.isFocused("ap_rescan") == true
                UiTestAction(
                    id = "discover.rescan",
                    enabled = !scanning && !connecting,
                    text = if (scanning) "搜索中" else "重新搜索",
                    onAction = {
                        nav?.focus("ap_rescan")
                        onRescan()
                    }
                )
                RpSecondaryButton(
                    text = if (scanning) "搜索中" else "重新搜索",
                    onClick = {
                        nav?.focus("ap_rescan")
                        onRescan()
                    },
                    metrics = metrics,
                    modifier = Modifier
                        .fillMaxWidth()
                        .myDevicesNavTarget(
                            id = "ap_rescan",
                            onConfirm = onRescan,
                            enabled = !scanning && !connecting
                        ),
                    enabled = !scanning && !connecting,
                    loading = scanning,
                    leadingIcon = if (scanning) null else Icons.Filled.Refresh,
                    keycap = if (metrics.hasGamepad && rescanFocused) "A" else null,
                    keycapHighlighted = rescanFocused,
                    focused = rescanFocused
                )
            }
        }
    ) {
        val listVisible = virtualDevices.isNotEmpty() ||
            (state.scanPhase == DiscoveryScanPhase.DONE && realDevices.isNotEmpty())
        if (!listVisible) {
            when {
                !state.apSupported -> DiscoverStateCard(
                    title = DiscoveryCopy.WIFI_UNSUPPORTED,
                    description = "该设备没有可用的直连搜索能力，无法扫描附近机器人。",
                    error = true,
                    metrics = metrics
                )
                state.scanPhase == DiscoveryScanPhase.IDLE ||
                    state.scanPhase == DiscoveryScanPhase.SCANNING -> DiscoverStateCard(
                    title = null,
                    description = DiscoveryCopy.SCANNING_DESCRIPTION,
                    loading = true,
                    metrics = metrics
                )
                state.scanPhase == DiscoveryScanPhase.ERROR -> DiscoverStateCard(
                    title = DiscoveryCopy.ERROR_TITLE,
                    description = state.scanMessage ?: "请检查 Wi-Fi 权限与系统定位后重试",
                    error = true,
                    metrics = metrics
                )
                else -> DiscoverStateCard(
                    title = DiscoveryCopy.EMPTY_TITLE,
                    description = DiscoveryCopy.EMPTY_DESCRIPTION,
                    metrics = metrics
                )
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.55f).dp)
            ) {
                // 虚拟机器人置顶；即使 Wi-Fi 扫描中/失败/无热点也保留展示。
                (virtualDevices + realDevices).forEach { device ->
                    DeviceApCard(
                        device = device,
                        expanded = state.expandedSsid == device.key,
                        connecting = state.connectingSsid == device.key,
                        busy = state.busyConnecting,
                        metrics = metrics,
                        onClick = { onCardClick(device.key) }
                    )
                }
                if (realDevices.isEmpty()) {
                    when {
                        !state.apSupported -> DiscoverStateCard(
                            title = DiscoveryCopy.WIFI_UNSUPPORTED,
                            description = "该设备没有可用的直连搜索能力，无法扫描附近机器人。",
                            error = true,
                            metrics = metrics
                        )
                        state.scanPhase == DiscoveryScanPhase.IDLE ||
                            state.scanPhase == DiscoveryScanPhase.SCANNING -> DiscoverStateCard(
                            title = null,
                            description = DiscoveryCopy.SCANNING_DESCRIPTION,
                            loading = true,
                            metrics = metrics
                        )
                        state.scanPhase == DiscoveryScanPhase.ERROR -> DiscoverStateCard(
                            title = DiscoveryCopy.ERROR_TITLE,
                            description = state.scanMessage ?: "请检查 Wi-Fi 权限与系统定位后重试",
                            error = true,
                            metrics = metrics
                        )
                        else -> Unit
                    }
                }
            }
        }
    }
}

@Composable
private fun DiscoverStateCard(
    title: String?,
    description: String,
    metrics: RpLayoutMetrics,
    loading: Boolean = false,
    error: Boolean = false
) {
    val shape = RoundedCornerShape(metrics.cornerRadiusDp.dp)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.65f).dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(RpColors.Surface)
            .border(1.dp, RpColors.Line, shape)
            .padding(
                horizontal = (metrics.contentPaddingDp * 1.3f).dp,
                vertical = (metrics.contentPaddingDp * 2.2f).dp
            )
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size((metrics.iconSizeDp * 1.7f).dp),
                color = RpColors.BrandText,
                strokeWidth = 2.dp
            )
        } else {
            Icon(
                imageVector = if (error) Icons.Filled.Warning else Icons.Filled.Devices,
                contentDescription = null,
                tint = if (error) RpColors.DangerText else RpColors.TextMuted,
                modifier = Modifier.size((metrics.iconSizeDp * 1.8f).dp)
            )
        }
        if (title != null) {
            Text(
                text = title,
                color = RpColors.TextPrimary,
                fontSize = (metrics.baseSp + 1.5f * metrics.scale).sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth()
            )
        }
        Text(
            text = description,
            color = RpColors.TextSecondary,
            fontSize = (metrics.smallSp + 1f * metrics.scale).sp,
            lineHeight = (metrics.smallSp * 1.55f).sp,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun DeviceApCard(
    device: DiscoveredAp,
    expanded: Boolean,
    connecting: Boolean,
    busy: Boolean,
    metrics: RpLayoutMetrics,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(metrics.cornerRadiusDp.dp)
    val cardId = "ap_card_${device.key}"
    val focused = LocalMyDevicesNavController.current?.isFocused(cardId) == true
    UiTestAction(
        id = if (device.isVirtual) {
            "discover.virtual.item.${device.virtualId ?: device.key}"
        } else {
            "discover.item.${device.key}"
        },
        enabled = !busy,
        text = device.ssid,
        onAction = onClick
    )
    Column(
        verticalArrangement = Arrangement.spacedBy(
            (metrics.smallSp * 0.22f).dp,
            Alignment.CenterVertically
        ),
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = (metrics.buttonHeightDp * 1.42f).dp)
            .clip(shape)
            .background(if (expanded) RpColors.Raise else Color.Transparent)
            .myDevicesNavItem(cardId, onClick, enabled = !busy, shape = shape)
            .padding(
                horizontal = (metrics.contentPaddingDp * 1.25f).dp,
                vertical = (metrics.contentPaddingDp * 0.55f).dp
            )
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = device.ssid,
                color = RpColors.TextPrimary,
                fontSize = (metrics.baseSp + 1.5f * metrics.scale).sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            if (!device.isVirtual) {
                Spacer(Modifier.width((metrics.smallSp * 0.5f).dp))
                RpSignalBars(bars = device.signalBars, metrics = metrics)
            }
            if (device.paired) {
                Spacer(Modifier.width((metrics.smallSp * 0.45f).dp))
                RpTag(text = "历史已配对", metrics = metrics)
            }
            Spacer(Modifier.weight(1f))
            if (connecting) {
                CircularProgressIndicator(
                    modifier = Modifier.size((metrics.iconSizeDp * 0.85f).dp),
                    color = RpColors.BrandText,
                    strokeWidth = 2.dp
                )
            } else if (expanded) {
                RpKeycapHint(label = "A", metrics = metrics, highlighted = focused)
                Icon(
                    imageVector = Icons.Filled.KeyboardArrowRight,
                    contentDescription = "已展开",
                    tint = RpColors.TextSoft,
                    modifier = Modifier.size(metrics.iconSizeDp.dp)
                )
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.35f).dp)
        ) {
            Text(
                text = if (device.isVirtual) DiscoveryCopy.VIRTUAL_META
                else DiscoveryCopy.deviceMeta(device.signalLabel),
                color = RpColors.TextSecondary,
                fontSize = (metrics.smallSp + 0.5f * metrics.scale).sp,
                maxLines = if (device.isVirtual) 2 else 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            if (device.isVirtual) {
                RpTag(
                    text = DiscoveryCopy.VIRTUAL_CONNECTION,
                    metrics = metrics,
                    color = RpColors.TextSecondary,
                    background = Color(0x1FFFFFFF)
                )
            } else if (device.remembered) {
                RpTag(
                    text = "已记住密码",
                    metrics = metrics,
                    color = RpColors.TextSoft,
                    background = Color(0x1FFFFFFF)
                )
            }
        }
    }
}

@Composable
private fun ExpandedDeviceControls(
    device: DiscoveredAp,
    state: DiscoveryUiState,
    metrics: RpLayoutMetrics,
    onLinkSelect: (DiscoveryLink) -> Unit,
    onConnect: (String) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    val connecting = state.connectingSsid == device.key
    val busy = state.busyConnecting
    val nav = LocalMyDevicesNavController.current
    val linkHeight = (metrics.buttonHeightDp * 1.85f).dp
    Column(
        verticalArrangement = Arrangement.SpaceBetween,
        modifier = modifier
            .fillMaxSize()
            .padding(top = (metrics.baseSp * 1.15f).dp)
    ) {
        Text(
            text = "选择连接方式",
            color = RpColors.TextSecondary,
            fontSize = (metrics.baseSp - 1f * metrics.scale).sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1
        )
        Column(
            verticalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.6f).dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            if (state.connectErrorSsid == device.key && !state.connectError.isNullOrBlank()) {
                ConnectErrorBar(
                    message = state.connectError,
                    retryEnabled = !busy,
                    onRetry = onRetry,
                    metrics = metrics
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.65f).dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // 蓝牙未实现，不展示入口；真实项走 AP，虚拟项走本机虚拟连接。
                if (device.isVirtual) {
                    VirtualLinkCard(
                        metrics = metrics,
                        modifier = Modifier
                            .weight(1f)
                            .height(linkHeight)
                    )
                } else {
                    ApLinkCard(
                        selected = state.selectedLink == DiscoveryLink.AP,
                        enabled = !busy,
                        metrics = metrics,
                        onClick = { onLinkSelect(DiscoveryLink.AP) },
                        modifier = Modifier
                            .weight(1f)
                            .height(linkHeight)
                    )
                }
                val connectId = "ap_connect_${device.key}"
                val connectFocused = LocalMyDevicesNavController.current?.isFocused(connectId) == true
                UiTestAction(
                    id = "discover.connect.${device.virtualId ?: device.key}",
                    enabled = !busy,
                    text = if (connecting) "连接中" else "连接",
                    onAction = {
                        nav?.focus(connectId)
                        onConnect(device.key)
                    }
                )
                RpPrimaryButton(
                    text = if (connecting) "连接中" else "连接",
                    onClick = {
                        nav?.focus(connectId)
                        onConnect(device.key)
                    },
                    metrics = metrics,
                    modifier = Modifier
                        .width((linkHeight.value * 1.85f).dp)
                        .myDevicesNavTarget(
                            id = connectId,
                            onConfirm = { onConnect(device.key) },
                            enabled = !busy
                        ),
                    enabled = !busy,
                    loading = connecting,
                    keycap = if (metrics.hasGamepad && connectFocused) "A" else null,
                    keycapHighlighted = connectFocused,
                    focused = connectFocused,
                    heightDp = linkHeight.value
                )
            }
        }
    }
}

@Composable
private fun VirtualLinkCard(
    metrics: RpLayoutMetrics,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(metrics.cornerRadiusDp.dp)
    val dotSize = (metrics.baseSp * 0.95f).dp
    val linkFocused = LocalMyDevicesNavController.current?.isFocused("ap_link") == true
    UiTestAction(
        id = "discover.link.virtual",
        text = DiscoveryCopy.VIRTUAL_CONNECTION
    )
    Column(
        verticalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.35f).dp),
        modifier = modifier
            .clip(shape)
            .background(RpColors.Raise)
            .myDevicesNavItem("ap_link", {}, enabled = true, shape = shape)
            .padding(
                horizontal = (metrics.contentPaddingDp * 1.3f).dp,
                vertical = (metrics.contentPaddingDp * 0.8f).dp
            )
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.55f).dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(
                imageVector = Icons.Filled.Devices,
                contentDescription = null,
                tint = RpColors.TextPrimary,
                modifier = Modifier.size((metrics.iconSizeDp * 1.05f).dp)
            )
            Text(
                text = DiscoveryCopy.VIRTUAL_CONNECTION,
                color = RpColors.TextPrimary,
                fontSize = (metrics.baseSp + 0.5f * metrics.scale).sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
            RpTag(text = "调试", metrics = metrics)
            Spacer(Modifier.weight(1f))
            RpKeycapHint(label = "A", metrics = metrics, highlighted = linkFocused)
            Box(
                modifier = Modifier
                    .size(dotSize)
                    .clip(CircleShape)
                    .border(2.dp, RpColors.Brand, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(dotSize * 0.42f)
                        .clip(CircleShape)
                        .background(RpColors.Brand)
                )
            }
        }
        Text(
            text = "本机模拟 · 配对提示请到 设置 → 开发者 页查看",
            color = RpColors.TextSecondary,
            fontSize = metrics.smallSp.sp,
            lineHeight = (metrics.smallSp * 1.35f).sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ApLinkCard(
    selected: Boolean,
    enabled: Boolean,
    metrics: RpLayoutMetrics,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(metrics.cornerRadiusDp.dp)
    val dotSize = (metrics.baseSp * 0.95f).dp
    val linkFocused = LocalMyDevicesNavController.current?.isFocused("ap_link") == true
    UiTestAction(
        id = "discover.link.ap",
        enabled = enabled,
        text = "AP 直连",
        selected = selected,
        onAction = onClick
    )
    Column(
        verticalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.35f).dp),
        modifier = modifier
            .clip(shape)
            .background(if (selected) RpColors.Raise else Color.Transparent)
            .border(
                width = if (selected) 0.dp else 2.dp,
                color = if (selected) Color.Transparent else RpColors.Edge.copy(alpha = 0.7f),
                shape = shape
            )
            .myDevicesNavItem("ap_link", onClick, enabled = enabled, shape = shape)
            .alpha(if (enabled) 1f else 0.55f)
            .padding(
                horizontal = (metrics.contentPaddingDp * 1.3f).dp,
                vertical = (metrics.contentPaddingDp * 0.8f).dp
            )
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.55f).dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(
                imageVector = Icons.Filled.Wifi,
                contentDescription = null,
                tint = if (selected) RpColors.TextPrimary else RpColors.TextSecondary,
                modifier = Modifier.size((metrics.iconSizeDp * 1.05f).dp)
            )
            Text(
                text = "AP 直连",
                color = RpColors.TextPrimary,
                fontSize = (metrics.baseSp + 0.5f * metrics.scale).sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
            RpTag(text = "推荐", metrics = metrics)
            Spacer(Modifier.weight(1f))
            RpKeycapHint(label = "A", metrics = metrics, highlighted = linkFocused)
            Box(
                modifier = Modifier
                    .size(dotSize)
                    .clip(CircleShape)
                    .border(2.dp, if (selected) RpColors.Brand else RpColors.TextSecondary, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                if (selected) {
                    Box(
                        modifier = Modifier
                            .size(dotSize * 0.42f)
                            .clip(CircleShape)
                            .background(RpColors.Brand)
                    )
                }
            }
        }
        Text(
            text = "直连机器人热点 · 连接期间通常无法联网",
            color = RpColors.TextSecondary,
            fontSize = metrics.smallSp.sp,
            lineHeight = (metrics.smallSp * 1.35f).sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ConnectErrorBar(
    message: String,
    retryEnabled: Boolean,
    onRetry: () -> Unit,
    metrics: RpLayoutMetrics
) {
    val shape = RoundedCornerShape(metrics.cornerRadiusDp.dp)
    val nav = LocalMyDevicesNavController.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.5f).dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(RpColors.DangerSoft)
            .padding(
                horizontal = (metrics.contentPaddingDp * 0.9f).dp,
                vertical = (metrics.contentPaddingDp * 0.6f).dp
            )
    ) {
        Text(
            text = message,
            color = RpColors.DangerFg,
            fontSize = (metrics.smallSp + 0.5f * metrics.scale).sp,
            lineHeight = (metrics.smallSp * 1.35f).sp,
            modifier = Modifier.weight(1f)
        )
        val retryFocused = LocalMyDevicesNavController.current?.isFocused("ap_retry") == true
        UiTestAction(
            id = "discover.retry",
            enabled = retryEnabled,
            text = "重试",
            onAction = {
                nav?.focus("ap_retry")
                onRetry()
            }
        )
        RpSecondaryButton(
            text = "重试",
            onClick = {
                nav?.focus("ap_retry")
                onRetry()
            },
            metrics = metrics,
            modifier = Modifier.myDevicesNavTarget(
                id = "ap_retry",
                onConfirm = onRetry,
                enabled = retryEnabled
            ),
            enabled = retryEnabled,
            keycap = if (metrics.hasGamepad && retryFocused) "A" else null,
            keycapHighlighted = retryFocused,
            focused = retryFocused,
            heightDp = metrics.buttonHeightDp * 0.78f
        )
    }
}
