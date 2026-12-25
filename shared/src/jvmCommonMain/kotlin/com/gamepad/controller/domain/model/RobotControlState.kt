// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

import com.gamepad.controller.data.model.enums.ConnectionStatus
import com.gamepad.controller.data.model.enums.GamepadButton
import roboparty.v1.Skill.SkillState
import roboparty.v1.Status.InferenceStatus
import roboparty.v1.Status.Notice
import roboparty.v1.Status.RouteState

/**
 * 控制编排共享状态：连接/本体/推理/租约/停止/保护/通知等由
 * [RobotControlController] 统一维护，Android ViewModel 与桌面会话映射到各自 UI。
 */
data class RobotControlState(
    val connectionStatus: ConnectionStatus = ConnectionStatus.DISCONNECTED,
    val skillState: SkillState? = null,
    val inference: InferenceStatus? = null,
    val inferenceReady: Boolean = true,
    val route: RouteState = RouteState.ROUTE_STATE_UNSPECIFIED,
    val notices: List<Notice> = emptyList(),
    val activeNotice: Notice? = null,
    val inferenceRestartState: InferenceRestartState = InferenceRestartState.IDLE,
    val protectFailed: Boolean = false,
    val protectionState: ProtectionState = ProtectionState.NONE,
    val stateUnknown: Boolean = false,
    val stateSyncError: Boolean = false,
    val controlStopLatched: Boolean = false,
    val leaseState: LeaseState = LeaseState.IDLE,
    val takeoverRequest: TakeoverRequest? = null,
    val takeoverOutcome: TakeoverOutcome? = null,
    val isEstopping: Boolean = false,
    val estopStatus: EstopStatus = EstopStatus.IDLE,
    val pressedButtons: Set<GamepadButton> = emptySet()
) {
    val connected: Boolean get() = connectionStatus == ConnectionStatus.CONNECTED
    val appBlocked: Boolean get() = route == RouteState.ROUTE_STATE_GAMEPAD
}

/** 控制工作台与全局状态栏共用的纯输入工厂（基于共享控制状态）。 */
object ControlGlobalStatusFactory {
    fun from(
        state: RobotControlState,
        stopFeedback: StopFeedbackState,
        skillState: SkillState? = state.skillState,
        inSession: Boolean,
        validationError: Boolean,
        batterySocPercent: Float?,
        onControl: Boolean
    ): GlobalStatusInput {
        val bodyState = RobotBodyStateMapper.map(skillState).state
        val bodyStale = bodyState == RobotBodyState.STALE
        val inferenceTerminated = bodyStale &&
            InferenceProcessPolicy.isTerminated(state.inference)
        val staleSilent = bodyStale &&
            !inferenceTerminated &&
            !state.stateUnknown &&
            !state.stateSyncError
        val stateUnknown = state.stateUnknown ||
            (bodyStale && !staleSilent) ||
            (skillState != null && bodyState == RobotBodyState.UNKNOWN)
        val connected = state.connected
        val disconnectedInSession = !connected && (inSession || state.stateUnknown)
        return GlobalStatusInput(
            connected = connected,
            disconnectedInSession = disconnectedInSession,
            stopPending = StopSafetyPolicy.isPending(stopFeedback),
            stopUnconfirmed = StopSafetyPolicy.isUnconfirmed(stopFeedback),
            protectFailed = state.protectFailed ||
                state.protectionState == ProtectionState.PROTECT_FAILED,
            inferenceTerminated = inferenceTerminated,
            stateUnknown = stateUnknown,
            stoppedLocked = stopFeedback.stoppedLocked || state.controlStopLatched,
            validationError = validationError,
            batterySocPercent = if (connected) batterySocPercent else null,
            onControl = onControl
        )
    }
}
