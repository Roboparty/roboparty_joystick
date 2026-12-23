// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SavedApPasswordStoreTest {

    private class FakeStorage : ApPasswordStorage {
        val values = linkedMapOf<String, String>()
        override fun readAll(): Map<String, String> = values.toMap()
        override fun put(key: String, value: String) {
            values[key] = value
        }
        override fun remove(key: String) {
            values.remove(key)
        }
    }

    @Test
    fun rememberForgetAndListAreIsolatedBySsid() {
        val storage = FakeStorage()
        val store = SavedApPasswordStore(storage)
        assertNull(store.passwordFor("robo-a"))
        assertTrue(store.savedSsids().isEmpty())

        store.remember("robo-a", "pass-a")
        store.remember("robo-b", "pass-b")
        assertEquals("pass-a", store.passwordFor("robo-a"))
        assertEquals("pass-b", store.passwordFor("robo-b"))
        assertEquals(setOf("robo-a", "robo-b"), store.savedSsids())

        store.remember("robo-a", "new-pass")
        assertEquals("new-pass", store.passwordFor("robo-a"))

        store.forget("robo-a")
        assertNull(store.passwordFor("robo-a"))
        assertEquals(setOf("robo-b"), store.savedSsids())
        assertEquals("pass-b", store.passwordFor("robo-b"))
    }

    @Test
    fun blankValuesAreIgnoredAndNotPersisted() {
        val storage = FakeStorage()
        val store = SavedApPasswordStore(storage)
        store.remember("", "pass")
        store.remember("robo", "")
        store.remember("robo", "   ")
        assertTrue(storage.values.isEmpty())
        assertNull(store.passwordFor(""))
        assertNull(store.passwordFor("robo"))
    }

    @Test
    fun unknownNonPrefixedKeysAreNotListedAsSavedSsids() {
        val storage = FakeStorage()
        storage.put("unrelated", "value")
        val store = SavedApPasswordStore(storage)
        assertTrue(store.savedSsids().isEmpty())
    }
}
