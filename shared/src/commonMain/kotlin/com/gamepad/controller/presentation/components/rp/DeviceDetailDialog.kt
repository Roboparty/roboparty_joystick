// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.components.rp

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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.gamepad.controller.domain.model.DeviceDetailModel
import com.gamepad.controller.presentation.theme.RpColors
import com.gamepad.controller.presentation.theme.RpLayoutMetrics
import com.gamepad.controller.presentation.ui.UiTestAction

/** 设备详情模态：只展示真实的 App/机器人/绑定信息，缺失字段不伪造。 */
@Composable
fun DeviceDetailDialog(
    model: DeviceDetailModel,
    metrics: RpLayoutMetrics,
    onClose: () -> Unit,
    focusedAction: RpDialogAction? = null
) {
    UiTestAction(id = "device_detail.close", text = "关闭", onAction = onClose)
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(RpColors.Scrim)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onClose
                ),
            contentAlignment = Alignment.Center
        ) {
            val maxCardHeight = maxHeight * 0.88f
            val shape = RoundedCornerShape((metrics.cornerRadiusDp * 1.35f).dp)
            Column(
                modifier = Modifier
                    .padding(horizontal = (metrics.contentPaddingDp * 2f).dp)
                    .widthIn(max = (metrics.baseSp * 34f).dp)
                    .fillMaxWidth()
                    .heightIn(max = maxCardHeight)
                    .clip(shape)
                    .background(RpColors.Surface)
                    .border(1.dp, RpColors.Edge, shape)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
                    .padding(
                        horizontal = (metrics.contentPaddingDp * 1.4f).dp,
                        vertical = (metrics.contentPaddingDp * 1.2f).dp
                    ),
                verticalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.55f).dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.55f).dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Info,
                        contentDescription = null,
                        tint = RpColors.BrandText,
                        modifier = Modifier.size(metrics.iconSizeDp.dp)
                    )
                    Text(
                        text = model.title,
                        color = RpColors.TextPrimary,
                        fontSize = (metrics.titleSp + 1f * metrics.scale).sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Box(
                        modifier = Modifier
                            .size((metrics.iconSizeDp * 1.45f).dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onClose),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "关闭设备详情",
                            tint = RpColors.TextSecondary,
                            modifier = Modifier.size((metrics.iconSizeDp * 0.9f).dp)
                        )
                    }
                }
                Text(
                    text = "真实设备与 App 信息；缺失字段显示未上报，不作推测。",
                    color = RpColors.TextSecondary,
                    fontSize = metrics.smallSp.sp
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .clip(RoundedCornerShape(metrics.cornerRadiusDp.dp))
                        .background(RpColors.Sidebar)
                        .border(1.dp, RpColors.Line, RoundedCornerShape(metrics.cornerRadiusDp.dp))
                ) {
                    model.rows.forEachIndexed { index, row ->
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
                                    horizontal = (metrics.smallSp * 0.9f).dp,
                                    vertical = (metrics.smallSp * 0.46f).dp
                                ),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.6f).dp)
                        ) {
                            Text(
                                text = row.label,
                                color = RpColors.TextSecondary,
                                fontSize = metrics.smallSp.sp,
                                modifier = Modifier.weight(0.38f)
                            )
                            Text(
                                text = row.value,
                                color = if (row.unavailable) RpColors.TextMuted else RpColors.TextPrimary,
                                fontSize = metrics.smallSp.sp,
                                fontWeight = FontWeight.Medium,
                                textAlign = TextAlign.End,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(0.62f)
                            )
                        }
                    }
                }
                Spacer(Modifier.height((metrics.smallSp * 0.1f).dp))
                RpPrimaryButton(
                    text = "关闭",
                    onClick = onClose,
                    metrics = metrics,
                    modifier = Modifier.fillMaxWidth(),
                    keycap = if (metrics.hasGamepad && focusedAction == RpDialogAction.PRIMARY) "A" else null,
                    keycapHighlighted = focusedAction == RpDialogAction.PRIMARY,
                    focused = focusedAction == RpDialogAction.PRIMARY,
                    heightDp = metrics.buttonHeightDp * 0.95f
                )
            }
        }
    }
}
