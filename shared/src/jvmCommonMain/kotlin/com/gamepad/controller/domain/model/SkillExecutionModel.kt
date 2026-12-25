// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

import roboparty.v1.Skill.SkillCommandResult
import roboparty.v1.Skill.SkillEvent
import roboparty.v1.Skill.SkillState

/** 技能执行/中止请求的本地阶段。 */
enum class SkillActionPhase {
    IDLE,
    EXECUTING,
    ABORTING,
    AWAITING_CLEAR
}

/**
 * 技能交互 UI 状态：仅低频变化（打开确认、请求中、错误/提示、锁定切换）。
 * 5Hz 的进度与当前动作仍由 [SkillState] 流单独驱动。
 */
data class SkillUiState(
    val phase: SkillActionPhase = SkillActionPhase.IDLE,
    val locked: Boolean = false,
    val stale: Boolean = false,
    val confirmingSkill: SkillItem? = null,
    val message: String? = null,
    val errorCode: Int? = null
) {
    val busy: Boolean
        get() = phase == SkillActionPhase.EXECUTING ||
            phase == SkillActionPhase.ABORTING ||
            phase == SkillActionPhase.AWAITING_CLEAR
}

/**
 * 技能执行的纯规则：确认文案、门禁原因、锁定判定与同步结果说明。
 *
 * 活动技能的锁定只由机器人快照的 active_skill 决定：progress < 1.0 的播放中
 * 与 progress == 1.0 的完成保持末帧都锁定，只有显式返回且快照 active_skill
 * 清空后才解除。按钮链路触发的 motion 也走同一份状态快照。
 */
object SkillExecutionPolicy {

    fun confirmMessage(skillName: String): String =
        "机器人将执行「$skillName」，请确认周围人员与物品已保持安全距离。"

    fun isLocked(state: SkillState?): Boolean =
        !state?.activeSkill.isNullOrBlank()

    fun isStale(state: SkillState?): Boolean = state?.stale == true

    fun staleMessage(state: SkillState?): String? =
        if (state?.stale == true) {
            "状态已过期或桥不可用：技能执行与返回/中止已锁定，等待状态恢复"
        } else {
            null
        }

    fun disabledReason(state: SkillState?, skillId: String): String? = when {
        state == null -> "等待机器人技能状态"
        state.stale -> "状态已过期或桥不可用，技能暂不可用"
        state.activeSkill.isNotBlank() -> "当前动作执行中或已完成保持末帧，请先返回退出"
        state.state != "inference" -> "机器人未处于推理状态"
        skillId.isBlank() || skillId !in state.executableSkillsList -> "当前不可执行"
        else -> null
    }

    fun canExecute(state: SkillState?, skillId: String): Boolean =
        disabledReason(state, skillId) == null

    /** 返回/中止门禁：与执行一样，状态过期或桥不可用时锁定；并遵循机器人 can_return。 */
    fun abortDisabledReason(state: SkillState?): String? = when {
        state == null -> "等待机器人技能状态"
        state.stale -> "状态已过期或桥不可用，暂不能返回/中止"
        !isLocked(state) -> "当前没有活动动作"
        !state.canReturn -> "当前状态不允许返回初始策略"
        else -> null
    }

    fun canAbort(state: SkillState?): Boolean = abortDisabledReason(state) == null

    fun codeLabel(code: Int): String = when (code) {
        0 -> "成功"
        1 -> "当前状态不允许"
        2 -> "正忙"
        3 -> "预选无效"
        4 -> "禁止切换"
        5 -> "已取消"
        6 -> "超时"
        10 -> "电机离线"
        11 -> "电机故障"
        12 -> "关节超限"
        13 -> "跌倒"
        14 -> "动作无效"
        20 -> "不是可用技能"
        21 -> "当前不可执行"
        22 -> "桥不可用或状态过期"
        23 -> "已有动作执行中或保持末帧"
        99 -> "内部错误"
        else -> "错误"
    }

    fun resultMessage(result: SkillCommandResult): String {
        if (result.accepted && result.code == 0) {
            return if (result.operation == "abort") "已返回初始策略" else "执行请求已受理"
        }
        val reason = result.message.ifBlank { codeLabel(result.code) }
        return "失败（错误码 ${result.code}：${codeLabel(result.code)}）：$reason"
    }
}

/** 机器人 /robot_events 过滤后可供 UI 展示的异步错误提示。 */
data class SkillEventNotice(
    val message: String,
    val code: Int? = null
)

/**
 * 把 SkillEvent 映射为辅助错误提示。
 *
 * 只消费机器人三个技能操作的终态失败/超时/取消事件；事件不改变锁定、
 * 进度或当前动作，这些永远以 SkillState 快照为准（状态优先）。
 */
object SkillEventMapper {
    val SKILL_OPERATIONS = setOf(
        "select_policy", "play_selected", "return_to_initial"
    )

    fun isSkillOperation(operation: String): Boolean =
        operation in SKILL_OPERATIONS

    fun shouldDisplay(event: SkillEvent): Boolean {
        if (!isSkillOperation(event.operation)) return false
        if (!event.finalResult) return false
        val outcome = event.outcome.lowercase()
        if (outcome in setOf("failed", "timeout", "cancelled")) return true
        return event.code != 0
    }

    fun map(event: SkillEvent): SkillEventNotice? {
        if (!shouldDisplay(event)) return null
        val operation = when (event.operation) {
            "select_policy" -> "预选技能"
            "play_selected" -> "执行动作"
            "return_to_initial" -> "返回初始策略"
            else -> event.operation
        }
        val outcome = when (event.outcome.lowercase()) {
            "failed" -> "失败"
            "timeout" -> "超时"
            "cancelled" -> "已取消"
            else -> "失败"
        }
        val reason = event.message.ifBlank {
            SkillExecutionPolicy.codeLabel(event.code)
        }
        val codeText = if (event.code != 0) {
            "（错误码 ${event.code}：${SkillExecutionPolicy.codeLabel(event.code)}）"
        } else {
            ""
        }
        return SkillEventNotice(
            message = "$operation$outcome$codeText：$reason",
            code = event.code.takeIf { it != 0 }
        )
    }
}
