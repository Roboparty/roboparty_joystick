// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.components.rp

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.gamepad.controller.domain.model.TerminalType
import com.gamepad.controller.presentation.theme.RpColors
import com.gamepad.controller.presentation.theme.RpLayoutMetrics
import com.gamepad.controller.presentation.ui.LocalTextInputFocus
import com.gamepad.controller.presentation.ui.UiTestAction

/**
 * 流程页通用骨架（T-02/T-03a 及后续 T-03c/T-04/确认页复用）。
 *
 * 单一自适应布局：左侧为流程列（标题 + 内容 + 底部操作），右侧保留机器人舞台
 * 与展开卡/说明覆盖层；掌机与平板仅通过 [RpLayoutMetrics] 缩放，不维护两套页面。
 */
@Composable
fun RpFlowScaffold(
    title: String,
    subtitle: String?,
    metrics: RpLayoutMetrics,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    showBackKeycap: Boolean = true,
    backEnabled: Boolean = true,
    backTestId: String? = null,
    leftWidthFraction: Float = if (metrics.terminal == TerminalType.HANDHELD) 0.44f else 0.36f,
    background: (@Composable () -> Unit)? = null,
    headerTrailing: (@Composable () -> Unit)? = null,
    rightContent: @Composable BoxScope.(Modifier) -> Unit = {},
    rightContentTopAlign: Boolean = false,
    footer: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit
) {
    if (backTestId != null) {
        UiTestAction(
            id = backTestId,
            enabled = backEnabled,
            text = "返回",
            onAction = onBack
        )
    }
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(RpColors.Canvas)
    ) {
        val leftWidth = maxWidth * leftWidthFraction
        val horizontalPad = (metrics.contentPaddingDp * 1.15f).dp
        val verticalPad = (metrics.contentPaddingDp * 0.85f).dp
        val headerHeight = (metrics.titleSp * 3.2f).dp

        if (background != null) {
            // 舞台只占左侧任务列之外的空间，机器人在右侧剩余区域居中（对应 HTML --origin=65.5%），
            // 不再按整屏居中而被左列遮挡。
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(start = leftWidth)
            ) { background() }
        }

        // 左侧暗色渐变保证流程列文字在机器人舞台上可读。
        Box(
            modifier = Modifier
                .width((leftWidth + horizontalPad * 2).coerceAtMost(maxWidth))
                .fillMaxHeight()
                .background(
                    Brush.horizontalGradient(
                        listOf(
                            RpColors.Canvas.copy(alpha = 0.97f),
                            RpColors.Canvas.copy(alpha = 0.9f),
                            RpColors.Canvas.copy(alpha = 0.55f),
                            Color.Transparent
                        )
                    )
                )
        )

        Column(
            modifier = Modifier
                .width(leftWidth)
                .fillMaxHeight()
                .padding(horizontal = horizontalPad, vertical = verticalPad)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy((metrics.baseSp * 0.35f).dp)
            ) {
                RpBackButton(
                    onClick = onBack,
                    metrics = metrics,
                    enabled = backEnabled,
                    showLabel = false,
                    showKeycap = showBackKeycap && metrics.hasGamepad
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        color = RpColors.TextPrimary,
                        fontSize = (metrics.titleSp + 3f * metrics.scale).sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            color = RpColors.TextSecondary,
                            fontSize = (metrics.smallSp + 1f * metrics.scale).sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (headerTrailing != null) {
                    Spacer(Modifier.width((metrics.smallSp * 0.4f).dp))
                    headerTrailing()
                }
            }
            Spacer(Modifier.height((metrics.contentPaddingDp * 0.8f).dp))
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    content = content
                )
            }
            Box(modifier = Modifier.fillMaxWidth()) {
                footer()
            }
        }

        rightContent(
            Modifier
                .fillMaxSize()
                .padding(
                    start = leftWidth + horizontalPad,
                    end = horizontalPad,
                    top = if (rightContentTopAlign) verticalPad else verticalPad + headerHeight,
                    bottom = verticalPad
                )
        )
    }
}

/** 流程页舞台说明标签（左细线 + 小标题 + 值）。 */
@Composable
fun RpStageNote(
    label: String,
    value: String,
    metrics: RpLayoutMetrics,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.height(IntrinsicSize.Min),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(2.dp)
                .fillMaxHeight()
                .background(RpColors.TextSoft.copy(alpha = 0.32f))
        )
        Column(
            modifier = Modifier.padding(start = (metrics.smallSp * 0.7f).dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                color = RpColors.TextSecondary,
                fontSize = metrics.smallSp.sp,
                maxLines = 1
            )
            Text(
                text = value,
                color = RpColors.TextPrimary,
                fontSize = (metrics.baseSp + 1f * metrics.scale).sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** 共享深色输入框（HTML .text-input 风格，支持前后图标/焦点框）。 */
@Composable
fun RpTextField(
    value: androidx.compose.ui.text.input.TextFieldValue,
    onValueChange: (androidx.compose.ui.text.input.TextFieldValue) -> Unit,
    placeholder: String,
    metrics: RpLayoutMetrics,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    focusRequester: FocusRequester? = null,
    highlighted: Boolean = false,
    onFocusedChanged: ((Boolean) -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null
) {
    var focused by remember { mutableStateOf(false) }
    val focusTracker = LocalTextInputFocus.current
    val focusKey = remember { Any() }
    DisposableEffect(focusTracker) {
        onDispose { focusTracker.onFocusChanged(focusKey, false) }
    }
    val shape = RoundedCornerShape((metrics.cornerRadiusDp * 0.9f).dp)
    val fieldModifier = modifier
        .height((metrics.buttonHeightDp * 1.15f).dp)
        .onFocusChanged {
            focused = it.isFocused
            focusTracker.onFocusChanged(focusKey, it.isFocused)
            onFocusedChanged?.invoke(it.isFocused)
        }
        .let { base ->
            if (focusRequester != null) base.focusRequester(focusRequester) else base
        }
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        enabled = enabled,
        singleLine = true,
        textStyle = TextStyle(
            color = RpColors.TextPrimary,
            fontSize = (metrics.baseSp + 1f * metrics.scale).sp,
            fontWeight = FontWeight.Medium
        ),
        cursorBrush = SolidColor(RpColors.BrandText),
        visualTransformation = visualTransformation,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        modifier = fieldModifier,
        decorationBox = { innerTextField ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(shape)
                    .background(
                        when {
                            focused || highlighted -> RpColors.Raise
                            enabled -> RpColors.Surface
                            else -> RpColors.Surface.copy(alpha = 0.6f)
                        }
                    )
                    .border(
                        width = if (focused || highlighted) 2.dp else 1.dp,
                        color = if (focused || highlighted) RpColors.Brand else RpColors.Line,
                        shape = shape
                    )
                    .padding(start = (metrics.contentPaddingDp * 1.1f).dp, end = 4.dp)
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    if (value.text.isEmpty()) {
                        Text(
                            text = placeholder,
                            color = RpColors.TextMuted,
                            fontSize = (metrics.baseSp).sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    innerTextField()
                }
                if (trailingIcon != null) trailingIcon()
            }
        }
    )
}

/** 共享勾选行（HTML .remember-row 风格）。 */
@Composable
fun RpCheckboxRow(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    label: String,
    metrics: RpLayoutMetrics,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    highlighted: Boolean = false
) {
    val boxSize = (metrics.baseSp * 1.25f).dp
    val shape = RoundedCornerShape((metrics.cornerRadiusDp * 0.42f).dp)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.65f).dp),
        modifier = modifier
            .clip(RoundedCornerShape((metrics.cornerRadiusDp * 0.5f).dp))
            .background(if (highlighted) RpFocusBg else Color.Transparent)
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Checkbox,
                onValueChange = onCheckedChange
            )
            .alpha(if (enabled) 1f else 0.55f)
            .padding(vertical = 4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(boxSize)
                .clip(shape)
                .background(if (checked) RpColors.Brand else Color.Transparent)
                .then(
                    if (checked) Modifier else Modifier.border(1.5.dp, RpColors.Edge, shape)
                ),
            contentAlignment = Alignment.Center
        ) {
            if (checked) {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(boxSize * 0.72f)
                )
            }
        }
        Text(
            text = label,
            color = RpColors.TextPrimary,
            fontSize = metrics.baseSp.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1
        )
        RpKeycapHint(label = "A", metrics = metrics, highlighted = highlighted)
    }
}

/** 共享提示卡（HTML .notice 风格）。 */
@Composable
fun RpNoticeCard(
    icon: ImageVector,
    text: String,
    metrics: RpLayoutMetrics,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(metrics.cornerRadiusDp.dp)
    Row(
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.8f).dp),
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(RpColors.Raise)
            .padding((metrics.contentPaddingDp * 1.15f).dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = RpColors.TextSecondary,
            modifier = Modifier.size((metrics.iconSizeDp + 1f * metrics.scale).dp)
        )
        Text(
            text = text,
            color = RpColors.TextSoft,
            fontSize = (metrics.smallSp + 1f * metrics.scale).sp,
            lineHeight = 1.45.em,
            modifier = Modifier.weight(1f)
        )
    }
}

/** 三格信号强度条（HTML .signal-bars）。 */
@Composable
fun RpSignalBars(
    bars: Int,
    metrics: RpLayoutMetrics,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.height((metrics.baseSp * 0.95f).dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        (1..3).forEach { index ->
            val active = index <= bars
            Box(
                modifier = Modifier
                    .width((metrics.baseSp * 0.18f).dp)
                    .fillMaxHeight(fraction = 0.38f + index * 0.22f)
                    .clip(RoundedCornerShape(2.dp))
                    .background(
                        if (active) RpColors.TextSecondary
                        else RpColors.TextSecondary.copy(alpha = 0.3f)
                    )
            )
        }
    }
}

/** 配对倒计时圆环（HTML .time-ring 深色版本）；<=10 秒切警示色。 */
@Composable
fun RpCountdownRing(
    remainingSeconds: Int,
    totalSeconds: Int,
    metrics: RpLayoutMetrics,
    modifier: Modifier = Modifier
) {
    val fraction = if (totalSeconds <= 0) 0f else {
        (remainingSeconds.toFloat() / totalSeconds.toFloat()).coerceIn(0f, 1f)
    }
    val ringColor = if (remainingSeconds <= 10) RpColors.Warn else RpColors.Brand
    val ringSize = (metrics.iconSizeDp * 2.05f).dp
    Box(
        modifier = modifier.size(ringSize),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val stroke = 4.dp.toPx()
            val inset = stroke / 2f
            val arcSize = size.copy(
                width = (size.width - stroke).coerceAtLeast(0f),
                height = (size.height - stroke).coerceAtLeast(0f)
            )
            drawArc(
                color = RpColors.Edge,
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = androidx.compose.ui.geometry.Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round)
            )
            if (fraction > 0f) {
                drawArc(
                    color = ringColor,
                    startAngle = -90f,
                    sweepAngle = 360f * fraction,
                    useCenter = false,
                    topLeft = androidx.compose.ui.geometry.Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(width = stroke, cap = StrokeCap.Round)
                )
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = remainingSeconds.coerceAtLeast(0).toString(),
                color = RpColors.TextPrimary,
                fontSize = (metrics.baseSp + 1f * metrics.scale).sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1
            )
            Text(
                text = "秒",
                color = RpColors.TextSecondary,
                fontSize = (metrics.smallSp - 1f * metrics.scale).sp,
                maxLines = 1
            )
        }
    }
}

/** 紧凑状态标签（真实信息才显示，例如已记住密码）。 */
@Composable
fun RpTag(
    text: String,
    metrics: RpLayoutMetrics,
    modifier: Modifier = Modifier,
    color: Color = RpColors.TextSoft,
    background: Color = Color(0x1FFFFFFF)
) {
    Text(
        text = text,
        color = color,
        fontSize = (metrics.smallSp - 0.5f * metrics.scale).sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(background)
            .padding(horizontal = 6.dp, vertical = 2.dp)
    )
}
