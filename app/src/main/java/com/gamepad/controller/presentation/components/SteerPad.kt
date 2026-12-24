// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import com.gamepad.controller.data.model.DeviceProfile
import com.gamepad.controller.domain.model.StickMath

/**
 * 平板/掌机统一的扁平方形转向触控区（RP UX/UI 预览 320×160 比例）。
 *
 * 只保留左右方向提示，拖动连续输出 -1~1 的转向量以支持转向速度控制；
 * 掌机实体 LT/RT 扳机仍由手柄输入链路独立处理。
 */
@Composable
fun SteerPad(
    enabled: Boolean,
    onYaw: (Float) -> Unit,
    onRelease: () -> Unit,
    modifier: Modifier = Modifier,
    onBlockedInteraction: () -> Unit = {}
) {
    var dragX by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(enabled) {
        if (!enabled) dragX = 0f
    }
    val activeColor = Color(0xFF3B82F6)
    val arrowIdle = Color(0xFF7A889E)
    val arrowActive = Color(0xFF60A5FA)
    val brandActive = Color(0xFF3567F6)

    Canvas(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.42f)
            .pointerInput(enabled) {
                if (!enabled) {
                    detectTapGestures(onPress = { onBlockedInteraction() })
                    return@pointerInput
                }
                val cx = size.width / 2f
                val travel = size.width * (88f / 320f)
                fun emit(x: Float) {
                    val raw = ((x - cx) / travel).coerceIn(-1f, 1f)
                    val (shaped, _) = StickMath.shape(raw, 0f, DeviceProfile.DEFAULT_DEADZONE)
                    dragX = shaped
                    onYaw(dragX)
                }
                detectDragGestures(
                    onDragStart = { offset -> emit(offset.x) },
                    onDrag = { change, _ ->
                        change.consume()
                        emit(change.position.x)
                    },
                    onDragEnd = {
                        dragX = 0f
                        onRelease()
                    },
                    onDragCancel = {
                        dragX = 0f
                        onRelease()
                    }
                )
            }
    ) {
        val w = size.width
        val h = size.height
        val sx = w / 320f
        val sy = h / 160f
        val unit = minOf(sx, sy)
        val cy = h / 2f
        val cx = w / 2f

        // 外框底盘：径向渐变 + 描边
        drawRoundRect(
            brush = Brush.radialGradient(
                colors = listOf(Color(0xFF1A2233), Color(0xFF0E131D)),
                center = Offset(cx, h * 0.35f),
                radius = w * 0.72f
            ),
            topLeft = Offset(4f * sx, 4f * sy),
            size = Size(312f * sx, 152f * sy),
            cornerRadius = CornerRadius(34f * unit, 34f * unit)
        )
        drawRoundRect(
            color = Color.White.copy(alpha = 0.09f),
            topLeft = Offset(4f * sx, 4f * sy),
            size = Size(312f * sx, 152f * sy),
            cornerRadius = CornerRadius(34f * unit, 34f * unit),
            style = Stroke(width = 1.5f * unit)
        )
        // 虚线内环
        drawRoundRect(
            color = Color.White.copy(alpha = 0.06f),
            topLeft = Offset(18f * sx, 18f * sy),
            size = Size(284f * sx, 124f * sy),
            cornerRadius = CornerRadius(24f * unit, 24f * unit),
            style = Stroke(
                width = 1.5f * unit,
                pathEffect = PathEffect.dashPathEffect(
                    floatArrayOf(1.5f * unit, 10f * unit)
                )
            )
        )
        // 水平轨道
        drawRoundRect(
            color = Color(0xAD080C14),
            topLeft = Offset(74f * sx, 56f * sy),
            size = Size(172f * sx, 48f * sy),
            cornerRadius = CornerRadius(24f * unit, 24f * unit)
        )
        drawRoundRect(
            color = Color.White.copy(alpha = 0.07f),
            topLeft = Offset(74f * sx, 56f * sy),
            size = Size(172f * sx, 48f * sy),
            cornerRadius = CornerRadius(24f * unit, 24f * unit),
            style = Stroke(width = 1.2f * unit)
        )
        drawLine(
            color = Color.White.copy(alpha = 0.18f),
            start = Offset(cx, 64f * sy),
            end = Offset(cx, 96f * sy),
            strokeWidth = 1.5f * unit,
            cap = StrokeCap.Round
        )
        // 左右方向提示
        fun chevron(points: List<Offset>, highlighted: Boolean) {
            val color = if (highlighted) arrowActive else arrowIdle
            for (i in 0 until points.lastIndex) {
                drawLine(
                    color = color,
                    start = points[i],
                    end = points[i + 1],
                    strokeWidth = 2.5f * unit,
                    cap = StrokeCap.Round
                )
            }
        }
        chevron(
            listOf(
                Offset(56f * sx, 64f * sy),
                Offset(44f * sx, 76f * sy),
                Offset(56f * sx, 88f * sy)
            ),
            dragX < -0.16f
        )
        chevron(
            listOf(
                Offset(264f * sx, 64f * sy),
                Offset(276f * sx, 76f * sy),
                Offset(264f * sx, 88f * sy)
            ),
            dragX > 0.16f
        )

        val clampX = dragX.coerceIn(-1f, 1f)
        val magnitude = kotlin.math.abs(clampX)
        val knobCx = cx + clampX * (88f * sx)
        if (magnitude > 0.06f) {
            drawLine(
                color = activeColor.copy(alpha = 0.45f + magnitude * 0.55f),
                start = Offset(cx, cy),
                end = Offset(knobCx, cy),
                strokeWidth = 6f * unit,
                cap = StrokeCap.Round
            )
        }

        val knobR = 44f * unit
        // 旋钮投影
        drawCircle(
            color = Color.Black.copy(alpha = 0.46f),
            radius = knobR,
            center = Offset(knobCx, cy + 8f * unit)
        )
        if (magnitude > 0.06f) {
            drawCircle(color = brandActive, radius = knobR, center = Offset(knobCx, cy))
        } else {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFF394865),
                        Color(0xFF202B3F),
                        Color(0xFF151D2B)
                    ),
                    center = Offset(knobCx, cy - knobR * 0.24f),
                    radius = knobR * 1.15f
                ),
                radius = knobR,
                center = Offset(knobCx, cy)
            )
        }
        drawCircle(
            color = if (magnitude > 0.06f) {
                Color(0xFF6F93F9).copy(alpha = 0.92f)
            } else {
                Color.White.copy(alpha = 0.16f)
            },
            radius = knobR,
            center = Offset(knobCx, cy),
            style = Stroke(width = 1.5f * unit)
        )
        // 内芯 + 左右双竖线
        val coreR = 20f * unit
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0x14FFFFFF), Color(0x33000000)),
                center = Offset(knobCx, cy - coreR * 0.3f),
                radius = coreR * 1.2f
            ),
            radius = coreR,
            center = Offset(knobCx, cy)
        )
        drawCircle(
            color = Color.White.copy(alpha = 0.10f),
            radius = coreR,
            center = Offset(knobCx, cy),
            style = Stroke(width = 1.5f * unit)
        )
        val barDx = coreR * 0.45f
        val barHalf = coreR * 0.34f
        drawLine(
            color = Color.White.copy(alpha = 0.22f),
            start = Offset(knobCx - barDx, cy - barHalf),
            end = Offset(knobCx - barDx, cy + barHalf),
            strokeWidth = 2f * unit,
            cap = StrokeCap.Round
        )
        drawLine(
            color = Color.White.copy(alpha = 0.22f),
            start = Offset(knobCx + barDx, cy - barHalf),
            end = Offset(knobCx + barDx, cy + barHalf),
            strokeWidth = 2f * unit,
            cap = StrokeCap.Round
        )
    }
}
