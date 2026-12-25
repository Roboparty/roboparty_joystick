// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.roboparty.desktop

import com.gamepad.controller.command.CommandBadArgs
import com.gamepad.controller.command.CommandNotReady
import com.gamepad.controller.command.CommandReply
import com.gamepad.controller.command.InputDebugCommandBackend

/** 桌面 `input desktop ...` 调试语义入口：经同一 GamepadInputService 适配器驱动业务链路。 */
class DesktopInputDebugBackend(
    private val controller: DesktopSessionController
) : InputDebugCommandBackend {

    private fun requireInput(): DesktopWindowInput = controller.desktopInput
        ?: throw CommandNotReady("当前窗口未接入桌面输入适配器")

    override fun key(name: String, state: String): CommandReply {
        val input = requireInput()
        val key = DesktopKeyboardMapper.keyFromName(name)
            ?: throw CommandBadArgs(
                "未知按键: $name（可用: Up/Down/Left/Right, W/A/S/D, I/J/K/L, Z/X/C/V, Q/E/R/F, Enter/Backspace）"
            )
        val mapped = DesktopKeyboardMapper.mappingLabel(key)
        if (mapped == "unmapped") throw CommandBadArgs("按键未映射到手柄输入: $name")
        val label = DesktopKeyboardMapper.keyLabel(key)
        val result = when (state) {
            "down" -> input.handleKeyEvent(key, true)
            "up" -> input.handleKeyEvent(key, false)
            "tap" -> {
                input.handleKeyEvent(key, true)
                input.handleKeyEvent(key, false)
            }
            else -> throw CommandBadArgs("--state 只能是 down|up|tap: $state")
        }
        return CommandReply.ok(
            "key=$label mapped=$mapped state=$state result=${result.name.lowercase()} " +
                "focused=${if (input.isWindowFocused()) 1 else 0} " +
                "text_focus=${if (input.isTextInputFocused()) 1 else 0}"
        )
    }

    override fun focus(on: Boolean): CommandReply {
        val input = requireInput()
        input.setWindowFocused(on)
        return CommandReply.ok("window=${input.windowId} focused=${if (input.isWindowFocused()) 1 else 0}")
    }

    override fun status(): CommandReply {
        val input = requireInput()
        return CommandReply.ok("${input.statusLine()} ${controller.hapticsStatusLine()}")
    }

    override fun fakeGamepad(on: Boolean): CommandReply {
        val input = requireInput()
        input.hub.setFakeConnected(on)
        return CommandReply.ok(
            "fake_gamepad=${if (on) 1 else 0} " +
                "external_gamepad=${if (input.externalGamepadConnected()) 1 else 0} " +
                "has_gamepad=${if (input.hasGamepad.value) 1 else 0}"
        )
    }

    override fun keyMap(): CommandReply = CommandReply.ok(DesktopKeyboardMapper.describe())
}
