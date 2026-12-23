// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

import com.gamepad.controller.data.model.enums.ConnectionStatus

/** 首次控制安全须知的文案版本；机器人 + 内容版本共同决定是否需要再次确认。 */
const val SAFETY_NOTICE_VERSION = "v2.3"

data class SafetyChecklistItem(
    val title: String,
    val description: String
)

object SafetyNoticeCopy {
    const val TITLE = "首次控制安全须知"
    const val CONFIRM_LABEL = "确认并开始控制"
    const val CANCEL_LABEL = "取消"
    const val CONFIRMED_TOAST = "安全须知已确认"
    const val CANCEL_ALLOWED_TOAST = "已返回确认机器人页面，连接保持"
    const val BLOCK_WAIT_CONFIRM = "正在等待机器人确认，请稍候"
    const val BLOCK_DISCONNECTED = "连接已中断，请确认机器人已处于安全状态"
    const val BLOCK_NOT_DISABLED = "当前机器人未处于失能态，请先确保安全后再退出"
    const val BLOCK_PROTECT_FAILED = "机器人处于保护失败状态，请先排查现场并重新同步状态，暂不能退出安全须知"
    const val CONFIRM_DISABLED_TOAST = "请先逐项勾选全部安全须知条件"

    val items: List<SafetyChecklistItem> = listOf(
        SafetyChecklistItem(
            title = "确认吊绳悬挂与关机规程",
            description = "开机、失能回退及结束控制断电前，请确认机器人已正确悬挂并处于可靠支撑状态。"
        ),
        SafetyChecklistItem(
            title = "知晓无线干扰与软件停止边界",
            description = "无线环境可能影响通信。应用内「停止运动」与手柄 A+B 均为软件停止请求，不等同于本体独立硬件急停。"
        ),
        SafetyChecklistItem(
            title = "确认现场物理安全防护",
            description = "现场已配备人员隔离区、承重吊绳及随时可达的独立硬件急停装置。"
        )
    )

    fun subtitle(robotName: String): String =
        "开始控制 ${robotName.ifBlank { "机器人" }} 前，请逐项确认以下现场安全条件"
}

sealed interface SafetyCancelDecision {
    data object AllowReturnConfirm : SafetyCancelDecision
    data object BlockDisconnected : SafetyCancelDecision
    data object BlockWaitConfirm : SafetyCancelDecision
    data object BlockNotDisabled : SafetyCancelDecision
    data object BlockProtectFailed : SafetyCancelDecision
}

data class SafetyCancelInput(
    val connected: Boolean,
    val bodyState: RobotBodyState,
    val busy: Boolean = false,
    val protectFailed: Boolean = false
)

/**
 * 从共享 UI/机器人状态映射安全须知取消输入（ViewModel 唯一读取入口，便于 JVM 覆盖）。
 *
 * `protectFailed` 来自 [UiState.protectFailed] 显式状态 seam：当前协议还没有独立的
 * 保护失败字段，默认 false；后续票 09 接入真实协议/通知后更新该字段，不在真机伪造 true。
 */
fun UiState.toSafetyCancelInput(bodyState: RobotBodyState): SafetyCancelInput = SafetyCancelInput(
    connected = connectionStatus == ConnectionStatus.CONNECTED,
    bodyState = bodyState,
    busy = isEstopping || estopStatus == EstopStatus.SENDING || estopStatus == EstopStatus.WAITING,
    protectFailed = protectFailed
)

/**
 * 安全须知确认/取消规则：
 * - 三项全部勾选才允许确认；
 * - 只有机器人明确处于失能态且通信/请求都稳定、未保护失败时才允许取消返回 T-03；
 * - 断连、等待确认、非失能/状态未知/过期、保护失败都拦截并提示各自原因。
 */
object SafetyNoticePolicy {

    fun confirmEnabled(checked: Set<Int>): Boolean =
        SafetyNoticeCopy.items.indices.all { it in checked }

    fun cancelDecision(input: SafetyCancelInput): SafetyCancelDecision = when {
        !input.connected -> SafetyCancelDecision.BlockDisconnected
        input.busy -> SafetyCancelDecision.BlockWaitConfirm
        input.protectFailed -> SafetyCancelDecision.BlockProtectFailed
        input.bodyState != RobotBodyState.DISABLED -> SafetyCancelDecision.BlockNotDisabled
        else -> SafetyCancelDecision.AllowReturnConfirm
    }

    fun cancelMessage(decision: SafetyCancelDecision): String = when (decision) {
        SafetyCancelDecision.AllowReturnConfirm -> SafetyNoticeCopy.CANCEL_ALLOWED_TOAST
        SafetyCancelDecision.BlockDisconnected -> SafetyNoticeCopy.BLOCK_DISCONNECTED
        SafetyCancelDecision.BlockWaitConfirm -> SafetyNoticeCopy.BLOCK_WAIT_CONFIRM
        SafetyCancelDecision.BlockNotDisabled -> SafetyNoticeCopy.BLOCK_NOT_DISABLED
        SafetyCancelDecision.BlockProtectFailed -> SafetyNoticeCopy.BLOCK_PROTECT_FAILED
    }
}

data class SafetyNoticeState(
    val visible: Boolean = false,
    val robotId: String = "",
    val robotName: String = "",
    val checked: Set<Int> = emptySet(),
    /** 0..2 为三项勾选，3 为取消，4 为确认（掌机方向键/ A 键复用 HTML 焦点顺序）。 */
    val focused: Int = 0
) {
    val canConfirm: Boolean
        get() = visible && SafetyNoticePolicy.confirmEnabled(checked)

    val focusCount: Int
        get() = SafetyNoticeCopy.items.size + 2

    val focusedAction: SafetyFocusAction
        get() = when (focused) {
            in SafetyNoticeCopy.items.indices -> SafetyFocusAction.Item(focused)
            3 -> SafetyFocusAction.Cancel
            else -> SafetyFocusAction.Confirm
        }
}

sealed interface SafetyFocusAction {
    data class Item(val index: Int) : SafetyFocusAction
    data object Cancel : SafetyFocusAction
    data object Confirm : SafetyFocusAction
}

sealed interface SafetyNoticeEvent {
    data class Open(val robotId: String, val robotName: String) : SafetyNoticeEvent
    data class Toggle(val index: Int) : SafetyNoticeEvent
    data class MoveFocus(val direction: SessionDirection) : SafetyNoticeEvent
    data object Confirm : SafetyNoticeEvent
    data class Cancel(val decision: SafetyCancelDecision) : SafetyNoticeEvent
    data object Dismiss : SafetyNoticeEvent
}

object SafetyNoticeReducer {
    fun reduce(state: SafetyNoticeState, event: SafetyNoticeEvent): SafetyNoticeState = when (event) {
        is SafetyNoticeEvent.Open -> SafetyNoticeState(
            visible = true,
            robotId = event.robotId,
            robotName = event.robotName,
            checked = emptySet(),
            focused = 0
        )
        is SafetyNoticeEvent.Toggle -> if (
            !state.visible || event.index !in SafetyNoticeCopy.items.indices
        ) {
            state
        } else {
            state.copy(
                checked = if (event.index in state.checked) {
                    state.checked - event.index
                } else {
                    state.checked + event.index
                },
                focused = event.index
            )
        }
        is SafetyNoticeEvent.MoveFocus -> if (!state.visible) {
            state
        } else {
            val count = state.focusCount
            val next = when (event.direction) {
                SessionDirection.UP, SessionDirection.LEFT ->
                    (state.focused - 1 + count) % count
                SessionDirection.DOWN, SessionDirection.RIGHT ->
                    (state.focused + 1) % count
            }
            state.copy(focused = next)
        }
        is SafetyNoticeEvent.Confirm -> if (!state.canConfirm) {
            state
        } else {
            state.copy(visible = false, focused = 0, checked = emptySet())
        }
        is SafetyNoticeEvent.Cancel -> if (
            event.decision == SafetyCancelDecision.AllowReturnConfirm
        ) {
            state.copy(visible = false, focused = 0, checked = emptySet())
        } else {
            state
        }
        is SafetyNoticeEvent.Dismiss -> if (state.visible) {
            state.copy(visible = false, focused = 0, checked = emptySet())
        } else {
            state
        }
    }
}
