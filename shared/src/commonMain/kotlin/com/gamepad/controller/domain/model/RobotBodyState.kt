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
