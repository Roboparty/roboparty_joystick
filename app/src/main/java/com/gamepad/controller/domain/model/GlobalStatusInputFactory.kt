// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

import roboparty.v1.Skill.SkillState

/** ViewModel/UI 共用映射：从真实 UiState/停止/技能/校验状态构造全局状态输入。 */
object GlobalStatusInputFactory {
    fun from(
        connected: Boolean,
        inSession: Boolean,
        uiState: UiState,
        stopFeedback: StopFeedbackState,
        skillState: SkillState?,
        validationError: Boolean,
        batterySocPercent: Float?,
        onControl: Boolean
    ): GlobalStatusInput {
        val bodyState = RobotBodyStateMapper.map(skillState).state
        // 尚未收到首帧 SkillState 时不算“状态未知”（避免连接初期/校验失败时误报）；
        // 收到未知/过期快照或请求超时才算状态未知。
        val bodyStale = bodyState == RobotBodyState.STALE
        val inferenceTerminated = bodyStale &&
            InferenceProcessPolicy.isTerminated(uiState.inference)
        val staleSilent = bodyStale &&
            !inferenceTerminated &&
            !uiState.stateUnknown &&
            !uiState.stateSyncError
        val stateUnknown = uiState.stateUnknown ||
            (bodyStale && !staleSilent) ||
            (skillState != null && bodyState == RobotBodyState.UNKNOWN)
        val disconnectedInSession = !connected && (inSession || uiState.stateUnknown)
        return GlobalStatusInput(
            connected = connected,
            disconnectedInSession = disconnectedInSession,
            stopPending = StopSafetyPolicy.isPending(stopFeedback),
            stopUnconfirmed = StopSafetyPolicy.isUnconfirmed(stopFeedback),
            protectFailed = uiState.protectFailed ||
                uiState.protectionState == ProtectionState.PROTECT_FAILED,
            inferenceTerminated = inferenceTerminated,
            stateUnknown = stateUnknown,
            stoppedLocked = stopFeedback.stoppedLocked || uiState.controlStopLatched,
            validationError = validationError,
            batterySocPercent = if (connected) batterySocPercent else null,
            onControl = onControl
        )
    }
}
