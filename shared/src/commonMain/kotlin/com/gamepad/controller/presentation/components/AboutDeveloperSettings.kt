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
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.gamepad.controller.domain.model.DeveloperUiState
import com.gamepad.controller.domain.model.SettingsCenterPolicy
import com.gamepad.controller.domain.model.SettingsGroup
import com.gamepad.controller.domain.model.TerminalType
import com.gamepad.controller.presentation.components.rp.RpFocusBg
import com.gamepad.controller.presentation.components.rp.RpKeycapHint
import com.gamepad.controller.presentation.components.rp.RpPrimaryButton
import com.gamepad.controller.presentation.components.rp.RpSecondaryButton
import com.gamepad.controller.presentation.components.rp.rpCenteredTextStyle
import com.gamepad.controller.presentation.components.settings.navigation.LocalSettingsNavController
import com.gamepad.controller.presentation.components.settings.navigation.SettingsNavController
import com.gamepad.controller.presentation.components.settings.navigation.SettingsNavDialog
import com.gamepad.controller.presentation.components.settings.navigation.SettingsPane
import com.gamepad.controller.presentation.components.settings.navigation.settingsNavItem
import com.gamepad.controller.presentation.theme.RpColors
import com.gamepad.controller.presentation.theme.RpLayoutMetrics
import com.gamepad.controller.presentation.ui.UiTestAction

/** 关于/开发者页共享布局参数（桌面测速探针与页面共用同一常量）。 */
object AboutDeveloperLayout {
    val horizontalPaddingDp: Float get() = 16f
}

private const val ITEM_ABOUT_ROBOT = "settings-about-robot"
private const val ITEM_ABOUT_SAFETY = "settings-about-safety"
private const val ITEM_DEV_MODE = "settings-dev-mode"
private const val ITEM_DEV_SHOW_DEBUG = "settings-dev-show-debug"

@Composable
fun SettingsCard(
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
            .then(if (focused) Modifier.background(RpFocusBg, shape) else Modifier)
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
fun RpToggleSwitch(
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
fun AboutAppPane(
    appVersion: String,
    showRobotInfoEntry: Boolean,
    metrics: RpLayoutMetrics,
    navController: SettingsNavController,
    onOpenSafety: () -> Unit,
    onOpenRobotInfo: () -> Unit,
    onVersionTap: () -> Unit
) {
    val rows = SettingsCenterPolicy.aboutRows(appVersion)
    UiTestAction(
        id = "settings.about.version",
        text = "当前版本 $appVersion",
        onAction = onVersionTap
    )
    if (showRobotInfoEntry) {
        UiTestAction(
            id = "settings.about.robot_info",
            text = "查看机器人信息",
            onAction = onOpenRobotInfo
        )
    }
    UiTestAction(
        id = "settings.about.safety",
        text = "查看安全须知",
        onAction = onOpenSafety
    )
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
                        modifier = Modifier
                            .weight(0.58f)
                            .then(
                                if (label == "当前版本") {
                                    Modifier.clickable(onClick = onVersionTap)
                                } else {
                                    Modifier
                                }
                            )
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
fun DeveloperSettingsPane(
    developerModeEnabled: Boolean,
    developerState: DeveloperUiState,
    metrics: RpLayoutMetrics,
    navController: SettingsNavController,
    onSetDeveloperMode: (Boolean) -> Unit,
    onSetShowVirtualDebug: (Boolean) -> Unit,
    onAddVirtualRobot: (String) -> Boolean = { false },
    onRenameVirtualRobot: (String, String) -> Boolean = { _, _ -> false },
    onRemoveVirtualRobot: (String) -> Unit = {},
    onClearVirtualRobots: () -> Unit = {},
    onRefreshVirtualPrompt: (String) -> Unit = {},
    onStartVirtualPairing: (String) -> Unit = {},
    virtualRobotsContent: (@Composable () -> Unit)? = null
) {
    var confirmDisable by remember { mutableStateOf(false) }
    val actionShape = RoundedCornerShape(metrics.cornerRadiusDp.dp)
    val contentFocusedId = navController.focusedContentId.takeIf {
        navController.pane == SettingsPane.CONTENT
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy((metrics.contentPaddingDp * 0.55f).dp)
    ) {
        // ---- 开发者模式开关 ----
        val modeFocused = contentFocusedId == ITEM_DEV_MODE
        val modeShape = RoundedCornerShape((metrics.cornerRadiusDp * 1.35f).dp)
        val toggleMode = {
            if (developerModeEnabled) confirmDisable = true else onSetDeveloperMode(true)
        }
        UiTestAction(
            id = "settings.developer.toggle",
            text = "开发者模式",
            selected = developerModeEnabled,
            onAction = toggleMode
        )
        SettingsCard(
            metrics = metrics,
            focused = modeFocused,
            modifier = Modifier.settingsNavItem(
                id = ITEM_DEV_MODE,
                shape = modeShape,
                enabled = true,
                focusable = true,
                onConfirm = toggleMode,
                drawHighlight = false
            )
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth().clickable(onClick = toggleMode)
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = (metrics.contentPaddingDp * 0.8f).dp),
                    verticalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.25f).dp)
                ) {
                    Text(
                        text = "开发者模式",
                        color = RpColors.TextPrimary,
                        fontSize = (metrics.baseSp + 2f * metrics.scale).sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "关闭会断开虚拟连接并隐藏开发者页与虚拟设备，虚拟机器人记录保留",
                        color = RpColors.TextSecondary,
                        fontSize = (metrics.smallSp + 0.5f * metrics.scale).sp,
                        lineHeight = (metrics.smallSp * 1.4f).sp
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.4f).dp)
                ) {
                    RpToggleSwitch(
                        checked = developerModeEnabled,
                        metrics = metrics,
                        focused = modeFocused
                    )
                    RpKeycapHint(label = "A", metrics = metrics, highlighted = modeFocused)
                }
            }
        }

        // ---- 调试信息显示开关 ----
        val debugFocused = contentFocusedId == ITEM_DEV_SHOW_DEBUG
        val toggleDebug = { onSetShowVirtualDebug(!developerState.showVirtualDebug) }
        UiTestAction(
            id = "settings.developer.show_debug",
            text = "显示模拟调试状态",
            selected = developerState.showVirtualDebug,
            onAction = toggleDebug
        )
        SettingsCard(
            metrics = metrics,
            focused = debugFocused,
            modifier = Modifier.settingsNavItem(
                id = ITEM_DEV_SHOW_DEBUG,
                shape = modeShape,
                enabled = true,
                focusable = true,
                onConfirm = toggleDebug,
                drawHighlight = false
            )
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth().clickable(onClick = toggleDebug)
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = (metrics.contentPaddingDp * 0.8f).dp),
                    verticalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.2f).dp)
                ) {
                    Text(
                        text = "显示模拟调试状态",
                        color = RpColors.TextPrimary,
                        fontSize = (metrics.baseSp + 0.5f * metrics.scale).sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "默认关闭；开启后在虚拟机器人卡片里显示连接/租约/帧计数/最近输入/停止回执",
                        color = RpColors.TextSecondary,
                        fontSize = (metrics.smallSp + 0.5f * metrics.scale).sp,
                        lineHeight = (metrics.smallSp * 1.4f).sp
                    )
                }
                RpToggleSwitch(
                    checked = developerState.showVirtualDebug,
                    metrics = metrics,
                    focused = debugFocused
                )
            }
        }

        if (virtualRobotsContent != null) {
            virtualRobotsContent()
        } else {
            VirtualRobotManagementSection(
                developerState = developerState,
                metrics = metrics,
                navController = navController,
                onAddVirtualRobot = onAddVirtualRobot,
                onRenameVirtualRobot = onRenameVirtualRobot,
                onRemoveVirtualRobot = onRemoveVirtualRobot,
                onClearVirtualRobots = onClearVirtualRobots,
                onRefreshVirtualPrompt = onRefreshVirtualPrompt,
                onStartVirtualPairing = onStartVirtualPairing
            )
        }
    }

    if (confirmDisable) {
        SettingsNavDialog(
            onConfirm = {
                confirmDisable = false
                onSetDeveloperMode(false)
            },
            onDismiss = { confirmDisable = false }
        ) {
            DeveloperConfirmDialog(
                title = "关闭开发者模式？",
                message = "将断开当前虚拟机器人连接，并隐藏开发者页与虚拟设备；虚拟机器人记录会保留，重新开启后可继续使用。",
                confirmLabel = "关闭开发者模式",
                metrics = metrics,
                confirmTestId = "settings.developer.disable.confirm",
                cancelTestId = "settings.developer.disable.cancel",
                onCancel = { confirmDisable = false },
                onConfirm = {
                    confirmDisable = false
                    onSetDeveloperMode(false)
                }
            )
        }
    }
}

@Composable
fun DeveloperConfirmDialog(
    title: String,
    message: String,
    confirmLabel: String,
    metrics: RpLayoutMetrics,
    confirmTestId: String? = null,
    cancelTestId: String? = null,
    onCancel: () -> Unit,
    onConfirm: () -> Unit
) {
    Dialog(
        onDismissRequest = onCancel,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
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
                    text = title,
                    color = RpColors.TextPrimary,
                    fontSize = (metrics.titleSp + 1f * metrics.scale).sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = message,
                    color = RpColors.TextSecondary,
                    fontSize = (metrics.baseSp).sp,
                    lineHeight = (metrics.baseSp * 1.45f).sp
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(
                        (metrics.smallSp * 0.5f).dp,
                        Alignment.End
                    )
                ) {
                    if (cancelTestId != null) {
                        UiTestAction(id = cancelTestId, text = "取消", onAction = onCancel)
                    }
                    if (confirmTestId != null) {
                        UiTestAction(id = confirmTestId, text = confirmLabel, onAction = onConfirm)
                    }
                    RpSecondaryButton(
                        text = "取消",
                        onClick = onCancel,
                        metrics = metrics,
                        heightDp = metrics.buttonHeightDp * 0.9f
                    )
                    RpPrimaryButton(
                        text = confirmLabel,
                        onClick = onConfirm,
                        metrics = metrics,
                        heightDp = metrics.buttonHeightDp * 0.9f
                    )
                }
            }
        }
    }
}
