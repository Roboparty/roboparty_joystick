// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.roboparty.desktop

import androidx.compose.ui.input.key.Key
import com.gamepad.controller.data.model.DeviceProfile
import com.gamepad.controller.data.model.enums.GamepadButton

enum class DesktopStickKey {
    LEFT_UP, LEFT_DOWN, LEFT_LEFT, LEFT_RIGHT,
    RIGHT_UP, RIGHT_DOWN, RIGHT_LEFT, RIGHT_RIGHT
}

/**
 * 桌面键盘键位映射：与 Android 手柄输出同一个 [GamepadButton]/[AxesState] 语义。
 *
 * - 方向键 → 十字键
 * - W/A/S/D → 左摇杆；I/J/K/L → 右摇杆
 * - Z/X/C/V → A/B/X/Y；Q/E → LB/RB；R/F → LT/RT
 * - Enter/Backspace → START/SELECT
 * - A+B 组合停止：同时按住 Z + X 1 秒
 *
 * 文本输入框聚焦时键盘适配器不消费按键，避免抢输入法/编辑按键。
 */
object DesktopKeyboardMapper {

    const val KEYBOARD_DEVICE_ID = 90001

    val keyboardProfile = DeviceProfile(
        deviceId = KEYBOARD_DEVICE_ID,
        name = "Desktop Keyboard"
    )

    fun buttonFor(key: Key): GamepadButton? = when (key) {
        Key.DirectionUp -> GamepadButton.DPAD_UP
        Key.DirectionDown -> GamepadButton.DPAD_DOWN
        Key.DirectionLeft -> GamepadButton.DPAD_LEFT
        Key.DirectionRight -> GamepadButton.DPAD_RIGHT
        Key.Z -> GamepadButton.A
        Key.X -> GamepadButton.B
        Key.C -> GamepadButton.X
        Key.V -> GamepadButton.Y
        Key.Q -> GamepadButton.LB
        Key.E -> GamepadButton.RB
        Key.R -> GamepadButton.LT
        Key.F -> GamepadButton.RT
        Key.Enter -> GamepadButton.START
        Key.Backspace -> GamepadButton.SELECT
        else -> null
    }

    fun stickKeyFor(key: Key): DesktopStickKey? = when (key) {
        Key.W -> DesktopStickKey.LEFT_UP
        Key.S -> DesktopStickKey.LEFT_DOWN
        Key.A -> DesktopStickKey.LEFT_LEFT
        Key.D -> DesktopStickKey.LEFT_RIGHT
        Key.I -> DesktopStickKey.RIGHT_UP
        Key.K -> DesktopStickKey.RIGHT_DOWN
        Key.J -> DesktopStickKey.RIGHT_LEFT
        Key.L -> DesktopStickKey.RIGHT_RIGHT
        else -> null
    }

    fun keyFromName(raw: String): Key? = when (raw.trim().lowercase()) {
        "up", "arrowup", "arrow_up", "directionup" -> Key.DirectionUp
        "down", "arrowdown", "arrow_down", "directiondown" -> Key.DirectionDown
        "left", "arrowleft", "arrow_left", "directionleft" -> Key.DirectionLeft
        "right", "arrowright", "arrow_right", "directionright" -> Key.DirectionRight
        "w" -> Key.W
        "a" -> Key.A
        "s" -> Key.S
        "d" -> Key.D
        "i" -> Key.I
        "j" -> Key.J
        "k" -> Key.K
        "l" -> Key.L
        "z" -> Key.Z
        "x" -> Key.X
        "c" -> Key.C
        "v" -> Key.V
        "q" -> Key.Q
        "e" -> Key.E
        "r" -> Key.R
        "f" -> Key.F
        "enter", "return" -> Key.Enter
        "backspace", "back" -> Key.Backspace
        else -> null
    }

    fun keyLabel(key: Key): String = when (key) {
        Key.DirectionUp -> "Up"
        Key.DirectionDown -> "Down"
        Key.DirectionLeft -> "Left"
        Key.DirectionRight -> "Right"
        Key.W -> "W"
        Key.A -> "A"
        Key.S -> "S"
        Key.D -> "D"
        Key.I -> "I"
        Key.J -> "J"
        Key.K -> "K"
        Key.L -> "L"
        Key.Z -> "Z"
        Key.X -> "X"
        Key.C -> "C"
        Key.V -> "V"
        Key.Q -> "Q"
        Key.E -> "E"
        Key.R -> "R"
        Key.F -> "F"
        Key.Enter -> "Enter"
        Key.Backspace -> "Backspace"
        else -> key.toString()
    }

    fun mappingLabel(key: Key): String = when {
        buttonFor(key) != null -> "button=${buttonFor(key)!!.name}"
        stickKeyFor(key) != null -> "stick=${stickKeyFor(key)!!.name}"
        else -> "unmapped"
    }

    fun describe(): String = listOf(
        "D-Pad/方向: Up/Down/Left/Right -> DPAD_UP/DPAD_DOWN/DPAD_LEFT/DPAD_RIGHT",
        "左摇杆: W=up S=down A=left D=right",
        "右摇杆: I=up K=down J=left L=right",
        "A/B/X/Y: Z=A X=B C=X V=Y",
        "LB/RB: Q=LB E=RB; LT/RT: R=LT F=RT",
        "START/SELECT: Enter=START Backspace=SELECT",
        "A+B stop: hold Z+X 1000ms"
    ).joinToString("\n")
}
