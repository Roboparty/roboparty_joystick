// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

import roboparty.v1.Skill.SkillCommandResult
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

    fun disabledReason(state: SkillState?, skillId: String): String? = when {
        state == null -> "等待机器人技能状态"
        state.stale -> "状态已过期，技能暂不可用"
        state.activeSkill.isNotBlank() -> "当前动作执行中或已完成保持末帧，请先返回退出"
        state.state != "inference" -> "机器人未处于推理状态"
        skillId.isBlank() || skillId !in state.executableSkillsList -> "当前不可执行"
        else -> null
    }

    fun canExecute(state: SkillState?, skillId: String): Boolean =
        disabledReason(state, skillId) == null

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
