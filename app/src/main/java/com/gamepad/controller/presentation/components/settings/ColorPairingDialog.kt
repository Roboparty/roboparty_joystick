// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.components.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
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

private val PairingBlue = Color(0xFF2D7FF9)
private val PairingText = Color(0xFF1A1A2E)
private val PairingSubText = Color(0xFF667085)
private val PairingMuted = Color(0xFF98A2B3)
private val PairingBorder = Color(0xFFE4EAF3)
private val PairingSurface = Color(0xFFF8FAFC)
private val PairingSuccess = Color(0xFF16A34A)
private val PairingSuccessSoft = Color(0xFFECFDF3)
private val PairingError = Color(0xFFDC2626)
private val PairingErrorSoft = Color(0xFFFEF3F2)

private val PairingButtonShape = RoundedCornerShape(12.dp)
private val PairingCardShape = RoundedCornerShape(24.dp)

private fun colorDot(color: String): Color = when (color) {
    PairingColors.RED -> Color(0xFFEF4444)
    PairingColors.YELLOW -> Color(0xFFF5B400)
    PairingColors.BLUE -> Color(0xFF2D7FF9)
    PairingColors.GREEN -> Color(0xFF22C55E)
    else -> PairingMuted
}

private data class StageBadgeSpec(val label: String, val foreground: Color, val background: Color)

private fun stageBadge(stage: ColorPairingStage): StageBadgeSpec? = when (stage) {
    ColorPairingStage.INTRO -> StageBadgeSpec("等待开始", PairingBlue, Color(0xFFEAF2FF))
    ColorPairingStage.STARTING, ColorPairingStage.SUBMITTING,
    ColorPairingStage.REPLAYING, ColorPairingStage.CANCELING ->
        StageBadgeSpec("处理中", PairingBlue, Color(0xFFEAF2FF))
    ColorPairingStage.SELECTING -> StageBadgeSpec("选择颜色", PairingBlue, Color(0xFFEAF2FF))
    ColorPairingStage.SUCCESS -> StageBadgeSpec("已完成", PairingSuccess, PairingSuccessSoft)
    ColorPairingStage.ERROR -> StageBadgeSpec("未完成", PairingError, PairingErrorSoft)
    ColorPairingStage.CLOSED -> null
}

@Composable
private fun StageBadge(stage: ColorPairingStage) {
    val spec = stageBadge(stage) ?: return
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(spec.background)
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Text(
            text = spec.label,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = spec.foreground
        )
    }
}

@Composable
private fun PairingDialogButton(
    id: String,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    height: Dp = 46.dp
) {
    val navModifier = modifier
        .height(height)
        .settingsNavItem(
            id = id,
            shape = PairingButtonShape,
            enabled = enabled,
            onConfirm = onClick,
            inDialog = true
        )
    if (primary) {
        Button(
            onClick = onClick,
            enabled = enabled,
            shape = PairingButtonShape,
            colors = ButtonDefaults.buttonColors(
                containerColor = PairingBlue,
                contentColor = Color.White,
                disabledContainerColor = Color(0xFFBFD6FB),
                disabledContentColor = Color.White
            ),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
            modifier = navModifier
        ) {
            Text(label, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
    } else {
        OutlinedButton(
            onClick = onClick,
            enabled = enabled,
            shape = PairingButtonShape,
            border = BorderStroke(
                1.dp,
                if (enabled) Color(0xFFD5DFEC) else Color(0xFFE9EEF5)
            ),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = Color.White,
                contentColor = PairingText,
                disabledContainerColor = Color(0xFFFBFCFD),
                disabledContentColor = PairingMuted
            ),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
            modifier = navModifier
        ) {
            Text(label, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun PairingColorButton(
    id: String,
    color: String,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = PairingButtonShape,
        border = BorderStroke(
            1.dp,
            if (enabled) Color(0xFFDCE5F2) else Color(0xFFE9EEF5)
        ),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = PairingSurface,
            contentColor = PairingText,
            disabledContainerColor = Color(0xFFFBFCFD),
            disabledContentColor = PairingMuted
        ),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
        modifier = modifier
            .height(42.dp)
            .settingsNavItem(
                id = id,
                shape = PairingButtonShape,
                enabled = enabled,
                onConfirm = onClick,
                inDialog = true
            )
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(12.dp)
                    .alpha(if (enabled) 1f else 0.4f)
                    .clip(CircleShape)
                    .background(colorDot(color))
            )
            Text(label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun SelectionSummary(
    selectedColors: List<String>,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "已选灯色",
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = PairingSubText
            )
            Text(
                text = "${selectedColors.size}/${PairingColors.ROUNDS}",
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (selectedColors.isNotEmpty()) PairingBlue else PairingMuted
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0xFFF4F7FB))
                .padding(horizontal = 4.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            for (index in 0 until PairingColors.ROUNDS) {
                if (index > 0) {
                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .height(26.dp)
                            .background(Color(0xFFE1E8F1))
                    )
                }
                val color = selectedColors.getOrNull(index)
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "第 ${index + 1} 次",
                        fontSize = 10.sp,
                        color = PairingMuted
                    )
                    if (color != null) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(colorDot(color).copy(alpha = 0.14f))
                                .padding(horizontal = 10.dp, vertical = 2.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(colorDot(color))
                                )
                                Text(
                                    text = PairingColors.label(color),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = PairingText
                                )
                            }
                        }
                    } else {
                        Text(
                            text = "—",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFFB8C2CF)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusNotice(text: String, error: Boolean) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (error) PairingErrorSoft else Color(0xFFF5F8FC))
            .border(
                1.dp,
                if (error) Color(0xFFFBD5D2) else Color(0xFFE7EDF5),
                RoundedCornerShape(10.dp)
            )
            .padding(horizontal = 14.dp, vertical = 9.dp)
    ) {
        Text(
            text = text,
            fontSize = 12.sp,
            color = if (error) PairingError else PairingSubText,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            color = PairingMuted,
            modifier = Modifier.width(96.dp)
        )
        Text(
            text = value,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = PairingText
        )
    }
}

@Composable
private fun StageIcon(
    icon: ImageVector,
    tint: Color,
    background: Color,
    size: Int = 62
) {
    Box(
        modifier = Modifier
            .size(size.dp)
            .clip(CircleShape)
            .background(background),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size((size * 0.5f).dp)
        )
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
    val screenHeight = LocalConfiguration.current.screenHeightDp.dp
    val screenWidth = LocalConfiguration.current.screenWidthDp.dp
    val dialogWidth = (screenWidth * 0.84f).coerceAtMost(760.dp)
    val dialogHeight = (screenHeight * 0.97f).coerceIn(360.dp, 620.dp)

    fun requestClose() {
        scope.launch {
            val result = flow.dismiss()
            if (result.closed) onClosed(result)
        }
    }

    val startOnClick: () -> Unit = { scope.launch { flow.startPairing() } }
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
                dismissOnClickOutside = false,
                usePlatformDefaultWidth = false
            )
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 24.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier
                        .width(dialogWidth)
                        .height(dialogHeight)
                        .clip(PairingCardShape)
                        .background(Color.White)
                        .border(1.dp, Color(0xFFE1E8F2), PairingCardShape)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StageIcon(
                            icon = Icons.Filled.Palette,
                            tint = PairingBlue,
                            background = Color(0xFFEAF2FF),
                            size = 42
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "灯色配对",
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                                color = PairingText
                            )
                            Text(
                                text = "通过机器人胸口灯板验证并绑定设备",
                                fontSize = 12.sp,
                                color = PairingMuted
                            )
                        }
                        StageBadge(state.stage)
                        Spacer(modifier = Modifier.width(10.dp))
                        if (!state.busy && state.stage != ColorPairingStage.CLOSED) {
                            val closeShape = RoundedCornerShape(10.dp)
                            IconButton(
                                onClick = { requestClose() },
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(closeShape)
                                    .background(Color(0xFFF5F7FA))
                                    .settingsNavItem(
                                        id = "pair-dialog-close",
                                        shape = closeShape,
                                        enabled = true,
                                        onConfirm = { requestClose() },
                                        inDialog = true
                                    )
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = "关闭",
                                    tint = Color(0xFF5B6475),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(Color(0xFFEEF2F7))
                    )

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 30.dp, vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically)
                    ) {
                        when (state.stage) {
                            ColorPairingStage.INTRO -> {
                                StageIcon(
                                    icon = Icons.Filled.Lightbulb,
                                    tint = PairingBlue,
                                    background = Color(0xFFF0F5FF),
                                    size = 60
                                )
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(PairingSurface)
                                        .border(1.dp, Color(0xFFE9EEF5), RoundedCornerShape(14.dp))
                                        .padding(horizontal = 22.dp, vertical = 14.dp)
                                ) {
                                    Text(
                                        text = "观察机器人胸口灯板，按灯板显示顺序点选 4 次红/黄/蓝/绿。",
                                        fontSize = 15.sp,
                                        lineHeight = 24.sp,
                                        color = Color(0xFF354052),
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                                Spacer(modifier = Modifier.height(2.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    PairingDialogButton(
                                        id = "pair-dialog-cancel",
                                        label = "取消",
                                        enabled = true,
                                        onClick = { requestClose() },
                                        modifier = Modifier.weight(1f)
                                    )
                                    PairingDialogButton(
                                        id = "pair-dialog-start",
                                        label = "开始配对",
                                        enabled = state.canStart,
                                        onClick = startOnClick,
                                        modifier = Modifier.weight(2f),
                                        primary = true
                                    )
                                }
                            }

                            ColorPairingStage.STARTING,
                            ColorPairingStage.SUBMITTING,
                            ColorPairingStage.REPLAYING,
                            ColorPairingStage.CANCELING -> {
                                StageIcon(
                                    icon = Icons.Filled.Palette,
                                    tint = PairingBlue,
                                    background = Color(0xFFF0F5FF),
                                    size = 58
                                )
                                CircularProgressIndicator(
                                    modifier = Modifier.size(30.dp),
                                    color = PairingBlue,
                                    strokeWidth = 3.dp
                                )
                                Text(
                                    text = state.message.ifBlank { "正在处理..." },
                                    fontSize = 14.sp,
                                    color = PairingSubText,
                                    textAlign = TextAlign.Center
                                )
                            }

                            ColorPairingStage.SELECTING -> {
                                val contentWidth = Modifier
                                    .widthIn(max = 560.dp)
                                    .fillMaxWidth()
                                val instruction = state.error
                                    ?: "观察机器人胸口灯板，按显示顺序依次点选 4 次颜色"
                                Text(
                                    text = instruction,
                                    fontSize = 12.sp,
                                    color = if (state.error != null) PairingError else PairingSubText,
                                    textAlign = TextAlign.Center
                                )
                                SelectionSummary(state.selectedColors, contentWidth)
                                Column(
                                    modifier = contentWidth,
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    listOf(
                                        listOf(PairingColors.RED, PairingColors.YELLOW),
                                        listOf(PairingColors.BLUE, PairingColors.GREEN)
                                    ).forEach { rowColors ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            for (color in rowColors) {
                                                val onClick: () -> Unit = {
                                                    scope.launch {
                                                        flow.addColorAndAutoSubmit(color)
                                                    }
                                                }
                                                PairingColorButton(
                                                    id = "pair-dialog-color-$color",
                                                    color = color,
                                                    label = PairingColors.label(color),
                                                    enabled = state.canAddColor,
                                                    onClick = onClick,
                                                    modifier = Modifier.weight(1f)
                                                )
                                            }
                                        }
                                    }
                                }
                                Row(
                                    modifier = contentWidth,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    PairingDialogButton(
                                        id = "pair-dialog-undo",
                                        label = "撤销上一次",
                                        enabled = state.canUndo,
                                        onClick = undoOnClick,
                                        modifier = Modifier.weight(1f),
                                        height = 42.dp
                                    )
                                    PairingDialogButton(
                                        id = "pair-dialog-replay",
                                        label = "重播灯色序列",
                                        enabled = state.canReplay,
                                        onClick = replayOnClick,
                                        modifier = Modifier.weight(1f),
                                        height = 42.dp
                                    )
                                }
                            }

                            ColorPairingStage.ERROR -> {
                                StageIcon(
                                    icon = Icons.Filled.Warning,
                                    tint = PairingError,
                                    background = PairingErrorSoft,
                                    size = 58
                                )
                                StatusNotice(
                                    text = state.error ?: state.message,
                                    error = true
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    PairingDialogButton(
                                        id = "pair-dialog-cancel",
                                        label = "取消",
                                        enabled = state.canClose,
                                        onClick = { requestClose() },
                                        modifier = Modifier.weight(1f)
                                    )
                                    PairingDialogButton(
                                        id = "pair-dialog-start",
                                        label = "重新发起配对",
                                        enabled = state.canStart,
                                        onClick = startOnClick,
                                        modifier = Modifier.weight(2f),
                                        primary = true
                                    )
                                }
                            }

                            ColorPairingStage.SUCCESS -> {
                                StageIcon(
                                    icon = Icons.Filled.CheckCircle,
                                    tint = PairingSuccess,
                                    background = PairingSuccessSoft,
                                    size = 56
                                )
                                Text(
                                    text = "配对成功",
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = PairingSuccess
                                )
                                state.outcome?.let { outcome ->
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(PairingSurface)
                                            .border(1.dp, Color(0xFFE8EEF6), RoundedCornerShape(12.dp))
                                            .padding(horizontal = 18.dp, vertical = 10.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        InfoRow("设备序列号", outcome.serial.ifBlank { "未提供" })
                                        InfoRow("软件序列号", outcome.softwareSn.ifBlank { "未提供" })
                                        InfoRow("主机地址", "${outcome.host}:${outcome.port}")
                                        InfoRow("App Key", outcome.appKeyId)
                                        if (outcome.replaced > 0) {
                                            InfoRow("解除旧绑定", "${outcome.replaced} 台")
                                        }
                                    }
                                }
                                Text(
                                    text = state.message,
                                    fontSize = 12.sp,
                                    color = PairingSubText,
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
}
