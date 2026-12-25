// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.pairing

import com.gamepad.controller.data.auth.PairingBackend
import com.gamepad.controller.data.auth.PairingSessionCoordinator
import com.gamepad.controller.data.auth.PairingUseCase
import com.gamepad.controller.domain.model.PairingEntryPolicy
import com.gamepad.controller.domain.model.PairingMethod
import com.gamepad.controller.domain.model.PairingOccupiedInfo
import com.gamepad.controller.domain.model.PairingPageMode
import com.gamepad.controller.domain.model.PairingTarget
import com.gamepad.controller.platform.currentEpochMillis
import com.gamepad.controller.presentation.components.settings.CodePairingStage
import com.gamepad.controller.presentation.components.settings.CodePairingFlow
import com.gamepad.controller.presentation.components.settings.ColorPairingFlow
import com.gamepad.controller.presentation.components.settings.ColorPairingStage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 灯色/6 位码配对页面的共享编排层（Android 与桌面前预览共用同一套状态机）。
 *
 * 负责页面模式切换（CHECKING/COLOR/CODE/OCCUPIED/IDLE）、流程结果映射（占用页、
 * 灯色不可用回退 6 位码）、切换方式、超时、重试、取消返回与“完成并连接”回调；
 * 宿主只负责端点/路由/发现列表与连接动作，界面由共享 [PairingFlowPage] 渲染。
 */
class PairingPageController(
    backend: PairingBackend,
    private val coordinator: PairingSessionCoordinator,
    private val scope: CoroutineScope,
    private val clock: () -> Long = { currentEpochMillis() },
    private val onError: (errorCode: String?) -> Unit = {},
    private val onConnectRequested: (PairingTarget, PairingUseCase.Outcome) -> Unit = { _, _ -> },
    private val onReturned: (target: PairingTarget?, wasActive: Boolean, message: String) -> Unit =
        { _, _, _ -> }
) {
    val colorFlow = ColorPairingFlow(backend, coordinator, clock)
    val codeFlow = CodePairingFlow(backend, coordinator, clock)

    private val _page = MutableStateFlow(
        PairingPageState(color = colorFlow.state.value, code = codeFlow.state.value)
    )
    val page: StateFlow<PairingPageState> = _page.asStateFlow()

    init {
        scope.launch {
            colorFlow.state.collect { state ->
                _page.update { it.copy(color = state) }
            }
        }
        scope.launch {
            codeFlow.state.collect { state ->
                _page.update { it.copy(code = state) }
            }
        }
    }

    fun nowMs(): Long = when (_page.value.mode) {
        PairingPageMode.COLOR -> colorFlow.nowMs()
        PairingPageMode.CODE -> codeFlow.nowMs()
        else -> clock()
    }

    fun showChecking(target: PairingTarget) {
        _page.value = PairingPageState(
            mode = PairingPageMode.CHECKING,
            target = target,
            color = colorFlow.state.value,
            code = codeFlow.state.value
        )
    }

    fun showOccupied(
        target: PairingTarget,
        colorSupported: Boolean = true,
        occupied: PairingOccupiedInfo?
    ) {
        _page.value = PairingPageState(
            mode = PairingPageMode.OCCUPIED,
            target = target,
            colorSupported = colorSupported,
            occupied = occupied,
            color = colorFlow.state.value,
            code = codeFlow.state.value
        )
    }

    fun clearPage() {
        _page.value = PairingPageState(
            color = colorFlow.state.value,
            code = codeFlow.state.value
        )
    }

    /** 按目标能力/提示发起配对：灯色优先，不支持时直接 6 位码。 */
    fun launchInitial(target: PairingTarget, colorSupported: Boolean, notice: String?) {
        if (PairingEntryPolicy.initialMethod(colorSupported) == PairingMethod.COLOR) {
            launchColorPairing(target, colorSupported, notice = null)
        } else {
            launchCodePairing(target, colorSupported, notice = notice)
        }
    }

    fun startVirtualPairing(target: PairingTarget, pairingMethod: String) {
        if (pairingMethod == "code") {
            launchCodePairing(target, colorSupported = true, notice = null)
        } else {
            launchColorPairing(target, colorSupported = true, notice = null)
        }
    }

    fun launchColorPairing(target: PairingTarget, colorSupported: Boolean, notice: String?) {
        colorFlow.reset()
        codeFlow.reset()
        _page.value = PairingPageState(
            mode = PairingPageMode.COLOR,
            target = target,
            colorSupported = colorSupported,
            color = colorFlow.state.value,
            code = codeFlow.state.value,
            notice = notice
        )
        scope.launch {
            colorFlow.startPairing()
            handleFlowResult(PairingMethod.COLOR, target, colorSupported)
        }
    }

    fun launchCodePairing(target: PairingTarget, colorSupported: Boolean, notice: String?) {
        colorFlow.reset()
        codeFlow.reset()
        _page.value = PairingPageState(
            mode = PairingPageMode.CODE,
            target = target,
            colorSupported = colorSupported,
            color = colorFlow.state.value,
            code = codeFlow.state.value,
            notice = notice
        )
        scope.launch {
            codeFlow.startPairing()
            handleFlowResult(PairingMethod.CODE, target, colorSupported)
        }
    }

    private fun handleFlowResult(
        method: PairingMethod,
        target: PairingTarget,
        colorSupported: Boolean
    ) {
        val errorCode = if (method == PairingMethod.COLOR) {
            colorFlow.state.value.errorCode
        } else {
            codeFlow.state.value.errorCode
        }
        val errorMessage = if (method == PairingMethod.COLOR) {
            colorFlow.state.value.error
        } else {
            codeFlow.state.value.error
        }
        if (errorCode != null && !PairingEntryPolicy.fallbackToCode(errorCode)) {
            onError(errorCode)
        }
        if (PairingEntryPolicy.isOccupiedCode(errorCode)) {
            val occupied = PairingEntryPolicy.occupiedInfo(errorCode, target.displayName)
                ?: PairingOccupiedInfo(
                    target.displayName,
                    errorMessage?.takeIf { it.isNotBlank() } ?: "设备已被其他终端占用"
                )
            if (method == PairingMethod.COLOR) {
                if (!colorFlow.state.value.busy) colorFlow.reset()
            } else if (!codeFlow.state.value.busy) {
                codeFlow.reset()
            }
            _page.update {
                it.copy(
                    mode = PairingPageMode.OCCUPIED,
                    target = target,
                    colorSupported = colorSupported,
                    occupied = occupied,
                    notice = null
                )
            }
            return
        }
        if (method == PairingMethod.COLOR && PairingEntryPolicy.fallbackToCode(errorCode)) {
            val reason = errorMessage?.takeIf { it.isNotBlank() } ?: "机器人未提供灯板能力"
            launchCodePairing(
                target = target,
                colorSupported = colorSupported,
                notice = "灯色配对不可用（$reason），已切换到 6 位配对码。"
            )
        }
    }

    fun onColorClick(color: String) {
        if (_page.value.mode != PairingPageMode.COLOR) return
        colorFlow.addColor(color)
    }

    fun onUndo() {
        if (_page.value.mode != PairingPageMode.COLOR) return
        colorFlow.undoColor()
    }

    fun onClear() {
        if (_page.value.mode != PairingPageMode.COLOR) return
        colorFlow.clearColors()
    }

    fun onReflash() {
        val page = _page.value
        val target = page.target ?: return
        if (page.mode != PairingPageMode.COLOR || page.color.busy) return
        scope.launch {
            colorFlow.replay()
            handleFlowResult(PairingMethod.COLOR, target, page.colorSupported)
        }
    }

    fun onCodeChanged(raw: String) {
        if (_page.value.mode != PairingPageMode.CODE) return
        codeFlow.updateCode(raw)
    }

    fun onSubmit() {
        val page = _page.value
        val target = page.target ?: return
        when (page.mode) {
            PairingPageMode.COLOR -> {
                if (page.color.busy) return
                scope.launch {
                    colorFlow.submit()
                    handleFlowResult(PairingMethod.COLOR, target, page.colorSupported)
                }
            }
            PairingPageMode.CODE -> {
                if (page.code.busy) return
                scope.launch {
                    codeFlow.submit()
                    handleFlowResult(PairingMethod.CODE, target, page.colorSupported)
                }
            }
            else -> Unit
        }
    }

    fun onSwitchMethod(method: PairingMethod) {
        val page = _page.value
        val target = page.target ?: return
        if (page.activeBusy) return
        if (method == PairingMethod.COLOR && !page.colorSupported) return
        if (page.mode == PairingPageMode.COLOR && method == PairingMethod.COLOR) return
        if (page.mode == PairingPageMode.CODE && method == PairingMethod.CODE) return
        scope.launch {
            when (page.mode) {
                PairingPageMode.COLOR -> {
                    val stage = colorFlow.state.value.stage
                    if (stage == ColorPairingStage.SELECTING || stage == ColorPairingStage.ERROR) {
                        val result = colorFlow.dismiss()
                        if (!result.closed) return@launch
                    }
                    colorFlow.reset()
                }
                PairingPageMode.CODE -> {
                    val stage = codeFlow.state.value.stage
                    if (stage == CodePairingStage.ENTERING || stage == CodePairingStage.ERROR) {
                        val result = codeFlow.dismiss()
                        if (!result.closed) return@launch
                    }
                    codeFlow.reset()
                }
                else -> Unit
            }
            if (method == PairingMethod.COLOR) {
                launchColorPairing(target, page.colorSupported, notice = null)
            } else {
                launchCodePairing(
                    target,
                    page.colorSupported,
                    notice = if (!page.colorSupported) page.notice else null
                )
            }
        }
    }

    fun onTimeoutCheck() {
        val page = _page.value
        val target = page.target ?: return
        scope.launch {
            when (page.mode) {
                PairingPageMode.COLOR -> {
                    if (colorFlow.checkTimeout()) {
                        handleFlowResult(PairingMethod.COLOR, target, page.colorSupported)
                    }
                }
                PairingPageMode.CODE -> {
                    if (codeFlow.checkTimeout()) {
                        handleFlowResult(PairingMethod.CODE, target, page.colorSupported)
                    }
                }
                else -> Unit
            }
        }
    }

    fun retryPairing() {
        val page = _page.value
        val target = page.target ?: return
        when (page.mode) {
            PairingPageMode.COLOR -> if (!page.color.busy) {
                launchColorPairing(target, page.colorSupported, page.notice)
            }
            PairingPageMode.CODE -> if (!page.code.busy) {
                launchCodePairing(target, page.colorSupported, page.notice)
            }
            else -> Unit
        }
    }

    fun onModalAction(action: PairingModalAction) {
        when (action) {
            PairingModalAction.NONE -> Unit
            PairingModalAction.RETURN_LIST -> returnToList()
            PairingModalAction.RETRY -> retryPairing()
            PairingModalAction.REFRESH_REPLAY -> onReflash()
            PairingModalAction.SWITCH_CODE -> onSwitchMethod(PairingMethod.CODE)
            PairingModalAction.SWITCH_COLOR -> onSwitchMethod(PairingMethod.COLOR)
            PairingModalAction.COMPLETE_CONNECT -> completePairingSuccess()
        }
    }

    fun completePairingSuccess() {
        val page = _page.value
        val target = page.target ?: return
        val outcome = page.activeSuccessOutcome ?: return
        if (page.color.busy || page.code.busy) return
        when (page.mode) {
            PairingPageMode.COLOR -> scope.launch {
                colorFlow.dismiss()
                colorFlow.reset()
            }
            PairingPageMode.CODE -> scope.launch {
                codeFlow.dismiss()
                codeFlow.reset()
            }
            else -> Unit
        }
        _page.value = PairingPageState(
            color = colorFlow.state.value,
            code = codeFlow.state.value
        )
        onConnectRequested(target, outcome)
    }

    fun returnToList() {
        val page = _page.value
        val target = page.target
        fun finish(wasActive: Boolean, message: String) {
            onReturned(target, wasActive, message)
        }
        when (page.mode) {
            PairingPageMode.COLOR -> {
                if (colorFlow.state.value.busy) return
                val wasActive = colorFlow.state.value.stage == ColorPairingStage.SELECTING
                scope.launch {
                    val result = colorFlow.dismiss()
                    if (!result.closed) return@launch
                    colorFlow.reset()
                    _page.update {
                        it.copy(
                            mode = PairingPageMode.IDLE,
                            target = null,
                            occupied = null,
                            notice = null,
                            color = colorFlow.state.value,
                            code = codeFlow.state.value
                        )
                    }
                    finish(wasActive, result.message)
                }
            }
            PairingPageMode.CODE -> {
                if (codeFlow.state.value.busy) return
                val wasActive = codeFlow.state.value.stage == CodePairingStage.ENTERING
                scope.launch {
                    val result = codeFlow.dismiss()
                    if (!result.closed) return@launch
                    codeFlow.reset()
                    _page.update {
                        it.copy(
                            mode = PairingPageMode.IDLE,
                            target = null,
                            occupied = null,
                            notice = null,
                            color = colorFlow.state.value,
                            code = codeFlow.state.value
                        )
                    }
                    finish(wasActive, result.message)
                }
            }
            else -> {
                _page.value = PairingPageState(
                    color = colorFlow.state.value,
                    code = codeFlow.state.value
                )
                finish(false, "")
            }
        }
    }

    /** 离开发现/配对路由时取消未结束会话并清空页面状态。 */
    fun leaveAndReset() {
        val page = _page.value
        when (page.mode) {
            PairingPageMode.COLOR -> {
                if (!colorFlow.state.value.busy) {
                    scope.launch {
                        colorFlow.dismiss()
                        colorFlow.reset()
                    }
                }
            }
            PairingPageMode.CODE -> {
                if (!codeFlow.state.value.busy) {
                    scope.launch {
                        codeFlow.dismiss()
                        codeFlow.reset()
                    }
                }
            }
            else -> Unit
        }
        clearPage()
    }
}
