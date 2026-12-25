// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.settings

import com.gamepad.controller.platform.KeyValueStorage
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeveloperModeStoreTest {

    private class MemoryStorage : KeyValueStorage {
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
        assertTrue(storage.getBoolean(DeveloperModeStore.KEY_ENABLED))
        assertTrue(storage.getBoolean(DeveloperModeStore.KEY_SHOW_DEBUG))

        val reloaded = DeveloperModeStore(storage)
        assertTrue(reloaded.enabled)
        assertTrue(reloaded.showVirtualDebug)
    }
}
