// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.stage

/** 首页/控制页相机视图状态（与原型 initRP1Viewer 一致）。 */
data class StageView(
    val yaw: Double = DEFAULT_YAW,
    val pitch: Double = DEFAULT_PITCH,
    val zoom: Double = 1.0,
    val pan: Double = 0.0
) {
    companion object {
        const val DEFAULT_YAW = -0.46
        const val DEFAULT_PITCH = 0.038
        const val DEFAULT_ZOOM = 1.0
    }
}
