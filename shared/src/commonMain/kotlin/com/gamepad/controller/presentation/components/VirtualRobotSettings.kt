// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gamepad.controller.data.virtual.VirtualTargets
import com.gamepad.controller.domain.model.DeveloperUiState
import com.gamepad.controller.domain.model.VirtualRobotUiItem
import com.gamepad.controller.presentation.components.rp.RpPrimaryButton
import com.gamepad.controller.presentation.components.rp.RpSecondaryButton
import com.gamepad.controller.presentation.components.rp.RpTextField
import com.gamepad.controller.presentation.components.settings.navigation.SettingsNavController
import com.gamepad.controller.presentation.components.settings.navigation.SettingsNavDialog
import com.gamepad.controller.presentation.components.settings.navigation.SettingsPane
import com.gamepad.controller.presentation.components.settings.navigation.settingsNavItem
import com.gamepad.controller.presentation.theme.RpColors
import com.gamepad.controller.presentation.theme.RpLayoutMetrics
import com.gamepad.controller.presentation.ui.UiTestAction

const val ITEM_DEV_ADD = "settings-dev-add"
const val ITEM_DEV_CLEAR = "settings-dev-clear"

private fun virtualPairColor(raw: String): Color = when (raw.trim().lowercase()) {
    "red" -> RpColors.PairRed
    "yellow" -> RpColors.PairYellow
    "blue" -> RpColors.PairBlue
    "green" -> RpColors.PairGreen
    else -> RpColors.TextMuted
}

private fun virtualPairColorLabel(raw: String): String = when (raw.trim().lowercase()) {
    "red" -> "红"
    "yellow" -> "黄"
    "blue" -> "蓝"
    "green" -> "绿"
    else -> raw
}

@Composable
fun VirtualRobotManagementSection(
    developerState: DeveloperUiState,
    metrics: RpLayoutMetrics,
    navController: SettingsNavController,
    onAddVirtualRobot: (String) -> Boolean,
    onRenameVirtualRobot: (String, String) -> Boolean,
    onRemoveVirtualRobot: (String) -> Unit,
    onClearVirtualRobots: () -> Unit,
    onRefreshVirtualPrompt: (String) -> Unit,
    onStartVirtualPairing: (String) -> Unit
) {
    var addName by remember { mutableStateOf(TextFieldValue("")) }
    var renameTargetId by remember { mutableStateOf<String?>(null) }
    var renameValue by remember { mutableStateOf(TextFieldValue("")) }
    var confirmClear by remember { mutableStateOf(false) }
    val addInputFocusRequester = remember { FocusRequester() }
    val actionShape = RoundedCornerShape(metrics.cornerRadiusDp.dp)
    val contentFocusedId = navController.focusedContentId.takeIf {
        navController.pane == SettingsPane.CONTENT
    }

    fun submitAdd() {
        val name = addName.text.trim()
        if (onAddVirtualRobot(name)) {
            addName = TextFieldValue("")
        }
    }

    UiTestAction(
        id = "settings.developer.virtual.add.input",
        text = addName.text,
        kind = "input",
        onInput = { value ->
            val text = value.take(VirtualTargets.NAME_MAX_LENGTH)
            addName = TextFieldValue(text, TextRange(text.length))
        },
        onAction = { runCatching { addInputFocusRequester.requestFocus() } }
    )
    UiTestAction(
        id = "settings.developer.virtual.add",
        text = "添加",
        onAction = { submitAdd() }
    )

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy((metrics.contentPaddingDp * 0.55f).dp)
    ) {
        // ---- 添加虚拟机器人 ----
        SettingsCard(metrics = metrics) {
            Text(
                text = "添加虚拟机器人",
                color = RpColors.TextPrimary,
                fontSize = (metrics.baseSp + 2f * metrics.scale).sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "型号固定 RP1.3；添加后自动生成不过期的虚拟配对提示（灯色序列或 6 位码）",
                color = RpColors.TextSecondary,
                fontSize = (metrics.smallSp + 0.5f * metrics.scale).sp,
                lineHeight = (metrics.smallSp * 1.4f).sp
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy((metrics.contentPaddingDp * 0.5f).dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                RpTextField(
                    value = addName,
                    onValueChange = { updated ->
                        val text = updated.text.take(VirtualTargets.NAME_MAX_LENGTH)
                        addName = updated.copy(text = text, selection = TextRange(text.length))
                    },
                    placeholder = "名称（可留空用默认名，1–20 字符）",
                    metrics = metrics,
                    modifier = Modifier.weight(1f),
                    focusRequester = addInputFocusRequester
                )
                val addFocused = contentFocusedId == ITEM_DEV_ADD
                Box(
                    modifier = Modifier.settingsNavItem(
                        id = ITEM_DEV_ADD,
                        shape = actionShape,
                        enabled = true,
                        focusable = true,
                        onConfirm = { submitAdd() }
                    )
                ) {
                    RpPrimaryButton(
                        text = "添加",
                        onClick = { submitAdd() },
                        metrics = metrics,
                        enabled = true,
                        focused = addFocused,
                        heightDp = metrics.buttonHeightDp * 0.95f
                    )
                }
            }
        }

        // ---- 虚拟机器人列表 ----
        if (developerState.robots.isEmpty()) {
            SettingsCard(metrics = metrics) {
                Text(
                    text = "暂无虚拟机器人",
                    color = RpColors.TextSecondary,
                    fontSize = (metrics.baseSp + 0.5f * metrics.scale).sp,
                    fontWeight = FontWeight.Medium
                )
            }
        } else {
            developerState.robots.forEach { robot ->
                key(robot.id) {
                    VirtualRobotCard(
                        robot = robot,
                        metrics = metrics,
                        navController = navController,
                        renameTargetId = renameTargetId,
                        renameValue = renameValue,
                        onRenameValueChange = { renameValue = it },
                        onBeginRename = {
                            renameTargetId = robot.id
                            renameValue = TextFieldValue(robot.name)
                        },
                        onCancelRename = {
                            renameTargetId = null
                            renameValue = TextFieldValue("")
                        },
                        onConfirmRename = {
                            val name = renameValue.text.trim()
                            if (name.isNotEmpty() && onRenameVirtualRobot(robot.id, name)) {
                                renameTargetId = null
                                renameValue = TextFieldValue("")
                            }
                        },
                        onRefreshPrompt = { onRefreshVirtualPrompt(robot.id) },
                        onStartPairing = { onStartVirtualPairing(robot.id) },
                        onRemove = { onRemoveVirtualRobot(robot.id) }
                    )
                }
            }
            val clearFocused = contentFocusedId == ITEM_DEV_CLEAR
            UiTestAction(
                id = "settings.developer.virtual.clear",
                text = "清除全部虚拟机器人",
                onAction = { confirmClear = true }
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                Box(
                    modifier = Modifier.settingsNavItem(
                        id = ITEM_DEV_CLEAR,
                        shape = actionShape,
                        enabled = true,
                        focusable = true,
                        onConfirm = { confirmClear = true }
                    )
                ) {
                    RpSecondaryButton(
                        text = "清除全部虚拟机器人",
                        onClick = { confirmClear = true },
                        metrics = metrics,
                        focused = clearFocused,
                        heightDp = metrics.buttonHeightDp * 0.9f
                    )
                }
            }
        }
    }

    if (confirmClear) {
        SettingsNavDialog(
            onConfirm = {
                confirmClear = false
                onClearVirtualRobots()
            },
            onDismiss = { confirmClear = false }
        ) {
            DeveloperConfirmDialog(
                title = "清除全部虚拟机器人？",
                message = "会删除全部本机虚拟机器人档案、配对提示和本机绑定；真实机器人绑定不受影响。",
                confirmLabel = "确认清除",
                metrics = metrics,
                confirmTestId = "settings.developer.virtual.clear.confirm",
                cancelTestId = "settings.developer.virtual.clear.cancel",
                onCancel = { confirmClear = false },
                onConfirm = {
                    confirmClear = false
                    onClearVirtualRobots()
                }
            )
        }
    }
}

@Composable
private fun VirtualRobotCard(
    robot: VirtualRobotUiItem,
    metrics: RpLayoutMetrics,
    navController: SettingsNavController,
    renameTargetId: String?,
    renameValue: TextFieldValue,
    onRenameValueChange: (TextFieldValue) -> Unit,
    onBeginRename: () -> Unit,
    onCancelRename: () -> Unit,
    onConfirmRename: () -> Unit,
    onRefreshPrompt: () -> Unit,
    onStartPairing: () -> Unit,
    onRemove: () -> Unit
) {
    val actionShape = RoundedCornerShape(metrics.cornerRadiusDp.dp)
    val focusedId = navController.focusedContentId.takeIf {
        navController.pane == SettingsPane.CONTENT
    }
    @Composable
    fun focusable(id: String, onClick: () -> Unit): Modifier = Modifier.settingsNavItem(
        id = id,
        shape = actionShape,
        enabled = true,
        focusable = true,
        onConfirm = onClick
    )

    SettingsCard(metrics = metrics) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.5f).dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = robot.displayName,
                    color = RpColors.TextPrimary,
                    fontSize = (metrics.baseSp + 2f * metrics.scale).sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "型号 ${robot.model} · 编号 #${robot.id}",
                    color = RpColors.TextSecondary,
                    fontSize = (metrics.smallSp + 0.5f * metrics.scale).sp
                )
            }
            val status = when {
                robot.connected -> "已连接"
                robot.paired -> "已配对"
                else -> "未配对"
            }
            Text(
                text = status,
                color = if (robot.connected) RpColors.OkFg else RpColors.TextSecondary,
                fontSize = (metrics.smallSp + 0.5f * metrics.scale).sp,
                fontWeight = FontWeight.SemiBold
            )
        }

        val promptShape = RoundedCornerShape((metrics.cornerRadiusDp * 0.8f).dp)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(promptShape)
                .background(RpColors.Raise)
                .border(1.dp, RpColors.Line, promptShape)
                .padding(
                    horizontal = (metrics.contentPaddingDp * 0.8f).dp,
                    vertical = (metrics.contentPaddingDp * 0.55f).dp
                ),
            verticalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.35f).dp)
        ) {
            Text(
                text = "虚拟配对提示 · ${robot.methodLabel}",
                color = RpColors.TextSecondary,
                fontSize = (metrics.smallSp + 0.5f * metrics.scale).sp,
                fontWeight = FontWeight.Medium
            )
            if (robot.pairingMethod == "code") {
                Text(
                    text = robot.pairingCode.ifBlank { "------" },
                    color = RpColors.TextPrimary,
                    fontSize = (metrics.titleSp + 4f * metrics.scale).sp,
                    fontWeight = FontWeight.Bold
                )
            } else {
                Row(
                    horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.85f).dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    robot.pairingColors.forEachIndexed { index, color ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.2f).dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size((metrics.baseSp * 0.95f).dp)
                                    .clip(CircleShape)
                                    .background(virtualPairColor(color))
                            )
                            Text(
                                text = "${index + 1}${virtualPairColorLabel(color)}",
                                color = RpColors.TextPrimary,
                                fontSize = (metrics.smallSp + 1f * metrics.scale).sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
            Text(
                text = "请记下后在配对页填写；默认不过期，只有点「刷新提示」才会换新序列/码",
                color = RpColors.TextMuted,
                fontSize = (metrics.smallSp - 0.5f * metrics.scale).sp,
                lineHeight = (metrics.smallSp * 1.35f).sp
            )
        }

        if (renameTargetId == robot.id) {
            UiTestAction(
                id = "settings.developer.virtual.${robot.id}.rename.input",
                text = renameValue.text,
                kind = "input",
                onInput = { value ->
                    val text = value.take(VirtualTargets.NAME_MAX_LENGTH)
                    onRenameValueChange(
                        TextFieldValue(text, selection = TextRange(text.length))
                    )
                }
            )
            UiTestAction(
                id = "settings.developer.virtual.${robot.id}.rename.save",
                enabled = renameValue.text.trim().isNotEmpty(),
                text = "保存",
                onAction = onConfirmRename
            )
            UiTestAction(
                id = "settings.developer.virtual.${robot.id}.rename.cancel",
                text = "取消",
                onAction = onCancelRename
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.4f).dp)
            ) {
                RpTextField(
                    value = renameValue,
                    onValueChange = { updated ->
                        val text = updated.text.take(VirtualTargets.NAME_MAX_LENGTH)
                        onRenameValueChange(
                            updated.copy(text = text, selection = TextRange(text.length))
                        )
                    },
                    placeholder = "新名称（1–20 字符）",
                    metrics = metrics,
                    modifier = Modifier.weight(1f)
                )
                RpSecondaryButton(
                    text = "取消",
                    onClick = onCancelRename,
                    metrics = metrics,
                    heightDp = metrics.buttonHeightDp * 0.85f
                )
                RpPrimaryButton(
                    text = "保存",
                    onClick = onConfirmRename,
                    metrics = metrics,
                    enabled = renameValue.text.trim().isNotEmpty(),
                    heightDp = metrics.buttonHeightDp * 0.85f
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.45f).dp)
        ) {
            val pairId = "dev_pair_${robot.id}"
            UiTestAction(
                id = "settings.developer.virtual.${robot.id}.pair",
                text = if (robot.paired) "重新配对" else "配对",
                onAction = onStartPairing
            )
            Box(modifier = Modifier.weight(1f).then(focusable(pairId, onStartPairing))) {
                RpPrimaryButton(
                    text = if (robot.paired) "重新配对" else "配对",
                    onClick = onStartPairing,
                    metrics = metrics,
                    focused = focusedId == pairId,
                    heightDp = metrics.buttonHeightDp * 0.85f,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            val refreshId = "dev_refresh_${robot.id}"
            UiTestAction(
                id = "settings.developer.virtual.${robot.id}.refresh",
                text = "刷新提示",
                onAction = onRefreshPrompt
            )
            Box(modifier = Modifier.weight(1f).then(focusable(refreshId, onRefreshPrompt))) {
                RpSecondaryButton(
                    text = "刷新提示",
                    onClick = onRefreshPrompt,
                    metrics = metrics,
                    focused = focusedId == refreshId,
                    heightDp = metrics.buttonHeightDp * 0.85f,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.45f).dp)
        ) {
            val renameId = "dev_rename_${robot.id}"
            UiTestAction(
                id = "settings.developer.virtual.${robot.id}.rename",
                text = "改名",
                onAction = onBeginRename
            )
            Box(modifier = Modifier.weight(1f).then(focusable(renameId, onBeginRename))) {
                RpSecondaryButton(
                    text = "改名",
                    onClick = onBeginRename,
                    metrics = metrics,
                    focused = focusedId == renameId,
                    heightDp = metrics.buttonHeightDp * 0.85f,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            val removeId = "dev_remove_${robot.id}"
            UiTestAction(
                id = "settings.developer.virtual.${robot.id}.remove",
                text = "删除",
                onAction = onRemove
            )
            Box(modifier = Modifier.weight(1f).then(focusable(removeId, onRemove))) {
                RpSecondaryButton(
                    text = "删除",
                    onClick = onRemove,
                    metrics = metrics,
                    focused = focusedId == removeId,
                    heightDp = metrics.buttonHeightDp * 0.85f,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        robot.debug?.let { debug ->
            val debugShape = RoundedCornerShape((metrics.cornerRadiusDp * 0.8f).dp)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(debugShape)
                    .background(RpColors.Control)
                    .border(1.dp, RpColors.Line, debugShape)
                    .padding(
                        horizontal = (metrics.contentPaddingDp * 0.75f).dp,
                        vertical = (metrics.contentPaddingDp * 0.5f).dp
                    ),
                verticalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.2f).dp)
            ) {
                Text(
                    text = "模拟调试状态",
                    color = RpColors.TextSecondary,
                    fontSize = (metrics.smallSp + 0.5f * metrics.scale).sp,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = "连接 ${if (debug.connected) "已连接" else "未连接"} · 租约 ${debug.lease} · 本体 ${debug.bodyState}",
                    color = RpColors.TextPrimary,
                    fontSize = (metrics.smallSp + 0.5f * metrics.scale).sp
                )
                Text(
                    text = "控制帧 ${debug.frameCount} · 最近输入 ${debug.lastInput}",
                    color = RpColors.TextSecondary,
                    fontSize = (metrics.smallSp + 0.5f * metrics.scale).sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "停止回执 ${debug.lastStopReceipt}",
                    color = RpColors.TextSecondary,
                    fontSize = (metrics.smallSp + 0.5f * metrics.scale).sp
                )
            }
        }
    }
}
