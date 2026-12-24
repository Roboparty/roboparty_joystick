// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.components.settings.navigation

import com.gamepad.controller.data.model.enums.GamepadButton
import com.gamepad.controller.data.model.packet.AxesState
import com.gamepad.controller.domain.model.AbComboArbiter
import com.gamepad.controller.domain.model.AbComboEvent
import kotlin.math.abs

/** 设置页导航方向。 */
enum class NavDirection { UP, DOWN, LEFT, RIGHT }

/** 手势解析后交给导航控制器的语义事件。 */
sealed interface NavGestureEvent {
    data class Direction(val direction: NavDirection) : NavGestureEvent
    data object Confirm : NavGestureEvent
    data object Back : NavGestureEvent
    data object PreviousTab : NavGestureEvent
    data object NextTab : NavGestureEvent
    data object Estop : NavGestureEvent
}

/**
 * 设置页手柄手势解析：
 * - 左摇杆 + 十字键 → 方向（按下立即触发，推住延迟连发）
 * - A/B 松开时触发确认/返回；A+B 同时按住满 1s 才触发急停并抑制单键，
 *   未满 1s 松开按普通单键执行，触发后直到两键都松开前抑制单键
 *
 * 纯逻辑、无 Android 依赖，便于单测。
 */
class SettingsNavGesture {

    private val dpadPressed = mutableListOf<NavDirection>()
    private var stickDirection: NavDirection? = null
    private var activeDirection: NavDirection? = null
    private var nextRepeatAtMs = 0L

    private val abArbiter = AbComboArbiter()

    /** 焦点区域/路由切换时清空按键与摇杆状态，避免残留方向在下次连发中被重放。 */
    fun reset() {
        dpadPressed.clear()
        stickDirection = null
        activeDirection = null
        nextRepeatAtMs = 0L
    }

    fun onButton(button: GamepadButton, isDown: Boolean, nowMs: Long): List<NavGestureEvent> {
        val out = mutableListOf<NavGestureEvent>()
        if (button == GamepadButton.A || button == GamepadButton.B) {
            handleAb(button == GamepadButton.A, isDown, nowMs, out)
            return out
        }
        if (button == GamepadButton.LB || button == GamepadButton.RB) {
            if (isDown) {
                out += if (button == GamepadButton.LB) {
                    NavGestureEvent.PreviousTab
                } else {
                    NavGestureEvent.NextTab
                }
            }
            return out
        }

        val direction = button.toDirection() ?: return out
        if (isDown) {
            if (direction !in dpadPressed) dpadPressed.add(direction)
        } else {
            dpadPressed.remove(direction)
        }
        updateDirection(nowMs, out)
        return out
    }

    fun onAxes(axes: AxesState, nowMs: Long): List<NavGestureEvent> {
        val out = mutableListOf<NavGestureEvent>()
        val nextStick = resolveStick(axes.lx, axes.ly)
        if (nextStick != stickDirection) {
            stickDirection = nextStick
            updateDirection(nowMs, out)
        }
        return out
    }

    /** 周期调用：方向按住达到连发间隔后重复触发；同时检查 A+B 满 1s。 */
    fun tick(nowMs: Long): List<NavGestureEvent> {
        val out = mutableListOf<NavGestureEvent>()
        abArbiter.tick(nowMs).forEach { event ->
            if (event == AbComboEvent.StopTriggered) out += NavGestureEvent.Estop
        }
        val direction = activeDirection ?: return out
        if (nowMs < nextRepeatAtMs) return out
        nextRepeatAtMs = nowMs + REPEAT_INTERVAL_MS
        out += NavGestureEvent.Direction(direction)
        return out
    }

    private fun handleAb(
        isA: Boolean,
        isDown: Boolean,
        nowMs: Long,
        out: MutableList<NavGestureEvent>
    ) {
        val events = abArbiter.onButton(
            if (isA) GamepadButton.A else GamepadButton.B,
            isDown,
            nowMs
        )
        out += events.mapNotNull { event ->
            when (event) {
                AbComboEvent.StopTriggered -> NavGestureEvent.Estop
                AbComboEvent.SingleA -> NavGestureEvent.Confirm
                AbComboEvent.SingleB -> NavGestureEvent.Back
            }
        }
    }

    private fun updateDirection(nowMs: Long, out: MutableList<NavGestureEvent>) {
        val desired = dpadPressed.lastOrNull() ?: stickDirection
        if (desired == activeDirection) return
        activeDirection = desired
        if (desired != null) {
            out += NavGestureEvent.Direction(desired)
            nextRepeatAtMs = nowMs + REPEAT_DELAY_MS
        } else {
            nextRepeatAtMs = 0L
        }
    }

    private fun resolveStick(lx: Float, ly: Float): NavDirection? {
        val horizontal = abs(lx) >= abs(ly)
        val strength = if (horizontal) abs(lx) else abs(ly)
        val candidate = if (horizontal) {
            if (lx < 0f) NavDirection.LEFT else NavDirection.RIGHT
        } else {
            if (ly < 0f) NavDirection.UP else NavDirection.DOWN
        }
        val threshold = if (candidate == stickDirection) STICK_EXIT_THRESHOLD else STICK_ENTER_THRESHOLD
        return if (strength >= threshold) candidate else null
    }

    private fun GamepadButton.toDirection(): NavDirection? = when (this) {
        GamepadButton.DPAD_UP -> NavDirection.UP
        GamepadButton.DPAD_DOWN -> NavDirection.DOWN
        GamepadButton.DPAD_LEFT -> NavDirection.LEFT
        GamepadButton.DPAD_RIGHT -> NavDirection.RIGHT
        else -> null
    }

    companion object {
        const val STICK_ENTER_THRESHOLD = 0.5f
        const val STICK_EXIT_THRESHOLD = 0.35f
        const val REPEAT_DELAY_MS = 400L
        const val REPEAT_INTERVAL_MS = 150L
    }
}
