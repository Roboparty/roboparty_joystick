// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.components

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.gamepad.controller.domain.model.RawInput
import com.gamepad.controller.domain.model.SettingsCenterEffect
import com.gamepad.controller.domain.model.SettingsCenterEvent
import com.gamepad.controller.domain.model.SettingsCenterPolicy
import com.gamepad.controller.domain.model.SettingsCenterReducer
import com.gamepad.controller.domain.model.SettingsCenterState
import com.gamepad.controller.domain.model.SettingsGroup
import com.gamepad.controller.domain.model.SpeedUiAvailability
import com.gamepad.controller.domain.model.TerminalType
import com.gamepad.controller.presentation.components.rp.RpBanner
import com.gamepad.controller.presentation.components.rp.RpBannerLevel
import com.gamepad.controller.presentation.components.rp.RpKeycap
import com.gamepad.controller.presentation.components.rp.RpKeycapHint
import com.gamepad.controller.presentation.components.rp.RpKeycapHints
import com.gamepad.controller.presentation.components.rp.RpPageBackButton
import com.gamepad.controller.presentation.components.rp.RpPrimaryButton
import com.gamepad.controller.presentation.components.rp.RpSecondaryButton
import com.gamepad.controller.presentation.components.rp.rpCenteredTextStyle
import com.gamepad.controller.presentation.components.settings.navigation.LocalSettingsNavController
import com.gamepad.controller.presentation.components.settings.navigation.NavDirection
import com.gamepad.controller.presentation.components.settings.navigation.NavGestureEvent
import com.gamepad.controller.presentation.components.settings.navigation.SettingsNavController
import com.gamepad.controller.presentation.components.settings.navigation.SettingsNavDialog
import com.gamepad.controller.presentation.components.settings.navigation.SettingsNavGesture
import com.gamepad.controller.presentation.components.settings.navigation.SettingsPane
import com.gamepad.controller.presentation.components.settings.navigation.settingsNavItem
import com.gamepad.controller.presentation.theme.RpColors
import com.gamepad.controller.presentation.theme.RpLayoutMetrics
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch

private const val ITEM_SPEED_SLIDER = "settings-speed-slider"
private const val ITEM_SPEED_RESET = "settings-speed-reset"
private const val ITEM_SPEED_APPLY = "settings-speed-apply"
private const val ITEM_HAPTICS = "settings-haptics-toggle"
private const val ITEM_ABOUT_ROBOT = "settings-about-robot"
private const val ITEM_ABOUT_SAFETY = "settings-about-safety"

/**
 * 设置中心（HTML SETTINGS 独立页）：
 * 左 25% 分组导航（运动设置/手柄设置/关于应用）+ 右 75% 内容面板。
 *
 * - 掌机保留全部三个分组并启用焦点/蓝框/B 键帽；平板隐藏手柄设置并强制回到运动设置。
 * - 运动速度只实现界面与 HTML 控件交互，不接协议/不下发/不回读/不持久化，
 *   “当前生效上限”只显示未连接/未同步，确认只提示仅界面预览。
 * - 返回/B：未提交速度调整第一次 B 放弃并提示，第二次返回；安全须知返回保留关于页。
 */
@Composable
fun SettingsCenter(
    terminal: TerminalType,
    metrics: RpLayoutMetrics,
    initialTab: String?,
    speedAvailability: SpeedUiAvailability,
    appVersion: String,
    showRobotInfoEntry: Boolean,
    hapticsEnabled: Boolean,
    onHapticsChanged: (Boolean) -> Unit,
    onBack: () -> Unit,
    onOpenSafety: () -> Unit,
    onOpenRobotInfo: () -> Unit,
    onToast: (String, Boolean) -> Unit,
    settingsInputEvents: SharedFlow<RawInput>? = null,
    onEstop: () -> Unit = {},
    externalOverlayOpen: Boolean = false,
    onOverlayDismiss: () -> Unit = {},
    navFocused: Boolean = false,
    onRequestNavFocus: () -> Unit = {},
    onTabChanged: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val navController = remember { SettingsNavController() }
    val gesture = remember { SettingsNavGesture() }
    val scope = rememberCoroutineScope()
    val contentScroll = rememberScrollState()

    var state by remember {
        mutableStateOf(SettingsCenterPolicy.initialState(initialTab, terminal))
    }
    var navReady by remember { mutableStateOf(false) }
    var appliedTerminal by remember { mutableStateOf(terminal) }
    var contentViewportHeightPx by remember { mutableIntStateOf(0) }

    val currentTerminal by rememberUpdatedState(terminal)
    val currentHasGamepad by rememberUpdatedState(metrics.hasGamepad)
    val currentNavFocused by rememberUpdatedState(navFocused)
    val currentOnRequestNavFocus by rememberUpdatedState(onRequestNavFocus)
    val currentOnTabChanged by rememberUpdatedState(onTabChanged)
    val currentAvailability by rememberUpdatedState(speedAvailability)
    val currentOnBack by rememberUpdatedState(onBack)
    val currentOnToast by rememberUpdatedState(onToast)
    val currentOnEstop by rememberUpdatedState(onEstop)
    val currentExternalOverlayOpen by rememberUpdatedState(externalOverlayOpen)
    val currentOnOverlayDismiss by rememberUpdatedState(onOverlayDismiss)
    val currentOnHapticsChanged by rememberUpdatedState(onHapticsChanged)
    val currentOnOpenSafety by rememberUpdatedState(onOpenSafety)
    val currentOnOpenRobotInfo by rememberUpdatedState(onOpenRobotInfo)

    fun applyEvent(event: SettingsCenterEvent) {
        val transition = SettingsCenterReducer.reduce(
            state = state,
            event = event,
            terminal = currentTerminal,
            availability = currentAvailability
        )
        state = transition.state
        transition.effects.forEach { effect ->
            when (effect) {
                is SettingsCenterEffect.Toast -> currentOnToast(effect.message, effect.warning)
                SettingsCenterEffect.Close -> currentOnBack()
            }
        }
    }

    fun selectGroup(group: SettingsGroup, focusSidebar: Boolean) {
        val enforced = SettingsCenterPolicy.enforceTerminal(group, currentTerminal)
        applyEvent(SettingsCenterEvent.SelectGroup(enforced))
        val index = SettingsCenterPolicy.groupIndex(enforced, currentTerminal)
        if (navController.selectedNavIndex != index) navController.selectNav(index)
        if (focusSidebar) navController.focusSidebarFromTap(index)
    }

    SideEffect {
        navController.navItemCount = SettingsCenterPolicy.visibleGroups(terminal).size
        navController.onClosePanel = { currentOnBack() }
        navController.onBackAction = { applyEvent(SettingsCenterEvent.Back) }
        navController.onRequestNavFocus = { currentOnRequestNavFocus() }
        navController.onEstop = { currentOnEstop() }
        navController.onScrollContent = scroll@{ direction ->
            val step = (contentViewportHeightPx * 0.5f).coerceAtLeast(1f)
            val delta = when (direction) {
                NavDirection.DOWN -> step
                NavDirection.UP -> -step
                else -> 0f
            }
            if (delta != 0f) {
                scope.launch {
                    val target = (contentScroll.value + delta.toInt())
                        .coerceIn(0, contentScroll.maxValue)
                    contentScroll.animateScrollTo(target)
                }
            }
        }
        if (!navReady) {
            navReady = true
            val group = SettingsCenterPolicy.resolveInitialGroup(initialTab, terminal)
            state = state.copy(group = group, highSpeedWarningTenths = null)
            navController.selectNav(SettingsCenterPolicy.groupIndex(group, terminal))
        } else if (appliedTerminal != terminal) {
            appliedTerminal = terminal
            val group = SettingsCenterPolicy.enforceTerminal(state.group, terminal)
            if (group != state.group || state.highSpeedWarningTenths != null) {
                state = state.copy(group = group, highSpeedWarningTenths = null)
            }
            navController.navItemCount = SettingsCenterPolicy.visibleGroups(terminal).size
            navController.selectNav(SettingsCenterPolicy.groupIndex(group, terminal))
        }
    }

    LaunchedEffect(navController.selectedNavIndex, navReady, terminal) {
        if (!navReady) return@LaunchedEffect
        val groups = SettingsCenterPolicy.visibleGroups(terminal)
        val group = groups.getOrNull(navController.selectedNavIndex) ?: return@LaunchedEffect
        if (group != state.group) {
            applyEvent(SettingsCenterEvent.SelectGroup(group))
        }
    }

    LaunchedEffect(state.group) {
        contentScroll.scrollTo(0)
        currentOnTabChanged(state.group.storageKey)
    }

    LaunchedEffect(
        navController.registryVersion,
        navController.pane,
        navController.selectedNavIndex,
        state.group
    ) {
        navController.validateFocus()
    }

    fun handleNavEvent(event: NavGestureEvent) {
        // 焦点在左侧导航列时由 MainScreen 统一处理，避免与设置页重复消费。
        if (currentNavFocused) return
        if (event == NavGestureEvent.Estop) {
            currentOnEstop()
            return
        }
        if (currentExternalOverlayOpen) {
            if (event == NavGestureEvent.Back) currentOnOverlayDismiss()
            return
        }
        if (!currentHasGamepad) return
        if (state.highSpeedWarningTenths != null) {
            navController.handle(event)
            return
        }
        if (event == NavGestureEvent.PreviousTab || event == NavGestureEvent.NextTab) {
            navController.switchTab(if (event == NavGestureEvent.PreviousTab) -1 else 1)
            return
        }
        if (event == NavGestureEvent.Back) {
            applyEvent(SettingsCenterEvent.Back)
            return
        }
        navController.handle(event)
    }

    LaunchedEffect(settingsInputEvents) {
        settingsInputEvents?.collect { input ->
            val now = SystemClock.uptimeMillis()
            val events = when {
                input.isButtonEvent && input.button != null ->
                    gesture.onButton(input.button, input.isActionDown, now)
                input.isAxisEvent -> gesture.onAxes(input.axes, now)
                else -> emptyList()
            }
            events.forEach { handleNavEvent(it) }
        }
    }

    LaunchedEffect(Unit) {
        while (true) {
            delay(25L)
            gesture.tick(SystemClock.uptimeMillis()).forEach { handleNavEvent(it) }
        }
    }

    BackHandler {
        if (externalOverlayOpen) {
            onOverlayDismiss()
        } else {
            applyEvent(SettingsCenterEvent.Back)
        }
    }

    val hasDiscardHint = SettingsCenterPolicy.hasUncommittedSpeed(state, speedAvailability)
    val showDiscardHint = hasDiscardHint && metrics.hasGamepad

    CompositionLocalProvider(LocalSettingsNavController provides if (navFocused) null else navController) {
        BoxWithConstraints(
            modifier = modifier
                .fillMaxSize()
                .background(RpColors.Canvas)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                SettingsCenterHeader(
                    metrics = metrics,
                    backFocused = false,
                    showDiscardHint = showDiscardHint,
                    onBack = { applyEvent(SettingsCenterEvent.Exit) }
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy((metrics.contentPaddingDp * 0.45f).dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            horizontal = (metrics.contentPaddingDp * 1.1f).dp,
                            vertical = (metrics.contentPaddingDp * 0.35f).dp
                        )
                ) {
                    val groups = SettingsCenterPolicy.visibleGroups(terminal)
                    groups.forEachIndexed { index, group ->
                        SettingsTab(
                            group = group,
                            selected = state.group == group,
                            focused = !navFocused &&
                                navController.pane == SettingsPane.SIDEBAR &&
                                navController.selectedNavIndex == index,
                            metrics = metrics,
                            onClick = { selectGroup(group, focusSidebar = true) }
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .onSizeChanged { contentViewportHeightPx = it.height }
                        .onGloballyPositioned { coords ->
                            val pos = coords.positionInWindow()
                            navController.setViewport(
                                androidx.compose.ui.geometry.Rect(
                                    pos.x,
                                    pos.y,
                                    pos.x + coords.size.width,
                                    pos.y + coords.size.height
                                )
                            )
                        }
                        .padding(
                            horizontal = (metrics.contentPaddingDp * 1.1f).dp,
                            vertical = (metrics.contentPaddingDp * 0.35f).dp
                        )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(contentScroll)
                    ) {
                        when (state.group) {
                            SettingsGroup.MOTION -> MotionSettingsPane(
                                state = state,
                                availability = speedAvailability,
                                metrics = metrics,
                                navController = navController,
                                onEvent = { applyEvent(it) }
                            )
                            SettingsGroup.CONTROLLER -> ControllerSettingsPane(
                                hapticsEnabled = hapticsEnabled,
                                metrics = metrics,
                                metricsTerminal = terminal,
                                navController = navController,
                                onToggle = { currentOnHapticsChanged(!hapticsEnabled) }
                            )
                            SettingsGroup.ABOUT -> AboutAppPane(
                                appVersion = appVersion,
                                showRobotInfoEntry = showRobotInfoEntry,
                                metrics = metrics,
                                navController = navController,
                                onOpenSafety = { currentOnOpenSafety() },
                                onOpenRobotInfo = { currentOnOpenRobotInfo() }
                            )
                        }
                    }
                }
            }
        }

        if (state.highSpeedWarningTenths != null) {
            val targetTenths = state.highSpeedWarningTenths ?: SettingsCenterPolicy.SPEED_DEFAULT_TENTHS
            SettingsNavDialog(
                onConfirm = { navController.confirmDialogItem() },
                onDismiss = { applyEvent(SettingsCenterEvent.CancelHighSpeedWarning) },
                navigateDirections = true
            ) {
                HighSpeedWarningDialog(
                    targetTenths = targetTenths,
                    metrics = metrics,
                    navController = navController,
                    onCancel = { applyEvent(SettingsCenterEvent.CancelHighSpeedWarning) },
                    onConfirm = { applyEvent(SettingsCenterEvent.ConfirmHighSpeedWarning) }
                )
            }
        }
    }
}

@Composable
private fun SettingsCenterHeader(
    metrics: RpLayoutMetrics,
    backFocused: Boolean,
    showDiscardHint: Boolean,
    onBack: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(RpColors.Sidebar)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy((metrics.contentPaddingDp * 0.7f).dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = (metrics.contentPaddingDp * 1.3f).dp,
                    vertical = (metrics.contentPaddingDp * 0.45f).dp
                )
        ) {
            RpPageBackButton(
                onClick = onBack,
                metrics = metrics,
                contentDescription = "返回首页",
                focused = backFocused,
                showKeycap = !showDiscardHint
            )
            Text(
                text = "设置",
                color = RpColors.TextPrimary,
                fontSize = (metrics.titleSp + 2f * metrics.scale).sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (showDiscardHint) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.35f).dp)
                ) {
                    RpKeycap(label = "B", sizeDp = metrics.keycapSizeDp * 0.78f)
                    Text(
                        text = "放弃调整",
                        color = RpColors.TextSecondary,
                        fontSize = (metrics.smallSp + 1f * metrics.scale).sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1
                    )
                }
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
private fun SettingsTab(
    group: SettingsGroup,
    selected: Boolean,
    focused: Boolean,
    metrics: RpLayoutMetrics,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape((metrics.cornerRadiusDp * 0.9f).dp)
    val icon: ImageVector = when (group) {
        SettingsGroup.MOTION -> Icons.AutoMirrored.Filled.DirectionsWalk
        SettingsGroup.CONTROLLER -> Icons.Filled.SportsEsports
        SettingsGroup.ABOUT -> Icons.Filled.Info
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.5f).dp),
        modifier = Modifier
            .height((metrics.buttonHeightDp * 0.95f).dp)
            .clip(shape)
            .background(
                when {
                    focused -> NavFocusedBg
                    selected -> RpColors.Raise
                    else -> Color.Transparent
                }
            )
            .clickable(onClick = onClick)
            .padding(horizontal = (metrics.contentPaddingDp * 0.9f).dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (selected) RpColors.TextPrimary else RpColors.TextSecondary,
            modifier = Modifier.size((metrics.iconSizeDp * 0.95f).dp)
        )
        Text(
            text = group.label,
            color = if (selected) RpColors.TextPrimary else RpColors.TextSecondary,
            fontSize = (metrics.baseSp - 0.5f * metrics.scale).sp,
            lineHeight = (metrics.baseSp + 0.5f * metrics.scale).sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = rpCenteredTextStyle()
        )
        if (metrics.hasGamepad) {
            Spacer(Modifier.width((metrics.smallSp * 0.25f).dp))
            RpKeycapHint(label = "A", metrics = metrics, highlighted = focused)
        }
    }
}

@Composable
private fun SettingsCard(
    metrics: RpLayoutMetrics,
    modifier: Modifier = Modifier,
    focused: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape((metrics.cornerRadiusDp * 1.35f).dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(RpColors.Surface)
            .then(if (focused) Modifier.background(com.gamepad.controller.presentation.components.rp.RpFocusBg, shape) else Modifier)
            .border(1.dp, RpColors.Line, shape)
            .padding(
                horizontal = (metrics.contentPaddingDp * 1.15f).dp,
                vertical = (metrics.contentPaddingDp * 1.05f).dp
            ),
        verticalArrangement = Arrangement.spacedBy((metrics.contentPaddingDp * 0.62f).dp),
        content = content
    )
}

@Composable
private fun MotionSettingsPane(
    state: SettingsCenterState,
    availability: SpeedUiAvailability,
    metrics: RpLayoutMetrics,
    navController: SettingsNavController,
    onEvent: (SettingsCenterEvent) -> Unit
) {
    val canModify = SettingsCenterPolicy.canModifySpeed(availability)
    val pending = state.pendingSpeedTenths
    val baseline = state.baselineSpeedTenths
    val canApply = SettingsCenterPolicy.canApply(pending, baseline, availability)
    val canReset = SettingsCenterPolicy.canResetDefault(pending, baseline, availability)
    val offlineNotice = SettingsCenterPolicy.offlineNotice(availability)
    val sliderFocused = navController.pane == SettingsPane.CONTENT &&
        navController.focusedContentId == ITEM_SPEED_SLIDER
    val applyFocused = navController.pane == SettingsPane.CONTENT &&
        navController.focusedContentId == ITEM_SPEED_APPLY

    SettingsCard(metrics = metrics) {
        Column(verticalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.35f).dp)) {
            Text(
                text = "移动速度上限",
                color = RpColors.TextPrimary,
                fontSize = (metrics.baseSp + 4f * metrics.scale).sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "调整机器人移动时的最大允许速度；重新连接后高于 0.8 m/s 时将自动回退至安全默认值",
                color = RpColors.TextSecondary,
                fontSize = (metrics.smallSp + 1f * metrics.scale).sp,
                lineHeight = (metrics.smallSp * 1.45f).sp
            )
        }

        RpBanner(
            text = SettingsCenterPolicy.UI_ONLY_NOTICE,
            level = RpBannerLevel.WARN,
            fontSizeSp = metrics.smallSp + 0.5f * metrics.scale
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy((metrics.contentPaddingDp * 0.6f).dp)
        ) {
            SpeedMetric(
                label = "当前生效上限",
                value = SettingsCenterPolicy.effectiveSpeedLabel(availability),
                valueColor = RpColors.TextPrimary,
                metrics = metrics,
                modifier = Modifier.weight(1f)
            )
            SpeedMetric(
                label = "待调整值",
                value = SettingsCenterPolicy.formatSpeed(pending),
                valueColor = RpColors.BrandText,
                metrics = metrics,
                modifier = Modifier.weight(1f)
            )
        }

        val sliderShape = RoundedCornerShape((metrics.cornerRadiusDp).dp)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy((metrics.contentPaddingDp * 0.45f).dp),
            modifier = Modifier
                .fillMaxWidth()
                .settingsNavItem(
                    id = ITEM_SPEED_SLIDER,
                    shape = sliderShape,
                    enabled = true,
                    focusable = true,
                    directAdjust = true,
                    onConfirm = { onEvent(SettingsCenterEvent.ConfirmSliderFocus) },
                    onAdjustLeft = { onEvent(SettingsCenterEvent.DecreaseSpeed) },
                    onAdjustRight = { onEvent(SettingsCenterEvent.IncreaseSpeed) }
                )
        ) {
            RpSecondaryButton(
                text = "− 0.1",
                onClick = { onEvent(SettingsCenterEvent.DecreaseSpeed) },
                metrics = metrics,
                enabled = SettingsCenterPolicy.canDecrease(pending, availability),
                modifier = Modifier.width((metrics.baseSp * 4.5f).dp),
                heightDp = metrics.buttonHeightDp * 0.9f
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.15f).dp)
            ) {
                Slider(
                    value = SettingsCenterPolicy.speedSliderValue(pending),
                    onValueChange = { value ->
                        onEvent(
                            SettingsCenterEvent.SetPendingSpeed(
                                SettingsCenterPolicy.clampTenths(value)
                            )
                        )
                    },
                    enabled = canModify,
                    valueRange = SettingsCenterPolicy.SPEED_MIN_TENTHS / 10f..
                        SettingsCenterPolicy.SPEED_MAX_TENTHS / 10f,
                    steps = SettingsCenterPolicy.SPEED_SLIDER_STEPS,
                    modifier = Modifier.fillMaxWidth(),
                    colors = SliderDefaults.colors(
                        thumbColor = Color.White,
                        activeTrackColor = RpColors.Brand,
                        inactiveTrackColor = RpColors.Control,
                        disabledThumbColor = RpColors.TextMuted,
                        disabledActiveTrackColor = RpColors.Edge,
                        disabledInactiveTrackColor = RpColors.Control
                    )
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "0.4 m/s",
                        color = RpColors.TextMuted,
                        fontSize = (metrics.smallSp - 1f * metrics.scale).coerceAtLeast(10f).sp
                    )
                    Text(
                        text = "默认 0.8 m/s",
                        color = RpColors.TextMuted,
                        fontSize = (metrics.smallSp - 1f * metrics.scale).coerceAtLeast(10f).sp
                    )
                    Text(
                        text = "最高 1.2 m/s",
                        color = RpColors.TextMuted,
                        fontSize = (metrics.smallSp - 1f * metrics.scale).coerceAtLeast(10f).sp
                    )
                }
            }
            RpSecondaryButton(
                text = "+ 0.1",
                onClick = { onEvent(SettingsCenterEvent.IncreaseSpeed) },
                metrics = metrics,
                enabled = SettingsCenterPolicy.canIncrease(pending, availability),
                modifier = Modifier.width((metrics.baseSp * 4.5f).dp),
                heightDp = metrics.buttonHeightDp * 0.9f
            )
            RpKeycapHints(
                labels = listOf("←", "→"),
                metrics = metrics,
                highlighted = sliderFocused
            )
        }

        if (offlineNotice != null) {
            RpBanner(
                text = offlineNotice,
                level = RpBannerLevel.WARN,
                fontSizeSp = metrics.smallSp + 0.5f * metrics.scale
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(
                (metrics.contentPaddingDp * 0.5f).dp,
                Alignment.End
            ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val buttonShape = RoundedCornerShape(metrics.cornerRadiusDp.dp)
            val resetFocused = navController.pane == SettingsPane.CONTENT &&
                navController.focusedContentId == ITEM_SPEED_RESET
            // enabled 变化时重建按钮节点：真机上观察到背景/描边颜色切换后未重绘，key 保证状态切换即时生效。
            key(canReset, resetFocused) {
                Box(
                    modifier = Modifier.settingsNavItem(
                        id = ITEM_SPEED_RESET,
                        shape = buttonShape,
                        enabled = true,
                        focusable = true,
                        onConfirm = { onEvent(SettingsCenterEvent.ResetDefault) }
                    )
                ) {
                    RpSecondaryButton(
                        text = "恢复默认（0.8 m/s）",
                        onClick = { onEvent(SettingsCenterEvent.ResetDefault) },
                        metrics = metrics,
                        enabled = canReset,
                        keycap = if (metrics.hasGamepad && resetFocused) "A" else null,
                        keycapHighlighted = resetFocused,
                        focused = resetFocused,
                        heightDp = metrics.buttonHeightDp * 0.9f
                    )
                }
            }
            key(canApply, sliderFocused, applyFocused) {
                Box(
                    modifier = Modifier.settingsNavItem(
                        id = ITEM_SPEED_APPLY,
                        shape = buttonShape,
                        enabled = true,
                        focusable = true,
                        onConfirm = { onEvent(SettingsCenterEvent.ConfirmApply) }
                    )
                ) {
                    RpPrimaryButton(
                        text = "确认调整",
                        onClick = { onEvent(SettingsCenterEvent.ConfirmApply) },
                        metrics = metrics,
                        enabled = canApply,
                        keycap = if (metrics.hasGamepad && applyFocused) "A" else null,
                        keycapHighlighted = applyFocused,
                        focused = applyFocused,
                        heightDp = metrics.buttonHeightDp * 0.9f
                    )
                }
            }
        }
    }
}

@Composable
private fun SpeedMetric(
    label: String,
    value: String,
    valueColor: Color,
    metrics: RpLayoutMetrics,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape((metrics.cornerRadiusDp * 0.85f).dp)
    Column(
        modifier = modifier
            .clip(shape)
            .background(RpColors.Raise)
            .border(1.dp, RpColors.Line, shape)
            .padding(
                horizontal = (metrics.contentPaddingDp * 0.8f).dp,
                vertical = (metrics.contentPaddingDp * 0.55f).dp
            ),
        verticalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.15f).dp)
    ) {
        Text(
            text = label,
            color = RpColors.TextSecondary,
            fontSize = (metrics.smallSp + 0.5f * metrics.scale).sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = value,
            color = valueColor,
            fontSize = (metrics.titleSp + 2f * metrics.scale).sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ControllerSettingsPane(
    hapticsEnabled: Boolean,
    metrics: RpLayoutMetrics,
    metricsTerminal: TerminalType,
    navController: SettingsNavController,
    onToggle: () -> Unit
) {
    if (!SettingsCenterPolicy.supportsHaptics(metricsTerminal)) return
    val shape = RoundedCornerShape((metrics.cornerRadiusDp * 1.35f).dp)
    val focused = navController.pane == SettingsPane.CONTENT &&
        navController.focusedContentId == ITEM_HAPTICS
    SettingsCard(
        metrics = metrics,
        focused = focused,
        modifier = Modifier.settingsNavItem(
            id = ITEM_HAPTICS,
            shape = shape,
            enabled = true,
            focusable = true,
            onConfirm = onToggle,
            drawHighlight = false
        )
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggle)
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = (metrics.contentPaddingDp * 0.8f).dp),
                verticalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.3f).dp)
            ) {
                Text(
                    text = "振动提示",
                    color = RpColors.TextPrimary,
                    fontSize = (metrics.baseSp + 3f * metrics.scale).sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2
                )
                Text(
                    text = "在关键状态变化与安全提示时提供轻量振动反馈",
                    color = RpColors.TextSecondary,
                    fontSize = (metrics.smallSp + 1f * metrics.scale).sp,
                    lineHeight = (metrics.smallSp * 1.45f).sp
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.4f).dp)
            ) {
                RpToggleSwitch(
                    checked = hapticsEnabled,
                    metrics = metrics,
                    focused = focused
                )
                RpKeycapHint(label = "A", metrics = metrics, highlighted = focused)
            }
        }
    }
}

@Composable
private fun RpToggleSwitch(
    checked: Boolean,
    metrics: RpLayoutMetrics,
    focused: Boolean
) {
    val trackWidth = (metrics.baseSp * 3.35f).dp
    val trackHeight = (metrics.baseSp * 1.85f).dp
    val thumbSize = trackHeight - 6.dp
    Box(
        modifier = Modifier
            .width(trackWidth)
            .height(trackHeight)
            .clip(RoundedCornerShape(50))
            .background(if (checked) RpColors.Brand else RpColors.Control)
            .border(
                1.dp,
                if (focused) RpColors.TextSoft else if (checked) RpColors.Brand else RpColors.Edge,
                RoundedCornerShape(50)
            )
            .padding(3.dp),
        contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .size(thumbSize)
                .clip(CircleShape)
                .background(Color.White)
        )
    }
}

@Composable
private fun AboutAppPane(
    appVersion: String,
    showRobotInfoEntry: Boolean,
    metrics: RpLayoutMetrics,
    navController: SettingsNavController,
    onOpenSafety: () -> Unit,
    onOpenRobotInfo: () -> Unit
) {
    val rows = SettingsCenterPolicy.aboutRows(appVersion)
    SettingsCard(metrics = metrics) {
        Column(modifier = Modifier.fillMaxWidth()) {
            rows.forEachIndexed { index, (label, value) ->
                if (index > 0) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(RpColors.Line)
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = (metrics.buttonHeightDp * 1.12f).dp)
                        .padding(vertical = (metrics.smallSp * 0.35f).dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy((metrics.contentPaddingDp * 0.8f).dp)
                ) {
                    Text(
                        text = label,
                        color = RpColors.TextSecondary,
                        fontSize = (metrics.baseSp + 0.5f * metrics.scale).sp,
                        modifier = Modifier.weight(0.42f)
                    )
                    Text(
                        text = value,
                        color = RpColors.TextPrimary,
                        fontSize = (metrics.baseSp + 0.5f * metrics.scale).sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.End,
                        modifier = Modifier.weight(0.58f)
                    )
                }
            }
        }
        val actionShape = RoundedCornerShape(metrics.cornerRadiusDp.dp)
        val aboutRobotFocused = navController.pane == SettingsPane.CONTENT &&
            navController.focusedContentId == ITEM_ABOUT_ROBOT
        val aboutSafetyFocused = navController.pane == SettingsPane.CONTENT &&
            navController.focusedContentId == ITEM_ABOUT_SAFETY
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val stacked = maxWidth < (metrics.baseSp * 22f).dp
            val content: @Composable () -> Unit = {
                if (showRobotInfoEntry) {
                    Box(
                        modifier = Modifier.settingsNavItem(
                            id = ITEM_ABOUT_ROBOT,
                            shape = actionShape,
                            enabled = true,
                            focusable = true,
                            onConfirm = onOpenRobotInfo
                        )
                    ) {
                        RpSecondaryButton(
                            text = "查看机器人信息",
                            onClick = onOpenRobotInfo,
                            metrics = metrics,
                            keycap = if (metrics.hasGamepad && aboutRobotFocused) "A" else null,
                            keycapHighlighted = aboutRobotFocused,
                            focused = aboutRobotFocused,
                            heightDp = metrics.buttonHeightDp * 0.9f
                        )
                    }
                }
                Box(
                    modifier = Modifier.settingsNavItem(
                        id = ITEM_ABOUT_SAFETY,
                        shape = actionShape,
                        enabled = true,
                        focusable = true,
                        onConfirm = onOpenSafety
                    )
                ) {
                    RpSecondaryButton(
                        text = "查看安全须知",
                        onClick = onOpenSafety,
                        metrics = metrics,
                        keycap = if (metrics.hasGamepad && aboutSafetyFocused) "A" else null,
                        keycapHighlighted = aboutSafetyFocused,
                        focused = aboutSafetyFocused,
                        heightDp = metrics.buttonHeightDp * 0.9f
                    )
                }
            }
            if (stacked) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(
                        (metrics.contentPaddingDp * 0.45f).dp
                    )
                ) { content() }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(
                        (metrics.contentPaddingDp * 0.5f).dp,
                        Alignment.End
                    ),
                    verticalAlignment = Alignment.CenterVertically
                ) { content() }
            }
        }
    }
}

@Composable
private fun HighSpeedWarningDialog(
    targetTenths: Int,
    metrics: RpLayoutMetrics,
    navController: SettingsNavController,
    onCancel: () -> Unit,
    onConfirm: () -> Unit
) {
    Dialog(
        onDismissRequest = onCancel,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(RpColors.Scrim)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                ),
            contentAlignment = Alignment.Center
        ) {
            val shape = RoundedCornerShape((metrics.cornerRadiusDp * 1.35f).dp)
            Column(
                modifier = Modifier
                    .padding(horizontal = (metrics.contentPaddingDp * 2f).dp)
                    .widthIn(max = (metrics.baseSp * 28f).dp)
                    .fillMaxWidth()
                    .clip(shape)
                    .background(RpColors.Surface)
                    .border(1.dp, RpColors.Edge, shape)
                    .padding(
                        horizontal = (metrics.contentPaddingDp * 1.4f).dp,
                        vertical = (metrics.contentPaddingDp * 1.25f).dp
                    ),
                verticalArrangement = Arrangement.spacedBy((metrics.contentPaddingDp * 0.75f).dp)
            ) {
                Text(
                    text = SettingsCenterPolicy.HIGH_SPEED_TITLE,
                    color = RpColors.TextPrimary,
                    fontSize = (metrics.titleSp + 1f * metrics.scale).sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = SettingsCenterPolicy.highSpeedWarningBody(targetTenths),
                    color = RpColors.TextSecondary,
                    fontSize = (metrics.baseSp - 1f * metrics.scale).coerceAtLeast(13f).sp,
                    lineHeight = (metrics.baseSp * 1.45f).sp
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(
                        (metrics.contentPaddingDp * 0.6f).dp,
                        Alignment.End
                    )
                ) {
                    val buttonShape = RoundedCornerShape(metrics.cornerRadiusDp.dp)
                    val cancelFocused = navController.dialogFocusedId == "settings-highspeed-cancel"
                    val confirmFocused = navController.dialogFocusedId == "settings-highspeed-confirm"
                    Box(
                        modifier = Modifier.settingsNavItem(
                            id = "settings-highspeed-cancel",
                            shape = buttonShape,
                            enabled = true,
                            focusable = true,
                            inDialog = true,
                            onConfirm = onCancel
                        )
                    ) {
                        RpSecondaryButton(
                            text = "取消",
                            onClick = onCancel,
                            metrics = metrics,
                            keycap = if (metrics.hasGamepad && cancelFocused) "B" else null,
                            keycapHighlighted = cancelFocused,
                            focused = cancelFocused
                        )
                    }
                    Box(
                        modifier = Modifier.settingsNavItem(
                            id = "settings-highspeed-confirm",
                            shape = buttonShape,
                            enabled = true,
                            focusable = true,
                            inDialog = true,
                            onConfirm = onConfirm
                        )
                    ) {
                        RpPrimaryButton(
                            text = "确认调整为 ${SettingsCenterPolicy.formatSpeed(targetTenths)}",
                            onClick = onConfirm,
                            metrics = metrics,
                            keycap = if (metrics.hasGamepad && confirmFocused) "A" else null,
                            keycapHighlighted = confirmFocused,
                            focused = confirmFocused
                        )
                    }
                }
            }
        }
    }
}
