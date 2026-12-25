// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

import roboparty.v1.Skill.SkillState

/**
 * 报错保护回落四态（来自机器人/服务端真实状态）：
 * 保护处理中 / 已失能 / 保护失败 / 状态未知。
 */
enum class ProtectionState {
    NONE,
    PROTECTING,
    DISABLED,
    PROTECT_FAILED,
    UNKNOWN
}

data class ProtectionUi(
    val title: String,
    val description: String,
    val danger: Boolean,
    val showResync: Boolean,
    val showStopPriorityNote: Boolean = true,
    val showRestartInference: Boolean = false
)

object ProtectionStatePolicy {

    /**
     * 只消费真实 SkillState.protect_state / stale / missing；不根据本地请求
     * 结果伪造保护状态。空值表示当前没有保护事件。
     */
    fun fromSkillState(skillState: SkillState?): ProtectionState {
        if (skillState == null) return ProtectionState.NONE
        val raw = skillState.protectState.trim().lowercase()
        if (raw.isEmpty()) return ProtectionState.NONE
        if (skillState.stale || skillState.missing) {
            return if (raw == "disabled") ProtectionState.UNKNOWN else ProtectionState.UNKNOWN
        }
        return when (raw) {
            "protecting" -> ProtectionState.PROTECTING
            "disabled" -> ProtectionState.DISABLED
            "protect_failed" -> ProtectionState.PROTECT_FAILED
            "unknown" -> ProtectionState.UNKNOWN
            else -> ProtectionState.UNKNOWN
        }
    }

    fun isActive(state: ProtectionState): Boolean = state != ProtectionState.NONE

    fun blocksMotion(state: ProtectionState): Boolean = when (state) {
        ProtectionState.PROTECTING,
        ProtectionState.PROTECT_FAILED,
        ProtectionState.UNKNOWN -> true
        ProtectionState.DISABLED,
        ProtectionState.NONE -> false
    }

    fun isAnomaly(state: ProtectionState): Boolean = when (state) {
        ProtectionState.PROTECTING,
        ProtectionState.PROTECT_FAILED,
        ProtectionState.UNKNOWN -> true
        ProtectionState.DISABLED,
        ProtectionState.NONE -> false
    }

    fun protectFailed(state: ProtectionState): Boolean =
        state == ProtectionState.PROTECT_FAILED

    fun ui(state: ProtectionState): ProtectionUi? = when (state) {
        ProtectionState.NONE -> null
        ProtectionState.PROTECTING -> ProtectionUi(
            title = "机器人正在执行报错保护",
            description = "机器人触发报错保护，正在回落至失能态。操控已锁定并冻结画面，请等待机器人确认失能。",
            danger = false,
            showResync = true
        )
        ProtectionState.DISABLED -> ProtectionUi(
            title = "保护完成 · 机器人已失能",
            description = "机器人已确认进入失能状态。请确认吊绳承重并排查现场情况后再继续。",
            danger = false,
            showResync = true
        )
        ProtectionState.PROTECT_FAILED -> ProtectionUi(
            title = "保护失败",
            description = "机器人未能进入失能状态。请立即确认吊绳承重并使用现场独立硬件急停排查，随后重新同步状态。",
            danger = true,
            showResync = true
        )
        ProtectionState.UNKNOWN -> ProtectionUi(
            title = "保护状态未知",
            description = "无法确认机器人是否已失能，已锁定操控并冻结画面。请立即采取现场安全措施并重新同步状态。",
            danger = true,
            showResync = true
        )
    }
}


/**
 * 状态请求超时/重新同步的纯规则：超时进入状态未知；重新同步请求本身不清除
 * 未知标志，只有收到真实新鲜（非 stale/missing）机器人快照后才清除。
 */
object StateUnknownPolicy {
    fun onRequestTimedOut(): Boolean = true

    fun onResyncRequested(): Boolean = false

    fun afterSkillState(
        currentUnknown: Boolean,
        resyncPending: Boolean,
        fresh: Boolean,
        resyncRequestedForThisState: Boolean
    ): Boolean {
        if (!resyncRequestedForThisState || !resyncPending || !fresh) {
            return currentUnknown
        }
        return false
    }
}
