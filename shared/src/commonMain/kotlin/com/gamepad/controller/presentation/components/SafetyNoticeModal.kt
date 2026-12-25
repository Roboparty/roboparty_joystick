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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gamepad.controller.domain.model.SafetyChecklistItem
import com.gamepad.controller.domain.model.SafetyNoticeCopy
import com.gamepad.controller.domain.model.SafetyNoticeState
import com.gamepad.controller.domain.model.TerminalType
import com.gamepad.controller.presentation.components.rp.RpPrimaryButton
import com.gamepad.controller.presentation.components.rp.RpSecondaryButton
import com.gamepad.controller.presentation.components.rp.RpKeycap
import com.gamepad.controller.presentation.components.rp.RpKeycapHint
import com.gamepad.controller.presentation.components.rp.rpFocusRing
import com.gamepad.controller.presentation.theme.RpColors
import com.gamepad.controller.presentation.theme.RpLayoutMetrics
import com.gamepad.controller.presentation.ui.UiTestAction

/**
 * T-01 首次控制安全须知模态（HTML #safetyModalBackdrop）。
 *
 * 复用共享按钮/键帽/自适应度量；三项全部勾选后确认按钮才可用；取消由上层按
 * [com.gamepad.controller.domain.model.SafetyNoticePolicy] 决定是否放行并提示原因。
 */
@Composable
fun SafetyNoticeModal(
    state: SafetyNoticeState,
    metrics: RpLayoutMetrics,
    onToggle: (Int) -> Unit,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (!state.visible) return
    SafetyNoticeCopy.items.forEachIndexed { index, item ->
        UiTestAction(
            id = "safety.check.$index",
            text = item.title,
            selected = index in state.checked,
            onAction = { onToggle(index) }
        )
    }
    UiTestAction(
        id = "safety.cancel",
        text = SafetyNoticeCopy.CANCEL_LABEL,
        onAction = onCancel
    )
    UiTestAction(
        id = "safety.confirm",
        enabled = state.canConfirm,
        text = SafetyNoticeCopy.CONFIRM_LABEL,
        onAction = { if (state.canConfirm) onConfirm() }
    )
    val shape = RoundedCornerShape((metrics.cornerRadiusDp * 1.45f).dp)
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(RpColors.Scrim)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {}
            ),
        contentAlignment = Alignment.Center
    ) {
        val cardMaxHeight = (maxHeight * 0.92f).coerceAtLeast(160.dp)
        Column(
            modifier = Modifier
                .padding(
                    horizontal = (metrics.contentPaddingDp * 1.4f).dp,
                    vertical = (metrics.contentPaddingDp * 0.7f).dp
                )
                .widthIn(max = (metrics.baseSp * 44f).dp)
                .fillMaxWidth()
                .heightIn(max = cardMaxHeight)
                .clip(shape)
                .background(RpColors.Surface)
                .border(1.dp, RpColors.Edge, shape)
                .padding(
                    horizontal = (metrics.contentPaddingDp * 1.65f).dp,
                    vertical = (metrics.contentPaddingDp * 1.35f).dp
                ),
            verticalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.8f).dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy((metrics.contentPaddingDp * 0.9f).dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .size((metrics.iconSizeDp * 2.5f).dp)
                        .clip(RoundedCornerShape((metrics.cornerRadiusDp * 0.95f).dp))
                        .background(RpColors.BrandSoft)
                        .border(
                            1.dp,
                            RpColors.Brand.copy(alpha = 0.6f),
                            RoundedCornerShape((metrics.cornerRadiusDp * 0.95f).dp)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Shield,
                        contentDescription = null,
                        tint = RpColors.BrandText,
                        modifier = Modifier.size((metrics.iconSizeDp * 1.45f).dp)
                    )
                }
                Column(
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = SafetyNoticeCopy.TITLE,
                        color = RpColors.TextPrimary,
                        fontSize = (metrics.titleSp + 4f * metrics.scale).sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                    Text(
                        text = SafetyNoticeCopy.subtitle(state.robotName),
                        color = RpColors.TextSecondary,
                        fontSize = (metrics.smallSp + 2f * metrics.scale).sp,
                        lineHeight = ((metrics.smallSp + 2f) * 1.4f).sp,
                        maxLines = 2
                    )
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.55f).dp)
            ) {
                SafetyNoticeCopy.items.forEachIndexed { index, item ->
                    SafetyChecklistRow(
                        item = item,
                        checked = index in state.checked,
                        focused = state.focused == index,
                        metrics = metrics,
                        onToggle = { onToggle(index) }
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.55f).dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val cancelFocused = state.focused == SafetyNoticeCopy.items.size
                val confirmFocused = state.focused == SafetyNoticeCopy.items.size + 1
                Box(
                    modifier = Modifier
                        .weight(0.42f)
                        .rpFocusRing(
                            focused = cancelFocused,
                            showFocus = metrics.hasGamepad,
                            shape = RoundedCornerShape(metrics.cornerRadiusDp.dp)
                        )
                ) {
                    RpSecondaryButton(
                        text = SafetyNoticeCopy.CANCEL_LABEL,
                        onClick = onCancel,
                        metrics = metrics,
                        modifier = Modifier.fillMaxWidth(),
                        keycap = if (metrics.hasGamepad && cancelFocused) "B" else null,
                        keycapHighlighted = cancelFocused,
                        focused = cancelFocused,
                        heightDp = metrics.buttonHeightDp * 1.08f
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(0.58f)
                        .rpFocusRing(
                            focused = confirmFocused && state.canConfirm,
                            showFocus = metrics.hasGamepad,
                            shape = RoundedCornerShape(metrics.cornerRadiusDp.dp)
                        )
                ) {
                    RpPrimaryButton(
                        text = SafetyNoticeCopy.CONFIRM_LABEL,
                        onClick = {
                            if (state.canConfirm) onConfirm()
                        },
                        metrics = metrics,
                        modifier = Modifier.fillMaxWidth(),
                        enabled = state.canConfirm,
                        leadingIcon = Icons.Filled.Check,
                        keycap = if (metrics.hasGamepad && confirmFocused && state.canConfirm) "A" else null,
                        keycapHighlighted = confirmFocused && state.canConfirm,
                        focused = confirmFocused && state.canConfirm,
                        heightDp = metrics.buttonHeightDp * 1.08f
                    )
                }
            }
        }
    }
}

@Composable
private fun SafetyChecklistRow(
    item: SafetyChecklistItem,
    checked: Boolean,
    focused: Boolean,
    metrics: RpLayoutMetrics,
    onToggle: () -> Unit
) {
    val shape = RoundedCornerShape((metrics.cornerRadiusDp * 0.95f).dp)
    val boxSize = (metrics.baseSp * 1.55f).dp
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.8f).dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(
                when {
                    focused -> Color(0xFF38393B)
                    checked -> Color(0xFF293830)
                    else -> RpColors.Raise
                }
            )
            .toggleable(
                value = checked,
                role = Role.Checkbox,
                onValueChange = { onToggle() }
            )
            .padding(
                horizontal = (metrics.contentPaddingDp * 1.05f).dp,
                vertical = (metrics.smallSp * 0.65f).dp
            )
    ) {
        Box(
            modifier = Modifier
                .size(boxSize)
                .clip(RoundedCornerShape((metrics.cornerRadiusDp * 0.4f).dp))
                .background(if (checked) RpColors.Ok else Color.Transparent)
                .border(
                    width = 1.5.dp,
                    color = if (checked) RpColors.Ok else RpColors.Edge,
                    shape = RoundedCornerShape((metrics.cornerRadiusDp * 0.4f).dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            if (checked) {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = null,
                    tint = RpColors.Canvas,
                    modifier = Modifier.size(boxSize * 0.68f)
                )
            }
        }
        Column(
            verticalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.18f).dp),
            modifier = Modifier.weight(1f)
        ) {
            Text(
                text = item.title,
                color = RpColors.TextPrimary,
                fontSize = (metrics.baseSp + 1.5f * metrics.scale).sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = item.description,
                color = RpColors.TextSoft,
                fontSize = (metrics.smallSp + 1.5f * metrics.scale).sp,
                lineHeight = ((metrics.smallSp + 1.5f) * 1.42f).sp
            )
        }
        if (metrics.hasGamepad) {
            RpKeycapHint(label = "A", metrics = metrics, highlighted = focused)
        }
    }
}
