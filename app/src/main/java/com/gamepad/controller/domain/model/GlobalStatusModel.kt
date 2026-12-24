// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

import kotlin.math.roundToInt
import roboparty.v1.Skill.SkillState

/** 低电量两档（HTML 原型：≤20% 低电量警示，≤10% 极低告警）。 */
enum class BatteryAlertLevel {
    NORMAL,
    LOW,
    CRITICAL
}

data class BatteryStatusUi(
    val percent: Int,
    val level: BatteryAlertLevel
)

object BatteryAlertPolicy {
    const val LOW_PERCENT = 20
    const val CRITICAL_PERCENT = 10

    const val LOW_TEXT = "机器人电量偏低"
    const val CRITICAL_TEXT = "电量极低 · 请尽快结束控制"

    /**
     * SOC 不可用（缺失/负数/NaN/无穷）返回 null，界面隐藏电量且不产生告警，
     * 不伪造正常电量。显示值与阈值判断共用同一个四舍五入后的百分比。
     */
    fun normalizedPercent(socPercent: Float?): Int? {
        if (socPercent == null) return null
        if (!socPercent.isFinite()) return null
        if (socPercent < 0f) return null
        return socPercent.roundToInt().coerceIn(0, 100)
    }

    fun level(percent: Int?): BatteryAlertLevel? = when {
        percent == null -> null
        percent <= CRITICAL_PERCENT -> BatteryAlertLevel.CRITICAL
        percent <= LOW_PERCENT -> BatteryAlertLevel.LOW
        else -> BatteryAlertLevel.NORMAL
    }

    fun alertText(level: BatteryAlertLevel?): String? = when (level) {
        BatteryAlertLevel.CRITICAL -> CRITICAL_TEXT
        BatteryAlertLevel.LOW -> LOW_TEXT
        BatteryAlertLevel.NORMAL, null -> null
    }
}

enum class GlobalStatusTone { WARN, DANGER }

enum class GlobalAlertKind {
    DISCONNECTED,
    STOP_UNCONFIRMED,
    STOP_PENDING,
    PROTECT_FAILED,
    INFERENCE_TERMINATED,
    STATE_UNKNOWN,
    STOPPED_LOCKED,
    VALIDATION_ERROR,
    BATTERY_CRITICAL,
    BATTERY_LOW
}

data class GlobalAlert(
    val kind: GlobalAlertKind,
    val text: String,
    val tone: GlobalStatusTone
)

/**
 * 全局状态栏/告警纯输入：只由真实连接、停止、保护、状态、校验与电池 SOC 派生。
 * 未连接且不在会话中断场景时不显示告警；SOC 缺失时电池隐藏。
 */
data class GlobalStatusInput(
    val connected: Boolean,
    val disconnectedInSession: Boolean = false,
    val stopPending: Boolean = false,
    val stopUnconfirmed: Boolean = false,
    val protectFailed: Boolean = false,
    val inferenceTerminated: Boolean = false,
    val stateUnknown: Boolean = false,
    val stoppedLocked: Boolean = false,
    val validationError: Boolean = false,
    val batterySocPercent: Float? = null,
    val onControl: Boolean = false
)

data class GlobalStatusUi(
    val connected: Boolean,
    val battery: BatteryStatusUi?,
    val alert: GlobalAlert?,
    /** 校验异常/状态未知覆盖本体状态文案；null 表示沿用真实本体状态标签。 */
    val stateLabelOverride: String?,
    val stateFault: Boolean
)

/**
 * 全局状态栏告警优先级与 HTML 原型一致：
 * 断连 > 停止未确认 > 停止请求等待确认(非控制页) > 保护失败 > 状态未知 >
 * 已停止锁定 > 校验异常 > 电量≤10% > 电量≤20%。
 */
object GlobalStatusPolicy {
    const val TEXT_DISCONNECTED = "连接已中断 · 状态未知"
    const val TEXT_STOP_UNCONFIRMED = "未收到停止确认 · 请用现场急停"
    const val TEXT_STOP_PENDING = "停止请求等待确认"
    const val TEXT_PROTECT_FAILED = "失能失败 · 请现场排查"
    const val TEXT_INFERENCE_TERMINATED = "推理进程已终止 · 请重新启动"
    const val TEXT_STATE_UNKNOWN = "状态未知 · 请重新同步"
    const val TEXT_STOPPED_LOCKED = "已停止 · 操控已锁定"
    const val TEXT_VALIDATION_ERROR = "设备校验未通过"
    const val TEXT_VALIDATION_STATE = "校验异常"
    const val TEXT_UNKNOWN_STATE = "状态未知"
    const val TEXT_INFERENCE_TERMINATED_STATE = "推理进程已终止"

    fun derive(input: GlobalStatusInput): GlobalStatusUi {
        val percent = BatteryAlertPolicy.normalizedPercent(input.batterySocPercent)
        val level = BatteryAlertPolicy.level(percent)
        val battery = if (input.connected && percent != null && level != null) {
            BatteryStatusUi(percent, level)
        } else {
            null
        }
        val alert = when {
            input.disconnectedInSession -> GlobalAlert(
                kind = GlobalAlertKind.DISCONNECTED,
                text = TEXT_DISCONNECTED,
                tone = GlobalStatusTone.DANGER
            )
            !input.connected -> null
            input.stopUnconfirmed -> GlobalAlert(
                kind = GlobalAlertKind.STOP_UNCONFIRMED,
                text = TEXT_STOP_UNCONFIRMED,
                tone = GlobalStatusTone.DANGER
            )
            input.stopPending && !input.onControl -> GlobalAlert(
                kind = GlobalAlertKind.STOP_PENDING,
                text = TEXT_STOP_PENDING,
                tone = GlobalStatusTone.WARN
            )
            input.protectFailed -> GlobalAlert(
                kind = GlobalAlertKind.PROTECT_FAILED,
                text = TEXT_PROTECT_FAILED,
                tone = GlobalStatusTone.DANGER
            )
            input.inferenceTerminated -> GlobalAlert(
                kind = GlobalAlertKind.INFERENCE_TERMINATED,
                text = TEXT_INFERENCE_TERMINATED,
                tone = GlobalStatusTone.DANGER
            )
            input.stateUnknown -> GlobalAlert(
                kind = GlobalAlertKind.STATE_UNKNOWN,
                text = TEXT_STATE_UNKNOWN,
                tone = GlobalStatusTone.DANGER
            )
            input.stoppedLocked -> GlobalAlert(
                kind = GlobalAlertKind.STOPPED_LOCKED,
                text = TEXT_STOPPED_LOCKED,
                tone = GlobalStatusTone.WARN
            )
            input.validationError -> GlobalAlert(
                kind = GlobalAlertKind.VALIDATION_ERROR,
                text = TEXT_VALIDATION_ERROR,
                tone = GlobalStatusTone.DANGER
            )
            battery?.level == BatteryAlertLevel.CRITICAL -> GlobalAlert(
                kind = GlobalAlertKind.BATTERY_CRITICAL,
                text = BatteryAlertPolicy.CRITICAL_TEXT,
                tone = GlobalStatusTone.DANGER
            )
            battery?.level == BatteryAlertLevel.LOW -> GlobalAlert(
                kind = GlobalAlertKind.BATTERY_LOW,
                text = BatteryAlertPolicy.LOW_TEXT,
                tone = GlobalStatusTone.WARN
            )
            else -> null
        }
        val stateLabelOverride = when {
            !input.connected -> null
            input.inferenceTerminated -> TEXT_INFERENCE_TERMINATED_STATE
            input.validationError -> TEXT_VALIDATION_STATE
            input.stateUnknown -> TEXT_UNKNOWN_STATE
            else -> null
        }
        val stateFault = input.connected && (
            input.validationError || input.inferenceTerminated || input.stateUnknown || input.protectFailed
            )
        return GlobalStatusUi(
            connected = input.connected,
            battery = battery,
            alert = alert,
            stateLabelOverride = stateLabelOverride,
            stateFault = stateFault
        )
    }
}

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
