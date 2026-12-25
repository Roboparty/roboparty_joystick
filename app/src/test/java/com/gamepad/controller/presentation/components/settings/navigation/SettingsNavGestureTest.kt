// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.components.settings.navigation

import com.gamepad.controller.data.model.enums.GamepadButton
import com.gamepad.controller.data.model.packet.AxesState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsNavGestureTest {

    @Test
    fun `stick enters above threshold triggers once and repeats after delay`() {
        val gesture = SettingsNavGesture()
        val down = gesture.onAxes(AxesState(ly = -0.6f), nowMs = 1_000L)
        assertEquals(listOf(NavGestureEvent.Direction(NavDirection.UP)), down)

        // 推住未到延迟不重复
        assertTrue(gesture.tick(1_300L).isEmpty())
        assertEquals(
            listOf(NavGestureEvent.Direction(NavDirection.UP)),
            gesture.tick(1_400L)
        )
        // 后续每 150ms 一次
        assertTrue(gesture.tick(1_500L).isEmpty())
        assertEquals(
            listOf(NavGestureEvent.Direction(NavDirection.UP)),
            gesture.tick(1_550L)
        )

        // 回中停止
        assertTrue(gesture.onAxes(AxesState.ZERO, 1_600L).isEmpty())
        assertTrue(gesture.tick(2_000L).isEmpty())
    }

    @Test
    fun `stick uses hysteresis on return`() {
        val gesture = SettingsNavGesture()
        gesture.onAxes(AxesState(lx = -0.6f), 0L)
        // 0.4 在进入阈值以下、释放阈值以上：保持 LEFT，不重新触发
        assertTrue(gesture.onAxes(AxesState(lx = -0.4f), 100L).isEmpty())
        // 掉到 0.3 才释放
        assertTrue(gesture.onAxes(AxesState(lx = -0.3f), 200L).isEmpty())
        assertEquals(
            listOf(NavGestureEvent.Direction(NavDirection.RIGHT)),
            gesture.onAxes(AxesState(lx = 0.6f), 300L)
        )
    }

    @Test
    fun `dpad triggers immediately and repeats while held`() {
        val gesture = SettingsNavGesture()
        assertEquals(
            listOf(NavGestureEvent.Direction(NavDirection.DOWN)),
            gesture.onButton(GamepadButton.DPAD_DOWN, isDown = true, nowMs = 0L)
        )
        assertTrue(gesture.tick(399L).isEmpty())
        assertEquals(
            listOf(NavGestureEvent.Direction(NavDirection.DOWN)),
            gesture.tick(400L)
        )
        assertTrue(gesture.onButton(GamepadButton.DPAD_DOWN, isDown = false, nowMs = 450L).isEmpty())
        assertTrue(gesture.tick(1_000L).isEmpty())
    }

    @Test
    fun `A and B fire on release`() {
        val gesture = SettingsNavGesture()
        assertTrue(gesture.onButton(GamepadButton.A, isDown = true, nowMs = 0L).isEmpty())
        assertEquals(
            listOf(NavGestureEvent.Confirm),
            gesture.onButton(GamepadButton.A, isDown = false, nowMs = 100L)
        )
        assertTrue(gesture.onButton(GamepadButton.B, isDown = true, nowMs = 200L).isEmpty())
        assertEquals(
            listOf(NavGestureEvent.Back),
            gesture.onButton(GamepadButton.B, isDown = false, nowMs = 300L)
        )
    }

    @Test
    fun `simultaneous A plus B held full second triggers estop and swallows single key actions`() {
        val gesture = SettingsNavGesture()
        assertTrue(gesture.onButton(GamepadButton.A, isDown = true, nowMs = 0L).isEmpty())
        assertTrue(gesture.onButton(GamepadButton.B, isDown = true, nowMs = 50L).isEmpty())
        assertTrue(gesture.tick(1_049L).isEmpty())
        assertEquals(listOf(NavGestureEvent.Estop), gesture.tick(1_050L))
        assertTrue(gesture.tick(1_500L).isEmpty())
        assertTrue(gesture.onButton(GamepadButton.A, isDown = false, nowMs = 1_600L).isEmpty())
        assertTrue(gesture.onButton(GamepadButton.B, isDown = false, nowMs = 1_650L).isEmpty())

        // 两个键都松开后恢复正常
        assertTrue(gesture.onButton(GamepadButton.A, isDown = true, nowMs = 2_000L).isEmpty())
        assertEquals(
            listOf(NavGestureEvent.Confirm),
            gesture.onButton(GamepadButton.A, isDown = false, nowMs = 2_050L)
        )
    }

    @Test
    fun `A plus B released before one second cancels combo without single key actions`() {
        val gesture = SettingsNavGesture()
        assertTrue(gesture.onButton(GamepadButton.A, isDown = true, nowMs = 0L).isEmpty())
        assertTrue(gesture.onButton(GamepadButton.B, isDown = true, nowMs = 100L).isEmpty())
        assertTrue(gesture.onButton(GamepadButton.A, isDown = false, nowMs = 500L).isEmpty())
        assertTrue(gesture.onButton(GamepadButton.B, isDown = false, nowMs = 900L).isEmpty())
        assertTrue(gesture.tick(2_000L).isEmpty())
        // 两个键都松开后单独按 A 仍正常确认
        assertTrue(gesture.onButton(GamepadButton.A, isDown = true, nowMs = 2_100L).isEmpty())
        assertEquals(
            listOf(NavGestureEvent.Confirm),
            gesture.onButton(GamepadButton.A, isDown = false, nowMs = 2_150L)
        )
    }

    @Test
    fun `sequential A then B does not trigger estop`() {
        val gesture = SettingsNavGesture()
        gesture.onButton(GamepadButton.A, isDown = true, nowMs = 0L)
        gesture.onButton(GamepadButton.A, isDown = false, nowMs = 50L)
        gesture.onButton(GamepadButton.B, isDown = true, nowMs = 100L)
        assertEquals(
            listOf(NavGestureEvent.Back),
            gesture.onButton(GamepadButton.B, isDown = false, nowMs = 150L)
        )
    }

    @Test
    fun `LB and RB emit previous and next tab on press`() {
        val gesture = SettingsNavGesture()
        assertEquals(
            listOf(NavGestureEvent.PreviousTab),
            gesture.onButton(GamepadButton.LB, isDown = true, nowMs = 0L)
        )
        assertTrue(gesture.onButton(GamepadButton.LB, isDown = false, nowMs = 50L).isEmpty())
        assertEquals(
            listOf(NavGestureEvent.NextTab),
            gesture.onButton(GamepadButton.RB, isDown = true, nowMs = 100L)
        )
        assertTrue(gesture.onButton(GamepadButton.RB, isDown = false, nowMs = 150L).isEmpty())
    }

    @Test
    fun `reset clears held direction so stale repeat never replays after focus switch`() {
        val gesture = SettingsNavGesture()
        assertEquals(
            listOf(NavGestureEvent.Direction(NavDirection.RIGHT)),
            gesture.onButton(GamepadButton.DPAD_RIGHT, isDown = true, nowMs = 0L)
        )
        // 模拟焦点切到子页后 UP 被外层丢弃：reset 必须清掉按住状态
        gesture.reset()
        assertTrue(gesture.tick(100L).isEmpty())
        assertTrue(gesture.tick(10_000L).isEmpty())
        // 再次按左只产生一次 LEFT，不会夹杂残留 RIGHT
        assertEquals(
            listOf(NavGestureEvent.Direction(NavDirection.LEFT)),
            gesture.onButton(GamepadButton.DPAD_LEFT, isDown = true, nowMs = 11_000L)
        )
    }

}
