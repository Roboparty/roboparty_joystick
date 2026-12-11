// SPDX-License-Identifier: GPL-3.0-or-later
package com.gamepad.controller.domain.model

import com.gamepad.controller.data.model.enums.GamepadButton
import com.gamepad.controller.data.model.packet.AxesState
import org.junit.Assert.assertEquals
import org.junit.Test

class InputMergerCommandSourceTest {

    @Test
    fun commandSourcePressAndReleaseOnlyTouchesItself() {
        val merger = InputMerger()
        val device = InputSourceId.Device(1)
        val command = InputSourceId.Command
        merger.press(device, GamepadButton.A)
        merger.press(command, GamepadButton.B)

        assertEquals(setOf(GamepadButton.A, GamepadButton.B), merger.current().buttons)

        merger.release(command, GamepadButton.B)
        assertEquals(setOf(GamepadButton.A), merger.current().buttons)
    }

    @Test
    fun dropRemovesOnlyCommandContribution() {
        val merger = InputMerger()
        merger.press(InputSourceId.Device(1), GamepadButton.A)
        merger.writeStick(InputSourceId.Device(1), FieldGroup.LEFT_STICK, 0.5f, 0.5f)
        merger.writeStick(InputSourceId.Command, FieldGroup.LEFT_STICK, -1f, 0f)

        assertEquals(-1f, merger.current().axes.lx, 0.0001f)

        merger.drop(InputSourceId.Command)
        assertEquals(0.5f, merger.current().axes.lx, 0.0001f)
    }

    @Test
    fun triggerWriteClaimsTriggerGroup() {
        val merger = InputMerger()
        merger.writeStick(InputSourceId.Device(1), FieldGroup.LEFT_STICK, 0.5f, 0f)
        merger.writeTrigger(InputSourceId.Command, lt = 0.75f, rt = null)

        assertEquals(0.75f, merger.current().axes.lt, 0.0001f)
        // 另一个扳机没被写，保持该源的原值
        assertEquals(0f, merger.current().axes.rt, 0.0001f)
    }

    @Test
    fun commandTriggerDoesNotSuppressTheOtherSide() {
        val merger = InputMerger()
        val device = InputSourceId.Device(1)
        merger.writeAxes(device, AxesState(lt = 0.3f, rt = 0.4f))
        merger.writeTrigger(InputSourceId.Command, lt = 0.9f, rt = null)

        assertEquals(0.9f, merger.current().axes.lt, 0.0001f)
        assertEquals(0.4f, merger.current().axes.rt, 0.0001f)

        // 命令源把 lt 收回 0 之后，另一侧仍然来自设备
        merger.writeTrigger(InputSourceId.Command, lt = 0f, rt = null)
        assertEquals(0f, merger.current().axes.lt, 0.0001f)
        assertEquals(0.4f, merger.current().axes.rt, 0.0001f)
    }

    @Test
    fun zeroedCommandStickStaysLatchedUntilDropped() {
        val merger = InputMerger()
        val device = InputSourceId.Device(1)
        merger.writeAxes(device, AxesState(lx = 0.5f, ly = 0f))
        merger.writeStick(InputSourceId.Command, FieldGroup.LEFT_STICK, 0f, 0f)
        assertEquals(0f, merger.current().axes.lx, 0.0001f)

        // 设备只有真的变化才重新接管；重复同一份轴数据不会把命令源顶掉
        merger.writeAxes(device, AxesState(lx = 0.5f, ly = 0f))
        assertEquals(0f, merger.current().axes.lx, 0.0001f)
    }
}
