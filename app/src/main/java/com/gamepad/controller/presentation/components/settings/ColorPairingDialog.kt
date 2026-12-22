// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.components.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.gamepad.controller.data.auth.PairingColors
import com.gamepad.controller.presentation.components.settings.navigation.LocalSettingsNavController
import com.gamepad.controller.presentation.components.settings.navigation.SettingsNavDialog
import com.gamepad.controller.presentation.components.settings.navigation.settingsNavItem
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
private fun PairingDialogButton(
    id: String,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false
) {
    val navModifier = modifier.settingsNavItem(
        id = id,
        shape = RoundedCornerShape(20.dp),
        enabled = enabled,
        onConfirm = onClick,
        inDialog = true
    )
    if (primary) {
        Button(
            onClick = onClick,
            enabled = enabled,
            modifier = navModifier
        ) { Text(label) }
    } else {
        OutlinedButton(
            onClick = onClick,
            enabled = enabled,
            modifier = navModifier
        ) { Text(label) }
    }
}

/**
 * 灯色配对模态弹窗。
 *
 * 只负责渲染 [ColorPairingFlow] 的状态并派发动作；关闭/取消/超时等逻辑都在纯
 * Kotlin 状态层内。弹窗内控件注册到设置页弹窗导航栈（方向键移动、A 确认、B 取消）。
 */
@Composable
fun ColorPairingDialog(
    flow: ColorPairingFlow,
    onClosed: (ColorPairingCloseResult) -> Unit
) {
    val state by flow.state.collectAsState()
    val scope = rememberCoroutineScope()
    val navController = LocalSettingsNavController.current

    fun requestClose() {
        scope.launch {
            val result = flow.dismiss()
            if (result.closed) onClosed(result)
        }
    }

    val startOnClick: () -> Unit = { scope.launch { flow.startPairing() } }
    val submitOnClick: () -> Unit = { scope.launch { flow.submit() } }
    val replayOnClick: () -> Unit = { scope.launch { flow.replay() } }
    val undoOnClick: () -> Unit = { flow.undoColor() }

    val deadline = state.deadlineMs
    LaunchedEffect(deadline, state.busy) {
        if (deadline == null || state.busy) return@LaunchedEffect
        val remaining = deadline - flow.nowMs()
        if (remaining > 0) delay(remaining)
        flow.checkTimeout()
    }

    SettingsNavDialog(
        onConfirm = { navController?.confirmDialogItem() },
        onDismiss = { requestClose() },
        navigateDirections = true
    ) {
        Dialog(
            onDismissRequest = { requestClose() },
            properties = DialogProperties(
                dismissOnBackPress = true,
                dismissOnClickOutside = false
            )
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color.White)
                    .padding(24.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "灯色配对",
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF1A1A2E)
                        )
                        if (!state.busy && state.stage != ColorPairingStage.CLOSED) {
                            IconButton(
                                onClick = { requestClose() },
                                modifier = Modifier
                                    .size(28.dp)
                                    .settingsNavItem(
                                        id = "pair-dialog-close",
                                        shape = RoundedCornerShape(14.dp),
                                        enabled = true,
                                        onConfirm = { requestClose() },
                                        inDialog = true
                                    )
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = "关闭",
                                    tint = Color(0xFF333333)
                                )
                            }
                        }
                    }

                    when (state.stage) {
                        ColorPairingStage.INTRO -> {
                            Text(
                                text = "观察机器人胸口灯板，按灯板显示顺序点选 4 次红/黄/蓝/绿。",
                                fontSize = 14.sp,
                                color = Color(0xFF666666),
                                textAlign = TextAlign.Center
                            )
                            PairingDialogButton(
                                id = "pair-dialog-start",
                                label = "开始配对",
                                enabled = state.canStart,
                                onClick = startOnClick,
                                modifier = Modifier.fillMaxWidth(),
                                primary = true
                            )
                            PairingDialogButton(
                                id = "pair-dialog-cancel",
                                label = "取消",
                                enabled = true,
                                onClick = { requestClose() },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        ColorPairingStage.STARTING,
                        ColorPairingStage.SUBMITTING,
                        ColorPairingStage.REPLAYING,
                        ColorPairingStage.CANCELING -> {
                            CircularProgressIndicator(
                                modifier = Modifier.size(32.dp),
                                color = Color(0xFF2D7FF9),
                                strokeWidth = 3.dp
                            )
                            Text(
                                text = state.message.ifBlank { "正在处理..." },
                                fontSize = 13.sp,
                                color = Color(0xFF666666),
                                textAlign = TextAlign.Center
                            )
                        }

                        ColorPairingStage.SELECTING -> {
                            Text(
                                text = "按灯板显示顺序点选 4 次颜色（已选 " +
                                    "${state.selectedColors.size}/${PairingColors.ROUNDS}）；" +
                                    "相邻两次允许同色，靠中间灭灯区分",
                                fontSize = 12.sp,
                                color = Color(0xFF666666),
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = PairingColors.summary(state.selectedColors),
                                fontSize = 13.sp,
                                color = Color(0xFF1A1A2E)
                            )
                            listOf(
                                listOf(PairingColors.RED, PairingColors.YELLOW),
                                listOf(PairingColors.BLUE, PairingColors.GREEN)
                            ).forEach { rowColors ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    for (color in rowColors) {
                                        val onClick: () -> Unit = { flow.addColor(color) }
                                        PairingDialogButton(
                                            id = "pair-dialog-color-$color",
                                            label = PairingColors.label(color),
                                            enabled = state.canAddColor,
                                            onClick = onClick,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                PairingDialogButton(
                                    id = "pair-dialog-undo",
                                    label = "撤销上一次",
                                    enabled = state.canUndo,
                                    onClick = undoOnClick,
                                    modifier = Modifier.weight(1f)
                                )
                                PairingDialogButton(
                                    id = "pair-dialog-replay",
                                    label = "重播灯色序列",
                                    enabled = state.canReplay,
                                    onClick = replayOnClick,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            PairingDialogButton(
                                id = "pair-dialog-submit",
                                label = "提交颜色序列",
                                enabled = state.canSubmit,
                                onClick = submitOnClick,
                                modifier = Modifier.fillMaxWidth(),
                                primary = state.canSubmit
                            )
                            PairingDialogButton(
                                id = "pair-dialog-cancel",
                                label = "取消配对",
                                enabled = state.canClose,
                                onClick = { requestClose() },
                                modifier = Modifier.fillMaxWidth()
                            )
                            if (state.error != null || state.message.isNotBlank()) {
                                Text(
                                    text = state.error ?: state.message,
                                    fontSize = 12.sp,
                                    color = if (state.error != null) Color(0xFFEF4444) else Color(0xFF666666),
                                    textAlign = TextAlign.Center
                                )
                            }
                        }

                        ColorPairingStage.ERROR -> {
                            Text(
                                text = state.error ?: state.message,
                                fontSize = 14.sp,
                                color = Color(0xFFEF4444),
                                textAlign = TextAlign.Center
                            )
                            PairingDialogButton(
                                id = "pair-dialog-start",
                                label = "重新发起配对",
                                enabled = state.canStart,
                                onClick = startOnClick,
                                modifier = Modifier.fillMaxWidth(),
                                primary = true
                            )
                            PairingDialogButton(
                                id = "pair-dialog-cancel",
                                label = "取消",
                                enabled = state.canClose,
                                onClick = { requestClose() },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        ColorPairingStage.SUCCESS -> {
                            Text(
                                text = "配对成功",
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF3FB950)
                            )
                            state.outcome?.let { outcome ->
                                Text(
                                    text = buildString {
                                        append("SN: ${outcome.serial.ifBlank { "未提供" }}")
                                        append("\n软件 SN: ${outcome.softwareSn.ifBlank { "未提供" }}")
                                        append("\n主机: ${outcome.host}:${outcome.port}")
                                        append("\nappKeyId: ${outcome.appKeyId}")
                                        if (outcome.replaced > 0) {
                                            append("\n已解除 ${outcome.replaced} 台旧设备绑定")
                                        }
                                    },
                                    fontSize = 13.sp,
                                    color = Color(0xFF666666)
                                )
                            }
                            Text(
                                text = state.message,
                                fontSize = 12.sp,
                                color = Color(0xFF666666),
                                textAlign = TextAlign.Center
                            )
                            PairingDialogButton(
                                id = "pair-dialog-complete",
                                label = "完成",
                                enabled = true,
                                onClick = { requestClose() },
                                modifier = Modifier.fillMaxWidth(),
                                primary = true
                            )
                        }

                        ColorPairingStage.CLOSED -> Unit
                    }
                }
            }
        }
    }
}
