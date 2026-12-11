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
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gamepad.controller.domain.model.InputSourceId
import com.gamepad.controller.domain.model.UiState
import com.gamepad.controller.presentation.state.StickState
import java.util.Locale
import kotlin.math.roundToInt

/** 输入调试浮层：显示当前触发的按键、扳机和摇杆轴。 */
@Composable
fun DebugInputOverlay(
    uiState: UiState,
    sticks: StickState,
    modifier: Modifier = Modifier
) {
    val pressed = uiState.pressedButtons
    // 按键/扳机/摇杆都合并到一行；只显示非 0 的项，轴量化到 0.01 再重组。
    val axesText by remember(sticks) {
        derivedStateOf {
            fun q(v: Float) = (v * 100).roundToInt() / 100f
            buildList {
                val lt = q(sticks.leftTrigger)
                if (lt != 0f) add(String.format(Locale.US, "LT%.2f", lt))
                val rt = q(sticks.rightTrigger)
                if (rt != 0f) add(String.format(Locale.US, "RT%.2f", rt))
                val lx = q(sticks.leftX)
                val ly = q(sticks.leftY)
                if (lx != 0f || ly != 0f) add(String.format(Locale.US, "L %.2f %.2f", lx, ly))
                val rx = q(sticks.rightX)
                val ry = q(sticks.rightY)
                if (rx != 0f || ry != 0f) add(String.format(Locale.US, "R %.2f %.2f", rx, ry))
            }.joinToString(" ")
        }
    }
    val buttonText = pressed
        .filterNot { it.isTrigger }
        .joinToString(" ") { it.name.removePrefix("DPAD_") }
    val inputText = listOf(buttonText, axesText).filter { it.isNotEmpty() }
        .joinToString("  ")
        .ifEmpty { "—" }
    Surface(
        color = Color(0xCC101820),
        shape = RoundedCornerShape(10.dp),
        modifier = modifier.width(320.dp)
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
                    when (sticks.inputSource) {
                        InputSourceId.Virtual -> "虚拟摇杆"
                        InputSourceId.Command -> "adb 注入"
                        is InputSourceId.Device -> uiState.deviceName.ifBlank { "输入设备" }
                        null -> "输入设备"
                    },
                    color = Color(0xFFB0BEC5),
                    fontSize = 9.sp
                )
            }
            Text(
                "触发: " + inputText,
                color = Color(0xFFFFD54F),
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}
