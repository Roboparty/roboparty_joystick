// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

import com.gamepad.controller.data.settings.DeveloperModeStore
import com.gamepad.controller.platform.AppClock
import com.gamepad.controller.platform.KeyValueStorage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class MemoryKeyValueStorage : KeyValueStorage {
    private val values = mutableMapOf<String, Any>()

    override fun getString(key: String, defaultValue: String?): String? =
        values[key] as? String ?: defaultValue

    override fun putString(key: String, value: String?) {
        if (value == null) values.remove(key) else values[key] = value
    }

    override fun getBoolean(key: String, defaultValue: Boolean): Boolean =
        values[key] as? Boolean ?: defaultValue

    override fun putBoolean(key: String, value: Boolean) {
        values[key] = value
    }

    override fun getInt(key: String, defaultValue: Int): Int =
        values[key] as? Int ?: defaultValue

    override fun putInt(key: String, value: Int) {
        values[key] = value
    }

    override fun getLong(key: String, defaultValue: Long): Long =
        values[key] as? Long ?: defaultValue

    override fun putLong(key: String, value: Long) {
        values[key] = value
    }

    override fun remove(key: String) {
        values.remove(key)
    }

    override fun contains(key: String): Boolean = values.containsKey(key)

    override fun clear() {
        values.clear()
    }
}

private class FakeClock(var now: Long = 0L) : AppClock {
    override fun uptimeMs(): Long = now
    override fun nowMs(): Long = now
}

class DeveloperModeControllerTest {

    @Test
    fun `first run is clean and ten taps unlock and persist across reload`() {
        val storage = MemoryKeyValueStorage()
        val clock = FakeClock()
        val controller = DeveloperModeController(DeveloperModeStore(storage), clock)

        assertFalse(controller.enabled)
        assertFalse(controller.showVirtualDebug)

        var lastFeedback: DeveloperTapFeedback? = null
        repeat(4) { index ->
            clock.now = index * 300L
            lastFeedback = controller.onAboutVersionTap()
            assertNull(lastFeedback!!.toast)
        }
        for (index in 4 until 9) {
            clock.now = index * 300L
            lastFeedback = controller.onAboutVersionTap()
            val toast = lastFeedback!!.toast
            assertNotNull(toast)
            assertTrue(toast.contains("${10 - (index + 1)}"))
        }
        clock.now = 9 * 300L
        lastFeedback = controller.onAboutVersionTap()
        assertEquals(DeveloperTapResult.Unlocked, lastFeedback!!.result)
        assertEquals(DeveloperModeController.TOAST_UNLOCKED, lastFeedback.toast)
        assertTrue(controller.enabled)
        assertTrue(controller.enabledFlow.value)

        val reloaded = DeveloperModeController(DeveloperModeStore(storage), FakeClock())
        assertTrue(reloaded.enabled)
        val already = reloaded.onAboutVersionTap()
        assertEquals(DeveloperTapResult.AlreadyUnlocked, already.result)
        assertEquals(DeveloperModeController.TOAST_ALREADY_UNLOCKED, already.toast)
    }

    @Test
    fun `tap gap over two seconds resets and leaving page clears progress`() {
        val clock = FakeClock()
        val fresh = DeveloperModeController(DeveloperModeStore(MemoryKeyValueStorage()), clock)
        repeat(5) {
            fresh.onAboutVersionTap()
            clock.now += 1000L
        }
        clock.now = 7 * 1000L
        val reset = fresh.onAboutVersionTap()
        assertEquals(DeveloperTapResult.Progress(count = 1, remaining = 9, showHint = false), reset.result)

        fresh.onAboutVersionLeft()
        val afterLeave = fresh.onAboutVersionTap()
        assertEquals(DeveloperTapResult.Progress(count = 1, remaining = 9, showHint = false), afterLeave.result)
    }

    @Test
    fun `show debug switch and separate profiles are independent`() {
        val handheld = DeveloperModeController(DeveloperModeStore(MemoryKeyValueStorage()), FakeClock())
        val tablet = DeveloperModeController(DeveloperModeStore(MemoryKeyValueStorage()), FakeClock())

        handheld.setEnabled(true)
        handheld.setShowVirtualDebug(true)
        assertTrue(handheld.enabled)
        assertTrue(handheld.showVirtualDebug)
        assertFalse(tablet.enabled)
        assertFalse(tablet.showVirtualDebug)
    }
}
