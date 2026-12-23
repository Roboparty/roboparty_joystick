// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gamepad.controller.domain.model.RobotBodyState
import com.gamepad.controller.domain.model.RobotBodyStateMapper
import roboparty.v1.Skill.SkillState

/**
 * 机器人本体状态卡 — 主界面顶部的小条，与推理进程状态卡独立展示。
 *
 * 只消费机器人 `SkillState` 的 `state` / `resetting` / `stale`，
 * 不使用推理进程状态推断本体状态。
 */
@Composable
fun RobotBodyStatusCard(
    state: SkillState?,
    modifier: Modifier = Modifier
) {
    val ui = remember(state) { RobotBodyStateMapper.map(state) }
    val color = when (ui.state) {
        RobotBodyState.DISABLED -> Color(0xFF8A8F98)
        RobotBodyState.ENABLED -> Color(0xFF2D7FF9)
        RobotBodyState.RESETTING -> Color(0xFFB45309)
        RobotBodyState.RESET -> Color(0xFF2D7FF9)
        RobotBodyState.INFERENCE -> Color(0xFF3FB950)
        RobotBodyState.UNKNOWN -> Color(0xFF8A8F98)
        RobotBodyState.STALE -> Color(0xFFB45309)
    }
    val label = "机器人状态：${ui.label}"

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFFF5F5F5))
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .semantics { contentDescription = label }
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(
            text = label,
            fontSize = 12.sp,
            color = color
        )
    }
}
