// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.state

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.gamepad.controller.data.model.packet.AxesState
import com.gamepad.controller.domain.model.InputSourceId

/**
 * 摇杆实时位置（-1~1，扳机 0~1）。
 *
 * 单独于 UiState 存在：输入设备 121Hz 上报，写进 UiState 会让整个 MainScreen 每秒重组
 * 一百多次。这里的值只在绘制阶段读取，更新只触发重绘，不触发重组。
 */
@Stable
class StickState {

    var leftX by mutableFloatStateOf(0f)
        private set

    var leftY by mutableFloatStateOf(0f)
        private set

    var rightX by mutableFloatStateOf(0f)
        private set

    var rightY by mutableFloatStateOf(0f)
        private set

    var leftTrigger by mutableFloatStateOf(0f)
        private set

    var rightTrigger by mutableFloatStateOf(0f)
        private set

    /** 最近一次输入的来源；输入调试浮层用它区分虚拟摇杆和输入设备。 */
    var inputSource by mutableStateOf<InputSourceId?>(null)
        private set

    fun markInputSource(source: InputSourceId) {
        inputSource = source
    }

    fun applyAxes(axes: AxesState) {
        leftX = axes.lx
        leftY = axes.ly
        rightX = axes.rx
        rightY = axes.ry
        leftTrigger = axes.lt
        rightTrigger = axes.rt
    }
}
