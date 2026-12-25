// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

import com.gamepad.controller.data.model.DeviceProfile
import com.gamepad.controller.data.model.GamepadAxis
import com.gamepad.controller.data.model.packet.AxesState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HapticsRumbleTimelineTest {

    @Test
    fun `vibrate pause vibrate timings map to on off on off steps`() {
        val timeline = HapticsRumbleMapper.map(longArrayOf(45L, 55L, 45L))
        assertEquals(145L, timeline.totalMs)
        assertEquals(
            listOf(
                RumbleStep(atMs = 0L, active = true, durationMs = 45L),
                RumbleStep(atMs = 45L, active = false, durationMs = 0L),
                RumbleStep(atMs = 100L, active = true, durationMs = 45L),
                RumbleStep(atMs = 145L, active = false, durationMs = 0L)
            ),
            timeline.steps
        )
    }

    @Test
    fun `single vibration adds trailing stop and empty timings produce empty timeline`() {
        val single = HapticsRumbleMapper.map(longArrayOf(220L))
        assertEquals(220L, single.totalMs)
        assertEquals(
            listOf(
                RumbleStep(0L, active = true, durationMs = 220L),
                RumbleStep(220L, active = false, durationMs = 0L)
            ),
            single.steps
        )
        assertTrue(HapticsRumbleMapper.map(LongArray(0)).steps.isEmpty())
        assertTrue(HapticsRumbleMapper.map(longArrayOf(0L, 0L)).steps.isEmpty())
    }

    @Test
    fun `gamepad hardware policy keeps handheld true and tablet depends on external gamepad`() {
        assertTrue(GamepadHardwarePolicy.effectiveHasGamepad(TerminalType.HANDHELD, detectedGamepad = false))
        assertTrue(GamepadHardwarePolicy.effectiveHasGamepad(TerminalType.HANDHELD, detectedGamepad = true))
        assertFalse(GamepadHardwarePolicy.effectiveHasGamepad(TerminalType.TABLET, detectedGamepad = false))
        assertTrue(GamepadHardwarePolicy.effectiveHasGamepad(TerminalType.TABLET, detectedGamepad = true))
    }

    @Test
    fun `shared device profile has no android axis dependency and cancel raw input is not an axis event`() {
        assertEquals(GamepadAxis.X, DeviceProfile.DEFAULT_AXIS_MAP["LX"])
        assertEquals(GamepadAxis.GAS, DeviceProfile.DEFAULT_AXIS_MAP["RT"])
        val cancel = RawInput(
            axes = AxesState.ZERO,
            origin = RawInputOrigin.KEYBOARD,
            isCancelEvent = true
        )
        assertFalse(cancel.isAxisEvent)
        assertFalse(cancel.isButtonEvent)
        assertTrue(RawInput(button = com.gamepad.controller.data.model.enums.GamepadButton.A).isButtonEvent)
    }
}
