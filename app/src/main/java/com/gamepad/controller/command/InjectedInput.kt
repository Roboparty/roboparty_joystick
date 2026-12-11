// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.command

import com.gamepad.controller.data.model.enums.GamepadButton
import com.gamepad.controller.domain.model.FieldGroup

/**
 * `input` 命令解析出来的注入动作。
 *
 * [holdMs] 为 0 表示一直按住，直到 `input reset`；否则到点由 ViewModel 收回。
 */
sealed interface InjectedInput {

    val holdMs: Long

    data class Key(val button: GamepadButton, override val holdMs: Long) : InjectedInput

    data class Stick(
        val group: FieldGroup,
        val x: Float,
        val y: Float,
        override val holdMs: Long
    ) : InjectedInput

    data class Trigger(val lt: Float?, val rt: Float?, override val holdMs: Long) : InjectedInput

    data object Reset : InjectedInput {
        override val holdMs: Long get() = 0L
    }
}

object InjectedInputParser {

    private const val DEFAULT_HOLD_MS = 200L
    private const val MAX_HOLD_MS = 10 * 60 * 1000L

    /** 真正会上包的按键；其余（START/SELECT/L3/R3）注入了也发不出去。 */
    private val SENDABLE = setOf(
        GamepadButton.A, GamepadButton.B, GamepadButton.X, GamepadButton.Y,
        GamepadButton.LB, GamepadButton.RB,
        GamepadButton.DPAD_UP, GamepadButton.DPAD_DOWN,
        GamepadButton.DPAD_LEFT, GamepadButton.DPAD_RIGHT
    )

    private val KEY_FLAGS = setOf("ms")
    private val STICK_FLAGS = setOf("x", "y", "ms")
    private val TRIGGER_FLAGS = setOf("v", "lt", "rt", "ms")

    fun parse(tokens: List<String>): InjectedInput {
        val verb = tokens.firstOrNull() ?: throw CommandBadArgs("缺少 input 子命令: key|stick|trigger|reset")
        val rest = tokens.drop(1)
        return when (verb) {
            "key" -> parseKey(rest)
            "stick" -> parseStick(rest)
            "trigger" -> parseTrigger(rest)
            "reset" -> {
                if (rest.isNotEmpty()) throw CommandBadArgs("多余参数: ${rest.joinToString(" ")}")
                InjectedInput.Reset
            }
            else -> throw CommandBadArgs("未知 input 子命令: $verb（key|stick|trigger|reset）")
        }
    }

    private fun parseKey(tokens: List<String>): InjectedInput.Key {
        val name = tokens.firstOrNull()?.takeUnless { it.startsWith("--") }
            ?: throw CommandBadArgs("用法: input key <A|B|X|Y|LB|RB|DPAD_UP|...> [--ms N]")
        val args = CmdArgs.parse(tokens.drop(1), KEY_FLAGS)
        if (args.positional.isNotEmpty()) {
            throw CommandBadArgs("多余参数: ${args.positional.joinToString(" ")}")
        }
        val button = parseButton(name)
        if (button !in SENDABLE) {
            throw CommandBadArgs(
                "按键 ${button.name} 不会发给机器人（只发 A/B/X/Y/LB/RB/DPAD_*）"
            )
        }
        return InjectedInput.Key(button, holdMs(args))
    }

    private fun parseStick(tokens: List<String>): InjectedInput.Stick {
        val target = tokens.firstOrNull()?.takeUnless { it.startsWith("--") }
            ?: throw CommandBadArgs("用法: input stick <left|right> [--x F] [--y F] [--ms N]")
        val group = when (target) {
            "left" -> FieldGroup.LEFT_STICK
            "right" -> FieldGroup.RIGHT_STICK
            else -> throw CommandBadArgs("摇杆只能是 left / right: $target")
        }
        val args = CmdArgs.parse(tokens.drop(1), STICK_FLAGS)
        if (args.positional.isNotEmpty()) {
            throw CommandBadArgs("多余参数: ${args.positional.joinToString(" ")}")
        }
        val x = args.floatFlag("x") ?: 0f
        val y = args.floatFlag("y") ?: 0f
        if (x !in -1f..1f || y !in -1f..1f) throw CommandBadArgs("--x/--y 范围是 -1..1")
        return InjectedInput.Stick(group, x, y, holdMs(args))
    }

    private fun parseTrigger(tokens: List<String>): InjectedInput.Trigger {
        val target = tokens.firstOrNull()?.takeUnless { it.startsWith("--") }
        val args = CmdArgs.parse(tokens.drop(if (target == null) 0 else 1), TRIGGER_FLAGS)
        if (args.positional.isNotEmpty()) {
            throw CommandBadArgs("多余参数: ${args.positional.joinToString(" ")}")
        }
        val single = args.floatFlag("v")
        val (lt, rt) = when (target) {
            null, "both" -> {
                if (single != null) throw CommandBadArgs("两侧一起写时用 --lt/--rt，不用 --v")
                args.floatFlag("lt") to args.floatFlag("rt")
            }
            "lt" -> (single ?: args.floatFlag("lt") ?: throw CommandBadArgs("缺少 --v")) to null
            "rt" -> null to (single ?: args.floatFlag("rt") ?: throw CommandBadArgs("缺少 --v"))
            else -> throw CommandBadArgs("扳机只能是 lt / rt / both: $target")
        }
        if (lt == null && rt == null) throw CommandBadArgs("用法: input trigger <lt|rt> --v 0..1")
        for (v in listOfNotNull(lt, rt)) {
            if (v !in 0f..1f) throw CommandBadArgs("扳机范围是 0..1")
        }
        return InjectedInput.Trigger(lt, rt, holdMs(args))
    }

    private fun holdMs(args: CmdArgs): Long {
        val ms = args.intFlag("ms")?.toLong() ?: DEFAULT_HOLD_MS
        if (ms < 0 || ms > MAX_HOLD_MS) throw CommandBadArgs("--ms 范围是 0..$MAX_HOLD_MS")
        return ms
    }

    private fun parseButton(name: String): GamepadButton {
        val normalized = name.uppercase().replace('-', '_')
        return GamepadButton.entries.firstOrNull { it.name == normalized }
            ?: throw CommandBadArgs("未知按键: $name")
    }
}
