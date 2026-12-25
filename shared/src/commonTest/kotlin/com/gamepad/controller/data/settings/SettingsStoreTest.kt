// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.settings

import com.gamepad.controller.platform.KeyValueStorage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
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

class SettingsStoreTest {

    @Test
    fun `settings defaults and persisted overrides match existing behavior`() {
        val storage = MemoryKeyValueStorage()
        val store = SettingsStore(storage)
        assertFalse(store.screenAlwaysOn)
        assertNull(store.serverHost)
        assertNull(store.serverPort)
        assertFalse(store.otaHostExplicit)
        assertEquals("zh", store.voiceLanguage)
        assertEquals(5, store.voiceListenSeconds)

        store.screenAlwaysOn = true
        store.serverHost = "192.168.1.10"
        store.serverPort = 9000
        store.otaHost = "ota.example"
        store.voiceLanguage = "en"
        store.voiceListenSeconds = 99

        val reloaded = SettingsStore(storage)
        assertTrue(reloaded.screenAlwaysOn)
        assertEquals("192.168.1.10", reloaded.serverHost)
        assertEquals(9000, reloaded.serverPort)
        assertTrue(reloaded.otaHostExplicit)
        assertEquals("en", reloaded.voiceLanguage)
        assertEquals(60, reloaded.voiceListenSeconds)
    }
}
