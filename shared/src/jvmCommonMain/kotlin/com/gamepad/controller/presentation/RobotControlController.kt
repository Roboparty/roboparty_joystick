// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation

import com.gamepad.controller.data.model.enums.ConnectionStatus
import com.gamepad.controller.data.model.enums.GamepadButton
import com.gamepad.controller.data.model.packet.AxesState
import com.gamepad.controller.data.model.packet.ControlPacket
import com.gamepad.controller.domain.model.AbComboArbiter
import com.gamepad.controller.domain.model.AbComboEvent
import com.gamepad.controller.domain.model.AbComboHoldUi
import com.gamepad.controller.domain.model.AppRoute
import com.gamepad.controller.domain.model.ConfirmFlowEvent
import com.gamepad.controller.domain.model.ConfirmFlowReducer
import com.gamepad.controller.domain.model.ConfirmFlowState
import com.gamepad.controller.domain.model.ControlCameraView
import com.gamepad.controller.domain.model.ControlConfirmRequest
import com.gamepad.controller.domain.model.ControlInputSafetyPolicy
import com.gamepad.controller.domain.model.ControlModeOption
import com.gamepad.controller.domain.model.ControlPendingRequest
import com.gamepad.controller.domain.model.ControlSnapshot
import com.gamepad.controller.domain.model.ControlStep
import com.gamepad.controller.domain.model.ControlWorkspaceInput
import com.gamepad.controller.domain.model.ControlWorkspacePolicy
import com.gamepad.controller.domain.model.ControlWorkspaceUi
import com.gamepad.controller.domain.model.EndControlEvent
import com.gamepad.controller.domain.model.EndControlReducer
import com.gamepad.controller.domain.model.EndControlState
import com.gamepad.controller.domain.model.EndControlStep
import com.gamepad.controller.domain.model.EndControlSessionPolicy
import com.gamepad.controller.domain.model.EndControlEffect
import com.gamepad.controller.domain.model.EndControlDecision
import com.gamepad.controller.domain.model.EstopStatus
import com.gamepad.controller.domain.model.FieldGroup
import com.gamepad.controller.domain.model.HapticsEvent
import com.gamepad.controller.domain.model.InferenceProcessPolicy
import com.gamepad.controller.domain.model.InferenceRestartState
import com.gamepad.controller.domain.model.InputLossCause
import com.gamepad.controller.domain.model.InputMerger
import com.gamepad.controller.domain.model.InputRecenterGate
import com.gamepad.controller.domain.model.InputSourceId
import com.gamepad.controller.domain.model.LeaseState
import com.gamepad.controller.domain.model.ProtectionState
import com.gamepad.controller.domain.model.ProtectionStatePolicy
import com.gamepad.controller.domain.model.RawInput
import com.gamepad.controller.domain.model.RobotBodyState
import com.gamepad.controller.domain.model.RobotBodyStateMapper
import com.gamepad.controller.domain.model.RobotBodyStatusUi
import com.gamepad.controller.domain.model.RobotControlState
import com.gamepad.controller.domain.model.SkillExecutionPolicy
import com.gamepad.controller.domain.model.StateUnknownPolicy
import com.gamepad.controller.domain.model.StickMath
import com.gamepad.controller.domain.model.StopEvent
import com.gamepad.controller.domain.model.StopFeedbackState
import com.gamepad.controller.domain.model.StopSafetyPolicy
import com.gamepad.controller.domain.model.StopSafetyReducer
import com.gamepad.controller.domain.model.StopSource
import com.gamepad.controller.domain.model.StopStage
import com.gamepad.controller.domain.service.ControlChannel
import com.gamepad.controller.domain.service.StopReceiptStage
import com.gamepad.controller.platform.AppClock
import com.gamepad.controller.presentation.state.StickState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import roboparty.v1.Status.InferenceStatus
import roboparty.v1.Status.Notice
import roboparty.v1.Status.RouteState
import java.util.concurrent.atomic.AtomicReference

/**
 * 控制工作台的共享控制编排：
 * - 每条通道（真实 WSS / 虚拟）走同一套连接、本体状态、保护、停止回执、状态重同步、
 *   结束控制、控制权释放/重新获取、输入合并与 A+B 停止状态机；
 * - Android RobotControlViewModel 与桌面 DesktopSessionController 只做平台适配与 UI 映射。
 */
class RobotControlController(
    val channel: ControlChannel,
    private val scope: CoroutineScope,
    private val sendScope: CoroutineScope = scope,
    private val clock: AppClock,
    private val confirmState: () -> ConfirmFlowState = { ConfirmFlowState() },
    private val updateConfirmState: (ConfirmFlowState) -> Unit = {},
    private val onOpenRoute: (AppRoute) -> Unit = {},
    private val isControlRoute: () -> Boolean = { false },
    private val safetyModalVisible: () -> Boolean = { false },
    private val inSession: () -> Boolean = { false },
    private val skillBusy: () -> Boolean = { false },
    private val onToast: (String, Boolean) -> Unit = { _, _ -> },
    private val onHaptic: (HapticsEvent) -> Unit = {},
    private val onAppBlockedInteraction: () -> Unit = {},
    private val onStateChanged: (RobotControlState) -> Unit = {},
    private val sendIntervalMs: Long = 20L
) {

    private val _state = MutableStateFlow(RobotControlState())
    val state: StateFlow<RobotControlState> = _state.asStateFlow()

    private val _stopFeedback = MutableStateFlow(StopFeedbackState())
    val stopFeedback: StateFlow<StopFeedbackState> = _stopFeedback.asStateFlow()

    private val _endControlState = MutableStateFlow(EndControlState())
    val endControlState: StateFlow<EndControlState> = _endControlState.asStateFlow()

    private val _controlWorkspacePending = MutableStateFlow<ControlPendingRequest?>(null)
    val controlWorkspacePending: StateFlow<ControlPendingRequest?> = _controlWorkspacePending.asStateFlow()

    private val _controlWorkspaceDialog = MutableStateFlow<ControlConfirmRequest?>(null)
    val controlWorkspaceDialog: StateFlow<ControlConfirmRequest?> = _controlWorkspaceDialog.asStateFlow()

    private val _controlWorkspaceView = MutableStateFlow(ControlCameraView.THIRD)
    val controlWorkspaceView: StateFlow<ControlCameraView> = _controlWorkspaceView.asStateFlow()

    private val _controlMoving = MutableStateFlow(false)
    val controlMoving: StateFlow<Boolean> = _controlMoving.asStateFlow()

    private val abComboArbiter = AbComboArbiter()
    private val _abComboHold = MutableStateFlow(AbComboHoldUi())
    val abComboHold: StateFlow<AbComboHoldUi> = _abComboHold.asStateFlow()
    private var abComboTickJob: Job? = null
    private var stopSeq = 0L
    private var stopTimeoutJob: Job? = null
    private var lastProtectionFailed = false

    private var resyncSeq = 0L
    private var resyncPending = false
    private var resyncRequestId: String? = null
    private var resyncTimeoutJob: Job? = null
    private var resyncWasManual = false
    private var staleObservedSinceMs: Long? = null
    private var lastSilentResyncAtMs = 0L

    private var endControlDisableSeq = 0L
    private var endControlDisableJob: Job? = null
    @Volatile private var appForeground = true
    private var backgroundedForSafety = false
    private val inputRecenterGate = InputRecenterGate()
    private var manualDisconnect = false

    private var controlStateRequestJob: Job? = null
    private var controlStateRequestSeq = 0L
    @Volatile private var controlPulseButtons: Set<GamepadButton> = emptySet()
    private val controlPulseJobs = java.util.concurrent.ConcurrentHashMap<GamepadButton, Job>()
    private var virtualTurnLeft = false
    private var virtualTurnRight = false
    private var virtualYawX = 0f

    private val _settingsInputEvents = MutableSharedFlow<RawInput>(
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val settingsInputEvents: SharedFlow<RawInput> = _settingsInputEvents.asSharedFlow()
    private var settingsModalActive = false
    private var lastRawAxes: AxesState = AxesState.ZERO
    private val deviceInputSourceIds = mutableSetOf<InputSourceId>()

    val sticks = StickState()
    private val controlSnapshot = AtomicReference(ControlSnapshot())
    private val inputMerger = InputMerger()
    @Volatile private var routeBlocked = false
    private val virtualStickActive = mutableMapOf<FieldGroup, Boolean>()
    private val injectHoldJobs = java.util.concurrent.ConcurrentHashMap<String, Job>()
    private val jobs = java.util.concurrent.CopyOnWriteArrayList<Job>()
    private var closed = false

    private var seqCounter = 0L
    private var sendJob: Job? = null
    private var restartJob: Job? = null
    private var restartBaseline = 0L
    private val dismissedNotices = mutableSetOf<Long>()

    private fun launchJob(block: suspend CoroutineScope.() -> Unit): Job {
        val job = scope.launch(block = block)
        jobs += job
        job.invokeOnCompletion { jobs.remove(job) }
        return job
    }

    private fun updateState(transform: (RobotControlState) -> RobotControlState) {
        val current = _state.value
        val next = transform(current)
        if (next != current) {
            _state.value = next
            onStateChanged(next)
        }
    }

    private fun toast(message: String, warn: Boolean = false) = onToast(message, warn)
    private fun nowUptimeMs(): Long = clock.uptimeMs()

    val foreground: Boolean get() = appForeground
    val requiresRecenter: Boolean get() = inputRecenterGate.requiresRecenter
    val isResyncPending: Boolean get() = resyncPending

    fun requestExternalStop(): Boolean = requestStopMotion(StopSource.EXTERNAL)
    fun requestStateResync(manual: Boolean): Boolean = requestRobotStateResync(manual)
    private fun currentBodyStatus(): RobotBodyStatusUi = RobotBodyStateMapper.map(_state.value.skillState)

    // ==================== 状态输入与查询 ====================

    fun workspaceInputNow(moving: Boolean = _controlMoving.value): ControlWorkspaceInput {
        val s = _state.value
        val skillState = s.skillState
        return ControlWorkspacePolicy.workspaceInput(
            connected = s.connected,
            skillState = skillState,
            inference = s.inference,
            leaseState = s.leaseState,
            stopFeedback = _stopFeedback.value,
            controlStopLatched = s.controlStopLatched,
            appBlocked = s.appBlocked,
            safetyModalVisible = safetyModalVisible(),
            inSession = inSession(),
            requestPendingLabel = _controlWorkspacePending.value?.label,
            protectFailed = s.protectFailed,
            protectionState = s.protectionState,
            stateUnknown = s.stateUnknown,
            staleSyncError = s.stateSyncError,
            skillLocked = SkillExecutionPolicy.isLocked(skillState),
            skillBusy = skillBusy(),
            movingInput = moving,
            view = _controlWorkspaceView.value
        )
    }

    fun currentControlWorkspaceUi(): ControlWorkspaceUi = ControlWorkspacePolicy.derive(workspaceInputNow())

    private fun protectionBlocksEndControl(): Boolean {
        val ui = _state.value
        return ui.protectFailed || ProtectionStatePolicy.blocksMotion(ui.protectionState)
    }

    private fun controlDriveAllowedNow(): Boolean =
        !isControlRoute() || ControlWorkspacePolicy.canDrive(workspaceInputNow())

    // ==================== 状态请求/确认 ====================

    private fun pulseRobotButton(button: GamepadButton, holdMs: Long = 160L) {
        val alreadyPressed = button in controlPulseButtons
        controlPulseJobs.remove(button)?.cancel()
        // 若同一按钮仍处于上一次脉冲按下状态，先松开一帧再按下，保证对端看到新的边沿。
        controlPulseButtons = controlPulseButtons - button
        controlPulseJobs[button] = launchJob {
            if (alreadyPressed) delay(30L)
            controlPulseButtons = controlPulseButtons + button
            delay(holdMs)
            controlPulseButtons = controlPulseButtons - button
            controlPulseJobs.remove(button)
        }
    }

    private fun cancelControlStateRequest(showMessage: String? = null) {
        controlStateRequestSeq++
        controlStateRequestJob?.cancel()
        controlStateRequestJob = null
        if (_controlWorkspacePending.value != null) {
            _controlWorkspacePending.value = null
            if (showMessage != null) toast(showMessage, true)
        }
        controlPulseButtons = emptySet()
        controlPulseJobs.values.forEach { it.cancel() }
        controlPulseJobs.clear()
    }

    private fun zeroAllWorkspaceMotionInputs() {
        virtualTurnLeft = false
        virtualTurnRight = false
        virtualYawX = 0f
        inputMerger.reset()
        publish()
        updateState { it.copy(pressedButtons = emptySet()) }
        sendControlPacket()
    }

    fun onControlWorkspaceStateClick(target: ControlStep) {
        clearStalePendingIfReached()
        val ui = currentControlWorkspaceUi()
        when (ui.roleOf(target)) {
            com.gamepad.controller.domain.model.ControlStepperRole.ACTIVE ->
                toast("当前已处于「${target.label}」态")
            com.gamepad.controller.domain.model.ControlStepperRole.LOCKED -> {
                if (showStaleControlErrorIfNeeded(ui)) return
                toast(
                    ui.requestRejectReason ?: ControlWorkspacePolicy.SEQUENCE_HINT,
                    warn = true
                )
            }
            com.gamepad.controller.domain.model.ControlStepperRole.NEXT,
            com.gamepad.controller.domain.model.ControlStepperRole.BACK ->
                requestControlState(target)
        }
    }

    private fun showStaleControlErrorIfNeeded(ui: ControlWorkspaceUi): Boolean {
        if (ui.inferenceTerminated != null ||
            ui.body.state != RobotBodyState.STALE ||
            !_state.value.stateUnknown
        ) {
            return false
        }
        if (!_state.value.stateSyncError) {
            updateState { it.copy(stateSyncError = true) }
        }
        if (!resyncPending) requestRobotStateResync(manual = false)
        return true
    }

    private fun clearStalePendingIfReached() {
        val pending = _controlWorkspacePending.value ?: return
        val body = RobotBodyStateMapper.map(channel.skillState.value).state
        if (ControlWorkspacePolicy.stepOf(body) == pending.targetStep) {
            // 状态快照可能先于确认协程续体可见；已到达目标的陈旧 pending 不应挡住下一次切换。
            _controlWorkspacePending.value = null
        }
    }

    private fun requestControlState(target: ControlStep) {
        if (_controlWorkspaceDialog.value != null) {
            toast("请先处理当前确认弹窗", warn = true)
            return
        }
        clearStalePendingIfReached()
        val input = workspaceInputNow()
        val ui = ControlWorkspacePolicy.derive(input)
        if (!ui.canRequestState) {
            toast(ui.requestRejectReason ?: "当前状态不能切换", warn = true)
            return
        }
        val body = RobotBodyStateMapper.map(input.skillState)
        val plan = ControlWorkspacePolicy.transitionPlan(body.state, target)
        if (plan == null) {
            toast(ControlWorkspacePolicy.SEQUENCE_HINT, warn = true)
            return
        }
        if (_controlWorkspacePending.value != null) return
        if (plan.confirmKind != null) {
            _controlWorkspaceDialog.value = ControlConfirmRequest(plan.confirmKind, plan)
            return
        }
        startControlStateTransition(plan)
    }

    fun onControlWorkspaceDialogConfirm() {
        val dialog = _controlWorkspaceDialog.value ?: return
        _controlWorkspaceDialog.value = null
        startControlStateTransition(dialog.plan)
    }

    fun onControlWorkspaceDialogCancel() {
        _controlWorkspaceDialog.value = null
    }

    private fun startControlStateTransition(
        plan: com.gamepad.controller.domain.model.ControlTransitionPlan
    ) {
        val input = workspaceInputNow()
        val ui = ControlWorkspacePolicy.derive(input)
        if (!ui.canRequestState) {
            toast(ui.requestRejectReason ?: "当前状态不能切换", warn = true)
            return
        }
        zeroAllWorkspaceMotionInputs()
        _controlWorkspaceDialog.value = null
        val seq = ++controlStateRequestSeq
        _controlWorkspacePending.value = ControlPendingRequest(plan.targetStep, plan.requestLabel)
        pulseRobotButton(plan.pulseButton)
        controlStateRequestJob?.cancel()
        controlStateRequestJob = launchJob {
            val confirmed = withTimeoutOrNull(plan.timeoutMs) {
                channel.skillState.first { state ->
                    ControlWorkspacePolicy.confirmed(state, plan)
                }
            }
            if (seq != controlStateRequestSeq) return@launchJob
            _controlWorkspacePending.value = null
            controlStateRequestJob = null
            if (confirmed != null) {
                toast(plan.successToast)
            } else {
                updateState { it.copy(stateUnknown = StateUnknownPolicy.onRequestTimedOut()) }
                toast("未收到机器人确认，当前状态未知，请重新同步", warn = true)
                requestRobotStateResync(manual = false)
            }
        }
    }

    fun onControlWorkspacePrimaryAction() {
        if (_controlWorkspaceDialog.value != null) {
            onControlWorkspaceDialogConfirm()
            return
        }
        clearStalePendingIfReached()
        val ui = currentControlWorkspaceUi()
        val target = ui.primaryTarget
        if (target == null) {
            if (showStaleControlErrorIfNeeded(ui)) return
            toast(
                when {
                    _controlWorkspacePending.value != null -> "正在等待机器人确认"
                    ui.body.state == RobotBodyState.INFERENCE -> "当前已在推理态"
                    else -> ui.requestRejectReason ?: ControlWorkspacePolicy.SEQUENCE_HINT
                },
                warn = true
            )
            return
        }
        onControlWorkspaceStateClick(target)
    }

    fun onControlWorkspaceBackAction() {
        if (_controlWorkspaceDialog.value != null) {
            onControlWorkspaceDialogCancel()
            return
        }
        clearStalePendingIfReached()
        val ui = currentControlWorkspaceUi()
        val target = ui.backTarget
        if (target == null) {
            if (showStaleControlErrorIfNeeded(ui)) return
            toast(
                ui.requestRejectReason ?: when (ui.body.state) {
                    RobotBodyState.DISABLED -> "当前处于失能态"
                    else -> ControlWorkspacePolicy.SEQUENCE_HINT
                },
                warn = true
            )
            return
        }
        onControlWorkspaceStateClick(target)
    }

    fun onControlWorkspaceReturnHome() {
        if (_controlWorkspaceDialog.value != null) {
            toast("请先处理当前确认弹窗", warn = true)
            return
        }
        val ui = currentControlWorkspaceUi()
        if (!ui.canReturnHome) {
            toast(ui.returnHomeRejectReason ?: "当前状态不可返回首页", warn = true)
            return
        }
        zeroAllWorkspaceMotionInputs()
        controlPulseButtons = emptySet()
        onOpenRoute(AppRoute.HOME)
    }

    fun onControlWorkspaceToggleView(view: ControlCameraView) {
        if (_controlWorkspaceView.value == view) return
        val ui = currentControlWorkspaceUi()
        if (!ui.viewSwitchEnabled) {
            toast(ui.requestRejectReason ?: "当前状态不可切换视角", warn = true)
            return
        }
        _controlWorkspaceView.value = view
    }

    fun onControlWorkspaceModeClick(option: ControlModeOption) {
        if (option.selected) return
        toast(ControlWorkspacePolicy.MODE_DISPLAY_ONLY_HINT, warn = true)
    }

    fun onControlWorkspaceStopMotion() {
        val current = _stopFeedback.value
        if (_state.value.connectionStatus != ConnectionStatus.CONNECTED) {
            if (StopSafetyPolicy.isConfirmed(current)) {
                toast("连接已中断，但此前已确认停止；这不代表已失能，请现场确认安全", warn = true)
            } else {
                toast("连接已中断，停止请求无法送达；请立即使用现场硬件急停或吊绳", warn = true)
            }
            return
        }
        if (StopSafetyPolicy.isPending(current)) {
            toast("正在等待机器人停止确认", warn = true)
            return
        }
        requestStopMotion(StopSource.BUTTON)
    }

    fun onControlWorkspaceResync() {
        requestRobotStateResync(manual = true)
    }

    fun onControlWorkspaceEndControl() {
        val currentBody = currentBodyStatus()
        val stop = _stopFeedback.value
        val ui = _state.value
        val confirm = confirmState()
        val event = EndControlEvent.Start(
            connected = ui.connectionStatus == ConnectionStatus.CONNECTED,
            inSession = inSession(),
            validationFailed = confirm.failure != null ||
                confirm.mode == com.gamepad.controller.domain.model.ConfirmPageMode.VALIDATION_ERROR,
            bodyState = currentBody.state,
            stopStage = stop.stage,
            stopUnconfirmed = StopSafetyPolicy.isUnconfirmed(stop) || stop.unreachable,
            stateUnknown = ui.stateUnknown,
            protectFailed = protectionBlocksEndControl()
        )
        val transition = EndControlReducer.reduce(_endControlState.value, event)
        _endControlState.value = transition.state
        handleEndControlEffects(transition.effects)
    }

    fun onEndControlHoistConfirm() {
        val body = currentBodyStatus().state
        val transition = EndControlReducer.reduce(
            _endControlState.value,
            EndControlEvent.HoistConfirmed(body)
        )
        _endControlState.value = transition.state
        handleEndControlEffects(transition.effects)
    }

    fun onEndControlCancel() {
        val transition = EndControlReducer.reduce(
            _endControlState.value,
            EndControlEvent.Cancel
        )
        _endControlState.value = transition.state
    }

    fun onEndControlDismissBlocked() {
        if (_endControlState.value.step == EndControlStep.BLOCKED) {
            _endControlState.value = EndControlState()
        }
    }

    fun onControlWorkspaceUnlockStop() {
        if (!_stopFeedback.value.stoppedLocked && !_state.value.controlStopLatched) {
            if (StopSafetyPolicy.isUnconfirmed(_stopFeedback.value)) {
                toast("尚未确认停止，请先再次发送停止或重新同步状态", warn = true)
            }
            return
        }
        releaseEstop()
    }

    fun onControlWorkspaceExitAfterDisconnect() {
        onControlWorkspaceLeft()
        onOpenRoute(AppRoute.HOME)
        toast("已退出本地控制页；这不代表机器人已停止、已失能或已释放控制权", warn = true)
    }

    fun onControlJoystickBlocked() {
        val ui = currentControlWorkspaceUi()
        if (showStaleControlErrorIfNeeded(ui)) return
        notifyAppBlocked()
        val reason = ui.rejectReason
        if (reason != null) toast(reason, warn = true)
    }

    fun notifyAppBlocked() {
        onAppBlockedInteraction()
    }

    fun onConnectRequested() {
        manualDisconnect = false
    }

    fun onControlWorkspaceLeft() {
        releaseControlWorkspaceVirtualInputs()
        _controlWorkspaceDialog.value = null
        _controlWorkspaceView.value = ControlCameraView.THIRD
        endControlDisableSeq++
        endControlDisableJob?.cancel()
        endControlDisableJob = null
        if (_endControlState.value.step != EndControlStep.COMPLETED) {
            _endControlState.value = EndControlState()
        }
        resetAbCombo()
    }

    // ==================== 输入/虚拟摇杆 ====================

    fun setSettingsModalActive(active: Boolean) {
        if (settingsModalActive == active) return
        settingsModalActive = active
        if (active) {
            deviceInputSourceIds.forEach { inputMerger.drop(it) }
            deviceInputSourceIds.clear()
            publishInput()
        } else {
            if (!isAxesNeutral(lastRawAxes)) inputRecenterGate.latch()
        }
    }

    private fun isAxesNeutral(axes: AxesState): Boolean =
        axes.lx == 0f && axes.ly == 0f && axes.rx == 0f && axes.ry == 0f &&
            axes.lt <= AxesState.TRIGGER_EPSILON && axes.rt <= AxesState.TRIGGER_EPSILON

    fun handleRawInput(input: RawInput) {
        if (input.isCancelEvent) {
            lastRawAxes = AxesState.ZERO
            if (settingsModalActive) {
                _settingsInputEvents.tryEmit(input)
            } else {
                zeroInputsForFocusLoss()
            }
            return
        }
        if (input.isAxisEvent) lastRawAxes = input.axes
        if (!appForeground) return
        if (settingsModalActive) {
            _settingsInputEvents.tryEmit(input)
            return
        }
        if (inputRecenterGate.requiresRecenter && input.isAxisEvent) {
            if (!inputRecenterGate.acceptAxes(input.axes)) return
        }
        if (isControlRoute()) {
            handleControlWorkspaceInput(input)
            return
        }
        val id = InputSourceId.Device(input.deviceId)
        deviceInputSourceIds.add(id)
        sticks.markInputSource(id)
        if (input.isAxisEvent) {
            inputMerger.writeAxes(id, input.axes)
            publish()
        } else if (input.isButtonEvent) {
            val button = input.button!!
            if (input.isActionDown) inputMerger.press(id, button) else inputMerger.release(id, button)
            updateState { it.copy(pressedButtons = publish().buttons) }
        }
    }

    private fun handleControlWorkspaceInput(input: RawInput) {
        val id = InputSourceId.Device(input.deviceId)
        if (input.isAxisEvent) {
            deviceInputSourceIds.add(id)
            sticks.markInputSource(id)
            if (!controlDriveAllowedNow()) {
                inputMerger.drop(id)
                publish()
                return
            }
            inputMerger.writeAxes(id, input.axes)
            publish()
            return
        }
        if (!input.isButtonEvent) return
        val button = input.button!!
        if (button == GamepadButton.LT || button == GamepadButton.RT) {
            deviceInputSourceIds.add(id)
            sticks.markInputSource(id)
            if (input.isActionDown) {
                if (controlDriveAllowedNow()) inputMerger.press(id, button)
            } else {
                inputMerger.release(id, button)
            }
            publish()
            return
        }
        if (button == GamepadButton.A || button == GamepadButton.B) {
            handleControlWorkspaceAb(isA = button == GamepadButton.A, isDown = input.isActionDown)
            return
        }
        if ((button == GamepadButton.X || button == GamepadButton.Y) && input.isActionDown) {
            toast(ControlWorkspacePolicy.MODE_DISPLAY_ONLY_HINT, warn = true)
        }
    }

    private fun handleControlWorkspaceAb(isA: Boolean, isDown: Boolean) {
        val button = if (isA) GamepadButton.A else GamepadButton.B
        val events = abComboArbiter.onButton(button, isDown, nowUptimeMs())
        scheduleAbComboTick()
        events.forEach { event ->
            when (event) {
                AbComboEvent.StopTriggered -> requestStopMotion(StopSource.AB_COMBO)
                AbComboEvent.SingleA -> onControlWorkspacePrimaryAction()
                AbComboEvent.SingleB -> onControlWorkspaceBackAction()
            }
        }
    }

    private fun publish(): ControlSnapshot {
        val snapshot = inputMerger.current()
        controlSnapshot.set(snapshot)
        sticks.applyAxes(snapshot.axes)
        val moving = ControlWorkspacePolicy.isMovingInput(snapshot)
        if (_controlMoving.value != moving) _controlMoving.value = moving
        return snapshot
    }

    private fun publishInput() {
        updateState { it.copy(pressedButtons = publish().buttons) }
    }

    fun onJoystickTouchMove(x: Float, y: Float) {
        if (isControlRoute() && !controlDriveAllowedNow()) return
        writeVirtualStick(FieldGroup.LEFT_STICK, x, y)
    }

    fun onJoystickTouchRelease() = writeVirtualStick(FieldGroup.LEFT_STICK, 0f, 0f)

    @Suppress("UNUSED_PARAMETER")
    fun onRightJoystickTouchMove(x: Float, y: Float) = onYawStickTouch(x)

    fun onRightJoystickTouchRelease() = onYawStickRelease()

    private fun writeVirtualStick(group: FieldGroup, x: Float, y: Float) {
        val id = InputSourceId.Virtual
        sticks.markInputSource(id)
        val (nx, ny) = StickMath.shape(x, y, StickMath.DEFAULT_DEADZONE)
        val active = nx != 0f || ny != 0f
        if (virtualStickActive[group] != active) {
            virtualStickActive[group] = active
        }
        inputMerger.writeStick(id, group, nx, ny)
        publish()
    }

    fun onTurnLeftTouch(pressed: Boolean) {
        if (pressed && !controlDriveAllowedNow()) return
        virtualTurnLeft = pressed
        applyVirtualTurn()
    }

    fun onTurnRightTouch(pressed: Boolean) {
        if (pressed && !controlDriveAllowedNow()) return
        virtualTurnRight = pressed
        applyVirtualTurn()
    }

    fun onYawStickTouch(x: Float) {
        if (!controlDriveAllowedNow()) {
            virtualYawX = 0f
            applyVirtualTurn(forceZero = true)
            return
        }
        virtualYawX = x.coerceIn(-1f, 1f)
        applyVirtualTurn()
    }

    fun onYawStickRelease() {
        virtualYawX = 0f
        applyVirtualTurn()
    }

    private fun applyVirtualTurn(forceZero: Boolean = false) {
        val drive = !forceZero && controlDriveAllowedNow()
        if (!drive) {
            writeVirtualTriggers(0f, 0f)
            return
        }
        val leftWanted = virtualTurnLeft || virtualYawX < -ControlWorkspacePolicy.MOTION_DEADZONE
        val rightWanted = virtualTurnRight || virtualYawX > ControlWorkspacePolicy.MOTION_DEADZONE
        val lt = when {
            leftWanted && !rightWanted ->
                if (virtualYawX < -ControlWorkspacePolicy.MOTION_DEADZONE) -virtualYawX else 1f
            else -> 0f
        }
        val rt = when {
            rightWanted && !leftWanted ->
                if (virtualYawX > ControlWorkspacePolicy.MOTION_DEADZONE) virtualYawX else 1f
            else -> 0f
        }
        writeVirtualTriggers(lt, rt)
    }

    private fun writeVirtualTriggers(lt: Float, rt: Float) {
        val id = InputSourceId.Virtual
        sticks.markInputSource(id)
        inputMerger.writeTrigger(id, lt, rt)
        publish()
    }

    private fun releaseControlWorkspaceVirtualInputs() {
        virtualTurnLeft = false
        virtualTurnRight = false
        virtualYawX = 0f
        inputMerger.drop(InputSourceId.Virtual)
        publish()
    }

    // ==================== A+B 组合停止 ====================

    private fun cancelAbComboTick() {
        abComboTickJob?.cancel()
        abComboTickJob = null
    }

    private fun updateAbComboHoldState() {
        val next = if (isControlRoute()) abComboArbiter.holdState() else AbComboHoldUi()
        if (_abComboHold.value != next) _abComboHold.value = next
    }

    private fun resetAbCombo() {
        abComboArbiter.reset()
        cancelAbComboTick()
        _abComboHold.value = AbComboHoldUi()
    }

    private fun scheduleAbComboTick() {
        abComboTickJob?.cancel()
        abComboTickJob = null
        updateAbComboHoldState()
        val at = abComboArbiter.nextTriggerAtMs() ?: return
        abComboTickJob = launchJob {
            val remaining = (at - nowUptimeMs()).coerceAtLeast(0L)
            if (remaining > 0L) delay(remaining)
            val events = abComboArbiter.tick(nowUptimeMs())
            updateAbComboHoldState()
            events.forEach { event ->
                if (event == AbComboEvent.StopTriggered) {
                    requestStopMotion(StopSource.AB_COMBO)
                }
            }
        }
    }

    // ==================== 停止/重同步/结束控制 ====================

    private fun syncLegacyEstopState(next: StopFeedbackState) {
        val (stopping, status) = when {
            next.stage == StopStage.REQUEST_SENT -> true to EstopStatus.SENDING
            next.stage == StopStage.RECEIVED -> true to EstopStatus.WAITING
            next.stage == StopStage.CONFIRMED -> true to EstopStatus.CONFIRMED
            next.stage == StopStage.UNCONFIRMED -> true to EstopStatus.FAILED
            next.unreachable && next.requestId != null -> true to EstopStatus.FAILED
            else -> false to EstopStatus.IDLE
        }
        updateState { it.copy(isEstopping = stopping, estopStatus = status) }
    }

    private fun applyStopTransition(next: StopFeedbackState) {
        val previous = _stopFeedback.value
        if (next == previous) return
        _stopFeedback.value = next
        syncLegacyEstopState(next)
        val body = currentBodyStatus().state
        when {
            next.stage == StopStage.CONFIRMED && previous.stage != StopStage.CONFIRMED -> {
                onHaptic(HapticsEvent.STOP_CONFIRMED)
                stopTimeoutJob?.cancel()
                stopTimeoutJob = null
                if (_endControlState.value.active &&
                    _endControlState.value.step == EndControlStep.STOPPING
                ) {
                    val transition = EndControlReducer.reduce(
                        _endControlState.value,
                        EndControlEvent.StopConfirmed(body)
                    )
                    _endControlState.value = transition.state
                    handleEndControlEffects(transition.effects)
                } else {
                    toast("机器人已确认停止，操控已锁定")
                }
            }
            next.stage == StopStage.RECEIVED && previous.stage == StopStage.REQUEST_SENT -> {
                toast("机器人已收到停止请求")
            }
            next.stage == StopStage.UNCONFIRMED && previous.stage != StopStage.UNCONFIRMED -> {
                stopTimeoutJob?.cancel()
                stopTimeoutJob = null
                if (_endControlState.value.active &&
                    _endControlState.value.step == EndControlStep.STOPPING
                ) {
                    _endControlState.value = EndControlState(
                        step = EndControlStep.BLOCKED,
                        blockReason = EndControlReducer.BLOCK_STOP_UNCONFIRMED
                    )
                }
                toast("未收到停止确认，请立即使用现场硬件急停或吊绳", warn = true)
            }
            next.unreachable && !previous.unreachable -> {
                stopTimeoutJob?.cancel()
                stopTimeoutJob = null
                if (_endControlState.value.active) {
                    _endControlState.value = EndControlState(
                        step = EndControlStep.BLOCKED,
                        blockReason = EndControlReducer.BLOCK_STOP_UNCONFIRMED
                    )
                }
            }
        }
    }

    private fun startStopTimeout(requestId: String) {
        stopTimeoutJob?.cancel()
        stopTimeoutJob = launchJob {
            delay(StopSafetyPolicy.STOP_CONFIRM_TIMEOUT_MS)
            val current = _stopFeedback.value
            if (current.requestId == requestId && StopSafetyPolicy.isPending(current)) {
                val next = StopSafetyReducer.reduce(
                    current,
                    StopEvent.TimedOut(requestId, nowUptimeMs())
                )
                applyStopTransition(next)
            }
        }
    }

    private fun requestStopMotion(source: StopSource): Boolean {
        val current = _stopFeedback.value
        if (_state.value.connectionStatus != ConnectionStatus.CONNECTED) {
            val next = StopSafetyReducer.reduce(current, StopEvent.Disconnected(nowUptimeMs()))
            applyStopTransition(next)
            if (StopSafetyPolicy.isConfirmed(next)) {
                toast("连接已中断，但此前已确认停止；这不代表已失能，请现场确认安全", warn = true)
            } else {
                toast("连接已中断，停止请求无法送达；请立即使用现场硬件急停或吊绳", warn = true)
            }
            return false
        }
        if (StopSafetyPolicy.isPending(current)) {
            toast("正在等待机器人停止确认", warn = true)
            return false
        }
        cancelControlStateRequest()
        _controlWorkspaceDialog.value = null
        endControlDisableJob?.cancel()
        endControlDisableJob = null
        _controlWorkspacePending.value = null
        val requestId = "stop-${++stopSeq}-${nowUptimeMs()}"
        val requested = StopSafetyReducer.reduce(
            current,
            StopEvent.Requested(requestId, nowUptimeMs(), source)
        )
        _stopFeedback.value = requested
        syncLegacyEstopState(requested)
        zeroAllWorkspaceMotionInputs()
        val sent = channel.requestStop(requestId)
        if (!sent) {
            val next = StopSafetyReducer.reduce(
                requested,
                StopEvent.Disconnected(nowUptimeMs())
            )
            applyStopTransition(next)
            toast("停止请求发送失败；请立即使用现场硬件急停或吊绳", warn = true)
            return false
        }
        startStopTimeout(requestId)
        toast("停止请求已发送，正在等待机器人确认")
        return true
    }

    private fun requestRobotStateResync(manual: Boolean): Boolean {
        if (_state.value.connectionStatus != ConnectionStatus.CONNECTED) {
            if (manual) {
                toast("连接已中断，无法重新同步；请立即使用现场硬件急停或吊绳", warn = true)
            }
            return false
        }
        val requestId = "resync-${++resyncSeq}-${nowUptimeMs()}"
        resyncPending = true
        resyncWasManual = manual
        resyncRequestId = requestId
        resyncTimeoutJob?.cancel()
        val sent = channel.requestStateResync(requestId)
        if (!sent) {
            resyncPending = false
            resyncWasManual = false
            resyncRequestId = null
            if (manual) toast("状态同步请求发送失败，当前状态仍未确认", warn = true)
            return false
        }
        if (manual) toast("正在重新同步机器人状态")
        resyncTimeoutJob = launchJob {
            delay(3_000L)
            if (resyncPending && resyncRequestId == requestId) {
                resyncPending = false
                resyncWasManual = false
                resyncRequestId = null
                if (manual) {
                    toast("状态读取失败，当前仍无法确认机器人状态", warn = true)
                }
            }
        }
        return true
    }

    private fun handleEndControlEffects(effects: List<EndControlEffect>) {
        effects.forEach { effect ->
            when (effect) {
                EndControlEffect.SendStopRequest -> {
                    requestStopMotion(StopSource.END_CONTROL)
                }
                EndControlEffect.ShowHoistConfirm -> Unit
                EndControlEffect.RequestDisable -> startEndControlDisable()
                EndControlEffect.RequestResync -> {
                    updateState { it.copy(stateUnknown = true) }
                    requestRobotStateResync(manual = false)
                }
                EndControlEffect.CompleteSessionEnded -> completeEndControlSession()
                is EndControlEffect.Blocked -> {
                    _endControlState.value = _endControlState.value.copy(
                        step = EndControlStep.BLOCKED,
                        blockReason = effect.reason
                    )
                    toast(effect.reason, warn = true)
                }
            }
        }
    }

    private fun completeEndControlSession() {
        val seq = ++endControlDisableSeq
        endControlDisableJob?.cancel()
        endControlDisableJob = launchJob {
            cancelControlStateRequest()
            zeroAllWorkspaceMotionInputs()
            val stop = _stopFeedback.value
            val stopConfirmed = StopSafetyPolicy.isConfirmed(stop) || stop.stoppedLocked
            if (stopConfirmed || _state.value.isEstopping) {
                val cleared = channel.clearEstop()
                if (seq != endControlDisableSeq) return@launchJob
                if (!cleared) {
                    val reason = "解除停止锁存失败，无法完成结束控制；请重试"
                    _endControlState.value = EndControlState(
                        step = EndControlStep.BLOCKED,
                        blockReason = reason
                    )
                    toast(reason, warn = true)
                    return@launchJob
                }
                _stopFeedback.value = StopSafetyReducer.reduce(
                    _stopFeedback.value,
                    StopEvent.LockCleared
                )
                syncLegacyEstopState(_stopFeedback.value)
            }
            val body = currentBodyStatus()
            val before = confirmState()
            val decision = EndControlSessionPolicy.decide(before, body.state, stopConfirmed)
            if (decision != EndControlDecision.ALLOW) {
                val reason = EndControlSessionPolicy.message(decision, body)
                _endControlState.value = EndControlState(
                    step = EndControlStep.BLOCKED,
                    blockReason = reason
                )
                toast(reason, warn = true)
                return@launchJob
            }
            if (seq != endControlDisableSeq) return@launchJob
            val next = ConfirmFlowReducer.reduce(
                before,
                ConfirmFlowEvent.SessionEnded(body.state, stopConfirmed)
            )
            updateConfirmState(next)
            stopTimeoutJob?.cancel()
            stopTimeoutJob = null
            _stopFeedback.value = StopSafetyReducer.reduce(
                _stopFeedback.value,
                StopEvent.LockCleared
            )
            syncLegacyEstopState(_stopFeedback.value)
            _endControlState.value = EndControlState()
            endControlDisableJob = null
            onControlWorkspaceLeft()
            onOpenRoute(AppRoute.CONFIRM)
            toast("机器人已失能，控制已结束")
        }
    }

    private fun startEndControlDisable() {
        val seq = ++endControlDisableSeq
        endControlDisableJob?.cancel()
        endControlDisableJob = launchJob {
            cancelControlStateRequest()
            zeroAllWorkspaceMotionInputs()
            val stop = _stopFeedback.value
            if (StopSafetyPolicy.isConfirmed(stop) || stop.stoppedLocked ||
                _state.value.isEstopping
            ) {
                val cleared = channel.clearEstop()
                if (!cleared) {
                    if (seq != endControlDisableSeq) return@launchJob
                    val transition = EndControlReducer.reduce(
                        _endControlState.value,
                        EndControlEvent.DisableFailed("解除停止锁存失败，无法确认失能")
                    )
                    _endControlState.value = transition.state
                    handleEndControlEffects(transition.effects)
                    return@launchJob
                }
                _stopFeedback.value = StopSafetyReducer.reduce(
                    _stopFeedback.value,
                    StopEvent.LockCleared
                )
                syncLegacyEstopState(_stopFeedback.value)
            }
            if (seq != endControlDisableSeq) return@launchJob
            val body = currentBodyStatus().state
            if (body == RobotBodyState.DISABLED) {
                val transition = EndControlReducer.reduce(
                    _endControlState.value,
                    EndControlEvent.DisableConfirmed(body)
                )
                _endControlState.value = transition.state
                handleEndControlEffects(transition.effects)
                return@launchJob
            }
            if (body == RobotBodyState.UNKNOWN || body == RobotBodyState.STALE) {
                val transition = EndControlReducer.reduce(
                    _endControlState.value,
                    EndControlEvent.DisableTimedOut
                )
                _endControlState.value = transition.state
                handleEndControlEffects(transition.effects)
                return@launchJob
            }
            val plan = ControlWorkspacePolicy.transitionPlan(body, ControlStep.DISABLED)
            if (plan == null) {
                val transition = EndControlReducer.reduce(
                    _endControlState.value,
                    EndControlEvent.DisableFailed("当前状态无法发送失能请求")
                )
                _endControlState.value = transition.state
                handleEndControlEffects(transition.effects)
                return@launchJob
            }
            _controlWorkspacePending.value = ControlPendingRequest(
                ControlStep.DISABLED,
                "结束控制 · 失能"
            )
            pulseRobotButton(plan.pulseButton)
            val confirmed = withTimeoutOrNull(plan.timeoutMs) {
                channel.skillState.first { state ->
                    state != null && !state.stale && !state.missing &&
                        ControlWorkspacePolicy.confirmed(state, plan)
                }
            }
            if (seq != endControlDisableSeq) return@launchJob
            _controlWorkspacePending.value = null
            if (confirmed != null) {
                val transition = EndControlReducer.reduce(
                    _endControlState.value,
                    EndControlEvent.DisableConfirmed(RobotBodyState.DISABLED)
                )
                _endControlState.value = transition.state
                handleEndControlEffects(transition.effects)
            } else {
                val transition = EndControlReducer.reduce(
                    _endControlState.value,
                    EndControlEvent.DisableTimedOut
                )
                _endControlState.value = transition.state
                updateState { it.copy(stateUnknown = true) }
                handleEndControlEffects(transition.effects)
            }
        }
    }

    fun endControlSession(): Boolean {
        val before = confirmState()
        val body = currentBodyStatus()
        val decision = EndControlSessionPolicy.decide(before, body.state)
        if (decision != EndControlDecision.ALLOW) {
            val reason = EndControlSessionPolicy.message(decision, body)
            toast(reason, warn = true)
            return false
        }
        val next = ConfirmFlowReducer.reduce(
            before,
            ConfirmFlowEvent.SessionEnded(body.state)
        )
        if (next == before) return false
        updateConfirmState(next)
        onOpenRoute(AppRoute.CONFIRM)
        return true
    }

    // ==================== 控制权/急停/推理/通知 ====================

    fun releaseControl() {
        channel.releaseControl()
        updateState { it.copy(takeoverRequest = null) }
    }

    fun requestControl() {
        channel.requestControl()
    }

    fun respondTakeover(requestId: String, accept: Boolean) {
        if (channel.respondTakeover(requestId, accept)) {
            updateState { it.copy(takeoverRequest = null) }
        }
    }

    fun triggerEstop() {
        requestStopMotion(StopSource.EXTERNAL)
    }

    fun releaseEstop() {
        if (_state.value.connectionStatus != ConnectionStatus.CONNECTED) {
            toast("连接已中断，无法解除停止；请先确认现场安全", warn = true)
            return
        }
        launchJob {
            updateState { it.copy(estopStatus = EstopStatus.WAITING) }
            val cleared = channel.clearEstop()
            if (cleared) {
                _stopFeedback.value = StopSafetyReducer.reduce(
                    _stopFeedback.value,
                    StopEvent.LockCleared
                )
                syncLegacyEstopState(_stopFeedback.value)
                updateState { it.copy(controlStopLatched = false) }
                toast("已解除停止锁存，正在重新同步状态")
                requestRobotStateResync(manual = false)
            } else {
                updateState {
                    it.copy(
                        estopStatus = EstopStatus.FAILED
                    )
                }
                toast("解除停止失败，停止锁存仍保持；请重新同步或重新连接", warn = true)
            }
        }
    }

    fun restartInference(policyOverride: String? = null) {
        val policy = policyOverride?.trim()?.takeIf { it.isNotEmpty() }
            ?: _state.value.inference?.policy?.trim().orEmpty()
        val before = _state.value.inference?.startedAtMs ?: 0L
        restartBaseline = before
        updateState { it.copy(inferenceRestartState = InferenceRestartState.REQUESTED) }
        channel.sendPolicyStart(policy)
        toast("正在重新启动推理进程")
        restartJob?.cancel()
        restartJob = launchJob {
            val running = withTimeoutOrNull(INFERENCE_RESTART_TIMEOUT_MS) {
                channel.status.first { current ->
                    val inference = current?.inference ?: return@first false
                    inference.state == InferenceStatus.State.STATE_RUNNING &&
                        (before == 0L || inference.startedAtMs != before)
                }
            }
            updateState {
                if (it.inferenceRestartState != InferenceRestartState.REQUESTED) {
                    it
                } else {
                    it.copy(
                        inferenceRestartState = if (running != null) {
                            InferenceRestartState.IDLE
                        } else {
                            InferenceRestartState.FAILED
                        }
                    )
                }
            }
            if (running != null) {
                toast("推理进程已重新启动")
            } else {
                toast("重新启动推理进程失败，请稍后重试", warn = true)
            }
        }
    }

    fun dismissNotice(id: Long) {
        val notice = _state.value.notices.firstOrNull { it.seq == id } ?: return
        if (notice.sticky) return
        dismissedNotices += id
        updateState { state -> state.copy(activeNotice = newestNotice(state.notices)) }
    }

    // ==================== 崩溃保护/连接/会话清理 ====================

    fun resetForNewConnection() {
        cancelControlStateRequest()
        _controlWorkspaceDialog.value = null
        stopTimeoutJob?.cancel()
        stopTimeoutJob = null
        resyncPending = false
        resyncWasManual = false
        resyncRequestId = null
        resyncTimeoutJob?.cancel()
        resyncTimeoutJob = null
        _stopFeedback.value = StopSafetyReducer.reduce(
            _stopFeedback.value,
            StopEvent.SessionReset
        )
        _endControlState.value = EndControlState()
        lastProtectionFailed = false
        updateState {
            it.copy(
                isEstopping = false,
                estopStatus = EstopStatus.IDLE,
                stateUnknown = false,
                stateSyncError = false,
                protectionState = ProtectionState.NONE,
                protectFailed = false,
                inference = null,
                inferenceRestartState = InferenceRestartState.IDLE,
                controlStopLatched = false
            )
        }
    }

    fun onManualDisconnect() {
        manualDisconnect = true
        clearInjectedInput()
        cancelControlStateRequest()
        _controlWorkspaceDialog.value = null
        releaseControlWorkspaceVirtualInputs()
        resetAbCombo()
        endControlDisableSeq++
        endControlDisableJob?.cancel()
        endControlDisableJob = null
        stopTimeoutJob?.cancel()
        stopTimeoutJob = null
        resyncPending = false
        resyncWasManual = false
        resyncRequestId = null
        resyncTimeoutJob?.cancel()
        resyncTimeoutJob = null
        inputMerger.reset()
        lastRawAxes = AxesState.ZERO
        publish()
        _stopFeedback.value = StopSafetyReducer.reduce(
            _stopFeedback.value,
            StopEvent.SessionReset
        )
        _endControlState.value = EndControlState()
        updateState {
            it.copy(
                connectionStatus = ConnectionStatus.DISCONNECTED,
                stateUnknown = false,
                protectionState = ProtectionState.NONE,
                protectFailed = false,
                controlStopLatched = false,
                isEstopping = false,
                estopStatus = EstopStatus.IDLE,
                pressedButtons = emptySet(),
                leaseState = LeaseState.IDLE
            )
        }
    }

    /** 焦点丢失：立即归零控制输入并要求回中，不触发任何按键动作。 */
    private fun zeroInputsForFocusLoss() {
        val action = ControlInputSafetyPolicy.onLoss(InputLossCause.INPUT_INTERRUPTED)
        lastRawAxes = AxesState.ZERO
        inputMerger.reset()
        virtualTurnLeft = false
        virtualTurnRight = false
        virtualYawX = 0f
        publish()
        updateState { it.copy(pressedButtons = emptySet()) }
        if (action.resetAbCombo) resetAbCombo()
        if (action.requireNeutralBeforeResume) inputRecenterGate.latch()
        if (_state.value.connectionStatus == ConnectionStatus.CONNECTED) {
            sendZeroControlPacketNow()
        }
    }

    fun onInputDeviceLost(deviceId: Int) {
        val id = InputSourceId.Device(deviceId)
        deviceInputSourceIds.remove(id)
        val action = ControlInputSafetyPolicy.onLoss(InputLossCause.DEVICE_DISCONNECTED)
        inputMerger.drop(id)
        if (action.zeroAllInputs) {
            inputMerger.reset()
            virtualTurnLeft = false
            virtualTurnRight = false
            virtualYawX = 0f
            inputMerger.drop(InputSourceId.Virtual)
            publish()
            updateState { it.copy(pressedButtons = emptySet()) }
            if (action.resetAbCombo) resetAbCombo()
            if (action.requireNeutralBeforeResume) inputRecenterGate.latch()
            if (_state.value.connectionStatus == ConnectionStatus.CONNECTED) {
                sendZeroControlPacketNow()
            }
            toast("输入设备已断开，控制输入已归零", warn = true)
        }
    }

    fun onPause() {
        if (!appForeground) return
        appForeground = false
        backgroundedForSafety = true
        zeroInputsForLifecycleLoss(stopSending = true)
        cancelAbComboTick()
    }

    fun onResume() {
        appForeground = true
        if (backgroundedForSafety) {
            backgroundedForSafety = false
            inputRecenterGate.latch()
        }
        updateState { it.copy(pressedButtons = emptySet()) }
    }

    private fun zeroInputsForLifecycleLoss(stopSending: Boolean) {
        clearInjectedInput()
        inputMerger.reset()
        virtualTurnLeft = false
        virtualTurnRight = false
        virtualYawX = 0f
        virtualStickActive.clear()
        controlPulseButtons = emptySet()
        controlPulseJobs.values.forEach { it.cancel() }
        controlPulseJobs.clear()
        resetAbCombo()
        cancelControlStateRequest()
        publish()
        updateState { it.copy(pressedButtons = emptySet()) }
        if (stopSending) inputRecenterGate.latch()
        if (_state.value.connectionStatus == ConnectionStatus.CONNECTED) {
            sendZeroControlPacketNow()
        }
    }

    // ==================== 注入输入 ====================

    fun injectKey(button: GamepadButton, holdMs: Long) {
        val id = InputSourceId.Command
        sticks.markInputSource(id)
        cancelHold("key:${button.name}")
        inputMerger.press(id, button)
        publishInput()
        scheduleHold("key:${button.name}", holdMs) {
            inputMerger.release(id, button)
            publishInput()
        }
    }

    fun injectStick(group: FieldGroup, x: Float, y: Float, holdMs: Long) {
        val id = InputSourceId.Command
        sticks.markInputSource(id)
        val key = "stick:${group.name}"
        cancelHold(key)
        val (nx, ny) = StickMath.shape(x, y, StickMath.DEFAULT_DEADZONE)
        inputMerger.writeStick(id, group, nx, ny)
        publish()
        scheduleHold(key, holdMs) {
            inputMerger.writeStick(id, group, 0f, 0f)
            publish()
        }
    }

    fun injectTrigger(lt: Float?, rt: Float?, holdMs: Long) {
        val id = InputSourceId.Command
        sticks.markInputSource(id)
        if (lt != null) {
            cancelHold("trigger:lt")
            scheduleHold("trigger:lt", holdMs) {
                inputMerger.writeTrigger(id, 0f, null)
                publish()
            }
        }
        if (rt != null) {
            cancelHold("trigger:rt")
            scheduleHold("trigger:rt", holdMs) {
                inputMerger.writeTrigger(id, null, 0f)
                publish()
            }
        }
        inputMerger.writeTrigger(id, lt, rt)
        publish()
    }

    private fun scheduleHold(key: String, holdMs: Long, release: () -> Unit) {
        if (holdMs <= 0) return
        injectHoldJobs[key] = launchJob {
            delay(holdMs)
            release()
            injectHoldJobs.remove(key)
        }
    }

    private fun cancelHold(key: String) {
        injectHoldJobs.remove(key)?.cancel()
    }

    fun clearInjectedInput() {
        injectHoldJobs.values.forEach { it.cancel() }
        injectHoldJobs.clear()
        inputMerger.drop(InputSourceId.Command)
        publishInput()
    }

    // ==================== 通道观察 ====================

    private fun newestNotice(notices: List<Notice>): Notice? =
        notices.firstOrNull { !it.replayed && it.seq !in dismissedNotices }

    private fun nextRestartState(
        current: InferenceRestartState,
        inference: InferenceStatus
    ): InferenceRestartState {
        val fresh = inference.startedAtMs != restartBaseline || restartBaseline == 0L
        if (inference.state == InferenceStatus.State.STATE_RUNNING && fresh) {
            return InferenceRestartState.IDLE
        }
        if (current != InferenceRestartState.REQUESTED) return current
        return when (inference.state) {
            InferenceStatus.State.STATE_FAILED -> InferenceRestartState.FAILED
            else -> current
        }
    }

    init {
        launchJob { observeConnectionStatus() }
        launchJob { observeRobotStatus() }
        launchJob { observeSkillState() }
        launchJob { observeStopReceipts() }
        launchJob { observeSilentStateSync() }
        startSendLoop()
    }

    private fun startSendLoop() {
        sendJob?.cancel()
        sendJob = sendScope.launch {
            while (isActive) {
                val start = clock.uptimeMs()
                sendControlPacket()
                val spent = clock.uptimeMs() - start
                delay((sendIntervalMs - spent).coerceAtLeast(0L))
            }
        }
    }

    private suspend fun observeConnectionStatus() {
        channel.connectionStatus.collect { status ->
            val previous = _state.value.connectionStatus
            if (status == ConnectionStatus.DISCONNECTED || status == ConnectionStatus.FAILED) {
                cancelControlStateRequest(
                    if (_controlWorkspacePending.value != null) "连接已中断" else null
                )
                _controlWorkspaceDialog.value = null
                releaseControlWorkspaceVirtualInputs()
                endControlDisableSeq++
                endControlDisableJob?.cancel()
                endControlDisableJob = null
                resetAbCombo()
                inputMerger.reset()
                publish()
                updateState { it.copy(pressedButtons = emptySet()) }
                resyncPending = false
                resyncWasManual = false
                resyncRequestId = null
                resyncTimeoutJob?.cancel()
                resyncTimeoutJob = null
                lastProtectionFailed = false
                val unexpected = previous == ConnectionStatus.CONNECTED && !manualDisconnect
                if (unexpected) {
                    onHaptic(HapticsEvent.DISCONNECT)
                }
                if (unexpected && (inSession() || isControlRoute())) {
                    inputRecenterGate.latch()
                    val next = StopSafetyReducer.reduce(
                        _stopFeedback.value,
                        StopEvent.Disconnected(nowUptimeMs())
                    )
                    applyStopTransition(next)
                    updateState { it.copy(stateUnknown = true) }
                    if (_endControlState.value.active) {
                        _endControlState.value = EndControlState(
                            step = EndControlStep.BLOCKED,
                            blockReason = EndControlReducer.BLOCK_DISCONNECTED
                        )
                    }
                }
                updateState { it.copy(connectionStatus = status) }
            } else {
                updateState { it.copy(connectionStatus = status) }
                if (status == ConnectionStatus.CONNECTED) {
                    manualDisconnect = false
                    if (previous != ConnectionStatus.CONNECTED) {
                        val restored = StopSafetyReducer.reduce(
                            _stopFeedback.value,
                            StopEvent.ConnectionRestored(nowUptimeMs())
                        )
                        applyStopTransition(restored)
                        if (_stopFeedback.value.stage == StopStage.UNCONFIRMED ||
                            _state.value.stateUnknown
                        ) {
                            requestRobotStateResync(manual = false)
                        }
                    }
                }
            }
        }
    }

    private suspend fun observeRobotStatus() {
        launchJob {
            channel.status.collect { status ->
                if (status == null) {
                    restartJob?.cancel()
                    restartJob = null
                    updateState {
                        it.copy(
                            route = RouteState.ROUTE_STATE_UNSPECIFIED,
                            inference = null,
                            inferenceRestartState = InferenceRestartState.IDLE
                        )
                    }
                    return@collect
                }
                val blocked = status.route == RouteState.ROUTE_STATE_GAMEPAD
                if (blocked != routeBlocked) {
                    routeBlocked = blocked
                    if (blocked) {
                        inputMerger.reset()
                        publishInput()
                        sendControlPacket()
                    }
                }
                val inference = status.inference
                val fields = status.fieldsList.associate { it.key to it.value }
                val serverStopLatched = fields["control_stop_latched"]?.let {
                    it == "1" || it.equals("true", ignoreCase = true)
                } == true
                updateState { current ->
                    current.copy(
                        route = status.route,
                        inference = inference,
                        inferenceReady = status.fieldsList.none {
                            it.key == "inference_ready" && it.value == "false"
                        },
                        inferenceRestartState = nextRestartState(current.inferenceRestartState, inference),
                        controlStopLatched = serverStopLatched
                    )
                }
            }
        }
        launchJob {
            channel.notices.collect { notices ->
                dismissedNotices.retainAll(notices.map { it.seq }.toSet())
                updateState {
                    it.copy(notices = notices, activeNotice = newestNotice(notices))
                }
            }
        }
        launchJob {
            channel.leaseState.collect { lease ->
                updateState { it.copy(leaseState = lease) }
            }
        }
        launchJob {
            channel.takeoverRequest.collect { request ->
                updateState { it.copy(takeoverRequest = request) }
            }
        }
        launchJob {
            channel.takeoverOutcome.collect { outcome ->
                updateState { it.copy(takeoverOutcome = outcome) }
            }
        }
    }

    private suspend fun observeSkillState() {
        channel.skillState.collect { state ->
            val locked = SkillExecutionPolicy.isLocked(state)
            val previousLocked = SkillExecutionPolicy.isLocked(_state.value.skillState)
            if (locked && !previousLocked) {
                inputMerger.reset()
                publishInput()
                sendControlPacket()
            }
            val protection = ProtectionStatePolicy.fromSkillState(state)
            val protectionFailed = ProtectionStatePolicy.protectFailed(protection)
            if (protectionFailed && !lastProtectionFailed) {
                onHaptic(HapticsEvent.DISCONNECT)
            }
            lastProtectionFailed = protectionFailed
            val fresh = state != null && !state.stale && !state.missing
            val resyncRequested = resyncPending
            var synced = false
            val syncedManual = resyncWasManual
            if (resyncPending && fresh) {
                resyncPending = false
                resyncWasManual = false
                resyncRequestId = null
                resyncTimeoutJob?.cancel()
                resyncTimeoutJob = null
                synced = true
            }
            updateState { current ->
                current.copy(
                    skillState = state,
                    protectionState = protection,
                    protectFailed = ProtectionStatePolicy.protectFailed(protection),
                    stateUnknown = StateUnknownPolicy.afterSkillState(
                        currentUnknown = current.stateUnknown,
                        resyncPending = resyncRequested,
                        fresh = fresh,
                        resyncRequestedForThisState = true
                    ),
                    stateSyncError = if (fresh) false else current.stateSyncError
                )
            }
            if (synced && state != null) {
                if (syncedManual) {
                    toast("状态已同步 · 当前为「${RobotBodyStateMapper.map(state).label}」态")
                }
                if (_endControlState.value.step == EndControlStep.BLOCKED &&
                    _endControlState.value.blockReason == EndControlReducer.BLOCK_UNKNOWN
                ) {
                    _endControlState.value = EndControlState()
                }
            }
        }
    }

    private suspend fun observeStopReceipts() {
        channel.stopReceipts.collect { receipt ->
            val current = _stopFeedback.value
            if (receipt.requestId != current.requestId) return@collect
            val now = nowUptimeMs()
            val next = when (receipt.stage) {
                StopReceiptStage.RECEIVED -> StopSafetyReducer.reduce(
                    current, StopEvent.ServerReceived(receipt.requestId, now)
                )
                StopReceiptStage.STOPPED -> StopSafetyReducer.reduce(
                    current,
                    StopEvent.Confirmed(
                        requestId = receipt.requestId,
                        nowMs = now,
                        softwareStopped = receipt.softwareStopped,
                        motorState = receipt.motorState,
                        estopState = receipt.estopState
                    )
                )
                StopReceiptStage.FAILED -> StopSafetyReducer.reduce(
                    current,
                    StopEvent.Failed(receipt.requestId, now, receipt.reason)
                )
                StopReceiptStage.CLEARED -> StopSafetyReducer.reduce(
                    current, StopEvent.LockCleared
                )
            }
            applyStopTransition(next)
        }
    }

    private suspend fun observeSilentStateSync() {
        while (scope.isActive) {
            val state = _state.value
            val skill = channel.skillState.value
            val connected = state.connectionStatus == ConnectionStatus.CONNECTED
            val stale = connected && skill != null && skill.stale &&
                !InferenceProcessPolicy.isTerminated(state.inference)
            if (!stale) {
                staleObservedSinceMs = null
                lastSilentResyncAtMs = 0L
                if (state.stateSyncError) {
                    updateState { it.copy(stateSyncError = false) }
                }
            } else {
                val now = nowUptimeMs()
                val since = staleObservedSinceMs ?: now.also { staleObservedSinceMs = now }
                if (!resyncPending && now - lastSilentResyncAtMs >= SILENT_RESYNC_INTERVAL_MS) {
                    lastSilentResyncAtMs = now
                    requestRobotStateResync(manual = false)
                }
                if (!isControlRoute()) {
                    staleObservedSinceMs = null
                    if (state.stateSyncError) {
                        updateState { it.copy(stateSyncError = false) }
                    }
                } else if (!state.stateSyncError && now - since >= SILENT_RESYNC_ERROR_DELAY_MS) {
                    updateState { it.copy(stateSyncError = true) }
                }
            }
            delay(SILENT_RESYNC_INTERVAL_MS)
        }
    }

    // ==================== 控制帧发送 ====================

    private fun sendControlPacket() {
        val state = _state.value
        if (!ControlInputSafetyPolicy.shouldSendControl(
                state.connectionStatus == ConnectionStatus.CONNECTED,
                appForeground
            )
        ) return
        val stop = _stopFeedback.value
        if (StopSafetyPolicy.isPending(stop) ||
            StopSafetyPolicy.isUnconfirmed(stop) ||
            stop.stoppedLocked || stop.unreachable ||
            state.isEstopping ||
            state.stateUnknown ||
            ProtectionStatePolicy.blocksMotion(state.protectionState) ||
            state.protectFailed
        ) return
        val driveAllowed = if (isControlRoute()) controlDriveAllowedNow() else true
        val base = if (routeBlocked || !driveAllowed) {
            ControlSnapshot()
        } else {
            controlSnapshot.get()
        }
        val pulse = controlPulseButtons
        val snapshot = if (pulse.isEmpty()) base else base.copy(buttons = base.buttons + pulse)
        dispatchControlPacket(snapshot)
    }

    private fun sendZeroControlPacketNow() {
        if (_state.value.connectionStatus != ConnectionStatus.CONNECTED) return
        if (!channel.hasLease) return
        dispatchControlPacket(ControlSnapshot())
    }

    private fun dispatchControlPacket(snapshot: ControlSnapshot) {
        val pressed = snapshot.buttons
        val axes = snapshot.axes
        fun Float.truncate3(): Float = (Math.round(this * 1000) / 1000f)
        val packet = ControlPacket(
            timestamp = clock.nowMs(),
            sequence = ++seqCounter,
            leftStickX = axes.lx.truncate3(),
            leftStickY = axes.ly.truncate3(),
            rightStickX = (-axes.lx).truncate3(),
            rightStickY = (-axes.ly).truncate3(),
            btnA = GamepadButton.A in pressed,
            btnB = GamepadButton.B in pressed,
            btnX = GamepadButton.X in pressed,
            btnY = GamepadButton.Y in pressed,
            btnLb = GamepadButton.LB in pressed,
            btnRb = GamepadButton.RB in pressed,
            btnLt = false,
            btnRt = false,
            lt = axes.lt.truncate3(),
            rt = axes.rt.truncate3(),
            dpadUp = GamepadButton.DPAD_UP in pressed,
            dpadDown = GamepadButton.DPAD_DOWN in pressed,
            dpadLeft = GamepadButton.DPAD_LEFT in pressed,
            dpadRight = GamepadButton.DPAD_RIGHT in pressed
        )
        channel.sendControl(packet)
    }

    fun close() {
        if (closed) return
        closed = true
        stopTimeoutJob?.cancel()
        resyncTimeoutJob?.cancel()
        endControlDisableJob?.cancel()
        cancelAbComboTick()
        restartJob?.cancel()
        cancelControlStateRequest()
        clearInjectedInput()
        sendJob?.cancel()
        jobs.forEach { it.cancel() }
        jobs.clear()
    }

    companion object {
        private const val SILENT_RESYNC_INTERVAL_MS = 2_000L
        private const val SILENT_RESYNC_ERROR_DELAY_MS = 5_000L
        private const val INFERENCE_RESTART_TIMEOUT_MS = 60_000L
    }
}
