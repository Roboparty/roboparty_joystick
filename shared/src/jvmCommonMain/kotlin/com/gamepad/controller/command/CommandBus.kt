// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.command

import com.gamepad.controller.domain.model.AppRoute
import com.gamepad.controller.domain.model.DiscoveryUiState
import com.gamepad.controller.domain.model.OtaState
import com.gamepad.controller.presentation.ui.UiActionNode
import com.gamepad.controller.presentation.ui.UiActionResult

/**
 * 只在 App 正在运行时才成立的命令（连接 / 输入注入）。
 *
 * 这些操作依赖 ViewModel 里的控制循环、输入合并和自动重连，广播接收器
 * 起不了它们，所以必须交给正在跑的界面进程。
 *
 * 实现依赖主线程：接收器在 onReceive 里调用，ViewModel 会直接改 UiState、
 * InputMerger 和 Compose 状态。
 */
interface LiveSession {
    /** adb 改过地址或熄屏设置后，把界面状态重新对齐到持久化值。 */
    fun refreshConfig()

    fun connect(host: String?, port: Int?): CommandReply
    fun disconnect(): CommandReply
    fun inject(input: InjectedInput): CommandReply

    /** 人工重启推理：和界面上的"重启推理"走同一条命令。 */
    fun inferenceStart(policy: String): CommandReply

    /** 关于设备：触发读取 / 返回最近一次读取结果（adb 联调用）。 */
    fun refreshAbout()
    fun aboutSummary(): CommandReply

    /** T-02/T-03a 发现流程：与界面共用同一 ViewModel/DiscoveryUiState。 */
    fun discoverState(): DiscoveryUiState?
    fun discoverScan(): CommandReply
    fun discoverSelect(ssid: String): CommandReply
    fun discoverConnect(ssid: String, password: String?, remember: Boolean?): CommandReply
    fun discoverPassword(password: String, remember: Boolean?): CommandReply
    fun discoverCancelPassword(): CommandReply

    /** T-03/T-03x/T-03s/T-23 确认页：与界面共用同一 ConfirmFlowState/门禁/连接管理。 */
    fun confirmSnapshot(): ConfirmCommandSnapshot?
    fun confirmStart(): CommandReply
    fun confirmRetry(): CommandReply
    fun confirmOpenCurrent(): CommandReply
    fun confirmEnd(): CommandReply
    fun confirmCheck(
        minProtocolVersion: Int?,
        additionalRequiredFeature: String?,
        speedFault: Boolean
    ): CommandReply

    /** 手柄设置振动提示：与设置页共用 HapticsSettingStore / ViewModel 状态。 */
    fun hapticsSnapshot(): Boolean
    fun setHapticsEnabled(enabled: Boolean)

    /** 调试电池 SOC 注入（仅 debug 命令使用，不持久化、不改真实遥测）。 */
    fun batterySnapshot(): BatteryCommandSnapshot?
    fun setDebugBatterySoc(percent: Float)
    fun clearDebugBatterySoc()

    /** 首次安全须知：与界面共用 SafetyNoticeState + 按机器人/版本持久化。 */
    fun safetySnapshot(): SafetyCommandSnapshot?
    fun safetyReset(): CommandReply

    /** 停止四阶段/报错保护/结束控制/重新同步（与界面共享同一状态机）。 */
    fun stopSnapshot(): StopCommandSnapshot?
    fun stopRequest(): CommandReply
    fun stopResync(): CommandReply
    fun stopClear(): CommandReply
    fun stopEnd(): CommandReply
    fun stopEndConfirm(): CommandReply
    fun stopAbHold(holdMs: Long): CommandReply

    /** 旧诊断入口的实时遥测/输入快照（只读，不伪造数据）。 */
    fun diagnosticSnapshot(): DiagnosticCommandSnapshot

    /** 旧 OTA 设置页：与 ViewModel 中 OtaManager 共用状态。 */
    fun otaSnapshot(): OtaState
    fun otaCheck()
    fun otaDownload()
    fun otaInstall()

    /** 调试/自动化切页：读取当前路由、走同一路由 reducer 切换页面。 */
    fun uiSnapshot(): UiNavigationSnapshot?
    fun navigateUi(route: AppRoute, settingsTab: String?): UiNavigationSnapshot?

    /** 调试/自动化 UI 语义动作：当前会话注册表节点与实际回调（在 UI 主线程执行）。 */
    fun uiNodes(prefix: String?): List<UiActionNode>? = null
    fun uiClick(id: String): UiActionResult = UiActionResult.NotFound(id, emptyList())
    fun uiInput(id: String, text: String): UiActionResult = UiActionResult.NotInput(id)
}

/**
 * 广播与 ViewModel 之间的单槽。ViewModel 在 init 注册、onCleared 注销；
 * 没有注册就说明 App 没在运行（或界面已退）。
 */
class CommandBus {

    @Volatile
    private var current: LiveSession? = null

    fun register(session: LiveSession) {
        current = session
    }

    fun unregister(session: LiveSession) {
        if (current === session) current = null
    }

    fun session(): LiveSession? = current
}
