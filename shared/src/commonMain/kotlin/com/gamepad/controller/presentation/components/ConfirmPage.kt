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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gamepad.controller.domain.model.ConfirmDisconnectDecision
import com.gamepad.controller.domain.model.ConfirmDisconnectPolicy
import com.gamepad.controller.domain.model.ConfirmFlowState
import com.gamepad.controller.domain.model.ConfirmPageMode
import com.gamepad.controller.domain.model.ConfirmUiModel
import com.gamepad.controller.domain.model.ConfirmUiModelFactory
import com.gamepad.controller.domain.model.DeviceSummary
import com.gamepad.controller.domain.model.DeviceSummaryFactory
import com.gamepad.controller.domain.model.RobotBodyStatusUi
import com.gamepad.controller.domain.model.TerminalType
import com.gamepad.controller.presentation.components.rp.RpFlowScaffold
import com.gamepad.controller.presentation.components.rp.RpNoticeCard
import com.gamepad.controller.presentation.components.rp.RpPrimaryButton
import com.gamepad.controller.presentation.components.rp.RpSecondaryButton
import com.gamepad.controller.presentation.components.rp.RpStageNote
import com.gamepad.controller.presentation.theme.RpColors
import com.gamepad.controller.presentation.theme.RpLayoutMetrics
import com.gamepad.controller.presentation.ui.UiTestAction

private data class ConfirmModalState(
    val title: String,
    val message: String,
    val primaryLabel: String,
    val primaryDanger: Boolean,
    val confirmDisconnect: Boolean,
    val secondaryLabel: String?
)

/**
 * T-03 首次确认 / T-03x 校验异常 / T-03s 当前设备（控制中）/ T-23 控制已结束
 * 共用确认页。所有状态、按钮显隐、重试资格与断开拦截都来自纯模型
 * [ConfirmFlowState] / [ConfirmUiModelFactory] / [ConfirmDisconnectPolicy]。
 */
@Composable
fun ConfirmRoute(
    confirmState: ConfirmFlowState,
    bodyStatus: RobotBodyStatusUi,
    device: DeviceSummary,
    stopBusy: Boolean,
    metrics: RpLayoutMetrics,
    stage: @Composable (metrics: RpLayoutMetrics, modifier: Modifier) -> Unit,
    onOpenDeviceDetail: () -> Unit,
    onBack: () -> Unit,
    onPrimary: () -> Unit,
    onRetry: () -> Unit,
    onDisconnect: () -> Unit,
    onEstop: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ui = remember(confirmState, bodyStatus) {
        ConfirmUiModelFactory.derive(confirmState, bodyStatus)
    }
    var modal by remember { mutableStateOf<ConfirmModalState?>(null) }

    Box(modifier = modifier.fillMaxSize()) {
        RpFlowScaffold(
            title = ui.title,
            subtitle = ui.subtitle,
            metrics = metrics,
            onBack = onBack,
            showBackKeycap = true,
            backTestId = "confirm.back",
            leftWidthFraction = if (metrics.terminal == TerminalType.HANDHELD) 0.47f else 0.38f,
            background = {
                stage(metrics, Modifier.fillMaxSize())
            },
            rightContent = { rightModifier ->
                Box(modifier = rightModifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.TopStart)
                            .padding(top = (metrics.baseSp * 0.25f).dp),
                        horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.6f).dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        val noteShape = RoundedCornerShape(metrics.cornerRadiusDp.dp)
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(noteShape)
                                .background(RpColors.Canvas.copy(alpha = 0.72f))
                                .padding((metrics.smallSp * 0.55f).dp)
                        ) {
                            RpStageNote(
                                label = "当前状态",
                                value = ui.currentStateLabel,
                                metrics = metrics,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(noteShape)
                                .background(RpColors.Canvas.copy(alpha = 0.72f))
                                .padding((metrics.smallSp * 0.55f).dp)
                        ) {
                            RpStageNote(
                                label = "最大移动速度",
                                value = ui.speedLabel,
                                metrics = metrics,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                    if (ui.showStop) {
                        ConfirmStopButton(
                            busy = stopBusy,
                            metrics = metrics,
                            onClick = onEstop,
                            modifier = Modifier.align(Alignment.BottomEnd)
                        )
                    }
                }
            },
            footer = {
                ConfirmFooter(
                    ui = ui,
                    metrics = metrics,
                    onPrimary = onPrimary,
                    onRetry = onRetry,
                    onDisconnect = {
                        val decision = ConfirmDisconnectPolicy.decide(confirmState, bodyStatus.state)
                        modal = ConfirmModalState(
                            title = ConfirmDisconnectPolicy.title(decision),
                            message = ConfirmDisconnectPolicy.message(confirmState, decision, bodyStatus),
                            primaryLabel = if (decision == ConfirmDisconnectDecision.ALLOW_CONFIRM) {
                                "确认断开"
                            } else {
                                "我知道了"
                            },
                            primaryDanger = decision == ConfirmDisconnectDecision.ALLOW_CONFIRM,
                            confirmDisconnect = decision == ConfirmDisconnectDecision.ALLOW_CONFIRM,
                            secondaryLabel = when {
                                decision == ConfirmDisconnectDecision.ALLOW_CONFIRM -> "取消"
                                ui.backToControl -> "返回控制"
                                else -> null
                            }
                        )
                    }
                )
            }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.48f).dp)
            ) {
                if (ui.showError) {
                    ConfirmErrorNotice(
                        title = ui.errorTitle.orEmpty(),
                        description = ui.errorDescription.orEmpty(),
                        metrics = metrics
                    )
                }
                if (!ui.speedNote.isNullOrBlank()) {
                    RpNoticeCard(
                        icon = Icons.Filled.Info,
                        text = ui.speedNote.orEmpty(),
                        metrics = metrics
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.5f).dp)
                ) {
                    Text(
                        text = when {
                            device.name != DeviceSummaryFactory.UNREPORTED -> device.name
                            device.model != DeviceSummaryFactory.UNREPORTED -> device.model
                            else -> "机器人"
                        },
                        color = RpColors.TextPrimary,
                        fontSize = (metrics.baseSp + 3f * metrics.scale).sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    DeviceDetailButton(
                        metrics = metrics,
                        onClick = onOpenDeviceDetail
                    )
                }
                ConfirmInfoRows(device = device, metrics = metrics)
            }
        }

        modal?.let { current ->
            ConfirmModalOverlay(
                modal = current,
                metrics = metrics,
                onPrimary = {
                    modal = null
                    if (current.confirmDisconnect) {
                        onDisconnect()
                    }
                },
                onSecondary = {
                    modal = null
                    if (!current.confirmDisconnect && ui.backToControl) {
                        onPrimary()
                    }
                }
            )
        }
    }
}

@Composable
private fun ConfirmFooter(
    ui: ConfirmUiModel,
    metrics: RpLayoutMetrics,
    onPrimary: () -> Unit,
    onRetry: () -> Unit,
    onDisconnect: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.5f).dp)) {
        UiTestAction(
            id = "confirm.primary",
            enabled = ui.primaryEnabled,
            text = ui.primaryLabel,
            onAction = onPrimary
        )
        RpPrimaryButton(
            text = ui.primaryLabel,
            onClick = onPrimary,
            metrics = metrics,
            modifier = Modifier.fillMaxWidth(),
            enabled = ui.primaryEnabled,
            leadingIcon = when (ui.mode) {
                ConfirmPageMode.FIRST_CONFIRM,
                ConfirmPageMode.CURRENT_DEVICE,
                ConfirmPageMode.SESSION_ENDED -> Icons.Filled.SportsEsports
                ConfirmPageMode.VALIDATION_ERROR -> null
            },
            heightDp = metrics.buttonHeightDp * 1.12f
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.5f).dp)
        ) {
            if (ui.showRetry) {
                UiTestAction(
                    id = "confirm.retry",
                    enabled = ui.retryEnabled && !ui.retrying,
                    text = "重试",
                    onAction = onRetry
                )
                RpSecondaryButton(
                    text = "重试",
                    onClick = onRetry,
                    metrics = metrics,
                    modifier = Modifier.weight(1f),
                    enabled = ui.retryEnabled,
                    loading = ui.retrying,
                    leadingIcon = if (ui.retrying) null else Icons.Filled.Refresh,
                    heightDp = metrics.buttonHeightDp
                )
            }
            UiTestAction(
                id = "confirm.disconnect",
                enabled = ui.showDisconnect,
                text = "断开连接",
                onAction = onDisconnect
            )
            RpSecondaryButton(
                text = "断开连接",
                onClick = onDisconnect,
                metrics = metrics,
                modifier = Modifier.weight(if (ui.showRetry) 1.25f else 1f),
                enabled = ui.showDisconnect,
                heightDp = metrics.buttonHeightDp
            )
        }
    }
}

@Composable
private fun ConfirmErrorNotice(
    title: String,
    description: String,
    metrics: RpLayoutMetrics
) {
    val shape = RoundedCornerShape(metrics.cornerRadiusDp.dp)
    Row(
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.75f).dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(RpColors.DangerSoft)
            .border(1.dp, RpColors.Danger.copy(alpha = 0.4f), shape)
            .padding((metrics.contentPaddingDp * 0.85f).dp)
    ) {
        Icon(
            imageVector = Icons.Filled.Warning,
            contentDescription = null,
            tint = RpColors.DangerFg,
            modifier = Modifier.size((metrics.iconSizeDp * 1.1f).dp)
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = title,
                color = RpColors.DangerFg,
                fontSize = (metrics.baseSp + 0.5f * metrics.scale).sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = description,
                color = RpColors.DangerFg.copy(alpha = 0.9f),
                fontSize = (metrics.smallSp + 0.5f * metrics.scale).sp,
                lineHeight = ((metrics.smallSp + 0.5f) * 1.45f).sp
            )
        }
    }
}

@Composable
private fun DeviceDetailButton(
    metrics: RpLayoutMetrics,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape((metrics.cornerRadiusDp * 0.7f).dp)
    UiTestAction(
        id = "confirm.device_detail",
        text = "设备详情",
        onAction = onClick
    )
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.35f).dp),
        modifier = Modifier
            .heightIn(min = (metrics.buttonHeightDp * 0.85f).dp)
            .clip(shape)
            .border(1.dp, RpColors.Edge, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = (metrics.smallSp * 0.65f).dp)
    ) {
        Icon(
            imageVector = Icons.Filled.Info,
            contentDescription = null,
            tint = RpColors.TextSoft,
            modifier = Modifier.size((metrics.iconSizeDp * 0.85f).dp)
        )
        Text(
            text = "设备详情",
            color = RpColors.TextSoft,
            fontSize = metrics.smallSp.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1
        )
    }
}

@Composable
private fun ConfirmInfoRows(
    device: DeviceSummary,
    metrics: RpLayoutMetrics
) {
    val shape = RoundedCornerShape(metrics.cornerRadiusDp.dp)
    val unreported = DeviceSummaryFactory.UNREPORTED
    val rows = listOf(
        "型号" to device.model,
        "设备标识" to device.identifier,
        "固件版本" to (device.firmwareVersion ?: unreported),
        "连接方式" to device.linkLabel
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(RpColors.Surface)
            .border(1.dp, RpColors.Line, shape)
    ) {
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
                    .padding(
                        horizontal = (metrics.contentPaddingDp * 1.05f).dp,
                        vertical = (metrics.smallSp * 0.48f).dp
                    ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.6f).dp)
            ) {
                Text(
                    text = label,
                    color = RpColors.TextSecondary,
                    fontSize = metrics.smallSp.sp,
                    modifier = Modifier.weight(0.36f)
                )
                Text(
                    text = value,
                    color = if (value == unreported) RpColors.TextMuted else RpColors.TextPrimary,
                    fontSize = metrics.baseSp.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.End,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(0.64f)
                )
            }
        }
    }
}

@Composable
private fun ConfirmStopButton(
    busy: Boolean,
    metrics: RpLayoutMetrics,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(metrics.cornerRadiusDp.dp)
    UiTestAction(
        id = "confirm.stop",
        enabled = !busy,
        text = if (busy) "停止请求中…" else "停止运动",
        onAction = onClick
    )
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        modifier = modifier
            .height((metrics.buttonHeightDp * 1.2f).dp)
            .widthIn(min = (metrics.baseSp * 9.5f).dp)
            .clip(shape)
            .background(RpColors.Danger)
            .clickable(enabled = !busy, onClick = onClick)
            .alpha(if (busy) 0.7f else 1f)
            .padding(horizontal = (metrics.contentPaddingDp * 1.2f).dp)
    ) {
        Box(
            modifier = Modifier
                .size((metrics.baseSp * 0.62f).dp)
                .clip(RoundedCornerShape(2.dp))
                .background(Color.White)
        )
        Spacer(Modifier.width((metrics.baseSp * 0.45f).dp))
        Text(
            text = if (busy) "停止请求中…" else "停止运动",
            color = Color.White,
            fontSize = (metrics.baseSp + 1.5f).sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}

@Composable
private fun ConfirmModalOverlay(
    modal: ConfirmModalState,
    metrics: RpLayoutMetrics,
    onPrimary: () -> Unit,
    onSecondary: () -> Unit
) {
    val shape = RoundedCornerShape((metrics.cornerRadiusDp * 1.4f).dp)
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
        Column(
            modifier = Modifier
                .padding(horizontal = (metrics.contentPaddingDp * 2.2f).dp)
                .widthIn(max = (metrics.baseSp * 28f).dp)
                .fillMaxWidth()
                .clip(shape)
                .background(RpColors.Surface)
                .border(1.dp, RpColors.Edge, shape)
                .padding(
                    horizontal = (metrics.contentPaddingDp * 1.5f).dp,
                    vertical = (metrics.contentPaddingDp * 1.25f).dp
                ),
            verticalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.65f).dp)
        ) {
            Text(
                text = modal.title,
                color = RpColors.TextPrimary,
                fontSize = (metrics.titleSp + 1f * metrics.scale).sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = modal.message,
                color = RpColors.TextSoft,
                fontSize = (metrics.smallSp + 1.5f * metrics.scale).sp,
                lineHeight = ((metrics.smallSp + 1.5f) * 1.5f).sp
            )
            Spacer(Modifier.height((metrics.smallSp * 0.15f).dp))
            val secondary = modal.secondaryLabel
            if (secondary != null) {
                UiTestAction(
                    id = "confirm.modal.secondary",
                    text = secondary,
                    onAction = onSecondary
                )
                UiTestAction(
                    id = "confirm.modal.primary",
                    text = modal.primaryLabel,
                    onAction = onPrimary
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.55f).dp)
                ) {
                    RpSecondaryButton(
                        text = secondary,
                        onClick = onSecondary,
                        metrics = metrics,
                        modifier = Modifier.weight(1f),
                        heightDp = metrics.buttonHeightDp * 0.95f
                    )
                    ConfirmModalPrimaryButton(
                        text = modal.primaryLabel,
                        danger = modal.primaryDanger,
                        onClick = onPrimary,
                        metrics = metrics,
                        modifier = Modifier.weight(1.15f)
                    )
                }
            } else {
                UiTestAction(
                    id = "confirm.modal.primary",
                    text = modal.primaryLabel,
                    onAction = onPrimary
                )
                ConfirmModalPrimaryButton(
                    text = modal.primaryLabel,
                    danger = modal.primaryDanger,
                    onClick = onPrimary,
                    metrics = metrics,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun ConfirmModalPrimaryButton(
    text: String,
    danger: Boolean,
    onClick: () -> Unit,
    metrics: RpLayoutMetrics,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(metrics.cornerRadiusDp.dp)
    Box(
        modifier = modifier
            .height((metrics.buttonHeightDp * 0.95f).dp)
            .clip(shape)
            .background(if (danger) RpColors.Danger else RpColors.Brand)
            .clickable(onClick = onClick)
            .padding(horizontal = (metrics.contentPaddingDp * 1.2f).dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = Color.White,
            fontSize = (metrics.baseSp + 1f).sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
