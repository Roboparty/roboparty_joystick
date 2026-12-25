// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

/** 机器人本体控制器状态（来自 SkillState.state / resetting / stale）。 */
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
