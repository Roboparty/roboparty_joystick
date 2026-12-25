// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.sp
import androidx.compose.ui.input.pointer.pointerInput
import com.gamepad.controller.domain.model.StickMath

/**
 * 平板/掌机统一的扁平方形转向触控区（RP UX/UI 预览 320×160 比例）。
 *
 * 旋钮/箭头由合并后的转向量驱动：触屏拖动与实体 LT/RT 连续量都写入同一对虚拟扳机，
 * 因此实体扳机也会推动旋钮；左右箭头正下方内嵌 LT/RT 键帽与模拟量条。
 */
@Composable
fun SteerPad(
    enabled: Boolean,
    onYaw: (Float) -> Unit,
    onRelease: () -> Unit,
    modifier: Modifier = Modifier,
    leftTrigger: () -> Float = { 0f },
    rightTrigger: () -> Float = { 0f },
    onBlockedInteraction: () -> Unit = {}
) {
    val activeColor = Color(0xFF3B82F6)
    val arrowIdle = Color(0xFF7A889E)
    val arrowActive = Color(0xFF60A5FA)
    val brandActive = Color(0xFF3567F6)
    val textMeasurer = rememberTextMeasurer()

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
                    val (shaped, _) = StickMath.shape(raw, 0f, StickMath.DEFAULT_DEADZONE)
                    onYaw(shaped)
                }
                detectDragGestures(
                    onDragStart = { offset -> emit(offset.x) },
                    onDrag = { change, _ ->
                        change.consume()
                        emit(change.position.x)
                    },
                    onDragEnd = { onRelease() },
                    onDragCancel = { onRelease() }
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
        val lt = leftTrigger().coerceIn(0f, 1f)
        val rt = rightTrigger().coerceIn(0f, 1f)
        val yaw = (rt - lt).coerceIn(-1f, 1f)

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
                Offset(52f * sx, 62f * sy),
                Offset(40f * sx, 74f * sy),
                Offset(52f * sx, 86f * sy)
            ),
            yaw < -0.16f
        )
        chevron(
            listOf(
                Offset(268f * sx, 62f * sy),
                Offset(280f * sx, 74f * sy),
                Offset(268f * sx, 86f * sy)
            ),
            yaw > 0.16f
        )

        val clampX = yaw.coerceIn(-1f, 1f)
        val magnitude = kotlin.math.abs(clampX)
        val knobCx = cx + clampX * (76f * sx)
        val knobR = 38f * unit
        if (magnitude > 0.06f) {
            drawLine(
                color = activeColor.copy(alpha = 0.45f + magnitude * 0.55f),
                start = Offset(cx, cy),
                end = Offset(knobCx, cy),
                strokeWidth = 6f * unit,
                cap = StrokeCap.Round
            )
        }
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
        val coreR = 18f * unit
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

        // 左右箭头正下方的 LT/RT 键帽（绘制在旋钮之上，满偏也不遮挡指示）。
        fun DrawScope.drawTriggerKeycap(label: String, centerDesignX: Float, value: Float) {
            val kw = 48f * sx
            val kh = 24f * sy
            val kx = centerDesignX * sx - kw / 2f
            val ky = 100f * sy
            val pressed = value > 0.06f
            val corner = CornerRadius(7f * unit, 7f * unit)
            drawRoundRect(
                color = if (pressed) {
                    if (value > 0.94f) Color(0xFF1D4ED8) else Color(0xFF2563EB)
                } else {
                    Color(0xFF18202F)
                },
                topLeft = Offset(kx, ky),
                size = Size(kw, kh),
                cornerRadius = corner
            )
            drawRoundRect(
                color = if (pressed) Color(0xFF93C5FD) else Color(0xFF303D52),
                topLeft = Offset(kx, ky),
                size = Size(kw, kh),
                cornerRadius = corner,
                style = Stroke(width = 1.2f * unit)
            )
            val textColor = if (pressed) Color.White else Color(0xFF7A889E)
            val layout = textMeasurer.measure(
                text = label,
                style = TextStyle(
                    color = textColor,
                    fontSize = (14f * unit / density).sp,
                    fontWeight = FontWeight.Bold
                )
            )
            drawText(
                textLayoutResult = layout,
                topLeft = Offset(
                    centerDesignX * sx - layout.size.width / 2f,
                    ky + kh / 2f - layout.size.height / 2f
                )
            )
            if (pressed) {
                val bw = kw
                val bh = 3f * unit
                val bx = kx
                val by = ky + kh + 3f * unit
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.14f),
                    topLeft = Offset(bx, by),
                    size = Size(bw, bh),
                    cornerRadius = CornerRadius(bh / 2f, bh / 2f)
                )
                drawRoundRect(
                    color = Color(0xFF93C5FD),
                    topLeft = Offset(bx, by),
                    size = Size(maxOf(3f * unit, bw * value.coerceIn(0f, 1f)), bh),
                    cornerRadius = CornerRadius(bh / 2f, bh / 2f)
                )
            }
        }
        drawTriggerKeycap("LT", 46f, lt)
        drawTriggerKeycap("RT", 274f, rt)
    }
}
