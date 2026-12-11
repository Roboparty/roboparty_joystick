// SPDX-License-Identifier: GPL-3.0-or-later
package com.gamepad.controller.command

import com.gamepad.controller.data.model.enums.GamepadButton
import com.gamepad.controller.domain.model.FieldGroup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InjectedInputParserTest {

    @Test
    fun keyDefaultsToShortHold() {
        val input = InjectedInputParser.parse(listOf("key", "a"))
        assertEquals(InjectedInput.Key(GamepadButton.A, 200L), input)
    }

    @Test
    fun keyHoldCanBeLatching() {
        val input = InjectedInputParser.parse(listOf("key", "DPAD_UP", "--ms", "0"))
        assertEquals(0L, input.holdMs)
    }

    @Test
    fun dpadDashNameIsAccepted() {
        val input = InjectedInputParser.parse(listOf("key", "dpad-right"))
        assertEquals(GamepadButton.DPAD_RIGHT, (input as InjectedInput.Key).button)
    }

    @Test(expected = CommandBadArgs::class)
    fun startButtonIsRejected() {
        InjectedInputParser.parse(listOf("key", "START"))
    }

    @Test
    fun stickShapesBothAxes() {
        val input = InjectedInputParser.parse(
            listOf("stick", "left", "--x", "0.5", "--y", "-1", "--ms", "500")
        ) as InjectedInput.Stick
        assertEquals(FieldGroup.LEFT_STICK, input.group)
        assertEquals(0.5f, input.x, 0.0001f)
        assertEquals(-1f, input.y, 0.0001f)
        assertEquals(500L, input.holdMs)
    }

    @Test(expected = CommandBadArgs::class)
    fun stickOutsideRangeIsRejected() {
        InjectedInputParser.parse(listOf("stick", "left", "--x", "2"))
    }

    @Test
    fun triggerAcceptsSingleValue() {
        val input = InjectedInputParser.parse(listOf("trigger", "lt", "--v", "0.6")) as InjectedInput.Trigger
        assertEquals(0.6f, input.lt!!, 0.0001f)
        assertNull(input.rt)
    }

    @Test
    fun triggerAcceptsBothSides() {
        val input = InjectedInputParser.parse(
            listOf("trigger", "both", "--lt", "0.2", "--rt", "0.8")
        ) as InjectedInput.Trigger
        assertEquals(0.2f, input.lt!!, 0.0001f)
        assertEquals(0.8f, input.rt!!, 0.0001f)
    }

    @Test(expected = CommandBadArgs::class)
    fun unknownFlagIsRejected() {
        InjectedInputParser.parse(listOf("key", "A", "--hold", "100"))
    }

    @Test
    fun resetNeedsNoArguments() {
        assertEquals(InjectedInput.Reset, InjectedInputParser.parse(listOf("reset")))
    }
}
