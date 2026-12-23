// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

enum class EndControlStep {
    IDLE,
    STOPPING,
    AWAIT_HOIST_CONFIRM,
    DISABLING,
    AWAIT_DISABLE_CONFIRM,
    COMPLETED,
    BLOCKED
}

data class EndControlState(
    val active: Boolean = false,
    val step: EndControlStep = EndControlStep.IDLE,
    val requestId: String? = null,
    val blockReason: String? = null
) {
    val awaitingHoistConfirm: Boolean
        get() = active && step == EndControlStep.AWAIT_HOIST_CONFIRM
}

sealed interface EndControlEvent {
    data class Start(
        val connected: Boolean,
        val inSession: Boolean,
        val validationFailed: Boolean,
        val bodyState: RobotBodyState,
        val stopStage: StopStage,
        val stopUnconfirmed: Boolean,
        val stateUnknown: Boolean,
        val protectFailed: Boolean
    ) : EndControlEvent

    data class StopConfirmed(val bodyState: RobotBodyState) : EndControlEvent
    data class HoistConfirmed(val bodyState: RobotBodyState) : EndControlEvent
    data class DisableConfirmed(val bodyState: RobotBodyState) : EndControlEvent
    data class DisableFailed(val reason: String?) : EndControlEvent
    data object DisableTimedOut : EndControlEvent
    data object Cancel : EndControlEvent
    data object Reset : EndControlEvent
}

sealed interface EndControlEffect {
    data object SendStopRequest : EndControlEffect
    data object ShowHoistConfirm : EndControlEffect
    data object RequestDisable : EndControlEffect
    data object RequestResync : EndControlEffect
    data object CompleteSessionEnded : EndControlEffect
    data class Blocked(val reason: String) : EndControlEffect
}

data class EndControlTransition(
    val state: EndControlState,
    val effects: List<EndControlEffect> = emptyList()
)

/**
 * 结束控制闭环：停止确认 → 吊绳确认 → 真实失能确认 → T-23。
 * 请求失败保持原态；超时进入状态未知并主动重同步；未确认失能绝不进入 T-23。
 */
object EndControlReducer {

    fun reduce(state: EndControlState, event: EndControlEvent): EndControlTransition = when (event) {
        is EndControlEvent.Start -> onStart(state, event)
        is EndControlEvent.StopConfirmed -> {
            if (!state.active || state.step != EndControlStep.STOPPING) {
                EndControlTransition(state)
            } else {
                EndControlTransition(
                    state.copy(step = EndControlStep.AWAIT_HOIST_CONFIRM, blockReason = null),
                    listOf(EndControlEffect.ShowHoistConfirm)
                )
            }
        }
        is EndControlEvent.HoistConfirmed -> when {
            !state.active || state.step != EndControlStep.AWAIT_HOIST_CONFIRM ->
                EndControlTransition(state)
            event.bodyState == RobotBodyState.DISABLED -> completed(state)
            event.bodyState == RobotBodyState.UNKNOWN || event.bodyState == RobotBodyState.STALE ->
                blocked(state, "机器人状态未知，暂不能确认失能；正在重新同步状态。", includeResync = true)
            else -> EndControlTransition(
                state.copy(step = EndControlStep.DISABLING),
                listOf(EndControlEffect.RequestDisable)
            )
        }
        is EndControlEvent.DisableConfirmed -> when {
            !state.active ||
                (state.step != EndControlStep.DISABLING &&
                    state.step != EndControlStep.AWAIT_DISABLE_CONFIRM) ->
                EndControlTransition(state)
            event.bodyState == RobotBodyState.DISABLED -> completed(state)
            else -> EndControlTransition(state)
        }
        is EndControlEvent.DisableFailed -> when {
            !state.active -> EndControlTransition(state)
            else -> blocked(
                state,
                event.reason?.takeIf { it.isNotBlank() }
                    ?: "机器人未能进入失能状态，当前保持原态；请排查现场并重新同步状态。"
            )
        }
        EndControlEvent.DisableTimedOut -> when {
            !state.active -> EndControlTransition(state)
            else -> blocked(
                state,
                "未收到机器人失能确认，当前状态未知；操控已锁定并请求重新同步。",
                includeResync = true
            )
        }
        EndControlEvent.Cancel -> when {
            !state.active -> EndControlTransition(state)
            state.step == EndControlStep.AWAIT_DISABLE_CONFIRM ||
                state.step == EndControlStep.DISABLING -> EndControlTransition(state)
            else -> EndControlTransition(EndControlState())
        }
        EndControlEvent.Reset -> EndControlTransition(EndControlState())
    }

    private fun onStart(
        state: EndControlState,
        event: EndControlEvent.Start
    ): EndControlTransition {
        if (state.active && state.step != EndControlStep.BLOCKED) {
            return EndControlTransition(state)
        }
        if (!event.connected) {
            return EndControlTransition(
                EndControlState(step = EndControlStep.BLOCKED, blockReason = BLOCK_DISCONNECTED),
                listOf(EndControlEffect.Blocked(BLOCK_DISCONNECTED))
            )
        }
        if (event.validationFailed) {
            return EndControlTransition(
                EndControlState(step = EndControlStep.BLOCKED, blockReason = BLOCK_VALIDATION),
                listOf(EndControlEffect.Blocked(BLOCK_VALIDATION))
            )
        }
        if (!event.inSession) {
            return EndControlTransition(
                EndControlState(step = EndControlStep.BLOCKED, blockReason = BLOCK_NOT_SESSION),
                listOf(EndControlEffect.Blocked(BLOCK_NOT_SESSION))
            )
        }
        if (event.stateUnknown ||
            event.bodyState == RobotBodyState.UNKNOWN ||
            event.bodyState == RobotBodyState.STALE
        ) {
            return EndControlTransition(
                EndControlState(step = EndControlStep.BLOCKED, blockReason = BLOCK_UNKNOWN),
                listOf(EndControlEffect.Blocked(BLOCK_UNKNOWN))
            )
        }
        if (event.protectFailed) {
            return EndControlTransition(
                EndControlState(step = EndControlStep.BLOCKED, blockReason = BLOCK_PROTECT_FAILED),
                listOf(EndControlEffect.Blocked(BLOCK_PROTECT_FAILED))
            )
        }
        if (event.stopUnconfirmed || event.stopStage == StopStage.UNCONFIRMED) {
            return EndControlTransition(
                EndControlState(step = EndControlStep.BLOCKED, blockReason = BLOCK_STOP_UNCONFIRMED),
                listOf(EndControlEffect.Blocked(BLOCK_STOP_UNCONFIRMED))
            )
        }
        if (event.bodyState == RobotBodyState.DISABLED) {
            return EndControlTransition(
                EndControlState(step = EndControlStep.COMPLETED),
                listOf(EndControlEffect.CompleteSessionEnded)
            )
        }
        if (event.stopStage == StopStage.REQUEST_SENT || event.stopStage == StopStage.RECEIVED) {
            // Stop already in flight; wait for its confirmed receipt before hoist confirmation.
            return EndControlTransition(
                state.copy(
                    active = true,
                    step = EndControlStep.STOPPING,
                    blockReason = null
                )
            )
        }
        if (event.stopStage == StopStage.CONFIRMED) {
            return EndControlTransition(
                EndControlState(active = true, step = EndControlStep.AWAIT_HOIST_CONFIRM),
                listOf(EndControlEffect.ShowHoistConfirm)
            )
        }
        return EndControlTransition(
            EndControlState(active = true, step = EndControlStep.STOPPING),
            listOf(EndControlEffect.SendStopRequest)
        )
    }

    private fun completed(state: EndControlState): EndControlTransition =
        EndControlTransition(
            EndControlState(active = false, step = EndControlStep.COMPLETED),
            listOf(EndControlEffect.CompleteSessionEnded)
        )

    private fun blocked(
        state: EndControlState,
        reason: String,
        includeResync: Boolean = false
    ): EndControlTransition = EndControlTransition(
        EndControlState(active = false, step = EndControlStep.BLOCKED, blockReason = reason),
        buildList {
            add(EndControlEffect.Blocked(reason))
            if (includeResync) add(EndControlEffect.RequestResync)
        }
    )

    const val BLOCK_DISCONNECTED =
        "连接已中断，无法结束控制会话；请先确认现场安全并重新连接。"
    const val BLOCK_VALIDATION =
        "当前设备校验异常，无法进入“控制已结束”；请先排查设备状态或断开连接。"
    const val BLOCK_NOT_SESSION =
        "当前没有进行中的控制会话，无需结束控制。"
    const val BLOCK_UNKNOWN =
        "机器人状态未知，请先重新同步状态并确认安全后再结束控制。"
    const val BLOCK_PROTECT_FAILED =
        "机器人处于保护失败状态，请先排查现场并重新同步状态。"
    const val BLOCK_STOP_UNCONFIRMED =
        "未收到停止确认，请先再次发送停止或重新同步状态。"
}
