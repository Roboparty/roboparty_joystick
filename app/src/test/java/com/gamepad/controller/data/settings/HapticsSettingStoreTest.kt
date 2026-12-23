// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HapticsSettingStoreTest {

    private class FakeStorage : HapticsSettingStorage {
        var value: Boolean? = null
        override fun read(): Boolean? = value
        override fun write(enabled: Boolean) {
            value = enabled
        }
    }

    @Test
    fun defaultsToEnabledWhenUnset() {
        val storage = FakeStorage()
        val store = HapticsSettingStore(storage)
        assertTrue(store.enabled)
        assertEquals(HapticsSettingStore.DEFAULT_ENABLED, store.enabled)
        assertNull(storage.value)
    }

    @Test
    fun togglePersistsAcrossStoreInstances() {
        val storage = FakeStorage()
        val first = HapticsSettingStore(storage)
        first.enabled = false
        assertFalse(first.enabled)
        assertEquals(false, storage.value)

        val reopened = HapticsSettingStore(storage)
        assertFalse(reopened.enabled)

        reopened.enabled = true
        assertTrue(HapticsSettingStore(storage).enabled)
    }
}
