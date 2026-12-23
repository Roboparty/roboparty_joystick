// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.RocketLaunch
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.gamepad.controller.domain.model.AppOverlay
import com.gamepad.controller.domain.model.AppSessionEvent
import com.gamepad.controller.domain.model.AppSessionState
import com.gamepad.controller.domain.model.DeviceDropdownItem
import com.gamepad.controller.domain.model.HomeCallout
import com.gamepad.controller.domain.model.HomeCta
import com.gamepad.controller.domain.model.HomeCtaIcon
import com.gamepad.controller.domain.model.HomeFeature
import com.gamepad.controller.domain.model.HomeFeatureId
import com.gamepad.controller.domain.model.HomeFocusKey
import com.gamepad.controller.domain.model.HomeTool
import com.gamepad.controller.domain.model.GlobalStatusTone
import com.gamepad.controller.domain.model.GlobalStatusUi
import com.gamepad.controller.domain.model.HomeToolId
import com.gamepad.controller.domain.model.HomeUiModel
import com.gamepad.controller.domain.model.TerminalType
import com.gamepad.controller.presentation.components.rp.RpBanner
import com.gamepad.controller.presentation.components.rp.RpBannerLevel
import com.gamepad.controller.presentation.components.rp.RpKeycap
import com.gamepad.controller.presentation.components.rp.RpStatusDot
import com.gamepad.controller.presentation.components.rp.accentColor
import com.gamepad.controller.presentation.components.rp.rpFocusRing
import com.gamepad.controller.presentation.stage.HomeRobotStage
import com.gamepad.controller.presentation.stage.RobotStage
import com.gamepad.controller.presentation.theme.RpColors
import com.gamepad.controller.presentation.theme.RpLayoutMetrics

/** 首页 HOME-01 / HOME-02：左列导航 + 右侧原生 3D 舞台，单一自适应布局。 */
@Composable
fun HomePage(
    session: AppSessionState,
    home: HomeUiModel,
    globalStatus: GlobalStatusUi,
    metrics: RpLayoutMetrics,
    stage: RobotStage,
    onEvent: (AppSessionEvent) -> Unit,
    modifier: Modifier = Modifier
) {
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(RpColors.Canvas)
    ) {
        val navWidth = maxWidth * metrics.navWidthFraction
        val stageHeight = maxHeight

        // ---- 右侧机器人舞台 ----
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = navWidth)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0.075f),
                                Color.White.copy(alpha = 0.035f),
                                Color.Transparent
                            )
                        )
                    )
            )
            HomeRobotStage(
                stage = stage,
                detailMode = session.detailMode,
                metrics = metrics,
                modifier = Modifier.fillMaxSize()
            )

            if (session.detailMode) {
                PairMarker(
                    metrics = metrics,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = stageHeight * 0.29f)
                )
            }

            if (!session.detailMode) {
                home.callouts.getOrNull(0)?.let { callout ->
                    HomeCalloutView(
                        callout = callout,
                        metrics = metrics,
                        focused = session.focus == HomeFocusKey.CALLOUT_A,
                        onClick = { onEvent(AppSessionEvent.CalloutClick(callout.action)) },
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(
                                start = (metrics.contentPaddingDp * 0.8f).dp,
                                top = stageHeight * 0.14f
                            )
                    )
                }
                home.callouts.getOrNull(1)?.let { callout ->
                    HomeCalloutView(
                        callout = callout,
                        metrics = metrics,
                        focused = session.focus == HomeFocusKey.CALLOUT_B,
                        onClick = { onEvent(AppSessionEvent.CalloutClick(callout.action)) },
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(
                                end = (metrics.contentPaddingDp * 1.2f).dp,
                                top = stageHeight * 0.40f
                            )
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy((metrics.contentPaddingDp * 0.3f).dp),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(
                        start = metrics.contentPaddingDp.dp,
                        end = metrics.contentPaddingDp.dp,
                        bottom = stageHeight * 0.035f
                    )
            ) {
                home.tools.forEach { tool ->
                    val focused = when (tool.id) {
                        HomeToolId.QUICKSTART -> session.focus == HomeFocusKey.TOOL_QUICKSTART
                        HomeToolId.DETAIL -> session.focus == HomeFocusKey.TOOL_DETAIL
                        HomeToolId.FAQ -> session.focus == HomeFocusKey.TOOL_FAQ
                    }
                    HomeToolButton(
                        tool = tool,
                        metrics = metrics,
                        focused = focused,
                        onClick = { onEvent(AppSessionEvent.ToolClick(tool.id)) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // ---- 左侧导航渐变底 ----
        Box(
            modifier = Modifier
                .width((navWidth.value * 1.16f).dp)
                .fillMaxHeight()
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(
                            Color(0xEB121315),
                            Color(0x99121315),
                            Color.Transparent
                        )
                    )
                )
        )

        // ---- 左侧导航列 ----
        Column(
            modifier = Modifier
                .width(navWidth)
                .fillMaxHeight()
                .padding(
                    horizontal = metrics.navPaddingHorizontalDp.dp,
                    vertical = metrics.navPaddingVerticalDp.dp
                )
        ) {
            DeviceHeader(
                home = home,
                globalStatus = globalStatus,
                focus = session.focus,
                metrics = metrics,
                onClick = { onEvent(AppSessionEvent.ToggleDeviceDropdown) }
            )
            if (globalStatus.alert != null || home.alert != null) {
                Spacer(Modifier.height((metrics.navPaddingVerticalDp * 0.55f).dp))
                val fallbackTone = if (home.connectionStatus ==
                    com.gamepad.controller.data.model.enums.ConnectionStatus.CONNECTED
                ) GlobalStatusTone.WARN else GlobalStatusTone.DANGER
                if (globalStatus.alert != null) {
                    GsbAlertBanner(
                        alert = globalStatus.alert,
                        metrics = metrics,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    GsbAlertBanner(
                        text = home.alert.orEmpty(),
                        tone = fallbackTone,
                        metrics = metrics,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
            Spacer(Modifier.height((metrics.navPaddingVerticalDp * 0.75f).dp))

            PrimaryCta(
                cta = home.cta,
                metrics = metrics,
                focused = session.focus == HomeFocusKey.PRIMARY_CTA,
                onClick = { onEvent(AppSessionEvent.CtaClick(home.cta.action)) }
            )
            Spacer(Modifier.height((metrics.navPaddingVerticalDp * 1.1f).dp))

            // 技能动作库 P2 / 无内容，按“无内容不展示”隐藏；其余入口按原型保留。
            Column(
                verticalArrangement = Arrangement.spacedBy((metrics.navPaddingVerticalDp * 0.5f).dp)
            ) {
                home.features
                    .filter { it.id != HomeFeatureId.ABOUT }
                    .forEach { feature ->
                        HomeFeatureRow(
                            feature = feature,
                            metrics = metrics,
                            focused = session.focus == feature.id.focusKey,
                            onClick = { onEvent(AppSessionEvent.FeatureClick(feature.id)) }
                        )
                    }
            }
            Spacer(Modifier.weight(1f))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(RpColors.Line)
            )
            Spacer(Modifier.height((metrics.navPaddingVerticalDp * 0.4f).dp))
            home.features.firstOrNull { it.id == HomeFeatureId.ABOUT }?.let { about ->
                HomeFeatureRow(
                    feature = about,
                    metrics = metrics,
                    focused = session.focus == HomeFocusKey.NAV_ABOUT,
                    compact = true,
                    onClick = { onEvent(AppSessionEvent.FeatureClick(about.id)) }
                )
            }
        }

        // ---- 设备下拉菜单 ----
        if (session.overlay == AppOverlay.DEVICE_DROPDOWN) {
            val scrimInteraction = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(4f)
                    .clickable(
                        interactionSource = scrimInteraction,
                        indication = null
                    ) { onEvent(AppSessionEvent.CloseOverlay) }
            )
            DeviceDropdown(
                home = home,
                session = session,
                metrics = metrics,
                onEvent = onEvent,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(
                        start = metrics.navPaddingHorizontalDp.dp,
                        top = (
                            metrics.navPaddingVerticalDp +
                                metrics.deviceHeaderHeightDp +
                                metrics.smallSp * 1.8f
                            ).dp
                    )
                    .width(navWidth - (metrics.navPaddingHorizontalDp * 2f).dp)
                    .zIndex(5f)
            )
        }
    }
}

private val HomeFeatureId.focusKey: HomeFocusKey
    get() = when (this) {
        HomeFeatureId.DEVICES -> HomeFocusKey.NAV_DEVICES
        HomeFeatureId.GUIDE -> HomeFocusKey.NAV_GUIDE
        HomeFeatureId.SAFETY -> HomeFocusKey.NAV_SAFETY
        HomeFeatureId.SETTINGS -> HomeFocusKey.NAV_SETTINGS
        HomeFeatureId.ABOUT -> HomeFocusKey.NAV_ABOUT
    }

@Composable
private fun DeviceHeader(
    home: HomeUiModel,
    globalStatus: GlobalStatusUi,
    focus: HomeFocusKey,
    metrics: RpLayoutMetrics,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape((metrics.cornerRadiusDp * 0.75f).dp)
    Column(verticalArrangement = Arrangement.spacedBy((metrics.navPaddingVerticalDp * 0.25f).dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy((metrics.baseSp * 0.35f).dp),
                modifier = Modifier
                    .weight(1f)
                    .height(metrics.deviceHeaderHeightDp.dp)
                    .clip(shape)
                    .clickable { onClick() }
                    .rpFocusRing(
                        focused = focus == HomeFocusKey.DEVICE_SWITCHER,
                        terminal = metrics.terminal,
                        shape = shape
                    )
                    .padding(horizontal = (metrics.navPaddingHorizontalDp * 0.5f).dp)
            ) {
                Text(
                    text = home.deviceTitle,
                    color = RpColors.TextPrimary,
                    fontSize = metrics.titleSp.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Icon(
                    imageVector = Icons.Filled.ExpandMore,
                    contentDescription = "设备列表",
                    tint = RpColors.TextSecondary,
                    modifier = Modifier.size(metrics.iconSizeDp.dp)
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy((metrics.baseSp * 0.28f).dp),
                modifier = Modifier.padding(start = 6.dp)
            ) {
                val chipColor = when {
                    home.connectionStatus ==
                        com.gamepad.controller.data.model.enums.ConnectionStatus.CONNECTED -> RpColors.OkFg
                    home.connectionStatus ==
                        com.gamepad.controller.data.model.enums.ConnectionStatus.FAILED ||
                        home.connectionStatus ==
                        com.gamepad.controller.data.model.enums.ConnectionStatus.LOST -> RpColors.DangerFg
                    home.connectionStatus ==
                        com.gamepad.controller.data.model.enums.ConnectionStatus.CONNECTING ||
                        home.connectionStatus ==
                        com.gamepad.controller.data.model.enums.ConnectionStatus.RECONNECTING -> RpColors.WarnFg
                    else -> RpColors.TextSecondary
                }
                RpStatusDot(color = chipColor, sizeDp = 7f * metrics.scale)
                Text(
                    text = home.statusChipLabel,
                    color = chipColor,
                    fontSize = metrics.smallSp.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1
                )
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy((metrics.baseSp * 0.45f).dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = (metrics.navPaddingHorizontalDp * 0.5f).dp)
        ) {
            if (home.connected) {
                val batteryPercent = home.batteryPercent
                val batteryLevel = home.batteryLevel
                if (batteryPercent != null && batteryLevel != null) {
                    GsbBatteryPill(
                        percent = batteryPercent,
                        level = batteryLevel,
                        metrics = metrics
                    )
                    StatusDivider(metrics)
                }
                RpStatusDot(color = RpColors.Ok, sizeDp = 6f * metrics.scale)
                Text(
                    text = home.linkLabel,
                    color = RpColors.TextSecondary,
                    fontSize = metrics.smallSp.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                StatusDivider(metrics)
                Text(
                    text = globalStatus.stateLabelOverride ?: home.bodyLabel,
                    color = if (globalStatus.stateFault) RpColors.DangerFg else home.bodyState.accentColor(),
                    fontSize = metrics.smallSp.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1
                )
            } else {
                RpStatusDot(color = RpColors.TextMuted, sizeDp = 6f * metrics.scale)
                Text(
                    text = home.linkLabel,
                    color = RpColors.TextSecondary,
                    fontSize = metrics.smallSp.sp,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun StatusDivider(metrics: RpLayoutMetrics) {
    Box(
        modifier = Modifier
            .width(1.dp)
            .height((metrics.smallSp * 1.05f).dp)
            .background(RpColors.Edge.copy(alpha = 0.6f))
    )
}

@Composable
private fun PrimaryCta(
    cta: HomeCta,
    metrics: RpLayoutMetrics,
    focused: Boolean,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(metrics.cornerRadiusDp.dp)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy((metrics.baseSp * 0.65f).dp),
        modifier = Modifier
            .fillMaxWidth()
            .height(metrics.ctaHeightDp.dp)
            .clip(shape)
            .background(RpColors.Raise)
            .clickable(enabled = cta.enabled) { onClick() }
            .rpFocusRing(focused = focused, terminal = metrics.terminal, shape = shape)
            .alpha(if (cta.enabled) 1f else 0.62f)
            .padding(horizontal = metrics.navPaddingHorizontalDp.dp)
    ) {
        Icon(
            imageVector = when (cta.icon) {
                HomeCtaIcon.LINK -> Icons.Filled.Link
                HomeCtaIcon.WARNING -> Icons.Filled.Warning
                HomeCtaIcon.SHIELD -> Icons.Filled.Shield
                HomeCtaIcon.CONTROL -> Icons.Filled.SportsEsports
            },
            contentDescription = null,
            tint = RpColors.TextPrimary,
            modifier = Modifier.size((metrics.iconSizeDp + 3f * metrics.scale).dp)
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = cta.label,
                color = RpColors.TextPrimary,
                fontSize = (metrics.baseSp + 2.5f * metrics.scale).sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (cta.subtitle.isNotBlank()) {
                Text(
                    text = cta.subtitle,
                    color = RpColors.TextSecondary,
                    fontSize = (metrics.smallSp + 0.5f * metrics.scale).sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (focused && metrics.terminal == TerminalType.HANDHELD) {
            RpKeycap(label = "A", sizeDp = metrics.keycapSizeDp)
        } else {
            Icon(
                imageVector = Icons.Filled.ChevronRight,
                contentDescription = null,
                tint = RpColors.TextMuted,
                modifier = Modifier.size(metrics.iconSizeDp.dp)
            )
        }
    }
}

@Composable
private fun HomeFeatureRow(
    feature: HomeFeature,
    metrics: RpLayoutMetrics,
    focused: Boolean,
    onClick: () -> Unit,
    compact: Boolean = false
) {
    val shape = RoundedCornerShape((metrics.cornerRadiusDp * 0.7f).dp)
    val rowHeight = if (compact) {
        metrics.navRowHeightDp * 0.86f
    } else if (feature.meta != null) {
        metrics.navRowHeightDp + 4f * metrics.scale
    } else {
        metrics.navRowHeightDp
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy((metrics.baseSp * 0.6f).dp),
        modifier = Modifier
            .fillMaxWidth()
            .height(rowHeight.dp)
            .clip(shape)
            .clickable { onClick() }
            .rpFocusRing(focused = focused, terminal = metrics.terminal, shape = shape)
            .padding(horizontal = (metrics.navPaddingHorizontalDp * 0.7f).dp)
    ) {
        Icon(
            imageVector = feature.icon(),
            contentDescription = null,
            tint = if (focused) RpColors.TextPrimary else RpColors.TextSecondary,
            modifier = Modifier.size(metrics.iconSizeDp.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = feature.label,
                color = if (compact) RpColors.TextSecondary else RpColors.TextPrimary,
                fontSize = (
                    if (compact) metrics.baseSp - 0.5f
                    else metrics.baseSp + 1.5f * metrics.scale
                    ).sp,
                fontWeight = if (compact) FontWeight.Medium else FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!compact && feature.meta != null) {
                Text(
                    text = feature.meta,
                    color = RpColors.TextSecondary,
                    fontSize = metrics.smallSp.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (feature.trailing != null) {
            Text(
                text = feature.trailing,
                color = RpColors.TextMuted,
                fontSize = metrics.smallSp.sp,
                maxLines = 1
            )
            if (focused && metrics.terminal == TerminalType.HANDHELD) {
                RpKeycap(label = "A", sizeDp = metrics.keycapSizeDp * 0.92f)
            }
        } else if (focused && metrics.terminal == TerminalType.HANDHELD) {
            RpKeycap(label = "A", sizeDp = metrics.keycapSizeDp)
        } else if (!compact) {
            Icon(
                imageVector = Icons.Filled.ChevronRight,
                contentDescription = null,
                tint = RpColors.TextMuted,
                modifier = Modifier.size(metrics.iconSizeDp.dp)
            )
        }
    }
}

private fun HomeFeature.icon(): ImageVector = when (id) {
    HomeFeatureId.DEVICES -> Icons.Filled.Devices
    HomeFeatureId.GUIDE -> Icons.AutoMirrored.Filled.MenuBook
    HomeFeatureId.SAFETY -> Icons.Filled.Shield
    HomeFeatureId.SETTINGS -> Icons.Filled.Settings
    HomeFeatureId.ABOUT -> Icons.Filled.Info
}

@Composable
private fun HomeCalloutView(
    callout: HomeCallout,
    metrics: RpLayoutMetrics,
    focused: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape((metrics.cornerRadiusDp * 0.6f).dp)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .widthIn(max = (metrics.baseSp * 12f).dp)
            .clip(shape)
            .clickable { onClick() }
            .rpFocusRing(focused = focused, terminal = metrics.terminal, shape = shape)
            .padding(vertical = (metrics.navPaddingVerticalDp * 0.4f).dp)
    ) {
        Box(
            modifier = Modifier
                .width(2.dp)
                .height((metrics.baseSp * 2.6f).dp)
                .background(Color(0x66A9C3E1))
        )
        Column(
            modifier = Modifier.padding(start = (metrics.baseSp * 0.45f).dp, end = 4.dp)
        ) {
            Text(
                text = callout.title,
                color = RpColors.TextSecondary,
                fontSize = metrics.smallSp.sp,
                maxLines = 1
            )
            Text(
                text = callout.value,
                color = RpColors.TextPrimary,
                fontSize = (metrics.baseSp + 0.5f * metrics.scale).sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (focused && metrics.terminal == TerminalType.HANDHELD) {
            RpKeycap(label = "A", sizeDp = metrics.keycapSizeDp * 0.9f)
        }
    }
}

@Composable
private fun HomeToolButton(
    tool: HomeTool,
    metrics: RpLayoutMetrics,
    focused: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape((metrics.cornerRadiusDp * 0.6f).dp)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy((metrics.baseSp * 0.35f).dp),
        modifier = modifier
            .clip(shape)
            .clickable { onClick() }
            .rpFocusRing(focused = focused, terminal = metrics.terminal, shape = shape)
            .padding(vertical = (metrics.navPaddingVerticalDp * 0.5f).dp, horizontal = 2.dp)
    ) {
        Icon(
            imageVector = when (tool.id) {
                HomeToolId.QUICKSTART -> Icons.Filled.RocketLaunch
                HomeToolId.DETAIL -> if (tool.pressed) Icons.Filled.ZoomOut else Icons.Filled.ZoomIn
                HomeToolId.FAQ -> Icons.AutoMirrored.Filled.HelpOutline
            },
            contentDescription = tool.label,
            tint = if (focused || tool.pressed) RpColors.TextPrimary else RpColors.TextSecondary,
            modifier = Modifier.size((metrics.iconSizeDp + 3f * metrics.scale).dp)
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = tool.label,
                color = if (focused || tool.pressed) RpColors.TextPrimary else RpColors.TextSecondary,
                fontSize = metrics.smallSp.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (focused && metrics.terminal == TerminalType.HANDHELD) {
                RpKeycap(label = "A", sizeDp = metrics.keycapSizeDp * 0.85f)
            }
        }
    }
}

@Composable
private fun PairMarker(
    metrics: RpLayoutMetrics,
    modifier: Modifier = Modifier
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy((metrics.baseSp * 0.35f).dp),
        modifier = modifier
    ) {
        Box(
            modifier = Modifier
                .size((metrics.baseSp * 2.1f).dp)
                .clip(CircleShape)
                .background(RpColors.BrandSoft)
                .border(2.dp, RpColors.Brand, CircleShape)
        )
        Text(
            text = "胸前配对灯",
            color = RpColors.BrandText,
            fontSize = metrics.smallSp.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(RpColors.Canvas.copy(alpha = 0.88f))
                .border(1.dp, RpColors.Brand.copy(alpha = 0.45f), RoundedCornerShape(50))
                .padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun DeviceDropdown(
    home: HomeUiModel,
    session: AppSessionState,
    metrics: RpLayoutMetrics,
    onEvent: (AppSessionEvent) -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(metrics.cornerRadiusDp.dp)
    Column(
        verticalArrangement = Arrangement.spacedBy((metrics.navPaddingVerticalDp * 0.35f).dp),
        modifier = modifier
            .shadow(14.dp, shape)
            .clip(shape)
            .background(RpColors.Raise)
            .border(1.dp, RpColors.Line, shape)
            .padding((metrics.navPaddingVerticalDp * 0.8f).dp)
    ) {
        Text(
            text = home.dropdownLabel,
            color = RpColors.TextSecondary,
            fontSize = metrics.smallSp.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
        home.dropdownItems
            .filter { it.kind != com.gamepad.controller.domain.model.DeviceDropdownKind.SEARCH }
            .forEach { item ->
                val focused = session.dropdownFocusKey == item.key
                DropdownRow(
                    item = item,
                    metrics = metrics,
                    focused = focused,
                    onClick = { onEvent(AppSessionEvent.DropdownItemClick(item.kind, item.key)) }
                )
            }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(RpColors.Line)
        )
        // 列表末尾固定提供搜索入口（即使已连接也保留）。
        val search = home.dropdownItems.firstOrNull {
            it.kind == com.gamepad.controller.domain.model.DeviceDropdownKind.SEARCH
        }
        if (search != null) {
            DropdownRow(
                item = search,
                metrics = metrics,
                focused = session.dropdownFocusKey == search.key,
                onClick = { onEvent(AppSessionEvent.DropdownItemClick(search.kind, search.key)) }
            )
        }
    }
}

@Composable
private fun DropdownRow(
    item: DeviceDropdownItem,
    metrics: RpLayoutMetrics,
    focused: Boolean,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape((metrics.cornerRadiusDp * 0.7f).dp)
    val isSearch = item.kind == com.gamepad.controller.domain.model.DeviceDropdownKind.SEARCH
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy((metrics.baseSp * 0.4f).dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(
                if (item.kind == com.gamepad.controller.domain.model.DeviceDropdownKind.CURRENT) {
                    RpColors.BrandSoft
                } else {
                    Color.Transparent
                }
            )
            .clickable { onClick() }
            .rpFocusRing(focused = focused, terminal = metrics.terminal, shape = shape)
            .padding(horizontal = 7.dp, vertical = (metrics.navPaddingVerticalDp * 0.55f).dp)
    ) {
        if (isSearch) {
            Icon(
                imageVector = Icons.Filled.Link,
                contentDescription = null,
                tint = RpColors.BrandText,
                modifier = Modifier.size(metrics.iconSizeDp.dp)
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.name,
                color = if (isSearch) RpColors.BrandText else RpColors.TextPrimary,
                fontSize = (metrics.baseSp + 0.5f).sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (item.sub.isNotBlank()) {
                Text(
                    text = item.sub,
                    color = RpColors.TextSecondary,
                    fontSize = metrics.smallSp.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (item.badge != null) {
            val isCurrent = item.kind == com.gamepad.controller.domain.model.DeviceDropdownKind.CURRENT
            Text(
                text = item.badge,
                color = if (isCurrent) RpColors.OkFg else RpColors.TextSoft,
                fontSize = (metrics.smallSp - 0.5f).sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (isCurrent) RpColors.OkSoft else RpColors.Control)
                    .padding(horizontal = 7.dp, vertical = 3.dp)
            )
        }
        if (focused && metrics.terminal == TerminalType.HANDHELD) {
            RpKeycap(label = "A", sizeDp = metrics.keycapSizeDp * 0.9f)
        }
    }
}
