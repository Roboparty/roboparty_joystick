// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.components.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gamepad.controller.data.settings.SystemScreenTimeout
import com.gamepad.controller.presentation.components.settings.navigation.settingsNavItem

/**
 * 屏幕设置
 *
 * 熄屏超时：直接写入系统 `Settings.System.SCREEN_OFF_TIMEOUT`，由系统计时；
 * 操作中由 KEEP_SCREEN_ON 保持亮屏。“关（常亮）”只让 App 在前台常亮。
 */
@Composable
fun ScreenSettings(
    timeoutMs: Long,
    onTimeoutChanged: (Long) -> Unit,
    modifier: Modifier = Modifier,
    writable: Boolean = true
) {
    val packageName = LocalContext.current.packageName
    Column(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = "屏幕设置",
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            color = Color(0xFF1A1A2E)
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xFFF8F9FA))
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = "熄屏超时",
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                color = Color(0xFF1A1A2E)
            )

            SCREEN_TIMEOUT_OPTIONS.forEach { option ->
                val itemId = "screen-timeout-${option.ms}"
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .settingsNavItem(
                            id = itemId,
                            shape = RoundedCornerShape(8.dp),
                            onConfirm = { onTimeoutChanged(option.ms) }
                        )
                        .clickable { onTimeoutChanged(option.ms) }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    RadioButton(
                        selected = timeoutMs == option.ms,
                        onClick = { onTimeoutChanged(option.ms) },
                        colors = RadioButtonDefaults.colors(
                            selectedColor = Color(0xFF2D7FF9)
                        )
                    )
                    Text(
                        text = option.label,
                        fontSize = 15.sp,
                        color = Color(0xFF1A1A2E)
                    )
                }
            }

            Text(
                text = "直接写入系统熄屏时间；停止操作后由系统计时，摇杆偏移或按键按住时不熄屏。" +
                    "选“关（常亮）”时仅 App 在前台保持常亮。",
                fontSize = 12.sp,
                color = Color(0xFF999999),
                modifier = Modifier.padding(top = 8.dp)
            )

            if (!writable) {
                Text(
                    text = "未获得“修改系统设置”权限，无法修改有限熄屏时间。" +
                        "请执行 ${SystemScreenTimeout.grantCommand(packageName)}，" +
                        "或在系统设置中允许“修改系统设置”。",
                    fontSize = 12.sp,
                    color = Color(0xFFE5484D),
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
        }
    }
}

private data class ScreenTimeoutOption(val ms: Long, val label: String)

/** 与 MANGMI AIR X（Android 14）系统“屏幕 → 熄屏超时”的 7 档一致，外加 App 前台常亮。 */
private val SCREEN_TIMEOUT_OPTIONS = listOf(
    ScreenTimeoutOption(0L, "关（常亮）"),
    ScreenTimeoutOption(15_000L, "15 秒"),
    ScreenTimeoutOption(30_000L, "30 秒"),
    ScreenTimeoutOption(60_000L, "1 分钟"),
    ScreenTimeoutOption(2 * 60_000L, "2 分钟"),
    ScreenTimeoutOption(5 * 60_000L, "5 分钟"),
    ScreenTimeoutOption(10 * 60_000L, "10 分钟"),
    ScreenTimeoutOption(30 * 60_000L, "30 分钟")
)
