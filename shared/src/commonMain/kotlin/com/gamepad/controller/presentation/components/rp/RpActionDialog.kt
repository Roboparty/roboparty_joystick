// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.components.rp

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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.gamepad.controller.presentation.theme.RpColors
import com.gamepad.controller.presentation.theme.RpLayoutMetrics

/** 深色动作确认/拦截弹窗（历史设备切换、断开、信任删除等共用）。 */
@Composable
fun RpActionDialog(
    title: String,
    message: String,
    primaryLabel: String,
    onPrimary: () -> Unit,
    metrics: RpLayoutMetrics,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    secondaryLabel: String? = null,
    onSecondary: (() -> Unit)? = null,
    primaryDanger: Boolean = false,
    focusedAction: RpDialogAction? = null
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        val shape = RoundedCornerShape((metrics.cornerRadiusDp * 1.4f).dp)
        Box(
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
            Column(
                modifier = Modifier
                    .padding(horizontal = (metrics.contentPaddingDp * 2.2f).dp)
                    .widthIn(max = (metrics.baseSp * 30f).dp)
                    .fillMaxWidth()
                    .heightIn(max = (metrics.baseSp * 34f).dp)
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
                    text = title,
                    color = RpColors.TextPrimary,
                    fontSize = (metrics.titleSp + 1f * metrics.scale).sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = message,
                    color = RpColors.TextSoft,
                    fontSize = (metrics.smallSp + 1.5f * metrics.scale).sp,
                    lineHeight = 1.45.em,
                    modifier = Modifier.verticalScroll(rememberScrollState())
                )
                Spacer(Modifier.height((metrics.smallSp * 0.15f).dp))
                if (secondaryLabel != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.55f).dp)
                    ) {
                        val secondaryFocused = focusedAction == RpDialogAction.SECONDARY
                        RpSecondaryButton(
                            text = secondaryLabel,
                            onClick = onSecondary ?: onDismiss,
                            metrics = metrics,
                            modifier = Modifier.weight(1f),
                            keycap = if (metrics.hasGamepad && secondaryFocused) "B" else null,
                            keycapHighlighted = secondaryFocused,
                            focused = secondaryFocused,
                            heightDp = metrics.buttonHeightDp * 0.95f
                        )
                        RpDialogPrimaryButton(
                            text = primaryLabel,
                            danger = primaryDanger,
                            onClick = onPrimary,
                            metrics = metrics,
                            keycap = if (metrics.hasGamepad && focusedAction == RpDialogAction.PRIMARY) "A" else null,
                            focused = focusedAction == RpDialogAction.PRIMARY,
                            modifier = Modifier.weight(1.15f)
                        )
                    }
                } else {
                    RpDialogPrimaryButton(
                        text = primaryLabel,
                        danger = primaryDanger,
                        onClick = onPrimary,
                        metrics = metrics,
                        keycap = if (metrics.hasGamepad && (focusedAction == null || focusedAction == RpDialogAction.PRIMARY)) "A" else null,
                        focused = focusedAction == null || focusedAction == RpDialogAction.PRIMARY,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

@Composable
private fun RpDialogPrimaryButton(
    text: String,
    danger: Boolean,
    onClick: () -> Unit,
    metrics: RpLayoutMetrics,
    keycap: String? = null,
    focused: Boolean = false,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(metrics.cornerRadiusDp.dp)
    Box(
        modifier = modifier
            .height((metrics.buttonHeightDp * 0.95f).dp)
            .clip(shape)
            .background(if (danger) RpColors.Danger else RpColors.Brand)
            .then(if (focused) Modifier.background(RpFocusBg, shape) else Modifier)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy((metrics.baseSp * 0.35f).dp)
        ) {
            if (keycap != null) {
                RpKeycap(label = keycap, sizeDp = metrics.keycapSizeDp * 0.9f, highlighted = focused)
            }
            Text(
                text = text,
                color = Color.White,
                fontSize = (metrics.baseSp + 1f).sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}
