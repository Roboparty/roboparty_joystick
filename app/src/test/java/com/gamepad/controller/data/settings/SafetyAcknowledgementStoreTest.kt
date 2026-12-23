// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SafetyAcknowledgementStoreTest {

    private class FakeStorage : SafetyAcknowledgementStorage {
        val keys = linkedSetOf<String>()
        override fun readAll(): Set<String> = keys.toSet()
        override fun put(key: String) {
            keys += key
        }
        override fun clear() {
            keys.clear()
        }
    }

    @Test
    fun remembersPerRobotAndContentVersion() {
        val storage = FakeStorage()
        val store = SafetyAcknowledgementStore(storage)
        assertFalse(store.hasAcknowledged("SN-1", "v2.3"))
        assertFalse(store.hasAcknowledged("SN-2", "v2.3"))
        assertFalse(store.hasAcknowledged("SN-1", "v2.4"))

        store.acknowledge("SN-1", "v2.3")
        assertTrue(store.hasAcknowledged("SN-1", "v2.3"))
        assertFalse(store.hasAcknowledged("SN-2", "v2.3"))
        assertFalse(store.hasAcknowledged("SN-1", "v2.4"))
        assertEquals(setOf("SN-1::v2.3"), store.acknowledgedKeys())

        store.acknowledge("SN-2", "v2.3")
        store.acknowledge("SN-1", "v2.4")
        assertTrue(store.hasAcknowledged("SN-2", "v2.3"))
        assertTrue(store.hasAcknowledged("SN-1", "v2.4"))
        assertEquals(setOf("SN-1::v2.3", "SN-2::v2.3", "SN-1::v2.4"), store.acknowledgedKeys())
    }

    @Test
    fun duplicateAcknowledgeIsIdempotentAndClearResetAll() {
        val storage = FakeStorage()
        val store = SafetyAcknowledgementStore(storage)
        store.acknowledge("SN-1", "v2.3")
        store.acknowledge("SN-1", "v2.3")
        assertEquals(setOf("SN-1::v2.3"), store.acknowledgedKeys())

        store.clearAll()
        assertFalse(store.hasAcknowledged("SN-1", "v2.3"))
        assertTrue(store.acknowledgedKeys().isEmpty())
    }

    @Test
    fun blankRobotOrVersionIsIgnored() {
        val storage = FakeStorage()
        val store = SafetyAcknowledgementStore(storage)
        store.acknowledge("", "v2.3")
        store.acknowledge("   ", "v2.3")
        store.acknowledge("SN-1", "")
        store.acknowledge("SN-1", "   ")
        assertTrue(storage.keys.isEmpty())
        assertFalse(store.hasAcknowledged("", "v2.3"))
        assertFalse(store.hasAcknowledged("SN-1", ""))
    }
}
