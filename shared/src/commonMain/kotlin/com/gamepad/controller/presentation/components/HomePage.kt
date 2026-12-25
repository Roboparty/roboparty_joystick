// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RocketLaunch
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.gamepad.controller.domain.model.AppSessionEvent
import com.gamepad.controller.domain.model.AppSessionState
import com.gamepad.controller.domain.model.GlobalStatusUi
import com.gamepad.controller.domain.model.HomeCallout
import com.gamepad.controller.domain.model.HomeCalloutId
import com.gamepad.controller.domain.model.HomeFocusKey
import com.gamepad.controller.domain.model.HomeTool
import com.gamepad.controller.domain.model.HomeToolId
import com.gamepad.controller.domain.model.HomeUiModel
import com.gamepad.controller.domain.model.TerminalType
import com.gamepad.controller.presentation.components.rp.RpKeycap
import com.gamepad.controller.presentation.components.rp.RpKeycapHint
import com.gamepad.controller.presentation.components.rp.rpCenteredTextStyle
import com.gamepad.controller.presentation.stage.StageView
import com.gamepad.controller.presentation.theme.RpColors
import com.gamepad.controller.presentation.theme.RpLayoutMetrics
import com.gamepad.controller.presentation.ui.UiTestAction
import kotlin.math.abs
import kotlin.math.cos

/** 首页 HOME-01 / HOME-02：左列导航 + 右侧原生 3D 舞台，单一自适应布局。 */
@Composable
fun HomePage(
    session: AppSessionState,
    home: HomeUiModel,
    globalStatus: GlobalStatusUi,
    metrics: RpLayoutMetrics,
    stage: @Composable (
        detailMode: Boolean,
        metrics: RpLayoutMetrics,
        centerRequest: Int,
        rightStickX: Float,
        rightStickY: Float,
        onViewChanged: (StageView) -> Unit,
        modifier: Modifier
    ) -> Unit,
    onEvent: (AppSessionEvent) -> Unit,
    modifier: Modifier = Modifier,
    rightStickX: Float = 0f,
    rightStickY: Float = 0f
) {
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(RpColors.Canvas)
    ) {
        val navWidth = maxWidth * metrics.navWidthFraction
        val stageHeight = maxHeight
        val stageView = remember { mutableStateOf(StageView()) }

        // ---- 右侧机器人舞台（占满左侧导航以外的整个右侧区域） ----
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = navWidth)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0.075f),
                                Color.White.copy(alpha = 0.035f),
                                Color.Transparent
                            )
                        )
                    )
            )
            stage(
                session.detailMode,
                metrics,
                session.centerRequest,
                rightStickX,
                rightStickY,
                { stageView.value = it },
                Modifier.fillMaxSize()
            )

            if (session.detailMode) {
                PairMarker(
                    metrics = metrics,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = stageHeight * 0.29f)
                )
            }

            if (!session.detailMode) {
                HomeStageAnnotations(
                    home = home,
                    session = session,
                    metrics = metrics,
                    stageView = stageView,
                    onEvent = onEvent,
                    modifier = Modifier.fillMaxSize()
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy((metrics.contentPaddingDp * 0.3f).dp),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(
                        start = metrics.contentPaddingDp.dp,
                        end = metrics.contentPaddingDp.dp,
                        bottom = stageHeight * 0.035f
                    )
            ) {
                home.tools.forEach { tool ->
                    val focused = when (tool.id) {
                        HomeToolId.QUICKSTART -> session.focus == HomeFocusKey.TOOL_QUICKSTART
                        HomeToolId.DETAIL -> session.focus == HomeFocusKey.TOOL_DETAIL
                        HomeToolId.CENTER -> session.focus == HomeFocusKey.TOOL_CENTER
                        HomeToolId.FAQ -> session.focus == HomeFocusKey.TOOL_FAQ
                    }
                    HomeToolButton(
                        tool = tool,
                        metrics = metrics,
                        focused = focused,
                        onClick = { onEvent(AppSessionEvent.ToolClick(tool.id)) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // ---- 左侧导航渐变底 ----
        Box(
            modifier = Modifier
                .width((navWidth.value * 1.08f).dp)
                .fillMaxHeight()
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(
                            Color(0xEB121315),
                            Color(0x99121315),
                            Color.Transparent
                        )
                    )
                )
        )

        RpHomeNavColumn(
            home = home,
            session = session,
            globalStatus = globalStatus,
            metrics = metrics,
            activeFeature = null,
            onEvent = onEvent,
            navWidth = navWidth
        )
    }
}

/**
 * 机器人上方的悬浮半透明标注（固件版本 / 速度上限，或未连接时的连接方式 / 操控方式）。
 * 引线圆点按 HTML 的臂展公式随模型 yaw / zoom 跟随，并夹在舞台范围内避免出界。
 */
@Composable
private fun HomeStageAnnotations(
    home: HomeUiModel,
    session: AppSessionState,
    metrics: RpLayoutMetrics,
    stageView: State<StageView>,
    onEvent: (AppSessionEvent) -> Unit,
    modifier: Modifier = Modifier
) {
    val callouts = home.callouts
    if (callouts.isEmpty()) return
    BoxWithConstraints(modifier = modifier) {
        val view = stageView.value
        val centerX = maxWidth * 0.5f
        val cardWidth = (metrics.baseSp * 9.2f).dp
        val leftCardX = maxWidth * 0.025f
        val rightCardX = (maxWidth - cardWidth - metrics.contentPaddingDp.dp * 0.5f)
            .coerceAtLeast(leftCardX + cardWidth)
        val minLeader = (metrics.baseSp * 2.2f).dp
        val robotHeight = maxHeight.value * 0.62f
        val armBase = robotHeight * view.zoom.toFloat() *
            (0.123f + 0.115f * abs(cos(view.yaw)).toFloat()) +
            20f * metrics.scale
        val maxArmLeft = (centerX.value - leftCardX.value - minLeader.value)
            .coerceAtLeast(0f)
        val maxArmRight = (rightCardX.value - centerX.value - minLeader.value)
            .coerceAtLeast(0f)
        val arm = armBase.coerceIn(0f, minOf(maxArmLeft, maxArmRight)).dp
        val leftDotX = (centerX.value - arm.value).dp
        val rightDotX = (centerX.value + arm.value).dp
        val leftDotY = maxHeight * 0.15f + (metrics.baseSp * 4.05f).dp
        val rightDotY = maxHeight * 0.40f + (metrics.baseSp * 4.05f).dp

        Canvas(modifier = Modifier.fillMaxSize()) {
            val lineColor = RpColors.TextSoft.copy(alpha = 0.32f)
            if (callouts.size >= 1) {
                val y = leftDotY.toPx()
                drawLine(
                    color = lineColor,
                    start = androidx.compose.ui.geometry.Offset(leftCardX.toPx(), y),
                    end = androidx.compose.ui.geometry.Offset(leftDotX.toPx(), y),
                    strokeWidth = 1.5.dp.toPx()
                )
                drawCircle(
                    color = RpColors.TextSoft,
                    radius = 4.dp.toPx(),
                    center = androidx.compose.ui.geometry.Offset(leftDotX.toPx(), y)
                )
            }
            if (callouts.size >= 2) {
                val y = rightDotY.toPx()
                drawLine(
                    color = lineColor,
                    start = androidx.compose.ui.geometry.Offset(rightDotX.toPx(), y),
                    end = androidx.compose.ui.geometry.Offset(rightCardX.toPx(), y),
                    strokeWidth = 1.5.dp.toPx()
                )
                drawCircle(
                    color = RpColors.TextSoft,
                    radius = 4.dp.toPx(),
                    center = androidx.compose.ui.geometry.Offset(rightDotX.toPx(), y)
                )
            }
        }

        callouts.getOrNull(0)?.let { callout ->
            UiTestAction(
                id = "home.callout.0",
                text = callout.title,
                onAction = { onEvent(AppSessionEvent.CalloutClick(callout.action)) }
            )
            FloatingCallout(
                callout = callout,
                metrics = metrics,
                focused = session.focus == HomeFocusKey.CALLOUT_A,
                onClick = { onEvent(AppSessionEvent.CalloutClick(callout.action)) },
                modifier = Modifier
                    .offset(x = leftCardX, y = maxHeight * 0.15f)
                    .width(cardWidth)
            )
        }
        callouts.getOrNull(1)?.let { callout ->
            UiTestAction(
                id = "home.callout.1",
                text = callout.title,
                onAction = { onEvent(AppSessionEvent.CalloutClick(callout.action)) }
            )
            FloatingCallout(
                callout = callout,
                metrics = metrics,
                focused = session.focus == HomeFocusKey.CALLOUT_B,
                onClick = { onEvent(AppSessionEvent.CalloutClick(callout.action)) },
                modifier = Modifier
                    .offset(x = rightCardX, y = maxHeight * 0.40f)
                    .width(cardWidth)
            )
        }
    }
}

@Composable
private fun FloatingCallout(
    callout: HomeCallout,
    metrics: RpLayoutMetrics,
    focused: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape((metrics.cornerRadiusDp * 0.55f).dp)
    Column(
        modifier = modifier
            .clip(shape)
            .background(RpColors.Canvas.copy(alpha = 0.58f))
            .border(1.dp, RpColors.Edge.copy(alpha = 0.45f), shape)
            .clickable(onClick = onClick)
            .padding(
                horizontal = (metrics.smallSp * 0.55f).dp,
                vertical = (metrics.smallSp * 0.3f).dp
            )
    ) {
        Text(
            text = callout.title,
            color = RpColors.TextSecondary,
            fontSize = (metrics.smallSp - 1f * metrics.scale).coerceAtLeast(9f).sp,
            maxLines = 1
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.25f).dp)
        ) {
            Text(
                text = callout.value,
                color = if (focused) RpColors.TextPrimary else RpColors.TextSoft,
                fontSize = (metrics.smallSp + 0.5f * metrics.scale).sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            if (metrics.hasGamepad) {
                RpKeycapHint(label = "A", metrics = metrics, highlighted = focused)
            } else {
                Icon(
                    imageVector = Icons.Filled.ChevronRight,
                    contentDescription = null,
                    tint = RpColors.TextMuted,
                    modifier = Modifier.size((metrics.smallSp * 1.2f).dp)
                )
            }
        }
    }
}

@Composable
private fun PairMarker(
    metrics: RpLayoutMetrics,
    modifier: Modifier = Modifier
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy((metrics.baseSp * 0.35f).dp),
        modifier = modifier
    ) {
        Box(
            modifier = Modifier
                .size((metrics.baseSp * 2.1f).dp)
                .clip(CircleShape)
                .background(RpColors.BrandSoft)
                .border(2.dp, RpColors.Brand, CircleShape)
        )
        Text(
            text = "胸前配对灯",
            color = RpColors.BrandText,
            fontSize = metrics.smallSp.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(RpColors.Canvas.copy(alpha = 0.88f))
                .border(1.dp, RpColors.Brand.copy(alpha = 0.45f), RoundedCornerShape(50))
                .padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun HomeToolButton(
    tool: HomeTool,
    metrics: RpLayoutMetrics,
    focused: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape((metrics.cornerRadiusDp * 0.6f).dp)
    UiTestAction(
        id = "home.tool.${tool.id.name.lowercase()}",
        text = tool.label,
        onAction = onClick
    )
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = modifier
            .clip(shape)
            .background(if (focused) NavFocusedBg else Color.Transparent)
            .clickable { onClick() }
            .padding(vertical = (metrics.navPaddingVerticalDp * 0.5f).dp, horizontal = 2.dp)
    ) {
        Icon(
            imageVector = when (tool.id) {
                HomeToolId.QUICKSTART -> Icons.Filled.RocketLaunch
                HomeToolId.DETAIL -> if (tool.pressed) Icons.Filled.ZoomOut else Icons.Filled.ZoomIn
                HomeToolId.CENTER -> Icons.Filled.Refresh
                HomeToolId.FAQ -> Icons.AutoMirrored.Filled.HelpOutline
            },
            contentDescription = tool.label,
            tint = if (focused || tool.pressed) RpColors.TextPrimary else RpColors.TextSecondary,
            modifier = Modifier.size((metrics.iconSizeDp + 3f * metrics.scale).dp)
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = tool.label,
                color = if (focused || tool.pressed) RpColors.TextPrimary else RpColors.TextSecondary,
                fontSize = metrics.smallSp.sp,
                lineHeight = 1.45.em,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = rpCenteredTextStyle()
            )
            if (metrics.hasGamepad) {
                RpKeycapHint(label = "A", metrics = metrics, highlighted = focused)
            }
        }
    }
}
