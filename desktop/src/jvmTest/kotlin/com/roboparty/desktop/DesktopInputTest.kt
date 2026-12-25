// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.roboparty.desktop

import androidx.compose.ui.input.key.Key
import com.gamepad.controller.data.model.enums.GamepadButton
import com.gamepad.controller.data.model.packet.AxesState
import com.gamepad.controller.domain.model.RawInput
import com.gamepad.controller.domain.model.RawInputOrigin
import com.gamepad.controller.platform.AppClock
import com.gamepad.controller.platform.AppLogger
import com.gamepad.controller.presentation.ui.TextInputFocusTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

class DesktopInputTest {

    private class TestClock : AppClock {
        private val origin = System.nanoTime()
        override fun uptimeMs(): Long = (System.nanoTime() - origin) / 1_000_000L
        override fun nowMs(): Long = System.currentTimeMillis()
    }

    private class RecordingLogger : AppLogger {
        val lines = CopyOnWriteArrayList<String>()
        override fun debug(tag: String, message: String) { lines += "D $tag: $message" }
        override fun info(tag: String, message: String) { lines += "I $tag: $message" }
        override fun warn(tag: String, message: String) { lines += "W $tag: $message" }
        override fun error(tag: String, message: String, throwable: Throwable?) {
            lines += "E $tag: $message"
        }
    }

    private class FakeSource : DesktopGamepadSource {
        var snapshots: List<DesktopGamepadSnapshot> = emptyList()
        val vibrations = CopyOnWriteArrayList<Triple<Int, Pair<Float, Float>, Int>>()
        override fun poll(): List<DesktopGamepadSnapshot> = snapshots
        override fun vibrate(index: Int, left: Float, right: Float, durationMs: Int): Boolean {
            vibrations += Triple(index, left to right, durationMs)
            return true
        }
        override fun close() = Unit
    }

    private fun input(
        builtIn: Boolean = false,
        hub: DesktopGamepadHub = DesktopGamepadHub(null, RecordingLogger(), { it() }),
        focus: TextInputFocusTracker = TextInputFocusTracker()
    ): DesktopWindowInput = DesktopWindowInput(
        windowId = if (builtIn) "handheld" else "tablet",
        builtInGamepad = builtIn,
        hub = hub,
        logger = RecordingLogger(),
        clock = TestClock(),
        textInputFocus = focus
    )

    @Test
    fun `keyboard maps dpad buttons sticks triggers and does not change tablet hasGamepad`() {
        val input = input()
        val events = mutableListOf<RawInput>()
        input.setInputCallback { events += it }
        input.startListening()
        input.setWindowFocused(true)
        assertFalse(input.hasGamepad.value)

        assertTrue(input.handleKeyEvent(Key.DirectionUp, true).consumed)
        assertEquals(GamepadButton.DPAD_UP, events.last().button)
        assertTrue(events.last().isActionDown)
        assertEquals(RawInputOrigin.KEYBOARD, events.last().origin)
        input.handleKeyEvent(Key.DirectionUp, false)
        assertEquals(false, events.last().isActionDown)

        input.handleKeyEvent(Key.Z, true)
        assertEquals(GamepadButton.A, events.last().button)
        input.handleKeyEvent(Key.Z, false)
        input.handleKeyEvent(Key.X, true)
        assertEquals(GamepadButton.B, events.last().button)
        input.handleKeyEvent(Key.X, false)
        input.handleKeyEvent(Key.C, true)
        assertEquals(GamepadButton.X, events.last().button)
        input.handleKeyEvent(Key.C, false)
        input.handleKeyEvent(Key.V, true)
        assertEquals(GamepadButton.Y, events.last().button)
        input.handleKeyEvent(Key.V, false)
        input.handleKeyEvent(Key.Q, true)
        assertEquals(GamepadButton.LB, events.last().button)
        input.handleKeyEvent(Key.Q, false)
        input.handleKeyEvent(Key.E, true)
        assertEquals(GamepadButton.RB, events.last().button)
        input.handleKeyEvent(Key.E, false)
        input.handleKeyEvent(Key.R, true)
        assertEquals(GamepadButton.LT, events.last().button)
        input.handleKeyEvent(Key.R, false)
        input.handleKeyEvent(Key.F, true)
        assertEquals(GamepadButton.RT, events.last().button)
        input.handleKeyEvent(Key.F, false)

        input.handleKeyEvent(Key.W, true)
        val up = events.last().axes
        assertEquals(0f, up.lx, 0.0001f)
        assertEquals(-1f, up.ly, 0.0001f)
        input.handleKeyEvent(Key.D, true)
        val diagonal = events.last().axes
        assertTrue(diagonal.lx > 0.6f && diagonal.lx < 0.8f)
        assertTrue(diagonal.ly < -0.6f && diagonal.ly > -0.8f)
        input.handleKeyEvent(Key.W, false)
        input.handleKeyEvent(Key.D, false)
        assertEquals(AxesState.ZERO, events.last().axes)

        input.handleKeyEvent(Key.J, true)
        assertEquals(-1f, events.last().axes.rx, 0.0001f)
        input.handleKeyEvent(Key.J, false)
        input.handleKeyEvent(Key.I, true)
        assertEquals(-1f, events.last().axes.ry, 0.0001f)

        // 键盘输入不冒充实体手柄：平板 hasGamepad 仍为 false。
        assertFalse(input.hasGamepad.value)
        assertTrue(input.statusLine().contains("external_gamepad=0"))
    }

    @Test
    fun `focus loss releases all held inputs with cancel event and ignores unfocused keys`() {
        val input = input(builtIn = true)
        val events = mutableListOf<RawInput>()
        input.setInputCallback { events += it }
        input.startListening()
        input.setWindowFocused(true)
        assertTrue(input.hasGamepad.value)
        input.handleKeyEvent(Key.Z, true)
        input.handleKeyEvent(Key.W, true)
        assertTrue(input.statusLine().contains("pressed=A"))

        input.setWindowFocused(false)
        val cancel = events.last()
        assertTrue(cancel.isCancelEvent)
        assertFalse(cancel.isAxisEvent)
        assertEquals(AxesState.ZERO, cancel.axes)
        assertTrue(input.statusLine().contains("focused=0"))
        assertTrue(input.statusLine().contains("pressed=none"))

        val countBefore = events.size
        assertEquals(DesktopKeyResult.IGNORED_UNFOCUSED, input.handleKeyEvent(Key.Z, true))
        assertEquals(countBefore, events.size)
    }

    @Test
    fun `text input focus leaves keys to the text field`() {
        val focus = TextInputFocusTracker()
        val input = input(focus = focus)
        val events = mutableListOf<RawInput>()
        input.setInputCallback { events += it }
        input.startListening()
        input.setWindowFocused(true)
        val key = Any()
        focus.onFocusChanged(key, true)
        assertEquals(DesktopKeyResult.IGNORED_TEXT_FOCUS, input.handleKeyEvent(Key.Z, true))
        assertTrue(events.isEmpty())
        assertTrue(input.statusLine().contains("text_focus=1"))

        focus.onFocusChanged(key, false)
        assertTrue(input.handleKeyEvent(Key.Z, true).consumed)
        assertEquals(GamepadButton.A, events.single().button)
    }

    @Test
    fun `gamepad snapshots hotplug emit raw input and removal releases device`() {
        val source = FakeSource()
        val logger = RecordingLogger()
        val hub = DesktopGamepadHub(source, logger, { it() })
        val input = input(hub = hub)
        val events = mutableListOf<RawInput>()
        val removed = mutableListOf<Int>()
        input.setInputCallback { events += it }
        input.setDeviceChangeListener { removed += it }
        input.startListening()
        input.setWindowFocused(true)
        assertFalse(input.hasGamepad.value)

        source.snapshots = listOf(
            DesktopGamepadSnapshot(
                index = 0,
                name = "Test Pad",
                connected = true,
                buttons = setOf(GamepadButton.A),
                lx = 1f,
                ly = 0f,
                lt = 0.5f
            )
        )
        hub.pollOnce()
        assertTrue(input.hasGamepad.value)
        assertEquals(listOf("Test Pad"), input.connectedDevices().map { it.name })
        assertTrue(events.any { it.button == GamepadButton.A && it.isActionDown })
        val axes = events.last { it.isAxisEvent && it.axes != AxesState.ZERO }
        assertEquals(1f, axes.axes.lx, 0.001f)
        assertEquals(0.5f, axes.axes.lt, 0.001f)
        assertEquals(RawInputOrigin.GAMEPAD, axes.origin)
        assertEquals("Test Pad", input.activeDevice.value?.name)

        source.snapshots = emptyList()
        hub.pollOnce()
        assertFalse(input.hasGamepad.value)
        assertEquals(listOf(1000), removed)
        assertTrue(events.any { it.button == GamepadButton.A && !it.isActionDown })
        assertEquals(AxesState.ZERO, events.last().axes)
    }

    @Test
    fun `fake gamepad toggles external gamepad and logs hotplug`() {
        val logger = RecordingLogger()
        val hub = DesktopGamepadHub(null, logger, { it() })
        val tablet = input(hub = hub)
        val handheld = input(builtIn = true, hub = hub)
        tablet.startListening()
        handheld.startListening()
        assertFalse(tablet.hasGamepad.value)
        assertTrue(handheld.hasGamepad.value)

        hub.setFakeConnected(true)
        assertTrue(tablet.hasGamepad.value)
        assertTrue(tablet.externalGamepadConnected())
        assertTrue(handheld.statusLine().contains("external_gamepad=1"))
        hub.setFakeConnected(false)
        assertFalse(tablet.hasGamepad.value)
        assertTrue(handheld.hasGamepad.value)
        assertTrue(logger.lines.any { it.contains("fake_gamepad=on") })
        assertTrue(logger.lines.any { it.contains("fake_gamepad=off") })
    }

    @Test
    fun `jamepad source initializes or degrades without throwing`() {
        val logger = RecordingLogger()
        val source = JamepadDesktopGamepadSource(logger)
        try {
            val snapshots = source.poll()
            // 本机无外接手柄时为空；有手柄时也应返回合法快照列表。
            assertTrue(snapshots.all { it.connected && it.index in 0..3 })
        } finally {
            source.close()
        }
    }
}
