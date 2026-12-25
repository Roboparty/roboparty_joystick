// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.gamepad.controller.data.model.enums.ConnectionStatus
import com.gamepad.controller.domain.model.AppOverlay
import com.gamepad.controller.domain.model.AppRoute
import com.gamepad.controller.domain.model.AppSessionEvent
import com.gamepad.controller.domain.model.AppSessionState
import com.gamepad.controller.domain.model.DeviceDropdownItem
import com.gamepad.controller.domain.model.DeviceDropdownKind
import com.gamepad.controller.domain.model.GlobalStatusTone
import com.gamepad.controller.domain.model.GlobalStatusUi
import com.gamepad.controller.domain.model.HomeCta
import com.gamepad.controller.domain.model.HomeCtaIcon
import com.gamepad.controller.domain.model.HomeFeature
import com.gamepad.controller.domain.model.HomeFeatureId
import com.gamepad.controller.domain.model.HomeFocusKey
import com.gamepad.controller.domain.model.HomeUiModel
import com.gamepad.controller.domain.model.TerminalType
import com.gamepad.controller.presentation.components.rp.RpKeycap
import com.gamepad.controller.presentation.components.rp.RpKeycapHint
import com.gamepad.controller.presentation.components.rp.RpStatusDot
import com.gamepad.controller.presentation.components.rp.accentColor
import com.gamepad.controller.presentation.components.rp.rpCenteredTextStyle
import com.gamepad.controller.presentation.theme.RpColors
import com.gamepad.controller.presentation.theme.RpLayoutMetrics
import com.gamepad.controller.presentation.ui.UiTestAction

/** 左侧导航常驻 + 右侧内容 pane（HTML .pane 结构，用于使用引导/设置/我的设备）。 */
@Composable
fun RpNavPaneRoute(
    home: HomeUiModel,
    session: AppSessionState,
    globalStatus: GlobalStatusUi,
    metrics: RpLayoutMetrics,
    onEvent: (AppSessionEvent) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    androidx.compose.foundation.layout.BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(RpColors.Canvas)
    ) {
        val navWidth = maxWidth * metrics.navWidthFraction
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = navWidth)
        ) {
            content()
        }
        Box(
            modifier = Modifier
                .width((navWidth.value * 1.08f).dp)
                .fillMaxHeight()
                .background(
                    androidx.compose.ui.graphics.Brush.horizontalGradient(
                        colors = listOf(
                            Color(0xEB121315),
                            Color(0x99121315),
                            Color.Transparent
                        )
                    )
                )
        )
        RpHomeNavColumn(
            home = home,
            session = session,
            globalStatus = globalStatus,
            metrics = metrics,
            activeFeature = activeHomeFeature(session),
            navFocused = session.subpageNavFocused,
            onEvent = onEvent,
            navWidth = navWidth
        )
    }
}

/** 当前路由对应的左侧入口高亮（对应 HTML markCurrentNav 的 .is-current）。 */
fun activeHomeFeature(session: AppSessionState): HomeFeatureId? = when (session.route) {
    AppRoute.MY_DEVICES -> HomeFeatureId.DEVICES
    AppRoute.GUIDE -> HomeFeatureId.GUIDE
    AppRoute.SAFETY -> HomeFeatureId.SAFETY
    AppRoute.SETTINGS -> if (session.settingsTab == "about") {
        HomeFeatureId.ABOUT
    } else {
        HomeFeatureId.SETTINGS
    }
    else -> null
}

/** 选中态灰底（低对比），焦点态更亮一点；导航/页签统一用灰底，不画蓝框。 */
internal val NavSelectedBg = Color(0x14FFFFFF)
internal val NavFocusedBg = Color(0x28FFFFFF)

/**
 * 左侧首页导航列（首页与使用引导/设置/我的设备共用）。
 * 设备头、主 CTA、功能入口统一同高；我的设备副标题压缩在同一行高内；关于应用为紧凑页脚。
 */
@Composable
fun RpHomeNavColumn(
    home: HomeUiModel,
    session: AppSessionState,
    globalStatus: GlobalStatusUi,
    metrics: RpLayoutMetrics,
    activeFeature: HomeFeatureId?,
    onEvent: (AppSessionEvent) -> Unit,
    navWidth: Dp,
    modifier: Modifier = Modifier,
    navFocused: Boolean = true
) {
    val hasActiveNav = activeFeature != null
    Column(
        modifier = modifier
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
            focus = if (navFocused) session.focus else null,
            focusedBackground = !hasActiveNav,
            metrics = metrics,
            onClick = {
                onEvent(AppSessionEvent.Focus(HomeFocusKey.DEVICE_SWITCHER))
                onEvent(AppSessionEvent.ToggleDeviceDropdown)
            }
        )
        if (globalStatus.alert != null || home.alert != null) {
            Spacer(Modifier.height((metrics.navPaddingVerticalDp * 0.55f).dp))
            val fallbackTone = if (home.connectionStatus == ConnectionStatus.CONNECTED) {
                GlobalStatusTone.WARN
            } else {
                GlobalStatusTone.DANGER
            }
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
            focused = navFocused && session.focus == HomeFocusKey.PRIMARY_CTA,
            focusedBackground = !hasActiveNav,
            onClick = { onEvent(AppSessionEvent.CtaClick(home.cta.action)) }
        )
        Spacer(Modifier.height((metrics.navPaddingVerticalDp * 1.05f).dp))

        // 技能动作库按当前阶段继续隐藏；主入口统一同高。
        Column(
            verticalArrangement = Arrangement.spacedBy((metrics.navPaddingVerticalDp * 0.45f).dp)
        ) {
            home.features
                .filter { it.id != HomeFeatureId.ABOUT }
                .forEach { feature ->
                    HomeFeatureRow(
                        feature = feature,
                        metrics = metrics,
                        focused = navFocused && session.focus == feature.id.focusKey,
                        active = activeFeature == feature.id,
                        focusedBackground = !hasActiveNav,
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
        Spacer(Modifier.height((metrics.navPaddingVerticalDp * 0.35f).dp))
        home.features.firstOrNull { it.id == HomeFeatureId.ABOUT }?.let { about ->
            HomeFeatureRow(
                feature = about,
                metrics = metrics,
                focused = navFocused && session.focus == HomeFocusKey.NAV_ABOUT,
                active = activeFeature == HomeFeatureId.ABOUT,
                focusedBackground = !hasActiveNav,
                compact = true,
                onClick = { onEvent(AppSessionEvent.FeatureClick(about.id)) }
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
    focus: HomeFocusKey?,
    focusedBackground: Boolean,
    metrics: RpLayoutMetrics,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape((metrics.cornerRadiusDp * 0.75f).dp)
    val focused = focus == HomeFocusKey.DEVICE_SWITCHER
    UiTestAction(
        id = "home.device_switcher",
        text = home.deviceTitle,
        onAction = onClick
    )
    Column(verticalArrangement = Arrangement.spacedBy((metrics.navPaddingVerticalDp * 0.2f).dp)) {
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
                    .background(if (focused && focusedBackground) NavFocusedBg else Color.Transparent)
                    .clickable { onClick() }
                    .padding(horizontal = (metrics.navPaddingHorizontalDp * 0.5f).dp)
            ) {
                Text(
                    text = home.deviceTitle,
                    color = RpColors.TextPrimary,
                    fontSize = metrics.titleSp.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = rpCenteredTextStyle(),
                    modifier = Modifier.weight(1f, fill = false)
                )
                Icon(
                    imageVector = Icons.Filled.ExpandMore,
                    contentDescription = "设备列表",
                    tint = RpColors.TextSecondary,
                    modifier = Modifier.size(metrics.iconSizeDp.dp)
                )
            }
            if (home.connected) Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy((metrics.baseSp * 0.28f).dp),
                modifier = Modifier.padding(start = 6.dp)
            ) {
                val chipColor = when (home.connectionStatus) {
                    ConnectionStatus.CONNECTED -> RpColors.OkFg
                    ConnectionStatus.FAILED, ConnectionStatus.LOST -> RpColors.DangerFg
                    ConnectionStatus.CONNECTING, ConnectionStatus.RECONNECTING -> RpColors.WarnFg
                    else -> RpColors.TextSecondary
                }
                RpStatusDot(color = chipColor, sizeDp = 7f * metrics.scale)
                Text(
                    text = home.statusChipLabel,
                    color = chipColor,
                    fontSize = metrics.smallSp.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    style = rpCenteredTextStyle()
                )
            }
        }

        if (home.connected) Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy((metrics.baseSp * 0.45f).dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = (metrics.navPaddingHorizontalDp * 0.5f).dp)
        ) {
            run {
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
    focusedBackground: Boolean,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(metrics.cornerRadiusDp.dp)
    UiTestAction(
        id = "home.cta",
        enabled = cta.enabled,
        text = cta.label,
        onAction = onClick
    )
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy((metrics.baseSp * 0.55f).dp),
        modifier = Modifier
            .fillMaxWidth()
            .height(metrics.navRowHeightDp.dp)
            .clip(shape)
            .background(if (focused && focusedBackground) NavFocusedBg else Color.Transparent)
            .clickable(enabled = cta.enabled) { onClick() }
            .alpha(if (cta.enabled) 1f else 0.62f)
            .padding(horizontal = (metrics.navPaddingHorizontalDp * 0.7f).dp)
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
            modifier = Modifier.size(metrics.iconSizeDp.dp)
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = cta.label,
                color = RpColors.TextPrimary,
                fontSize = (metrics.baseSp + 1f * metrics.scale).sp,
                lineHeight = (metrics.baseSp + 2f * metrics.scale).sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = rpCenteredTextStyle()
            )
            if (cta.subtitle.isNotBlank()) {
                Text(
                    text = cta.subtitle,
                    color = RpColors.TextSecondary,
                    fontSize = (metrics.smallSp - 0.5f * metrics.scale).sp,
                    lineHeight = (metrics.smallSp + 0.5f * metrics.scale).sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = rpCenteredTextStyle()
                )
            }
        }
        if (metrics.hasGamepad && focused) {
            RpKeycap(label = "A", sizeDp = metrics.keycapSizeDp, highlighted = true)
        } else if (!metrics.hasGamepad) {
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
    active: Boolean,
    focusedBackground: Boolean,
    onClick: () -> Unit,
    compact: Boolean = false
) {
    val shape = RoundedCornerShape((metrics.cornerRadiusDp * 0.7f).dp)
    UiTestAction(
        id = "home.nav.${feature.id.name.lowercase()}",
        text = feature.label,
        onAction = onClick
    )
    val rowHeight = if (compact) metrics.navRowHeightDp * 0.72f else metrics.navRowHeightDp
    val background = when {
        active && focused -> NavFocusedBg
        active -> NavSelectedBg
        focused && focusedBackground -> NavFocusedBg
        else -> Color.Transparent
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy((metrics.baseSp * 0.55f).dp),
        modifier = Modifier
            .fillMaxWidth()
            .height(rowHeight.dp)
            .clip(shape)
            .background(background)
            .clickable { onClick() }
            .padding(horizontal = (metrics.navPaddingHorizontalDp * 0.65f).dp)
    ) {
        Icon(
            imageVector = feature.icon(),
            contentDescription = null,
            tint = if (focused || active) RpColors.TextPrimary else RpColors.TextSecondary,
            modifier = Modifier.size((metrics.iconSizeDp * if (compact) 0.9f else 1f).dp)
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = feature.label,
                color = if (compact) RpColors.TextSecondary else RpColors.TextPrimary,
                fontSize = (
                    if (compact) metrics.baseSp - 0.5f
                    else metrics.baseSp + 0.5f * metrics.scale
                    ).sp,
                lineHeight = (
                    if (compact) metrics.baseSp
                    else metrics.baseSp + 1.5f * metrics.scale
                    ).sp,
                fontWeight = if (compact) FontWeight.Medium else FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = rpCenteredTextStyle()
            )
            if (!compact && feature.meta != null) {
                Text(
                    text = feature.meta,
                    color = RpColors.TextSecondary,
                    fontSize = (metrics.smallSp - 1f * metrics.scale).coerceAtLeast(9f).sp,
                    lineHeight = (metrics.smallSp - 0.5f * metrics.scale).sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = rpCenteredTextStyle()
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
        }
        if (metrics.hasGamepad) {
            RpKeycapHint(
                label = "A",
                metrics = metrics,
                highlighted = focused
            )
        } else if (focused) {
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

/** 全局设备下拉菜单（首页及保留左侧导航的子页面共用）。 */
@Composable
fun DeviceDropdownOverlay(
    home: HomeUiModel,
    session: AppSessionState,
    metrics: RpLayoutMetrics,
    navWidth: Dp,
    onEvent: (AppSessionEvent) -> Unit,
    modifier: Modifier = Modifier
) {
    if (session.overlay != AppOverlay.DEVICE_DROPDOWN) return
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
        modifier = modifier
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
        modifier = modifier
            .shadow(14.dp, shape)
            .clip(shape)
            .background(RpColors.Raise)
            .border(1.dp, RpColors.Line, shape)
            .padding((metrics.navPaddingVerticalDp * 0.8f).dp),
        verticalArrangement = Arrangement.spacedBy((metrics.navPaddingVerticalDp * 0.35f).dp)
    ) {
        Text(
            text = home.dropdownLabel,
            color = RpColors.TextSecondary,
            fontSize = metrics.smallSp.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
        home.dropdownItems
            .filter { it.kind != DeviceDropdownKind.SEARCH }
            .forEach { item ->
                DropdownRow(
                    item = item,
                    metrics = metrics,
                    focused = session.dropdownFocusKey == item.key,
                    onClick = { onEvent(AppSessionEvent.DropdownItemClick(item.kind, item.key)) }
                )
            }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(RpColors.Line)
        )
        val search = home.dropdownItems.firstOrNull { it.kind == DeviceDropdownKind.SEARCH }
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
    val isSearch = item.kind == DeviceDropdownKind.SEARCH
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy((metrics.baseSp * 0.4f).dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(
                when {
                    focused -> NavFocusedBg
                    item.kind == DeviceDropdownKind.CURRENT -> NavSelectedBg
                    else -> Color.Transparent
                }
            )
            .clickable { onClick() }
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
            val isCurrent = item.kind == DeviceDropdownKind.CURRENT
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
        if (metrics.hasGamepad) {
            RpKeycapHint(label = "A", metrics = metrics, highlighted = focused)
        }
    }
}
