// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

import roboparty.v1.Skill.SkillState

/** 机器人本体控制器状态（来自 [SkillState.state] / `resetting` / `stale`）。 */
enum class RobotBodyState {
    DISABLED,
    ENABLED,
    RESETTING,
    RESET,
    INFERENCE,
    UNKNOWN,
    STALE
}

/** 主界面机器人本体状态展示内容。 */
data class RobotBodyStatusUi(
    val state: RobotBodyState,
    val label: String,
    val description: String
)

/**
 * 机器人本体状态映射。
 *
 * 只消费现有 `SkillState` 投影，不根据推理进程状态推断，也不引入本地计时：
 * - `stale=true` 优先映射为“状态过期”，不把旧状态当作当前事实；
 * - `disabled` → 失能；
 * - `enabled` + `resetting=true` → 复位中；
 * - `enabled` + `resetting=false` → 已使能；
 * - `reset` → 已复位（待开始推理）；
 * - `inference` → 推理中；
 * - 空值/未知 → 状态未知。
 */
object RobotBodyStateMapper {

    const val LABEL_DISABLED = "失能"
    const val LABEL_ENABLED = "已使能"
    const val LABEL_RESETTING = "复位中"
    const val LABEL_RESET = "已复位（待开始推理）"
    const val LABEL_INFERENCE = "推理中"
    const val LABEL_UNKNOWN = "状态未知"
    const val LABEL_STALE = "状态过期"

    fun map(skillState: SkillState?): RobotBodyStatusUi {
        if (skillState == null) {
            return RobotBodyStatusUi(
                state = RobotBodyState.UNKNOWN,
                label = LABEL_UNKNOWN,
                description = "尚未收到机器人本体状态"
            )
        }
        if (skillState.stale) {
            return RobotBodyStatusUi(
                state = RobotBodyState.STALE,
                label = LABEL_STALE,
                description = "机器人状态已过期，请等待状态恢复"
            )
        }
        return when (skillState.state.trim().lowercase()) {
            "disabled" -> RobotBodyStatusUi(
                state = RobotBodyState.DISABLED,
                label = LABEL_DISABLED,
                description = "机器人已失能，电机未使能"
            )
            "enabled" -> if (skillState.resetting) {
                RobotBodyStatusUi(
                    state = RobotBodyState.RESETTING,
                    label = LABEL_RESETTING,
                    description = "机器人正在执行关节复位"
                )
            } else {
                RobotBodyStatusUi(
                    state = RobotBodyState.ENABLED,
                    label = LABEL_ENABLED,
                    description = "机器人已使能，等待复位或开始推理"
                )
            }
            "reset" -> RobotBodyStatusUi(
                state = RobotBodyState.RESET,
                label = LABEL_RESET,
                description = "机器人复位完成，可开始推理"
            )
            "inference" -> RobotBodyStatusUi(
                state = RobotBodyState.INFERENCE,
                label = LABEL_INFERENCE,
                description = "机器人本体处于推理状态"
            )
            else -> RobotBodyStatusUi(
                state = RobotBodyState.UNKNOWN,
                label = LABEL_UNKNOWN,
                description = "机器人本体状态未知"
            )
        }
    }
}
