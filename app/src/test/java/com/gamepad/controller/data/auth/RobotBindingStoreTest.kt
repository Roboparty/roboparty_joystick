// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RobotBindingStoreTest {

    private class MemoryBindingStorage : RobotBindingStorage {
        private val values = mutableMapOf<String, Any?>()

        override fun getString(key: String, defValue: String?): String? =
            values[key] as? String ?: defValue

        override fun getInt(key: String, defValue: Int): Int =
            values[key] as? Int ?: defValue

        override fun getLong(key: String, defValue: Long): Long =
            values[key] as? Long ?: defValue

        override fun putString(key: String, value: String?) {
            if (value == null) values.remove(key) else values[key] = value
        }

        override fun putInt(key: String, value: Int) {
            values[key] = value
        }

        override fun putLong(key: String, value: Long) {
            values[key] = value
        }

        override fun remove(key: String) {
            values.remove(key)
        }

        override fun clear() {
            values.clear()
        }
    }

    private fun store(): RobotBindingStore = RobotBindingStore(MemoryBindingStorage())

    @Test
    fun `savePairing stores multiple robots and selects the latest one`() {
        val store = store()
        assertNull(store.load())
        assertTrue(store.loadAll().isEmpty())

        store.savePairing(
            serial = "SN-1",
            machineId = "machine-1",
            deviceSpkiSha256 = "dev-1",
            tlsSpkiSha256 = "tls-1",
            host = "192.168.60.1",
            port = 9000,
            softwareSn = "SW-1"
        )
        store.savePairing(
            serial = "SN-2",
            machineId = "machine-2",
            deviceSpkiSha256 = "dev-2",
            tlsSpkiSha256 = "tls-2",
            host = "192.168.60.2",
            port = 9001,
            softwareSn = "SW-2"
        )

        val all = store.loadAll()
        assertEquals(listOf("SN-1", "SN-2"), all.map { it.serial })
        assertEquals("SN-2", store.load()?.serial)
        assertEquals("tls-2", store.load()?.tlsSpkiSha256)
        assertEquals("192.168.60.2", store.load()?.host)
        assertEquals(9001, store.load()?.port)
    }

    @Test
    fun `select switches active robot by serial host or host port`() {
        val store = store()
        store.savePairing("SN-1", "m1", "d1", "tls-1", "192.168.60.1", 9000, "SW-1")
        store.savePairing("SN-2", "m2", "d2", "tls-2", "192.168.60.2", 9001, "SW-2")

        assertEquals("SN-1", store.select("SN-1")?.serial)
        assertEquals("SN-1", store.load()?.serial)

        assertEquals("SN-2", store.select("192.168.60.2")?.serial)
        assertEquals("SN-2", store.load()?.serial)

        assertEquals("SN-1", store.select("192.168.60.1:9000")?.serial)
        assertEquals("SN-1", store.load()?.serial)

        assertNull(store.select("missing"))
        assertEquals("SN-1", store.load()?.serial)
        assertNull(store.find("missing"))
        assertEquals("SN-2", store.find("192.168.60.2:9001")?.serial)
    }

    @Test
    fun `remove active robot switches to remaining one and keeps others`() {
        val store = store()
        store.savePairing("SN-1", "m1", "d1", "tls-1", "192.168.60.1", 9000, "SW-1")
        store.savePairing("SN-2", "m2", "d2", "tls-2", "192.168.60.2", 9001, "SW-2")
        store.savePairing("SN-3", "m3", "d3", "tls-3", "192.168.60.3", 9002, "SW-3")
        store.select("SN-2")

        assertFalse(store.remove("missing"))
        assertTrue(store.remove("SN-2"))
        assertEquals(listOf("SN-1", "SN-3"), store.loadAll().map { it.serial })
        assertEquals("SN-1", store.load()?.serial)

        assertTrue(store.remove("SN-3"))
        assertEquals(listOf("SN-1"), store.loadAll().map { it.serial })
        assertEquals("SN-1", store.load()?.serial)

        assertTrue(store.remove("SN-1"))
        assertTrue(store.loadAll().isEmpty())
        assertNull(store.load())
    }

    @Test
    fun `saving existing robot replaces its record and becomes active`() {
        val store = store()
        store.savePairing("SN-1", "m1", "d1", "tls-old", "192.168.60.1", 9000, "SW-old")
        store.savePairing("SN-2", "m2", "d2", "tls-2", "192.168.60.2", 9001, "SW-2")
        store.select("SN-1")

        store.savePairing("SN-1", "m1", "d1-new", "tls-new", "192.168.60.1", 9000, "SW-new")
        val all = store.loadAll()
        assertEquals(2, all.size)
        assertEquals(setOf("SN-1", "SN-2"), all.map { it.serial }.toSet())
        val updated = all.first { it.serial == "SN-1" }
        assertEquals("tls-new", updated.tlsSpkiSha256)
        assertEquals("SW-new", updated.softwareSn)
        assertEquals("SN-1", store.load()?.serial)

        store.savePairing("SN-3", "m3", "d3", "tls-3", "192.168.60.2", 9001, "SW-3")
        assertEquals(listOf("SN-1", "SN-3"), store.loadAll().map { it.serial })
        assertEquals("SN-3", store.load()?.serial)
    }

    @Test
    fun `bindingFor prefers exact host port then default port then active`() {
        val store = store()
        store.savePairing("SN-1", "m1", "d1", "tls-1", "192.168.60.1", 9000, "SW-1")
        store.savePairing("SN-2", "m2", "d2", "tls-2", "192.168.60.2", 9001, "SW-2")
        store.select("SN-2")

        assertEquals("SN-1", store.bindingFor("192.168.60.1", 9000)?.serial)
        assertEquals("SN-1", store.bindingFor("192.168.60.1", 9999)?.serial)
        assertEquals("SN-2", store.bindingFor("10.0.0.9", 9000)?.serial)
        assertNull(store().bindingFor("192.168.60.1", 9000))
    }

    @Test
    fun `legacy single binding is migrated and remains active`() {
        val storage = MemoryBindingStorage().apply {
            putString("serial", "SN-LEGACY")
            putString("software_sn", "SW-LEGACY")
            putString("machine_id", "machine-legacy")
            putString("spki_sha256", "dev-legacy")
            putString("tls_spki_sha256", "tls-legacy")
            putString("host", "192.168.60.9")
            putInt("port", 9100)
            putLong("bound_at", 42L)
        }
        val store = RobotBindingStore(storage)

        val binding = store.load()
        assertEquals("SN-LEGACY", binding?.serial)
        assertEquals("SW-LEGACY", binding?.softwareSn)
        assertEquals("machine-legacy", binding?.machineId)
        assertEquals("dev-legacy", binding?.spkiSha256)
        assertEquals("tls-legacy", binding?.tlsSpkiSha256)
        assertEquals("192.168.60.9", binding?.host)
        assertEquals(9100, binding?.port)
        assertEquals(42L, binding?.boundAt)
        assertEquals(listOf("SN-LEGACY"), store.loadAll().map { it.serial })
        assertNull(storage.getString("serial", null))
    }

    @Test
    fun `updateAbout caches real metadata without changing binding identity or active selection`() {
        val store = store()
        store.savePairing("SN-1", "m1", "d1", "tls-1", "192.168.60.1", 9000, "SW-1")
        store.savePairing("SN-2", "m2", "d2", "tls-2", "192.168.60.2", 9001, "SW-2")
        store.select("SN-1")

        val updated = store.updateAbout(
            ref = "SN-1",
            hostname = "rdk-x5",
            model = "D-Robotics RDK X5 V1.0",
            firmwareVersion = null
        )
        assertEquals("rdk-x5", updated?.hostname)
        assertEquals("D-Robotics RDK X5 V1.0", updated?.model)
        assertEquals("", updated?.firmwareVersion)
        assertEquals("SN-1", store.load()?.serial)
        assertEquals("rdk-x5", store.find("SN-1")?.hostname)
        assertEquals("tls-1", store.find("SN-1")?.tlsSpkiSha256)

        store.updateAbout(ref = "SN-1", hostname = null, model = "Updated Model", firmwareVersion = "2.0")
        val reloaded = store.find("SN-1")!!
        assertEquals("rdk-x5", reloaded.hostname)
        assertEquals("Updated Model", reloaded.model)
        assertEquals("2.0", reloaded.firmwareVersion)
        assertNull(store.updateAbout(ref = "missing", hostname = "x"))
    }

    @Test
    fun `markUsedForConnection matches verified serial and never marks active on unmatched target`() {
        val store = store()
        store.savePairing("SN-1", "m1", "d1", "tls-1", "192.168.60.1", 9000, "SW-1")
        store.savePairing("SN-2", "m2", "d2", "tls-2", "192.168.60.2", 9001, "SW-2")
        store.select("SN-1")

        val marked = store.markUsedForConnection(
            host = "10.0.0.9",
            port = 9000,
            serial = "SN-2",
            atMs = 555L
        )
        assertEquals("SN-2", marked?.serial)
        assertEquals(555L, store.find("SN-2")?.lastUsedAt)
        assertEquals(0L, store.find("SN-1")?.lastUsedAt)
        assertEquals("SN-1", store.load()?.serial)

        assertNull(store.markUsedForConnection("10.0.0.9", 9000, serial = "", atMs = 777L))
        assertNull(store.markUsedForConnection("10.0.0.9", 9000, serial = "SN-X", atMs = 778L))
        assertEquals(0L, store.find("SN-1")?.lastUsedAt)
        assertEquals(555L, store.find("SN-2")?.lastUsedAt)

        val exact = store.markUsedForConnection("192.168.60.1", 9000, serial = "", atMs = 999L)
        assertEquals("SN-1", exact?.serial)
        assertEquals(999L, store.find("SN-1")?.lastUsedAt)
    }

    @Test
    fun `markUsed records real last connection time without changing active selection`() {
        val store = store()
        store.savePairing("SN-1", "m1", "d1", "tls-1", "192.168.60.1", 9000, "SW-1")
        store.savePairing("SN-2", "m2", "d2", "tls-2", "192.168.60.2", 9001, "SW-2")
        store.select("SN-1")

        val marked = store.markUsed("SN-1", atMs = 12345L)
        assertEquals(12345L, marked?.lastUsedAt)
        assertEquals(0L, store.find("SN-2")?.lastUsedAt)
        assertEquals("SN-1", store.load()?.serial)
        assertEquals(12345L, store.find("SN-1")?.lastUsedAt)
        assertNull(store.markUsed("missing", atMs = 99L))

        store.updateAbout("SN-1", hostname = "rdk-x5")
        assertEquals(12345L, store.find("SN-1")?.lastUsedAt)
    }
}
