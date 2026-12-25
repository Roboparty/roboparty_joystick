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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gamepad.controller.data.auth.PairTiming
import com.gamepad.controller.data.auth.PairingColors
import com.gamepad.controller.data.auth.PairingUseCase
import com.gamepad.controller.data.auth.PairingCountdowns
import com.gamepad.controller.data.auth.colorFlashStatus
import com.gamepad.controller.domain.model.PairingMethod
import com.gamepad.controller.domain.model.PairingOccupiedInfo
import com.gamepad.controller.domain.model.PairingPageMode
import com.gamepad.controller.domain.model.PairingTarget
import com.gamepad.controller.domain.model.TerminalType
import com.gamepad.controller.presentation.components.rp.RpBanner
import com.gamepad.controller.presentation.components.rp.RpBannerLevel
import com.gamepad.controller.presentation.components.rp.RpCountdownRing
import com.gamepad.controller.presentation.components.rp.RpFlowScaffold
import com.gamepad.controller.presentation.components.rp.RpPrimaryButton
import com.gamepad.controller.presentation.components.rp.RpSecondaryButton
import com.gamepad.controller.presentation.components.rp.RpStageNote
import com.gamepad.controller.presentation.components.rp.RpTextField
import com.gamepad.controller.presentation.pairing.PairingModalAction
import com.gamepad.controller.presentation.pairing.PairingPageController
import com.gamepad.controller.presentation.pairing.PairingModalFactory
import com.gamepad.controller.presentation.pairing.PairingModalUi
import com.gamepad.controller.presentation.pairing.PairingPageState
import com.gamepad.controller.presentation.pairing.cleanPairingMessage
import com.gamepad.controller.presentation.components.settings.CodePairingStage
import com.gamepad.controller.presentation.components.settings.ColorPairingStage
import com.gamepad.controller.presentation.theme.RpColors
import com.gamepad.controller.presentation.theme.RpLayoutMetrics
import com.gamepad.controller.presentation.ui.UiTestAction
import kotlinx.coroutines.delay

/** 用于输入框/提示文案的配对目标展示名。 */
private fun PairingTarget?.label(): String =
    this?.displayName?.takeIf { it.isNotBlank() } ?: "机器人"

private fun pairColor(color: String): Color = when (color) {
    PairingColors.RED -> RpColors.PairRed
    PairingColors.YELLOW -> RpColors.PairYellow
    PairingColors.BLUE -> RpColors.PairBlue
    PairingColors.GREEN -> RpColors.PairGreen
    else -> RpColors.TextMuted
}

private fun formatTimingValue(value: Double): String {
    if (value == value.toLong().toDouble()) return value.toLong().toString()
    val tenths = kotlin.math.round(value * 10.0).toLong()
    return "${tenths / 10}.${(tenths % 10 + 10) % 10}"
}

/**
 * T-03c 灯色/6 位码配对页 + T-04 占用页入口。
 *
 * 复用 [com.gamepad.controller.presentation.components.settings.ColorPairingFlow] /
 * [com.gamepad.controller.presentation.components.settings.CodePairingFlow] 与共享
 * RpFlowScaffold；页面只渲染 ViewModel 暴露的 [PairingPageState]。
 */
@Composable
fun PairingFlowPage(
    page: PairingPageState,
    controller: PairingPageController,
    metrics: RpLayoutMetrics,
    background: @Composable () -> Unit = {},
    modifier: Modifier = Modifier
) {
    when (page.mode) {
        PairingPageMode.IDLE -> Unit
        PairingPageMode.CHECKING -> PairingCheckingPage(
            page = page,
            metrics = metrics,
            background = background,
            onBack = controller::returnToList,
            modifier = modifier
        )
        PairingPageMode.OCCUPIED -> OccupiedPage(
            occupied = page.occupied,
            metrics = metrics,
            background = background,
            onBack = controller::returnToList,
            modifier = modifier
        )
        PairingPageMode.COLOR -> ColorPairingPage(
            page = page,
            controller = controller,
            metrics = metrics,
            background = background,
            modifier = modifier
        )
        PairingPageMode.CODE -> CodePairingPage(
            page = page,
            controller = controller,
            metrics = metrics,
            background = background,
            modifier = modifier
        )
    }
}

@Composable
private fun PairingTimerEffect(page: PairingPageState, controller: PairingPageController) {
    val deadline = page.activeDeadlineMs
    val busy = page.activeBusy
    LaunchedEffect(deadline, busy, page.mode) {
        if (page.target?.virtual == true) return@LaunchedEffect
        if (deadline == null || busy) return@LaunchedEffect
        val remaining = deadline - controller.nowMs()
        if (remaining > 0) delay(remaining + 30L)
        controller.onTimeoutCheck()
    }
}

@Composable
private fun rememberPairingNow(
    page: PairingPageState,
    controller: PairingPageController
): Long {
    var nowMs by remember { mutableStateOf(controller.nowMs()) }
    LaunchedEffect(
        page.mode,
        page.activeDeadlineMs,
        page.color.flashStartedAtMs,
        page.code.stage
    ) {
        while (true) {
            nowMs = controller.nowMs()
            delay(100L)
        }
    }
    return nowMs
}

@Composable
private fun PairingHeaderRing(
    page: PairingPageState,
    nowMs: Long,
    metrics: RpLayoutMetrics
): (@Composable () -> Unit)? {
    if (page.target?.virtual == true) return null
    val deadline = page.activeDeadlineMs ?: return null
    val ttl = page.activeSessionTtl ?: return null
    val countdown = PairingCountdowns.from(deadline, ttl * 1000L, nowMs) ?: return null
    return {
        RpCountdownRing(
            remainingSeconds = countdown.remainingSeconds,
            totalSeconds = countdown.totalSeconds,
            metrics = metrics
        )
    }
}

@Composable
private fun PairingCheckingPage(
    page: PairingPageState,
    metrics: RpLayoutMetrics,
    background: @Composable () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    RpFlowScaffold(
        title = "设备配对",
        subtitle = "正在检查设备配对状态",
        metrics = metrics,
        onBack = onBack,
        backTestId = "pairing.back",
        background = background,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size((metrics.iconSizeDp * 1.6f).dp),
                color = RpColors.BrandText,
                strokeWidth = 2.5.dp
            )
            Spacer(Modifier.height((metrics.smallSp * 0.8f).dp))
            Text(
                text = "正在连接机器人并检查配对状态…",
                color = RpColors.TextPrimary,
                fontSize = metrics.baseSp.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center
            )
            if (page.target != null) {
                Spacer(Modifier.height((metrics.smallSp * 0.3f).dp))
                Text(
                    text = "目标设备：${page.target.label()}",
                    color = RpColors.TextSecondary,
                    fontSize = metrics.smallSp.sp,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@Composable
private fun ColorPairingPage(
    page: PairingPageState,
    controller: PairingPageController,
    metrics: RpLayoutMetrics,
    background: @Composable () -> Unit,
    modifier: Modifier = Modifier
) {
    val state = page.color
    val target = page.target
    val nowMs = rememberPairingNow(page, controller)
    PairingTimerEffect(page, controller)
    val headerRing = PairingHeaderRing(page, nowMs, metrics)
    val timing = state.flashTiming
    val flashStatus = colorFlashStatus(timing, state.flashStartedAtMs, nowMs, state.message)
    val showModal = state.stage == ColorPairingStage.ERROR ||
        state.errorCode == "PAIR_COLOR_INVALID"
    val errorModal = if (showModal) {
        PairingModalFactory.errorModal(
            method = PairingMethod.COLOR,
            errorCode = state.errorCode,
            message = state.error ?: state.message,
            colorSupported = page.colorSupported,
            remainingSeconds = state.remainingSeconds
        )
    } else {
        null
    }
    val successModal = if (state.stage == ColorPairingStage.SUCCESS) {
        PairingModalFactory.successModal(PairingMethod.COLOR, state.message)
    } else {
        null
    }

    Box(modifier = modifier.fillMaxSize()) {
        RpFlowScaffold(
            title = "设备配对",
            subtitle = "目标设备：${target.label()}",
            metrics = metrics,
            onBack = controller::returnToList,
            showBackKeycap = true,
            backEnabled = !state.busy,
            backTestId = "pairing.back",
            leftWidthFraction = if (metrics.terminal == TerminalType.HANDHELD) 0.48f else 0.38f,
            background = background,
            headerTrailing = headerRing,
            rightContent = { rightModifier ->
                Box(rightModifier.fillMaxSize()) {
                    UiTestAction(
                        id = "pairing.color.replay",
                        enabled = state.canReplay,
                        text = if (state.stage == ColorPairingStage.REPLAYING) {
                            "正在请求闪灯…"
                        } else {
                            "重新闪灯"
                        },
                        onAction = controller::onReflash
                    )
                    RpSecondaryButton(
                        text = if (state.stage == ColorPairingStage.REPLAYING) "正在请求闪灯…" else "重新闪灯",
                        onClick = controller::onReflash,
                        metrics = metrics,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = (metrics.baseSp * 1f).dp),
                        enabled = state.canReplay,
                        loading = state.stage == ColorPairingStage.REPLAYING,
                        leadingIcon = Icons.Filled.Refresh,
                        heightDp = metrics.buttonHeightDp * 0.95f
                    )
                }
            },
            footer = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.6f).dp)
                ) {
                    UiTestAction(
                        id = "pairing.color.cancel",
                        enabled = !state.busy,
                        text = "取消",
                        onAction = controller::returnToList
                    )
                    UiTestAction(
                        id = "pairing.color.submit",
                        enabled = state.canSubmit,
                        text = "确认配对",
                        onAction = controller::onSubmit
                    )
                    RpSecondaryButton(
                        text = "取消",
                        onClick = controller::returnToList,
                        metrics = metrics,
                        modifier = Modifier.weight(1f),
                        enabled = !state.busy,
                        keycap = if (metrics.hasGamepad) "B" else null,
                        heightDp = metrics.buttonHeightDp * 1.05f
                    )
                    RpPrimaryButton(
                        text = "确认配对",
                        onClick = controller::onSubmit,
                        metrics = metrics,
                        modifier = Modifier.weight(1.35f),
                        enabled = state.canSubmit,
                        loading = state.stage == ColorPairingStage.SUBMITTING,
                        heightDp = metrics.buttonHeightDp * 1.05f
                    )
                }
            }
        ) {
            if (state.stage == ColorPairingStage.STARTING && state.session == null) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size((metrics.iconSizeDp * 1.6f).dp),
                        color = RpColors.BrandText,
                        strokeWidth = 2.5.dp
                    )
                    Spacer(Modifier.height((metrics.smallSp * 0.8f).dp))
                    Text(
                        text = state.message.ifBlank { "正在发起灯色配对…" },
                        color = RpColors.TextPrimary,
                        fontSize = metrics.baseSp.sp,
                        textAlign = TextAlign.Center
                    )
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.55f).dp)
                ) {
                    Text(
                        text = if (target?.virtual == true) "请按开发者页显示的灯色序列选择颜色"
                        else "请按机器人胸前的闪灯顺序选择颜色",
                        color = RpColors.TextPrimary,
                        fontSize = (metrics.baseSp + 3f * metrics.scale).sp,
                        fontWeight = FontWeight.SemiBold,
                        lineHeight = ((metrics.baseSp + 3f) * 1.25f).sp
                    )
                    Text(
                        text = if (target?.virtual == true) "虚拟机器人配对提示只在 设置 → 开发者 页显示"
                        else "请查看胸前配对指示灯，勿与电量或告警灯混淆",
                        color = RpColors.TextSecondary,
                        fontSize = (metrics.smallSp + 1f * metrics.scale).sp,
                        lineHeight = ((metrics.smallSp + 1f) * 1.35f).sp
                    )
                    if (!page.notice.isNullOrBlank()) {
                        RpBanner(
                            text = page.notice,
                            level = RpBannerLevel.WARN,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.45f).dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(metrics.cornerRadiusDp.dp))
                            .background(RpColors.BrandDeep.copy(alpha = 0.45f))
                            .padding(horizontal = (metrics.smallSp * 0.75f).dp, vertical = (metrics.smallSp * 0.45f).dp)
                    ) {
                        Text(
                            text = flashStatus,
                            color = RpColors.BrandText,
                            fontSize = metrics.smallSp.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    val inlineError = cleanPairingMessage(state.error)
                    if (state.errorCode != "PAIR_COLOR_INVALID" && !inlineError.isNullOrBlank()) {
                        Text(
                            text = inlineError,
                            color = RpColors.DangerText,
                            fontSize = metrics.smallSp.sp,
                            lineHeight = (metrics.smallSp * 1.35f).sp
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "已选颜色顺序",
                            color = RpColors.TextSecondary,
                            fontSize = (metrics.smallSp + 1.5f * metrics.scale).sp,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = "${state.selectedColors.size} / ${PairingColors.ROUNDS}",
                            color = if (state.selectedColors.isEmpty()) RpColors.TextSecondary else RpColors.BrandText,
                            fontSize = (metrics.smallSp + 1.5f * metrics.scale).sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.45f).dp)
                    ) {
                        for (index in 0 until PairingColors.ROUNDS) {
                            ColorSlot(
                                index = index,
                                color = state.selectedColors.getOrNull(index),
                                metrics = metrics,
                                modifier = Modifier
                                    .weight(1f)
                                    .height((metrics.buttonHeightDp * 1.28f).dp)
                            )
                        }
                    }
                    Column(
                        verticalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.45f).dp)
                    ) {
                        val rows = listOf(
                            listOf(PairingColors.RED, PairingColors.BLUE),
                            listOf(PairingColors.GREEN, PairingColors.YELLOW)
                        )
                        for (rowColors in rows) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.45f).dp)
                            ) {
                                for (color in rowColors) {
                                    PairingColorKey(
                                        testId = "pairing.color.$color",
                                        color = color,
                                        metrics = metrics,
                                        enabled = state.canAddColor,
                                        onClick = { controller.onColorClick(color) },
                                        modifier = Modifier
                                            .weight(1f)
                                            .height((metrics.buttonHeightDp * 1.32f).dp)
                                    )
                                }
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.45f).dp)
                    ) {
                        UiTestAction(
                            id = "pairing.color.undo",
                            enabled = state.canUndo,
                            text = "删除",
                            onAction = controller::onUndo
                        )
                        UiTestAction(
                            id = "pairing.color.clear",
                            enabled = state.canClear,
                            text = "清空",
                            onAction = controller::onClear
                        )
                        RpSecondaryButton(
                            text = "删除",
                            onClick = controller::onUndo,
                            metrics = metrics,
                            modifier = Modifier.weight(1f),
                            enabled = state.canUndo,
                            leadingIcon = Icons.Filled.Delete,
                            heightDp = metrics.buttonHeightDp * 0.88f
                        )
                        RpSecondaryButton(
                            text = "清空",
                            onClick = controller::onClear,
                            metrics = metrics,
                            modifier = Modifier.weight(1f),
                            enabled = state.canClear,
                            heightDp = metrics.buttonHeightDp * 0.88f
                        )
                    }
                    UiTestAction(
                        id = "pairing.color.switch_code",
                        enabled = !state.busy,
                        text = "使用 6 位配对码",
                        onAction = { controller.onSwitchMethod(PairingMethod.CODE) }
                    )
                    RpSecondaryButton(
                        text = "使用 6 位配对码",
                        onClick = { controller.onSwitchMethod(PairingMethod.CODE) },
                        metrics = metrics,
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !state.busy,
                        heightDp = metrics.buttonHeightDp * 0.85f
                    )
                }
            }
        }
        (errorModal ?: successModal)?.let { modal ->
            PairingModalOverlay(
                modal = modal,
                outcome = page.activeSuccessOutcome,
                metrics = metrics,
                onAction = controller::onModalAction
            )
        }
    }
}

@Composable
private fun CodePairingPage(
    page: PairingPageState,
    controller: PairingPageController,
    metrics: RpLayoutMetrics,
    background: @Composable () -> Unit,
    modifier: Modifier = Modifier
) {
    val state = page.code
    val target = page.target
    val nowMs = rememberPairingNow(page, controller)
    PairingTimerEffect(page, controller)
    val headerRing = PairingHeaderRing(page, nowMs, metrics)
    val errorModal = if (state.stage == CodePairingStage.ERROR) {
        PairingModalFactory.errorModal(
            method = PairingMethod.CODE,
            errorCode = state.errorCode,
            message = state.error ?: state.message,
            colorSupported = page.colorSupported,
            remainingSeconds = state.remainingSeconds
        )
    } else {
        null
    }
    val successModal = if (state.stage == CodePairingStage.SUCCESS) {
        PairingModalFactory.successModal(PairingMethod.CODE, state.message)
    } else {
        null
    }
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    var textValue by remember(target?.host) { mutableStateOf(TextFieldValue(state.code)) }

    LaunchedEffect(state.code) {
        if (state.code != textValue.text) {
            textValue = TextFieldValue(
                text = state.code,
                selection = TextRange(state.code.length)
            )
        }
    }
    // 与 T-03a 一致：平板进入自动聚焦；掌机由用户点击输入框，避免键盘先占满小屏。
    LaunchedEffect(target?.host, state.stage == CodePairingStage.ENTERING, state.errorCode) {
        if (metrics.terminal == TerminalType.TABLET && state.canEdit) {
            delay(120L)
            focusRequester.requestFocus()
            keyboard?.show()
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
    ) {
        RpFlowScaffold(
            title = "设备配对",
            subtitle = "目标设备：${target.label()}",
            metrics = metrics,
            onBack = controller::returnToList,
            showBackKeycap = true,
            backEnabled = !state.busy,
            backTestId = "pairing.back",
            leftWidthFraction = if (metrics.terminal == TerminalType.HANDHELD) 0.48f else 0.38f,
            background = background,
            headerTrailing = headerRing,
            rightContent = { rightModifier ->
                Box(rightModifier.fillMaxSize()) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy((metrics.baseSp * 0.9f).dp),
                        horizontalAlignment = Alignment.End,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = (metrics.baseSp * 0.3f).dp)
                            .widthIn(max = (metrics.baseSp * 12.5f).dp)
                    ) {
                        RpStageNote(
                            label = "目标设备",
                            value = target.label(),
                            metrics = metrics,
                            modifier = Modifier.fillMaxWidth()
                        )
                        RpStageNote(
                            label = "配对方式",
                            value = "6 位配对码",
                            metrics = metrics,
                            modifier = Modifier.fillMaxWidth()
                        )
                        RpStageNote(
                            label = "配对码位置",
                            value = if (target?.virtual == true) "设置 → 开发者页" else "机器人服务日志",
                            metrics = metrics,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            },
            footer = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.6f).dp)
                ) {
                    UiTestAction(
                        id = "pairing.code.cancel",
                        enabled = !state.busy,
                        text = "取消",
                        onAction = controller::returnToList
                    )
                    UiTestAction(
                        id = "pairing.code.submit",
                        enabled = state.canSubmit,
                        text = "确认配对",
                        onAction = controller::onSubmit
                    )
                    RpSecondaryButton(
                        text = "取消",
                        onClick = controller::returnToList,
                        metrics = metrics,
                        modifier = Modifier.weight(1f),
                        enabled = !state.busy,
                        keycap = if (metrics.hasGamepad) "B" else null,
                        heightDp = metrics.buttonHeightDp * 1.05f
                    )
                    RpPrimaryButton(
                        text = "确认配对",
                        onClick = controller::onSubmit,
                        metrics = metrics,
                        modifier = Modifier.weight(1.35f),
                        enabled = state.canSubmit,
                        loading = state.stage == CodePairingStage.SUBMITTING,
                        heightDp = metrics.buttonHeightDp * 1.05f
                    )
                }
            }
        ) {
            if (state.stage == CodePairingStage.STARTING && state.session == null) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size((metrics.iconSizeDp * 1.6f).dp),
                        color = RpColors.BrandText,
                        strokeWidth = 2.5.dp
                    )
                    Spacer(Modifier.height((metrics.smallSp * 0.8f).dp))
                    Text(
                        text = state.message.ifBlank { "正在发起 6 位配对码会话…" },
                        color = RpColors.TextPrimary,
                        fontSize = metrics.baseSp.sp,
                        textAlign = TextAlign.Center
                    )
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.6f).dp)
                ) {
                    Text(
                        text = if (target?.virtual == true) "请输入开发者页显示的虚拟 6 位配对码"
                        else "请输入机器人显示的 6 位配对码",
                        color = RpColors.TextPrimary,
                        fontSize = (metrics.baseSp + 3f * metrics.scale).sp,
                        fontWeight = FontWeight.SemiBold,
                        lineHeight = ((metrics.baseSp + 3f) * 1.25f).sp
                    )
                    Text(
                        text = if (target?.virtual == true) "配对提示只在 设置 → 开发者 页显示；请记下后在此填写。"
                        else "配对码打印在机器人服务日志中；连续输错 6 次将封禁 2 小时。",
                        color = RpColors.TextSecondary,
                        fontSize = (metrics.smallSp + 1f * metrics.scale).sp,
                        lineHeight = ((metrics.smallSp + 1f) * 1.35f).sp
                    )
                    if (!page.notice.isNullOrBlank()) {
                        RpBanner(
                            text = page.notice,
                            level = RpBannerLevel.WARN,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    Text(
                        text = "6 位配对码",
                        color = RpColors.TextSecondary,
                        fontSize = (metrics.smallSp + 1.5f * metrics.scale).sp,
                        fontWeight = FontWeight.Medium
                    )
                    UiTestAction(
                        id = "pairing.code.input",
                        enabled = state.canEdit,
                        text = textValue.text,
                        kind = "input",
                        onInput = { value ->
                            val filtered = value.filter { it in '0'..'9' }.take(6)
                            textValue = TextFieldValue(
                                text = filtered,
                                selection = TextRange(filtered.length)
                            )
                            controller.onCodeChanged(filtered)
                        }
                    )
                    RpTextField(
                        value = textValue,
                        onValueChange = { updated ->
                            val filtered = updated.text.filter { it in '0'..'9' }.take(6)
                            textValue = updated.copy(
                                text = filtered,
                                selection = TextRange(filtered.length)
                            )
                            controller.onCodeChanged(filtered)
                        },
                        placeholder = "请输入 6 位数字配对码",
                        metrics = metrics,
                        enabled = state.canEdit,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Number,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = {
                                keyboard?.hide()
                                controller.onSubmit()
                            }
                        ),
                        focusRequester = focusRequester
                    )
                    val inlineError = cleanPairingMessage(state.error)
                    if (!inlineError.isNullOrBlank()) {
                        Text(
                            text = inlineError,
                            color = RpColors.DangerText,
                            fontSize = (metrics.smallSp + 1.5f * metrics.scale).sp,
                            lineHeight = (metrics.smallSp * 1.45f).sp
                        )
                    }
                    if (state.remainingAttempts != null &&
                        state.stage == CodePairingStage.ENTERING &&
                        inlineError?.contains("剩余") != true
                    ) {
                        Text(
                            text = "剩余尝试次数：${state.remainingAttempts}",
                            color = RpColors.WarnFg,
                            fontSize = metrics.smallSp.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    if (page.colorSupported) {
                        UiTestAction(
                            id = "pairing.code.switch_color",
                            enabled = !state.busy,
                            text = "改用灯色配对",
                            onAction = { controller.onSwitchMethod(PairingMethod.COLOR) }
                        )
                        RpSecondaryButton(
                            text = "改用灯色配对",
                            onClick = { controller.onSwitchMethod(PairingMethod.COLOR) },
                            metrics = metrics,
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !state.busy,
                            heightDp = metrics.buttonHeightDp * 0.85f
                        )
                    }
                }
            }
        }
        (errorModal ?: successModal)?.let { modal ->
            PairingModalOverlay(
                modal = modal,
                outcome = page.activeSuccessOutcome,
                metrics = metrics,
                onAction = controller::onModalAction
            )
        }
    }
}

@Composable
private fun OccupiedPage(
    occupied: PairingOccupiedInfo?,
    metrics: RpLayoutMetrics,
    background: @Composable () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val info = occupied ?: PairingOccupiedInfo("机器人", "设备当前不可用")
    val shape = RoundedCornerShape(metrics.cornerRadiusDp.dp)
    RpFlowScaffold(
        title = "设备已被连接",
        subtitle = "同一时间仅支持一台控制终端",
        metrics = metrics,
        onBack = onBack,
        showBackKeycap = true,
        backTestId = "pairing.back",
        leftWidthFraction = if (metrics.terminal == TerminalType.HANDHELD) 0.48f else 0.38f,
        background = background,
        modifier = modifier,
        footer = {
            UiTestAction(
                id = "pairing.occupied.back",
                text = "返回设备列表",
                onAction = onBack
            )
            RpPrimaryButton(
                text = "返回设备列表",
                onClick = onBack,
                metrics = metrics,
                modifier = Modifier.fillMaxWidth(),
                keycap = if (metrics.hasGamepad) "B" else null,
                heightDp = metrics.buttonHeightDp * 1.05f
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.7f).dp)
        ) {
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.75f).dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(RpColors.WarnSoft)
                    .border(1.dp, RpColors.Warn.copy(alpha = 0.35f), shape)
                    .padding((metrics.contentPaddingDp * 1.1f).dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Warning,
                    contentDescription = null,
                    tint = RpColors.WarnFg,
                    modifier = Modifier.size((metrics.iconSizeDp * 1.1f).dp)
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "该机器人已被其他终端连接",
                        color = RpColors.WarnFg,
                        fontSize = (metrics.baseSp + 0.5f * metrics.scale).sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "目标设备：${info.targetName}",
                        color = RpColors.WarnFg.copy(alpha = 0.9f),
                        fontSize = (metrics.smallSp + 1f * metrics.scale).sp
                    )
                }
            }
            Text(
                text = info.reason,
                color = RpColors.TextSoft,
                fontSize = (metrics.baseSp + 0.5f * metrics.scale).sp,
                lineHeight = ((metrics.baseSp + 0.5f) * 1.55f).sp
            )
        }
    }
}

private fun timingSummary(timing: PairTiming): String =
    "准备${formatTimingValue(timing.prepareS)}s · 每色${formatTimingValue(timing.onS)}s · " +
        "间隔${formatTimingValue(timing.gapS)}s · ${timing.count}色"

@Composable
private fun ColorSlot(
    index: Int,
    color: String?,
    metrics: RpLayoutMetrics,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(metrics.cornerRadiusDp.dp)
    val borderColor = color?.let(::pairColor) ?: RpColors.Edge.copy(alpha = 0.75f)
    Column(
        modifier = modifier
            .clip(shape)
            .background(RpColors.Sidebar)
            .border(if (color != null) 2.dp else 1.5.dp, borderColor, shape),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        if (color != null) {
            Box(
                modifier = Modifier
                    .size((metrics.baseSp * 0.95f).dp)
                    .clip(CircleShape)
                    .background(pairColor(color))
            )
            Spacer(Modifier.height((metrics.smallSp * 0.25f).dp))
            Text(
                text = PairingColors.label(color),
                color = RpColors.TextPrimary,
                fontSize = (metrics.smallSp + 1.5f * metrics.scale).sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        } else {
            Text(
                text = (index + 1).toString(),
                color = RpColors.TextMuted,
                fontSize = (metrics.baseSp + 1f * metrics.scale).sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun PairingColorKey(
    testId: String,
    color: String,
    metrics: RpLayoutMetrics,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(metrics.cornerRadiusDp.dp)
    UiTestAction(
        id = testId,
        enabled = enabled,
        text = PairingColors.label(color),
        onAction = onClick
    )
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        modifier = modifier
            .clip(shape)
            .background(RpColors.Raise)
            .border(1.dp, RpColors.Edge.copy(alpha = 0.75f), shape)
            .clickable(enabled = enabled) { onClick() }
            .alpha(if (enabled) 1f else 0.5f)
            .padding(horizontal = (metrics.smallSp * 0.5f).dp)
    ) {
        Box(
            modifier = Modifier
                .size((metrics.baseSp * 1.15f).dp)
                .clip(CircleShape)
                .background(pairColor(color))
                .border(1.dp, Color.White.copy(alpha = 0.28f), CircleShape)
        )
        Spacer(Modifier.width((metrics.smallSp * 0.55f).dp))
        Text(
            text = PairingColors.label(color),
            color = RpColors.TextPrimary,
            fontSize = (metrics.baseSp + 2f * metrics.scale).sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

@Composable
private fun PairingModalOverlay(
    modal: PairingModalUi,
    outcome: PairingUseCase.Outcome?,
    metrics: RpLayoutMetrics,
    onAction: (PairingModalAction) -> Unit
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
                .widthIn(max = (metrics.baseSp * 32f).dp)
                .fillMaxWidth()
                .clip(shape)
                .background(RpColors.Surface)
                .border(1.dp, RpColors.Edge, shape)
                .padding(
                    horizontal = (metrics.contentPaddingDp * 1.5f).dp,
                    vertical = (metrics.contentPaddingDp * 1.3f).dp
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
            if (outcome != null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(metrics.cornerRadiusDp.dp))
                        .background(RpColors.Sidebar)
                        .padding(horizontal = (metrics.smallSp * 0.9f).dp, vertical = (metrics.smallSp * 0.6f).dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    PairingInfoRow("设备序列号", outcome.serial.ifBlank { "未提供" }, metrics)
                    PairingInfoRow("软件序列号", outcome.softwareSn.ifBlank { "未提供" }, metrics)
                    PairingInfoRow("主机地址", "${outcome.host}:${outcome.port}", metrics)
                    PairingInfoRow("App Key", outcome.appKeyId.ifBlank { "未提供" }, metrics)
                    if (outcome.replaced > 0) {
                        PairingInfoRow("解除旧绑定", "${outcome.replaced} 台", metrics)
                    }
                }
            }
            Spacer(Modifier.height((metrics.smallSp * 0.15f).dp))
            val hasPrimary = !modal.primaryLabel.isNullOrBlank() &&
                modal.primaryAction != PairingModalAction.NONE
            val hasSecondary = !modal.secondaryLabel.isNullOrBlank() &&
                modal.secondaryAction != PairingModalAction.NONE
            if (hasPrimary) {
                UiTestAction(
                    id = "pairing.modal.primary",
                    text = modal.primaryLabel.orEmpty(),
                    onAction = { onAction(modal.primaryAction) }
                )
            }
            if (hasSecondary) {
                UiTestAction(
                    id = "pairing.modal.secondary",
                    text = modal.secondaryLabel.orEmpty(),
                    onAction = { onAction(modal.secondaryAction) }
                )
            }
            if (hasPrimary && hasSecondary) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.55f).dp)
                ) {
                    RpSecondaryButton(
                        text = modal.secondaryLabel.orEmpty(),
                        onClick = { onAction(modal.secondaryAction) },
                        metrics = metrics,
                        modifier = Modifier.weight(1f),
                        heightDp = metrics.buttonHeightDp * 0.95f
                    )
                    RpPrimaryButton(
                        text = modal.primaryLabel.orEmpty(),
                        onClick = { onAction(modal.primaryAction) },
                        metrics = metrics,
                        modifier = Modifier.weight(1.15f),
                        heightDp = metrics.buttonHeightDp * 0.95f
                    )
                }
            } else if (hasPrimary) {
                RpPrimaryButton(
                    text = modal.primaryLabel.orEmpty(),
                    onClick = { onAction(modal.primaryAction) },
                    metrics = metrics,
                    modifier = Modifier.fillMaxWidth(),
                    heightDp = metrics.buttonHeightDp * 0.95f
                )
            } else if (hasSecondary) {
                RpSecondaryButton(
                    text = modal.secondaryLabel.orEmpty(),
                    onClick = { onAction(modal.secondaryAction) },
                    metrics = metrics,
                    modifier = Modifier.fillMaxWidth(),
                    heightDp = metrics.buttonHeightDp * 0.95f
                )
            }
        }
    }
}

@Composable
private fun PairingInfoRow(label: String, value: String, metrics: RpLayoutMetrics) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.5f).dp)
    ) {
        Text(
            text = label,
            color = RpColors.TextMuted,
            fontSize = metrics.smallSp.sp,
            modifier = Modifier.width((metrics.baseSp * 4.5f).dp)
        )
        Text(
            text = value,
            color = RpColors.TextPrimary,
            fontSize = metrics.smallSp.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}
