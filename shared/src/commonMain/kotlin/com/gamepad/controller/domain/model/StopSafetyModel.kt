// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

import com.gamepad.controller.data.model.enums.GamepadButton
import com.gamepad.controller.data.model.packet.AxesState

/** 停止运动四阶段：已发请求 / 已收到 / 已确认停止 / 未收到确认。 */
enum class StopStage { IDLE, REQUEST_SENT, RECEIVED, CONFIRMED, UNCONFIRMED }

enum class StopSource { BUTTON, AB_COMBO, END_CONTROL, EXTERNAL }

enum class StopStepStatus { PENDING, ACTIVE, DONE, ERROR }

data class StopStep(
    val label: String,
    val status: StopStepStatus,
    val detail: String? = null
)

enum class StopFeedbackMode {
    NONE,
    REQUEST_SENT,
    RECEIVED,
    CONFIRMED,
    UNCONFIRMED,
    UNREACHABLE
}

/**
 * 停止请求的本地反馈状态。只保存请求/回执的真实时序，不把“已发请求”当成
 * “机器人已停止”；未确认/断连时明确提示现场硬件急停/吊绳。
 */
data class StopFeedbackState(
    val stage: StopStage = StopStage.IDLE,
    val requestId: String? = null,
    val source: StopSource? = null,
    val requestedAtMs: Long = 0L,
    val receivedAtMs: Long? = null,
    val confirmedAtMs: Long? = null,
    val unconfirmedAtMs: Long? = null,
    val reason: String? = null,
    val unreachable: Boolean = false,
    val stoppedLocked: Boolean = false
)

sealed interface StopEvent {
    data class Requested(
        val requestId: String,
        val nowMs: Long,
        val source: StopSource = StopSource.BUTTON
    ) : StopEvent

    data class ServerReceived(val requestId: String, val nowMs: Long) : StopEvent

    data class Confirmed(
        val requestId: String,
        val nowMs: Long,
        val softwareStopped: Boolean = true,
        val motorState: String = "unknown",
        val estopState: String = "unknown"
    ) : StopEvent

    data class Failed(
        val requestId: String,
        val nowMs: Long,
        val reason: String? = null
    ) : StopEvent

    data class TimedOut(val requestId: String, val nowMs: Long) : StopEvent

    data class Disconnected(val nowMs: Long) : StopEvent

    /** 重新连接后：不能假装停止已确认；未完成的请求转为未收到确认。 */
    data class ConnectionRestored(val nowMs: Long) : StopEvent

    /** 连接边界重置：新连接或明确退出当前会话时清空旧回执。 */
    data object SessionReset : StopEvent

    /** 机器人真实确认停止锁存已解除（clear stop 回执/成功解除后）。 */
    data object LockCleared : StopEvent
}

object StopSafetyPolicy {
    /** 服务端真实停止流程：SIGTERM 后等 5s 再 SIGKILL，留足余量。 */
    const val STOP_CONFIRM_TIMEOUT_MS = 15_000L
    const val STEP_REQUESTED = "已发请求"
    const val STEP_RECEIVED = "已收到"
    const val STEP_CONFIRMED = "已确认停止"
    const val STEP_UNCONFIRMED = "未收到确认"

    fun isPending(state: StopFeedbackState): Boolean =
        !state.unreachable &&
            (state.stage == StopStage.REQUEST_SENT || state.stage == StopStage.RECEIVED)

    fun isUnconfirmed(state: StopFeedbackState): Boolean =
        !state.unreachable && state.stage == StopStage.UNCONFIRMED

    fun isConfirmed(state: StopFeedbackState): Boolean =
        state.stage == StopStage.CONFIRMED

    fun stopButtonLabel(connected: Boolean, state: StopFeedbackState): String {
        val connectionLost = !connected || state.unreachable
        return when {
            // A confirmed stop stays confirmed even if the link drops later.
            state.stage == StopStage.CONFIRMED ->
                if (connectionLost) "已确认停止" else "停止运动"
            connectionLost -> "无法送达"
            isPending(state) -> "停止中…"
            else -> "停止运动"
        }
    }
}

object StopSafetyReducer {
    fun reduce(state: StopFeedbackState, event: StopEvent): StopFeedbackState = when (event) {
        is StopEvent.Requested -> state.copy(
            stage = StopStage.REQUEST_SENT,
            requestId = event.requestId,
            source = event.source,
            requestedAtMs = event.nowMs,
            receivedAtMs = null,
            confirmedAtMs = null,
            unconfirmedAtMs = null,
            reason = null,
            unreachable = false
        )

        is StopEvent.ServerReceived -> {
            if (event.requestId != state.requestId) state
            else if (state.stage != StopStage.REQUEST_SENT) state
            else state.copy(
                stage = StopStage.RECEIVED,
                receivedAtMs = event.nowMs,
                unreachable = false
            )
        }

        is StopEvent.Confirmed -> {
            if (event.requestId != state.requestId) state
            else if (state.stage != StopStage.REQUEST_SENT &&
                state.stage != StopStage.RECEIVED &&
                state.stage != StopStage.CONFIRMED
            ) state
            else state.copy(
                stage = StopStage.CONFIRMED,
                confirmedAtMs = event.nowMs,
                unreachable = false,
                reason = if (event.softwareStopped) {
                    "software_stopped=true motor_state=${event.motorState} estop_state=${event.estopState}"
                } else {
                    null
                },
                stoppedLocked = true
            )
        }

        is StopEvent.Failed -> {
            if (event.requestId != state.requestId) state
            else if (state.stage != StopStage.REQUEST_SENT &&
                state.stage != StopStage.RECEIVED
            ) state
            else state.copy(
                stage = StopStage.UNCONFIRMED,
                unconfirmedAtMs = event.nowMs,
                reason = event.reason ?: "stop_failed",
                unreachable = false
            )
        }

        is StopEvent.TimedOut -> {
            if (event.requestId != state.requestId) state
            else if (state.stage != StopStage.REQUEST_SENT &&
                state.stage != StopStage.RECEIVED
            ) state
            else state.copy(
                stage = StopStage.UNCONFIRMED,
                unconfirmedAtMs = event.nowMs,
                reason = "timeout",
                unreachable = false
            )
        }

        is StopEvent.Disconnected -> state.copy(
            unreachable = true,
            reason = "disconnected"
        )

        is StopEvent.ConnectionRestored -> when (state.stage) {
            StopStage.REQUEST_SENT, StopStage.RECEIVED, StopStage.UNCONFIRMED -> state.copy(
                stage = StopStage.UNCONFIRMED,
                unconfirmedAtMs = if (state.unconfirmedAtMs != null) state.unconfirmedAtMs
                else event.nowMs,
                reason = "disconnected",
                unreachable = false
            )
            else -> state.copy(
                unreachable = false,
                reason = if (state.stage == StopStage.IDLE) null else state.reason
            )
        }

        StopEvent.SessionReset -> StopFeedbackState()

        StopEvent.LockCleared -> state.copy(
            stage = StopStage.IDLE,
            requestId = null,
            source = null,
            requestedAtMs = 0L,
            receivedAtMs = null,
            confirmedAtMs = null,
            unconfirmedAtMs = null,
            reason = null,
            unreachable = false,
            stoppedLocked = false
        )
    }
}

data class StopFeedbackUi(
    val mode: StopFeedbackMode,
    val visible: Boolean,
    val title: String?,
    val description: String?,
    val steps: List<StopStep>,
    val guideHardware: Boolean = false,
    val canRetry: Boolean = false,
    val canResync: Boolean = false,
    val activePending: Boolean = false,
    val unconfirmed: Boolean = false,
    val confirmed: Boolean = false,
    val unreachable: Boolean = false,
    val connectionInterrupted: Boolean = false,
    val stoppedLocked: Boolean = false
)

object StopFeedbackUiFactory {

    fun derive(state: StopFeedbackState, connected: Boolean): StopFeedbackUi {
        val connectionLost = !connected || state.unreachable
        val activeStage = state.stage
        val mode = when {
            // Once the robot has confirmed stop, a later link loss must not turn
            // it into "unreachable / 无法送达": show confirmed stop + connection truth.
            activeStage == StopStage.CONFIRMED -> StopFeedbackMode.CONFIRMED
            connectionLost -> StopFeedbackMode.UNREACHABLE
            activeStage == StopStage.REQUEST_SENT -> StopFeedbackMode.REQUEST_SENT
            activeStage == StopStage.RECEIVED -> StopFeedbackMode.RECEIVED
            activeStage == StopStage.UNCONFIRMED -> StopFeedbackMode.UNCONFIRMED
            else -> StopFeedbackMode.NONE
        }
        val requestUnreachable = connectionLost && activeStage != StopStage.CONFIRMED
        val steps = listOf(
            StopStep(
                label = StopSafetyPolicy.STEP_REQUESTED,
                status = when {
                    activeStage != StopStage.IDLE -> StopStepStatus.DONE
                    connectionLost -> StopStepStatus.ERROR
                    else -> StopStepStatus.PENDING
                },
                detail = if (connectionLost && activeStage == StopStage.IDLE) "无法送达" else null
            ),
            StopStep(
                label = StopSafetyPolicy.STEP_RECEIVED,
                status = when {
                    activeStage == StopStage.RECEIVED ||
                        activeStage == StopStage.CONFIRMED -> StopStepStatus.DONE
                    requestUnreachable && activeStage != StopStage.IDLE -> StopStepStatus.ERROR
                    activeStage == StopStage.REQUEST_SENT -> StopStepStatus.ACTIVE
                    activeStage == StopStage.UNCONFIRMED -> StopStepStatus.ERROR
                    else -> StopStepStatus.PENDING
                }
            ),
            StopStep(
                label = StopSafetyPolicy.STEP_CONFIRMED,
                status = when {
                    activeStage == StopStage.CONFIRMED -> StopStepStatus.DONE
                    activeStage == StopStage.UNCONFIRMED ||
                        (requestUnreachable && activeStage != StopStage.IDLE) ->
                        StopStepStatus.ERROR
                    else -> StopStepStatus.PENDING
                }
            ),
            StopStep(
                label = StopSafetyPolicy.STEP_UNCONFIRMED,
                status = when {
                    activeStage == StopStage.UNCONFIRMED -> StopStepStatus.ERROR
                    else -> StopStepStatus.PENDING
                }
            )
        )
        val (title, desc) = when (mode) {
            StopFeedbackMode.UNREACHABLE -> "连接已中断 · 停止请求无法送达" to
                "通信已中断，停止请求无法送达机器人。请立即使用现场独立硬件急停或吊绳确保安全。"
            StopFeedbackMode.REQUEST_SENT -> "已发送停止请求" to
                "停止请求已发出，正在等待机器人接收；操控输入已归零并锁定。"
            StopFeedbackMode.RECEIVED -> "机器人已收到停止请求" to
                "机器人已确认收到请求，正在执行软件停止；确认前请勿靠近。"
            StopFeedbackMode.CONFIRMED -> "机器人已确认停止" to
                "机器人已确认软件停止。软件停止不等同于本体硬件急停或电机断电确认。"
            StopFeedbackMode.UNCONFIRMED -> "未收到停止确认" to
                "停止请求超时或失败未获机器人确认。请立即使用现场独立硬件急停或吊绳确保安全。"
            StopFeedbackMode.NONE -> null to null
        }
        return StopFeedbackUi(
            mode = mode,
            visible = mode != StopFeedbackMode.NONE || state.stage != StopStage.IDLE,
            title = title,
            description = desc,
            steps = steps,
            guideHardware = mode == StopFeedbackMode.UNREACHABLE ||
                mode == StopFeedbackMode.UNCONFIRMED ||
                (mode == StopFeedbackMode.CONFIRMED && connectionLost),
            canRetry = mode == StopFeedbackMode.UNCONFIRMED,
            canResync = mode == StopFeedbackMode.UNCONFIRMED ||
                mode == StopFeedbackMode.UNREACHABLE,
            activePending = mode == StopFeedbackMode.REQUEST_SENT ||
                mode == StopFeedbackMode.RECEIVED,
            unconfirmed = mode == StopFeedbackMode.UNCONFIRMED,
            confirmed = mode == StopFeedbackMode.CONFIRMED,
            unreachable = mode == StopFeedbackMode.UNREACHABLE,
            connectionInterrupted = connectionLost,
            stoppedLocked = state.stoppedLocked
        )
    }
}

sealed interface AbComboEvent {
    data object StopTriggered : AbComboEvent
    data object SingleA : AbComboEvent
    data object SingleB : AbComboEvent
}

/** 控制页 A+B 按住进度条所需的真实按键状态。 */
data class AbComboHoldUi(
    val active: Boolean = false,
    val bothSinceMs: Long = 0L,
    val holdMs: Long = AbComboArbiter.DEFAULT_HOLD_MS,
    val triggered: Boolean = false
)

/**
 * 手柄 A+B 组合仲裁：
 * - 两键同时按住满 [holdMs] 才触发全局停止；
 * - 只要两键曾同时按下（无论是否满 1s），全部松开前都抑制单键动作，
 *   避免瞄准组合键时误触发 A/B 的复位/失能/返回等普通动作；
 * - 单独按 A 或 B 仍按普通单键（松开触发）执行；全部松开重置。
 */
class AbComboArbiter(val holdMs: Long = DEFAULT_HOLD_MS) {
    private var aDown = false
    private var bDown = false
    private var bothSinceMs: Long? = null
    private var comboAttempted = false
    private var triggered = false

    val isATriggered: Boolean get() = triggered
    val aIsDown: Boolean get() = aDown
    val bIsDown: Boolean get() = bDown

    fun onButton(button: GamepadButton, isDown: Boolean, nowMs: Long): List<AbComboEvent> {
        if (button != GamepadButton.A && button != GamepadButton.B) return emptyList()
        val isA = button == GamepadButton.A
        return if (isDown) {
            onDown(isA, nowMs)
        } else {
            onUp(isA)
        }
    }

    private fun onDown(isA: Boolean, nowMs: Long): List<AbComboEvent> {
        if (isA) {
            if (aDown) return emptyList()
            aDown = true
        } else {
            if (bDown) return emptyList()
            bDown = true
        }
        if (aDown && bDown && !triggered) {
            comboAttempted = true
            if (bothSinceMs == null) bothSinceMs = nowMs
            if (holdMs <= 0L) {
                triggered = true
                return listOf(AbComboEvent.StopTriggered)
            }
        }
        return emptyList()
    }

    private fun onUp(isA: Boolean): List<AbComboEvent> {
        if (isA) {
            if (!aDown) return emptyList()
            aDown = false
        } else {
            if (!bDown) return emptyList()
            bDown = false
        }
        if (!aDown && !bDown) {
            val suppressSingle = triggered || comboAttempted
            triggered = false
            comboAttempted = false
            bothSinceMs = null
            return if (suppressSingle) emptyList() else listOf(
                if (isA) AbComboEvent.SingleA else AbComboEvent.SingleB
            )
        }
        bothSinceMs = null
        if (triggered || comboAttempted) {
            // Chord attempt / combo fired: swallow single-key releases until both are up.
            return emptyList()
        }
        return listOf(if (isA) AbComboEvent.SingleA else AbComboEvent.SingleB)
    }

    /** 周期调用：同时按住达到 [holdMs] 后触发一次。 */
    fun tick(nowMs: Long): List<AbComboEvent> {
        if (triggered || !aDown || !bDown) return emptyList()
        val since = bothSinceMs ?: return emptyList()
        if (nowMs - since < holdMs) return emptyList()
        triggered = true
        return listOf(AbComboEvent.StopTriggered)
    }

    /** 下一次需要 tick 的绝对时间；未同时按住/已触发时返回 null。 */
    fun nextTriggerAtMs(): Long? {
        if (triggered || !aDown || !bDown) return null
        val since = bothSinceMs ?: return null
        return since + holdMs
    }

    /** A+B 同时按住的进度（0..1），用于按钮外圈进度条；未同时按住为 0。 */
    fun progress(nowMs: Long): Float {
        if (!aDown || !bDown) return 0f
        if (triggered) return 1f
        val since = bothSinceMs ?: return 0f
        if (holdMs <= 0L) return 1f
        return ((nowMs - since).toFloat() / holdMs.toFloat()).coerceIn(0f, 1f)
    }

    /** 当前按住快照；供 UI 用帧时钟做平滑进度动画，避免每帧重组页面。 */
    fun holdState(): AbComboHoldUi {
        if (!aDown || !bDown) return AbComboHoldUi()
        return AbComboHoldUi(
            active = true,
            bothSinceMs = bothSinceMs ?: 0L,
            holdMs = holdMs,
            triggered = triggered
        )
    }

    fun reset() {
        aDown = false
        bDown = false
        bothSinceMs = null
        comboAttempted = false
        triggered = false
    }

    companion object {
        const val DEFAULT_HOLD_MS = 1_000L
    }
}

enum class InputLossCause { BACKGROUND, LOCKSCREEN, DEVICE_DISCONNECTED, INPUT_INTERRUPTED }

data class InputSafetyAction(
    val zeroAllInputs: Boolean,
    val stopSendingControl: Boolean,
    val requireNeutralBeforeResume: Boolean,
    val resetAbCombo: Boolean
)

/**
 * 切后台/锁屏/输入中断的纯策略：立即归零、停止发送控制帧（服务端输入超时
 * 后停止转发），回前台/设备恢复后必须等输入回中才恢复控制，绝不自动恢复运动。
 */
object ControlInputSafetyPolicy {

    fun onLoss(cause: InputLossCause): InputSafetyAction = InputSafetyAction(
        zeroAllInputs = true,
        stopSendingControl = cause == InputLossCause.BACKGROUND ||
            cause == InputLossCause.LOCKSCREEN,
        requireNeutralBeforeResume = true,
        resetAbCombo = true
    )

    fun onResume(): InputSafetyAction = InputSafetyAction(
        zeroAllInputs = true,
        stopSendingControl = false,
        requireNeutralBeforeResume = true,
        resetAbCombo = true
    )

    fun shouldSendControl(connected: Boolean, foreground: Boolean): Boolean =
        connected && foreground

    fun axesNeutral(axes: AxesState): Boolean =
        axes.lx == 0f && axes.ly == 0f && axes.rx == 0f && axes.ry == 0f &&
            axes.lt <= AxesState.TRIGGER_EPSILON && axes.rt <= AxesState.TRIGGER_EPSILON
}

/** 输入中断/回前台后的回中门闩：直到收到中性轴帧才放行新输入。 */
class InputRecenterGate {
    var requiresRecenter: Boolean = false
        private set

    fun latch() {
        requiresRecenter = true
    }

    /** @return true 表示该轴帧可以被处理/下发。 */
    fun acceptAxes(axes: AxesState): Boolean {
        if (!requiresRecenter) return true
        if (!ControlInputSafetyPolicy.axesNeutral(axes)) return false
        requiresRecenter = false
        return true
    }

    fun reset() {
        requiresRecenter = false
    }
}
