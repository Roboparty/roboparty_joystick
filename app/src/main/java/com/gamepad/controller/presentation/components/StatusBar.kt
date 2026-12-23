// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gamepad.controller.domain.model.BatteryAlertLevel
import com.gamepad.controller.domain.model.GlobalAlert
import com.gamepad.controller.domain.model.GlobalStatusTone
import com.gamepad.controller.presentation.theme.RpColors
import com.gamepad.controller.presentation.theme.RpLayoutMetrics

/**
 * 全局状态栏共享组件（HTML GSB）：
 * 电池 glyph/低电量两档配色、告警胶囊（按语义危险/警示配色）在首页与控制台复用，
 * 不再各自维护一套颜色和文案。
 */
@Composable
fun GsbBatteryGlyph(
    percent: Int,
    level: BatteryAlertLevel,
    metrics: RpLayoutMetrics,
    modifier: Modifier = Modifier
) {
    val fillColor = when (level) {
        BatteryAlertLevel.CRITICAL -> RpColors.Danger
        BatteryAlertLevel.LOW -> RpColors.Warn
        BatteryAlertLevel.NORMAL -> RpColors.Ok
    }
    val bodyWidth = (metrics.smallSp * 1.45f).coerceAtLeast(14f)
    val bodyHeight = (metrics.smallSp * 0.78f).coerceAtLeast(8f)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(1.dp),
        modifier = modifier
    ) {
        Canvas(modifier = Modifier.size(width = bodyWidth.dp, height = bodyHeight.dp)) {
            val radius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
            drawRoundRect(
                color = RpColors.Control,
                cornerRadius = radius,
                size = size
            )
            drawRoundRect(
                color = RpColors.Edge,
                cornerRadius = radius,
                size = size,
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.dp.toPx())
            )
            val inset = 2.dp.toPx()
            val innerWidth = (size.width - inset * 2f) * (percent.coerceIn(0, 100) / 100f)
            if (innerWidth > 0.5f) {
                drawRoundRect(
                    color = fillColor,
                    topLeft = Offset(inset, inset),
                    size = Size(innerWidth.coerceAtLeast(0.5f), (size.height - inset * 2f).coerceAtLeast(0f)),
                    cornerRadius = CornerRadius(1.dp.toPx(), 1.dp.toPx())
                )
            }
        }
        Box(
            modifier = Modifier
                .width(2.dp)
                .height((bodyHeight * 0.42f).dp)
                .clip(RoundedCornerShape(1.dp))
                .background(RpColors.TextSecondary)
        )
    }
}

@Composable
fun GsbBatteryPill(
    percent: Int,
    level: BatteryAlertLevel,
    metrics: RpLayoutMetrics,
    modifier: Modifier = Modifier,
    compact: Boolean = true
) {
    val shape = RoundedCornerShape(50)
    val background = when (level) {
        BatteryAlertLevel.LOW -> RpColors.WarnSoft.copy(alpha = 0.72f)
        BatteryAlertLevel.CRITICAL -> RpColors.DangerSoft
        BatteryAlertLevel.NORMAL -> Color.Transparent
    }
    val border = when (level) {
        BatteryAlertLevel.LOW -> RpColors.Warn.copy(alpha = 0.42f)
        BatteryAlertLevel.CRITICAL -> RpColors.Danger.copy(alpha = 0.48f)
        BatteryAlertLevel.NORMAL -> Color.Transparent
    }
    val foreground = when (level) {
        BatteryAlertLevel.LOW -> RpColors.WarnFg
        BatteryAlertLevel.CRITICAL -> RpColors.DangerText
        BatteryAlertLevel.NORMAL -> RpColors.TextSecondary
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.32f).dp),
        modifier = modifier
            .clip(shape)
            .background(background)
            .border(1.dp, border, shape)
            .padding(
                horizontal = if (compact) (metrics.smallSp * 0.35f).dp else (metrics.smallSp * 0.55f).dp,
                vertical = if (compact) 1.dp else (metrics.smallSp * 0.18f).dp
            )
    ) {
        GsbBatteryGlyph(percent = percent, level = level, metrics = metrics)
        Text(
            text = "$percent%",
            color = foreground,
            fontSize = (metrics.smallSp + 0.5f * metrics.scale).sp,
            fontWeight = if (level == BatteryAlertLevel.NORMAL) FontWeight.Medium else FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

@Composable
fun GsbAlertBanner(
    alert: GlobalAlert,
    metrics: RpLayoutMetrics,
    modifier: Modifier = Modifier
) {
    GsbAlertBanner(
        text = alert.text,
        tone = alert.tone,
        metrics = metrics,
        modifier = modifier
    )
}

@Composable
fun GsbAlertBanner(
    text: String,
    tone: GlobalStatusTone,
    metrics: RpLayoutMetrics,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape((metrics.cornerRadiusDp * 0.85f).dp)
    val background = if (tone == GlobalStatusTone.DANGER) {
        RpColors.DangerSoft
    } else {
        RpColors.WarnSoft
    }
    val foreground = if (tone == GlobalStatusTone.DANGER) {
        RpColors.DangerFg
    } else {
        RpColors.WarnFg
    }
    val accent = if (tone == GlobalStatusTone.DANGER) RpColors.Danger else RpColors.Warn
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.4f).dp),
        modifier = modifier
            .clip(shape)
            .background(background)
            .border(1.dp, accent.copy(alpha = 0.5f), shape)
            .padding(
                horizontal = (metrics.smallSp * 0.75f).dp,
                vertical = (metrics.smallSp * 0.38f).dp
            )
    ) {
        Icon(
            imageVector = Icons.Filled.Warning,
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size((metrics.smallSp + 3f * metrics.scale).dp)
        )
        Text(
            text = text,
            color = foreground,
            fontSize = (metrics.smallSp + 1f * metrics.scale).sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** 小圆点供状态栏复用（危险/成功/弱化）。 */
@Composable
fun GsbStatusDot(color: Color, sizeDp: Float, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(sizeDp.dp)
            .clip(CircleShape)
            .background(color)
    )
}
