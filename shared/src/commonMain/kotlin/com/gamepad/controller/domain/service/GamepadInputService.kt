// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.service

import com.gamepad.controller.data.model.DeviceProfile
import com.gamepad.controller.domain.model.RawInput
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * 输入服务接口
 *
 * 对应设计文档 ③ 输入适配层 GamepadInputManager
 * 封装平台输入设备 API（Android InputDevice / 桌面键盘与 Jamepad），提供：
 * - 设备发现与热插拔监听
 * - 原始输入事件流（按键/摇杆轴统一封装为 RawInput）
 * - 多输入设备管理与主设备切换
 * - 同步输入回调（业务链路必须同步处理最新输入）
 */
interface GamepadInputService {

    /**
     * 原始输入事件流
     *
     * 所有输入事件（轴/按键）统一封装为 RawInput 后推送到此 Flow
     * ViewModel 订阅后做死区过滤、归一化、节流
     */
    fun rawInputFlow(): Flow<RawInput>

    /**
     * 当前活跃输入设备
     *
     * 多设备场景下，以"最近产生有效输入的 deviceId"为活跃设备
     * UI 层通过 StateFlow 展示当前活跃设备信息
     */
    val activeDevice: StateFlow<DeviceProfile?>

    /**
     * 当前是否存在实体手柄（掌机内置或外接，含热插拔）。
     * UI 的键帽提示与手柄焦点导航只依赖它，不依赖掌机/平板标签。
     */
    val hasGamepad: StateFlow<Boolean>

    /**
     * 已连接的输入设备列表
     */
    fun connectedDevices(): List<DeviceProfile>

    /**
     * 开始监听输入
     *
     * 应在 Activity.onCreate() 或 ViewModel.init{} 中调用
     * 注册热插拔监听
     */
    fun startListening()

    /**
     * 停止监听输入
     *
     * 应在 Activity.onDestroy() 中调用
     */
    fun stopListening()

    /**
     * 同步输入回调：产生 RawInput 时立即回调（不等待 Flow 调度）。
     * 桌面/Android 业务链路共用同一回调入口，不再依赖具体实现类型强转。
     */
    fun setInputCallback(callback: ((RawInput) -> Unit)?)

    /**
     * 焦点丢失/输入中断：释放全部按住的按键与摇杆输入，不触发新的按键动作。
     */
    fun releaseAll() {}

    /**
     * 设置输入设备断开回调
     */
    fun setDeviceChangeListener(listener: DeviceChangeListener?)

    /** 输入设备断开监听器 */
    fun interface DeviceChangeListener {
        fun onDeviceRemoved(deviceId: Int)
    }
}
