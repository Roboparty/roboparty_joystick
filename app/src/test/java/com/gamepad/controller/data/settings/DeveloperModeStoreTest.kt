// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.settings

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeveloperModeStoreTest {

    private class MemoryStorage : DeveloperModeStorage {
        var enabled = false
        var debug = false
        override fun readEnabled(): Boolean = enabled
        override fun writeEnabled(enabled: Boolean) {
            this.enabled = enabled
        }
        override fun readShowVirtualDebug(): Boolean = debug
        override fun writeShowVirtualDebug(enabled: Boolean) {
            debug = enabled
        }
    }

    @Test
    fun `defaults off and persists both switches`() {
        val storage = MemoryStorage()
        val store = DeveloperModeStore(storage)
        assertFalse(store.enabled)
        assertFalse(store.showVirtualDebug)

        store.enabled = true
        store.showVirtualDebug = true
        assertTrue(store.enabledFlow.value)
        assertTrue(store.showVirtualDebugFlow.value)
        assertTrue(storage.enabled)
        assertTrue(storage.debug)

        val reloaded = DeveloperModeStore(storage)
        assertTrue(reloaded.enabled)
        assertTrue(reloaded.showVirtualDebug)
    }
}
