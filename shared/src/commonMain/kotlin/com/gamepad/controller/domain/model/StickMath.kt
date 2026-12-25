// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

import kotlin.math.hypot

/**
 * 二维摇杆向量处理。
 *
 * Android 的 MotionEvent 是按轴独立归一的：方形限位的手柄在斜向可以同时到
 * ±1，合成长度是 √2。这里统一按向量长度做径向死区和单位圆限幅，既保持
 * X:Y 比例，也让不同限位形状的手柄输出一致。
 */
object StickMath {

    const val DEFAULT_DEADZONE = 0.05f

    private const val MIN_MAGNITUDE = 1e-4f

    /**
     * 径向死区 + 缩放补偿 + 单位圆限幅。
     *
     * @param deadzone 死区半径，0 表示只做单位圆限幅
     * @return 方向不变、长度在 [0, 1] 内的二维向量
     */
    fun shape(x: Float, y: Float, deadzone: Float): Pair<Float, Float> {
        val magnitude = hypot(x, y)
        val dz = deadzone.coerceIn(0f, 0.95f)
        if (magnitude <= maxOf(dz, MIN_MAGNITUDE)) return 0f to 0f

        val scaled = (magnitude - dz) / (1f - dz)
        val k = scaled / magnitude
        return clampToUnitCircle(x * k, y * k)
    }

    /** 只把向量压回单位圆，不改比例、不加死区；用于显示兜底。 */
    fun clampToUnitCircle(x: Float, y: Float): Pair<Float, Float> {
        val magnitude = hypot(x, y)
        if (magnitude <= 1f || magnitude <= MIN_MAGNITUDE) return x to y
        return x / magnitude to y / magnitude
    }
}
