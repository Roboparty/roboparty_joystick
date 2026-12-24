// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.components

import android.util.Log
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import com.gamepad.controller.data.service.StickLatencyProbe
import com.gamepad.controller.domain.model.StickMath
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 摇杆可视化圆盘 — 按 RP UX/UI HTML 原型的玻璃底盘/虚线环/方向箭头/内芯旋钮重绘。
 *
 * 双向交互：
 * - 实时反映手柄摇杆位置（stickX, stickY）
 * - 触屏拖拽圆盘可发送摇杆控制（onMove / onRelease）
 */
@Composable
fun JoystickDisc(
    stickX: () -> Float,
    stickY: () -> Float,
    onMove: (Float, Float) -> Unit = { _, _ -> },
    onRelease: () -> Unit = {},
    modifier: Modifier = Modifier,
    label: String = "",
    enabled: Boolean = true,
    onBlockedInteraction: () -> Unit = {},
    @Suppress("UNUSED_PARAMETER") darkTheme: Boolean = false
) {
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
                val half = min(size.width, size.height) / 2f
                val travel = half * 0.55f
                val cx = size.width / 2f
                val cy = size.height / 2f

                fun emit(x: Float, y: Float) {
                    val dx = x - cx
                    val dy = y - cy
                    val dist = sqrt(dx * dx + dy * dy)
                    val clampedDist = min(dist, travel)
                    val angle = atan2(dy, dx)
                    onMove(
                        cos(angle) * clampedDist / travel,
                        sin(angle) * clampedDist / travel
                    )
                }

                detectDragGestures(
                    onDragStart = { offset -> emit(offset.x, offset.y) },
                    onDrag = { change, _ ->
                        change.consume()
                        emit(change.position.x, change.position.y)
                    },
                    onDragEnd = { onRelease() },
                    onDragCancel = { onRelease() }
                )
            }
    ) {
        val half = min(size.width, size.height) / 2f
        val unit = half / 160f
        val cx = size.width / 2f
        val cy = size.height / 2f
        val wellR = 154f * unit
        val travel = 88f * unit
        val knobR = 60f * unit

        // 底盘：径向渐变 + 外描边
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0xFF1A2233), Color(0xFF0E131D)),
                center = Offset(cx, cy - 24f * unit),
                radius = wellR * 1.25f
            ),
            radius = wellR,
            center = Offset(cx, cy)
        )
        drawCircle(
            color = Color.White.copy(alpha = 0.09f),
            radius = wellR,
            center = Offset(cx, cy),
            style = Stroke(width = 1.5f * unit)
        )

        // 虚线内环 + 内圈
        drawCircle(
            color = Color.White.copy(alpha = 0.06f),
            radius = 144f * unit,
            center = Offset(cx, cy),
            style = Stroke(
                width = 1.5f * unit,
                pathEffect = PathEffect.dashPathEffect(
                    floatArrayOf(1.5f * unit, 11.06f * unit)
                )
            )
        )
        drawCircle(
            color = Color.White.copy(alpha = 0.05f),
            radius = 110f * unit,
            center = Offset(cx, cy),
            style = Stroke(width = 1f * unit)
        )

        // 中心十字准星
        val crossColor = Color.White.copy(alpha = 0.09f)
        drawLine(
            crossColor,
            Offset(cx - 12f * unit, cy),
            Offset(cx + 12f * unit, cy),
            strokeWidth = 1.2f * unit,
            cap = StrokeCap.Round
        )
        drawLine(
            crossColor,
            Offset(cx, cy - 12f * unit),
            Offset(cx, cy + 12f * unit),
            strokeWidth = 1.2f * unit,
            cap = StrokeCap.Round
        )

        val (clampedX, clampedY) = StickMath.clampToUnitCircle(
            stickX().coerceIn(-1f, 1f),
            stickY().coerceIn(-1f, 1f)
        )
        val magnitude = min(1f, sqrt(clampedX * clampedX + clampedY * clampedY))
        val active = magnitude > 0.06f

        // 上下左右方向箭头（激活方向高亮）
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
                Offset(cx - 12f * unit, cy - 116f * unit),
                Offset(cx, cy - 128f * unit),
                Offset(cx + 12f * unit, cy - 116f * unit)
            ),
            clampedY < -0.18f
        )
        chevron(
            listOf(
                Offset(cx - 12f * unit, cy + 116f * unit),
                Offset(cx, cy + 128f * unit),
                Offset(cx + 12f * unit, cy + 116f * unit)
            ),
            clampedY > 0.18f
        )
        chevron(
            listOf(
                Offset(cx - 116f * unit, cy - 12f * unit),
                Offset(cx - 128f * unit, cy),
                Offset(cx - 116f * unit, cy + 12f * unit)
            ),
            clampedX < -0.18f
        )
        chevron(
            listOf(
                Offset(cx + 116f * unit, cy - 12f * unit),
                Offset(cx + 128f * unit, cy),
                Offset(cx + 116f * unit, cy + 12f * unit)
            ),
            clampedX > 0.18f
        )

        val knobCx = cx + clampedX * travel
        val knobCy = cy + clampedY * travel

        StickLatencyProbe.onDraw(label, clampedX, clampedY)?.let { Log.d("StickLatency", it) }

        // 激活弧 + 中心连线
        if (active) {
            val deg = Math.toDegrees(
                atan2((clampedX * travel).toDouble(), (clampedY * travel).toDouble())
            ).toFloat()
            // HTML 角度以正上方为 0，顺时针为正；Compose drawArc 以正右方为 0，顺时针为正。
            val screenDeg = deg - 90f
            val spread = 18f + magnitude * 28f
            drawArc(
                color = activeColor.copy(alpha = 0.35f + magnitude * 0.65f),
                startAngle = screenDeg - spread,
                sweepAngle = spread * 2f,
                useCenter = false,
                topLeft = Offset(cx - 144f * unit, cy - 144f * unit),
                size = androidx.compose.ui.geometry.Size(288f * unit, 288f * unit),
                style = Stroke(width = 4f * unit, cap = StrokeCap.Round)
            )
            drawLine(
                color = activeColor.copy(alpha = 0.25f + magnitude * 0.5f),
                start = Offset(cx, cy),
                end = Offset(knobCx, knobCy),
                strokeWidth = 3f * unit,
                cap = StrokeCap.Round
            )
        }

        // 旋钮投影
        drawCircle(
            color = Color.Black.copy(alpha = 0.46f),
            radius = knobR,
            center = Offset(knobCx, knobCy + 10f * unit)
        )

        // 旋钮本体：常态径向渐变，激活态品牌蓝
        if (active) {
            drawCircle(
                color = brandActive,
                radius = knobR,
                center = Offset(knobCx, knobCy)
            )
        } else {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFF394865),
                        Color(0xFF202B3F),
                        Color(0xFF151D2B)
                    ),
                    center = Offset(knobCx, knobCy - knobR * 0.24f),
                    radius = knobR * 1.15f
                ),
                radius = knobR,
                center = Offset(knobCx, knobCy)
            )
        }
        drawCircle(
            color = if (active) {
                Color(0xFF6F93F9).copy(alpha = 0.92f)
            } else {
                Color.White.copy(alpha = 0.16f)
            },
            radius = knobR,
            center = Offset(knobCx, knobCy),
            style = Stroke(width = 1.5f * unit)
        )

        // 内芯
        val coreR = 28f * unit
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0x14FFFFFF), Color(0x33000000)),
                center = Offset(knobCx, knobCy - coreR * 0.3f),
                radius = coreR * 1.2f
            ),
            radius = coreR,
            center = Offset(knobCx, knobCy)
        )
        drawCircle(
            color = Color.White.copy(alpha = 0.10f),
            radius = coreR,
            center = Offset(knobCx, knobCy),
            style = Stroke(width = 1.5f * unit)
        )
    }
}
