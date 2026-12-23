// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.components.rp

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gamepad.controller.domain.model.RobotBodyState
import com.gamepad.controller.domain.model.TerminalType
import com.gamepad.controller.presentation.theme.RpColors
import com.gamepad.controller.presentation.theme.RpLayoutMetrics

/** 掌机实体键帽（neutral 风格：白底深字，圆角胶囊）。 */
@Composable
fun RpKeycap(
    label: String,
    sizeDp: Float,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .size(sizeDp.dp)
            .clip(CircleShape)
            .background(RpColors.KeycapBg),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = RpColors.KeycapFg,
            fontSize = (sizeDp * 0.55f).sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}

/** 掌机焦点蓝框；平板不显示焦点框。 */
fun Modifier.rpFocusRing(
    focused: Boolean,
    terminal: TerminalType,
    shape: Shape,
    widthDp: Float = 2f
): Modifier = if (focused && terminal == TerminalType.HANDHELD) {
    border(widthDp.dp, RpColors.Brand, shape)
} else {
    this
}

enum class RpBannerLevel { DANGER, WARN, INFO }

/** 深色提示条，用于首页连接/租约告警与占位页面说明。 */
@Composable
fun RpBanner(
    text: String,
    level: RpBannerLevel,
    modifier: Modifier = Modifier,
    fontSizeSp: Float = 13f
) {
    val background = when (level) {
        RpBannerLevel.DANGER -> RpColors.DangerSoft
        RpBannerLevel.WARN -> RpColors.WarnSoft
        RpBannerLevel.INFO -> RpColors.BrandDeep
    }
    val foreground = when (level) {
        RpBannerLevel.DANGER -> RpColors.DangerFg
        RpBannerLevel.WARN -> RpColors.WarnFg
        RpBannerLevel.INFO -> RpColors.BrandText
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(background)
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Icon(
            imageVector = Icons.Filled.Warning,
            contentDescription = null,
            tint = foreground,
            modifier = Modifier.size(16.dp)
        )
        Text(
            text = text,
            color = foreground,
            fontSize = fontSizeSp.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false)
        )
    }
}

/** 主操作按钮（品牌蓝实心）；支持 loading 与前置图标/键帽，供各流程页复用。 */
@Composable
fun RpPrimaryButton(
    text: String,
    onClick: () -> Unit,
    metrics: RpLayoutMetrics,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    leadingIcon: ImageVector? = null,
    keycap: String? = null,
    heightDp: Float = metrics.buttonHeightDp
) {
    val shape = RoundedCornerShape(metrics.cornerRadiusDp.dp)
    val active = enabled && !loading
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        modifier = modifier
            .height(heightDp.dp)
            .clip(shape)
            .background(if (active) RpColors.Brand else RpColors.Control)
            .clickable(enabled = active) { onClick() }
            .alpha(if (enabled) 1f else 0.7f)
            .padding(horizontal = (metrics.contentPaddingDp * 1.4f).dp)
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size((metrics.baseSp * 1.15f).dp),
                color = Color.White,
                strokeWidth = 2.dp
            )
            Spacer(Modifier.width((metrics.baseSp * 0.4f).dp))
        } else {
            if (keycap != null) {
                RpKeycap(label = keycap, sizeDp = metrics.keycapSizeDp * 0.9f)
                Spacer(Modifier.width((metrics.baseSp * 0.35f).dp))
            }
            if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = if (active) Color.White else RpColors.TextMuted,
                    modifier = Modifier.size(metrics.iconSizeDp.dp)
                )
                Spacer(Modifier.width((metrics.baseSp * 0.35f).dp))
            }
        }
        Text(
            text = text,
            color = if (active) Color.White else RpColors.TextMuted,
            fontSize = (metrics.baseSp + 1f).sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** 次操作按钮（2dp 描边透明底）；支持 loading 与前置键帽/图标。 */
@Composable
fun RpSecondaryButton(
    text: String,
    onClick: () -> Unit,
    metrics: RpLayoutMetrics,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    leadingIcon: ImageVector? = null,
    keycap: String? = null,
    heightDp: Float = metrics.buttonHeightDp
) {
    val shape = RoundedCornerShape(metrics.cornerRadiusDp.dp)
    val active = enabled && !loading
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        modifier = modifier
            .height(heightDp.dp)
            .clip(shape)
            .border(2.dp, if (active) RpColors.Edge else RpColors.Line, shape)
            .clickable(enabled = active) { onClick() }
            .alpha(if (enabled) 1f else 0.55f)
            .padding(horizontal = (metrics.contentPaddingDp * 1.4f).dp)
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size((metrics.baseSp * 1.15f).dp),
                color = RpColors.BrandText,
                strokeWidth = 2.dp
            )
            Spacer(Modifier.width((metrics.baseSp * 0.4f).dp))
        } else {
            if (keycap != null) {
                RpKeycap(label = keycap, sizeDp = metrics.keycapSizeDp * 0.9f)
                Spacer(Modifier.width((metrics.baseSp * 0.35f).dp))
            }
            if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = if (active) RpColors.TextPrimary else RpColors.TextMuted,
                    modifier = Modifier.size(metrics.iconSizeDp.dp)
                )
                Spacer(Modifier.width((metrics.baseSp * 0.35f).dp))
            }
        }
        Text(
            text = text,
            color = if (active) RpColors.TextPrimary else RpColors.TextMuted,
            fontSize = (metrics.baseSp + 1f).sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** 返回按钮：掌机带 B 键帽。 */
@Composable
fun RpBackButton(
    onClick: () -> Unit,
    metrics: RpLayoutMetrics,
    modifier: Modifier = Modifier,
    label: String = "返回"
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy((metrics.baseSp * 0.5f).dp),
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable { onClick() }
            .padding(horizontal = 6.dp, vertical = 6.dp)
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
            contentDescription = label,
            tint = RpColors.TextPrimary,
            modifier = Modifier.size(metrics.iconSizeDp.dp)
        )
        Text(
            text = label,
            color = RpColors.TextPrimary,
            fontSize = metrics.baseSp.sp,
            fontWeight = FontWeight.Medium
        )
        if (metrics.terminal == TerminalType.HANDHELD) {
            RpKeycap(label = "B", sizeDp = metrics.keycapSizeDp)
        }
    }
}

/** 占位页面通用骨架（后续票替换为正式页面）。 */
@Composable
fun RpStubPage(
    title: String,
    description: String,
    metrics: RpLayoutMetrics,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    detail: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    actionContent: (@Composable () -> Unit)? = null
) {
    Column(
        modifier = modifier
            .background(RpColors.Canvas)
            .padding(
                PaddingValues(
                    horizontal = (metrics.contentPaddingDp * 2f).dp,
                    vertical = metrics.contentPaddingDp.dp
                )
            ),
        verticalArrangement = Arrangement.spacedBy((metrics.contentPaddingDp * 0.8f).dp)
    ) {
        RpBackButton(onClick = onBack, metrics = metrics)
        Spacer(Modifier.height((metrics.contentPaddingDp * 0.4f).dp))
        Text(
            text = title,
            color = RpColors.TextPrimary,
            fontSize = (metrics.titleSp + 4f).sp,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        if (!detail.isNullOrBlank()) {
            Text(
                text = detail,
                color = RpColors.TextSecondary,
                fontSize = metrics.baseSp.sp,
                lineHeight = (metrics.baseSp * 1.4f).sp
            )
        }
        RpBanner(
            text = description,
            level = RpBannerLevel.INFO,
            fontSizeSp = metrics.baseSp
        )
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height((metrics.contentPaddingDp * 0.5f).dp))
            RpPrimaryButton(
                text = actionLabel,
                onClick = onAction,
                metrics = metrics,
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (actionContent != null) {
            Spacer(Modifier.height((metrics.contentPaddingDp * 0.5f).dp))
            actionContent()
        }
    }
}

fun RobotBodyState.accentColor(): Color = when (this) {
    RobotBodyState.DISABLED -> RpColors.TextSecondary
    RobotBodyState.ENABLED -> RpColors.BrandText
    RobotBodyState.RESETTING, RobotBodyState.STALE -> RpColors.WarnFg
    RobotBodyState.RESET -> RpColors.BrandText
    RobotBodyState.INFERENCE -> RpColors.OkFg
    RobotBodyState.UNKNOWN -> RpColors.TextMuted
}

@Composable
fun RpStatusDot(color: Color, sizeDp: Float = 8f, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(sizeDp.dp)
            .clip(CircleShape)
            .background(color)
    )
}

/** 圆形图标底座（首页功能入口/场景按钮共用）。 */
@Composable
fun RpIconWrap(
    sizeDp: Float,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Box(
        modifier = modifier.size(sizeDp.dp),
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}

/** 全局轻提示（HTML .toast 深色样式），由壳层放在顶部中央避免遮挡底部操作区。 */
@Composable
fun RpToast(
    text: String,
    metrics: RpLayoutMetrics,
    modifier: Modifier = Modifier,
    warning: Boolean = false
) {
    val shape = RoundedCornerShape((metrics.cornerRadiusDp * 0.85f).dp)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .widthIn(max = (metrics.baseSp * 34f).dp)
            .clip(shape)
            .background(if (warning) RpColors.WarnSoft else RpColors.Raise)
            .border(
                1.dp,
                if (warning) RpColors.Warn.copy(alpha = 0.55f) else RpColors.Edge,
                shape
            )
            .padding(
                horizontal = (metrics.contentPaddingDp * 1.1f).dp,
                vertical = (metrics.smallSp * 0.6f).dp
            )
    ) {
        Text(
            text = text,
            color = if (warning) RpColors.WarnFg else RpColors.TextPrimary,
            fontSize = (metrics.smallSp + 1.5f * metrics.scale).sp,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Suppress("unused")
private val previewSpacing = 4
