// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gamepad.controller.domain.model.InferenceRestartState
import roboparty.v1.Status.InferenceStatus

/**
 * 推理状态卡 — 主界面顶部的小条。
 *
 * 运行中/未启动只是读数；退出或启动失败时给一个手动重启入口，重启永远不自动。
 */
@Composable
fun InferenceCard(
    inference: InferenceStatus?,
    restartState: InferenceRestartState,
    motorsEnabled: Boolean,
    inferenceReady: Boolean = true,
    onRestart: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showConfirm by remember { mutableStateOf(false) }

    // 进程活着不等于在服务：就绪探测失联时 status 仍是 RUNNING，靠 fields 区分。
    val lost = inference?.state == InferenceStatus.State.STATE_RUNNING && !inferenceReady
    val exited = inference?.state == InferenceStatus.State.STATE_EXITED ||
        inference?.state == InferenceStatus.State.STATE_FAILED
    // 服务重启后推理是"已停止"而不是"崩了"，但恢复入口必须还在。
    val restartable = exited || lost ||
        inference?.state == InferenceStatus.State.STATE_STOPPED

    val label: String
    val color: Color
    when {
        restartState == InferenceRestartState.REQUESTED -> {
            label = "启动中…"
            color = Color(0xFFB45309)
        }
        restartState == InferenceRestartState.FAILED -> {
            label = "启动失败，请查看机器人日志"
            color = Color(0xFFEF4444)
        }
        lost -> {
            label = "推理失联：进程在，就绪服务无应答"
            color = Color(0xFFB45309)
        }
        inference?.state == InferenceStatus.State.STATE_FAILED -> {
            label = "推理启动失败"
            color = Color(0xFFEF4444)
        }
        inference?.state == InferenceStatus.State.STATE_EXITED -> {
            label = "推理已退出"
            color = Color(0xFFEF4444)
        }
        inference?.state == InferenceStatus.State.STATE_RUNNING -> {
            label = "推理运行中"
            color = Color(0xFF3FB950)
        }
        inference?.state == InferenceStatus.State.STATE_STOPPED -> {
            label = "推理未启动"
            color = Color(0xFF8A8F98)
        }
        inference?.state == InferenceStatus.State.STATE_STARTING -> {
            label = "推理启动中"
            color = Color(0xFFB45309)
        }
        else -> {
            // 还没收到状态，别占屏幕。
            return
        }
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFFF5F5F5))
            .padding(start = 12.dp, end = 6.dp, top = 2.dp, bottom = 2.dp)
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
        if (restartable && restartState == InferenceRestartState.IDLE) {
            TextButton(onClick = { showConfirm = true }) {
                Text(text = "重启推理", fontSize = 12.sp, color = Color(0xFF2D7FF9))
            }
        } else if (restartState == InferenceRestartState.FAILED) {
            TextButton(onClick = { showConfirm = true }) {
                Text(text = "重试", fontSize = 12.sp, color = Color(0xFF2D7FF9))
            }
        }
    }

    if (showConfirm) {
        AlertDialog(
            onDismissRequest = { showConfirm = false },
            title = { Text("重启推理") },
            text = {
                Column {
                    Text("将向机器人发送重启推理命令，继续？")
                    if (motorsEnabled) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "电机仍在使能，请确认机器人已坐下、周围无人",
                            color = Color(0xFFEF4444),
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showConfirm = false
                        onRestart()
                    }
                ) {
                    Text("确认重启")
                }
            },
            dismissButton = {
                TextButton(onClick = { showConfirm = false }) {
                    Text("取消")
                }
            }
        )
    }
}
