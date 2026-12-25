// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

/**
 * 实体手柄形态策略：掌机终端按真机自带实体按键始终具备手柄形态；
 * 平板终端仅在检测到外接手柄时具备手柄形态。键盘输入不改变该策略。
 */
object GamepadHardwarePolicy {
    fun effectiveHasGamepad(terminal: TerminalType, detectedGamepad: Boolean): Boolean =
        terminal != TerminalType.TABLET || detectedGamepad
}
