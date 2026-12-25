// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.gamepad.controller.data.auth.ColorFlashPhase
import com.gamepad.controller.data.auth.PairingColors
import com.gamepad.controller.data.auth.colorFlashStatus
import com.gamepad.controller.domain.model.VirtualPairingLampState
import com.gamepad.controller.presentation.theme.RpColors
import kotlinx.coroutines.delay

private fun lampPairColor(raw: String): Color = when (raw) {
    PairingColors.RED -> RpColors.PairRed
    PairingColors.YELLOW -> RpColors.PairYellow
    PairingColors.BLUE -> RpColors.PairBlue
    PairingColors.GREEN -> RpColors.PairGreen
    else -> RpColors.TextMuted
}

/**
 * 桌面独立亮灯窗口的内容：顶部显示所属虚拟机器人与配对方式；灯色方式严格按
 * [VirtualPairingLampState] 的 [ColorFlashSchedule] 相位点亮当前颜色，6 位码方式显示当前码。
 */
@Composable
fun VirtualPairingLampContent(
    baseState: VirtualPairingLampState,
    clock: () -> Long,
    modifier: Modifier = Modifier
) {
    var nowMs by remember(
        baseState.robotId,
        baseState.method,
        baseState.flashStartedAtMs,
        baseState.timing,
        baseState.colors,
        baseState.code
    ) { mutableStateOf(clock()) }
    LaunchedEffect(
        baseState.robotId,
        baseState.method,
        baseState.flashStartedAtMs,
        baseState.timing,
        baseState.colors,
        baseState.code
    ) {
        while (true) {
            nowMs = clock()
            delay(50L)
        }
    }
    val state = baseState.copy(nowMs = nowMs)
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(RpColors.Canvas)
            .padding(18.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .clip(shape)
                .background(RpColors.Surface)
                .border(1.dp, RpColors.Line, shape)
                .padding(horizontal = 22.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = state.displayName,
                color = RpColors.TextSecondary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center
            )
            Text(
                text = if (state.isColor) "虚拟配对灯色" else "虚拟 6 位配对码",
                color = RpColors.TextPrimary,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
            if (state.isColor) {
                val position = state.position()
                val lit = state.litColor
                val borderColor = lit?.let(::lampPairColor) ?: RpColors.Edge
                Box(
                    modifier = Modifier
                        .size(176.dp)
                        .clip(CircleShape)
                        .background(lit?.let(::lampPairColor) ?: RpColors.Control)
                        .border(4.dp, borderColor.copy(alpha = if (lit != null) 1f else 0.5f), CircleShape),
                    contentAlignment = Alignment.Center
                ) { }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val total = state.timing.count.coerceAtLeast(1)
                    for (index in 0 until total) {
                        val active = (position.phase == ColorFlashPhase.ON ||
                            position.phase == ColorFlashPhase.GAP) && position.index == index
                        Box(
                            modifier = Modifier
                                .padding(horizontal = 5.dp)
                                .size(if (active) 13.dp else 9.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        active && position.phase == ColorFlashPhase.ON ->
                                            lit?.let(::lampPairColor) ?: RpColors.BrandText
                                        active -> RpColors.TextSecondary
                                        else -> RpColors.Edge.copy(alpha = 0.6f)
                                    }
                                )
                        )
                    }
                }
                if (lit != null) {
                    // 仅在灯亮起阶段显示颜色文案；未亮/间隔阶段保持暗态空白。
                    Text(
                        text = state.litCaption.orEmpty(),
                        color = RpColors.TextPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = colorFlashStatus(
                            state.timing,
                            state.flashStartedAtMs,
                            state.nowMs,
                            "等待机器人闪灯…"
                        ),
                        color = RpColors.BrandText,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center
                    )
                } else if (position.phase == ColorFlashPhase.DONE) {
                    Text(
                        text = colorFlashStatus(
                            state.timing,
                            state.flashStartedAtMs,
                            state.nowMs,
                            "等待机器人闪灯…"
                        ),
                        color = RpColors.BrandText,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center
                    )
                }
                Text(
                    text = "与配对页“重新闪灯”及开发者页提示同步；完成后自动关闭",
                    color = RpColors.TextMuted,
                    fontSize = 11.sp,
                    textAlign = TextAlign.Center
                )
            } else {
                Spacer(Modifier.size(12.dp))
                Text(
                    text = state.code.ifBlank { "------" },
                    color = RpColors.TextPrimary,
                    fontSize = 42.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 6.sp,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = "与开发者页虚拟配对提示一致",
                    color = RpColors.TextSecondary,
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = "在配对页输入这 6 位配对码完成配对；成功或取消后窗口自动关闭",
                    color = RpColors.TextMuted,
                    fontSize = 11.sp,
                    lineHeight = 1.45.em,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}
