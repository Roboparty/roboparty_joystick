// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.components.rp

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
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
import androidx.compose.material3.LocalTextStyle
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gamepad.controller.domain.model.RobotBodyState
import com.gamepad.controller.domain.model.TerminalType
import com.gamepad.controller.presentation.theme.RpColors
import com.gamepad.controller.presentation.theme.RpLayoutMetrics

private val DPAD_KEYCAP_LABELS = setOf("←", "→", "↑", "↓")

/** 去掉字体默认上下留白，避免 CJK 文字在按钮/keycap 中视觉偏下。 */
@Composable
fun rpCenteredTextStyle(): TextStyle = LocalTextStyle.current.copy(
    platformStyle = PlatformTextStyle(includeFontPadding = false)
)

/** 掌机实体键帽（neutral 风格：白底深字，圆角胶囊）。 */
@Composable
fun RpKeycap(
    label: String,
    sizeDp: Float,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false
) {
    val fontSizeDp = sizeDp * if (label.length <= 1) 0.64f else 0.46f
    val background = if (highlighted) Color.White else Color(0x24FFFFFF)
    val foreground = if (highlighted) Color(0xFF22242B) else Color(0xFFF1F5FA)
    val borderColor = if (highlighted) Color.White else Color(0x47FFFFFF)
    // 方向键（十字键）提示用方块键帽，A/B/X/Y 等字母键帽保持圆形。
    val shape: Shape = if (label in DPAD_KEYCAP_LABELS) {
        RoundedCornerShape((sizeDp * 0.16f).dp)
    } else {
        CircleShape
    }
    Box(
        modifier = modifier
            .size(sizeDp.dp)
            .clip(shape)
            .background(background)
            .border(1.2.dp, borderColor, shape),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = foreground,
            fontSize = fontSizeDp.sp,
            lineHeight = fontSizeDp.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            style = rpCenteredTextStyle(),
            modifier = Modifier.offset(y = (-sizeDp * 0.035f).dp)
        )
    }
}

/** 旧蓝框接口保留为空实现；焦点改用灰底/白色键帽，不再绘制蓝色选择框。 */
@Suppress("UNUSED_PARAMETER")
fun Modifier.rpFocusRing(
    focused: Boolean,
    showFocus: Boolean,
    shape: Shape,
    widthDp: Float = 2f
): Modifier = this

/** 内容区页面返回按钮：长条圆角（箭头 + B 键帽），默认无底色，仅聚焦时显示灰底。 */
@Composable
fun RpPageBackButton(
    onClick: () -> Unit,
    metrics: RpLayoutMetrics,
    contentDescription: String = "返回",
    focused: Boolean = false,
    showKeycap: Boolean = true,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape((metrics.cornerRadiusDp * 0.75f).dp)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = modifier
            .height(metrics.buttonHeightDp.dp)
            .clip(shape)
            .background(if (focused) Color(0x28FFFFFF) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = (metrics.baseSp * 0.8f).dp)
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
            contentDescription = contentDescription,
            tint = RpColors.TextPrimary,
            modifier = Modifier.size((metrics.iconSizeDp * 1.05f).dp)
        )
        if (metrics.hasGamepad && showKeycap) {
            RpKeycap(
                label = "B",
                sizeDp = metrics.keycapSizeDp * 0.78f,
                highlighted = focused
            )
        }
    }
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
    keycapHighlighted: Boolean = false,
    focused: Boolean = false,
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
            .then(if (focused) Modifier.background(RpFocusBg, shape) else Modifier)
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
                RpKeycap(
                    label = keycap,
                    sizeDp = metrics.keycapSizeDp * 0.9f,
                    highlighted = keycapHighlighted
                )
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
            overflow = TextOverflow.Ellipsis,
            style = rpCenteredTextStyle()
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
    keycapHighlighted: Boolean = false,
    focused: Boolean = false,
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
            .then(if (focused) Modifier.background(RpFocusBg, shape) else Modifier)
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
                RpKeycap(
                    label = keycap,
                    sizeDp = metrics.keycapSizeDp * 0.9f,
                    highlighted = keycapHighlighted
                )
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
            overflow = TextOverflow.Ellipsis,
            style = rpCenteredTextStyle()
        )
    }
}

/** 返回按钮：默认带「返回」文字，流程页可用仅箭头 + 掌机 B 键帽的紧凑形态。 */
@Composable
fun RpBackButton(
    onClick: () -> Unit,
    metrics: RpLayoutMetrics,
    modifier: Modifier = Modifier,
    label: String = "返回",
    enabled: Boolean = true,
    showLabel: Boolean = true,
    showKeycap: Boolean = true
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(
            if (showLabel) (metrics.baseSp * 0.5f).dp else 6.dp
        ),
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(enabled = enabled) { onClick() }
            .alpha(if (enabled) 1f else 0.45f)
            .padding(horizontal = 6.dp, vertical = 6.dp)
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
            contentDescription = label,
            tint = RpColors.TextPrimary,
            modifier = Modifier.size(
                (metrics.iconSizeDp + if (showLabel) 0f else 2f * metrics.scale).dp
            )
        )
        if (showLabel) {
            Text(
                text = label,
                color = RpColors.TextPrimary,
                fontSize = metrics.baseSp.sp,
                fontWeight = FontWeight.Medium,
                style = rpCenteredTextStyle()
            )
        }
        if (showKeycap && metrics.hasGamepad) {
            RpKeycap(label = "B", sizeDp = metrics.keycapSizeDp)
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
