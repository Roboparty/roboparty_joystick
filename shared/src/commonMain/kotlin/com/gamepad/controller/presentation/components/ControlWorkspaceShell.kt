// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gamepad.controller.domain.model.DeviceSummary
import com.gamepad.controller.domain.model.DeviceSummaryFactory
import com.gamepad.controller.presentation.components.rp.RpFlowScaffold
import com.gamepad.controller.presentation.components.rp.RpSecondaryButton
import com.gamepad.controller.presentation.theme.RpColors
import com.gamepad.controller.presentation.theme.RpLayoutMetrics

/**
 * 控制路由的共享页面壳：06 先保证「确认 → 安全须知 → 进入控制路由」链路与返回可用；
 * 2D 控制工作台完整交互由后续票接入真实控制页替换/扩展本壳。
 */
@Composable
fun ControlWorkspaceShell(
    device: DeviceSummary,
    metrics: RpLayoutMetrics,
    onBackHome: () -> Unit,
    background: @Composable () -> Unit,
    modifier: Modifier = Modifier
) {
    val name = when {
        device.name != DeviceSummaryFactory.UNREPORTED -> device.name
        device.model != DeviceSummaryFactory.UNREPORTED -> device.model
        else -> "机器人"
    }
    RpFlowScaffold(
        title = "控制工作台",
        subtitle = "已进入控制路由 · $name",
        metrics = metrics,
        onBack = onBackHome,
        showBackKeycap = true,
        background = background,
        modifier = modifier,
        footer = {
            RpSecondaryButton(
                text = "返回首页",
                onClick = onBackHome,
                metrics = metrics,
                modifier = Modifier.fillMaxWidth()
            )
        }
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape((metrics.cornerRadiusDp * 1.2f).dp))
                .background(RpColors.Surface)
                .padding((metrics.contentPaddingDp * 1.2f).dp)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.5f).dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "控制路由已开启",
                    color = RpColors.TextPrimary,
                    fontSize = (metrics.baseSp + 3f * metrics.scale).sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "2D 控制工作台交互将在后续版本接入；当前已完成连接、确认机器人与首次安全须知门禁。",
                    color = RpColors.TextSecondary,
                    fontSize = (metrics.smallSp + 1f * metrics.scale).sp,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}
