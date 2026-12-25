// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.model

/**
 * 手柄设备配置信息
 *
 * 对应设计文档 2.3 DeviceRegistry + DeviceProfile
 * 不同品牌手柄（Xbox/PS/北通/8BitDo）的轴映射和按键码存在差异，
 * 通过 DeviceProfile 做归一化处理。
 *
 * 共享层不引用 Android MotionEvent 常量；[GamepadAxis] 的编号与 Android
 * 常用 MotionEvent 轴编号保持一致，Android 适配层仍直接读取平台轴值。
 *
 * @param deviceId 平台设备 ID（Android InputDevice ID / 桌面适配器设备 ID）
 * @param name 设备名称
 * @param vendorId 厂商 ID
 * @param productId 产品 ID
 * @param axisMap 逻辑轴 → 物理轴映射（key=逻辑轴名, value=物理轴编号）
 * @param deadzone 径向死区半径（默认 0.05，和机器人 joy_node 一致）
 * @param invertY 是否反转 Y 轴（部分手柄 Y 轴上为负）
 * @param gamma 灵敏度曲线参数（幂函数指数，1.0=线性，>1=微操区放大）
 */
data class DeviceProfile(
    val deviceId: Int,
    val name: String = "",
    val vendorId: Int = 0,
    val productId: Int = 0,
    val axisMap: Map<String, Int> = DEFAULT_AXIS_MAP,
    val deadzone: Float = DEFAULT_DEADZONE,
    val invertY: Boolean = false,
    val gamma: Float = 1.0f,
    val buttonMap: Map<Int, Int> = emptyMap() // 原始按键码 → GamepadButton.ordinal
) {
    companion object {
        const val DEFAULT_DEADZONE = 0.05f

        /** 通用轴映射：左摇杆=X/Y，右摇杆=Z/RZ，扳机=BRAKE/GAS */
        val DEFAULT_AXIS_MAP = mapOf(
            "LX" to GamepadAxis.X,
            "LY" to GamepadAxis.Y,
            "RX" to GamepadAxis.Z,
            "RY" to GamepadAxis.RZ,
            "LT" to GamepadAxis.BRAKE,
            "RT" to GamepadAxis.GAS
        )
    }

    /** 是否为通用 Profile（未匹配到特定设备） */
    val isGeneric: Boolean
        get() = vendorId == 0 && productId == 0
}

/** 共享轴编号常量（与 Android MotionEvent 常用轴编号一致，不依赖 android.view）。 */
object GamepadAxis {
    const val X = 0
    const val Y = 1
    const val Z = 11
    const val RX = 12
    const val RY = 13
    const val RZ = 14
    const val HAT_X = 15
    const val HAT_Y = 16
    const val LTRIGGER = 17
    const val RTRIGGER = 18
    const val GAS = 22
    const val BRAKE = 23
}
