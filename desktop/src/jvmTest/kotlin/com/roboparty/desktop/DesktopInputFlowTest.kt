// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.roboparty.desktop

import androidx.compose.ui.input.key.Key
import com.gamepad.controller.domain.model.AppRoute
import com.gamepad.controller.domain.model.RawInputOrigin
import com.gamepad.controller.presentation.ui.TextInputFocusTracker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList

class DesktopInputFlowTest {

    @Test
    fun `window keyboard input callback feeds session settings input stream and cancel event resets`() {
        val dir = Files.createTempDirectory("rp-desktop-input")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val logger = object : com.gamepad.controller.platform.AppLogger {
            override fun debug(tag: String, message: String) = Unit
            override fun info(tag: String, message: String) = Unit
            override fun warn(tag: String, message: String) = Unit
            override fun error(tag: String, message: String, throwable: Throwable?) = Unit
        }
        try {
            val profile = windowProfiles.first { it.id == "tablet" }
            val session = DesktopWindowSession(profile, dir)
            val hub = DesktopGamepadHub(null, logger, { it() })
            val focus = TextInputFocusTracker()
            val input = DesktopWindowInput(
                windowId = profile.id,
                builtInGamepad = false,
                hub = hub,
                logger = logger,
                clock = session.clock,
                textInputFocus = focus
            )
            val controller = DesktopSessionController(
                session = session,
                profile = profile,
                scope = scope,
                desktopInput = input
            )
            val received = CopyOnWriteArrayList<com.gamepad.controller.domain.model.RawInput>()
            scope.launch { controller.settingsInputEvents.collect { received += it } }
            input.setInputCallback { controller.onRawInput(it) }
            input.startListening()
            input.setWindowFocused(true)

            controller.commandNavigate(AppRoute.SETTINGS, "about")
            // 模拟 AppShell: 非控制页时把输入交给共享导航流。
            controller.setSettingsModalActive(true)
            input.handleKeyEvent(Key.E, true)
            input.handleKeyEvent(Key.E, false)
            waitUntil { received.size >= 2 }
            assertEquals(RawInputOrigin.KEYBOARD, received[0].origin)
            assertEquals(com.gamepad.controller.data.model.enums.GamepadButton.RB, received[0].button)

            received.clear()
            input.setWindowFocused(false)
            waitUntil { received.any { it.isCancelEvent } }
            assertTrue(received.last().isCancelEvent)

            // 平板窗口的键盘输入不改变 hasGamepad。
            assertTrue(input.hasGamepad.value == false)
        } finally {
            scope.cancel()
            dir.toFile().deleteRecursively()
        }
    }

    private fun waitUntil(timeoutMs: Long = 2000L, condition: () -> Boolean) {
        val start = System.currentTimeMillis()
        while (!condition()) {
            if (System.currentTimeMillis() - start > timeoutMs) {
                error("condition not met within ${timeoutMs}ms")
            }
            Thread.sleep(5L)
        }
    }
}
