// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gamepad.controller.domain.model.UiState

/** 输入调试浮层：显示当前按下的逻辑按键。 */
@Composable
fun DebugInputOverlay(uiState: UiState, modifier: Modifier = Modifier) {
    val pressed = uiState.pressedButtons
    Surface(
        color = Color(0xCC101820),
        shape = RoundedCornerShape(10.dp),
        modifier = modifier.width(280.dp)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "输入调试",
                    color = Color(0xFF7CFF7C),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    uiState.deviceName.ifBlank { "手柄" },
                    color = Color(0xFFB0BEC5),
                    fontSize = 9.sp
                )
            }
            Text(
                "按下: " + if (pressed.isEmpty()) "—" else pressed.joinToString(" ") { it.name },
                color = Color(0xFFFFD54F),
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}
