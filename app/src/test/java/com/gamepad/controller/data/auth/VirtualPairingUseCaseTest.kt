// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.auth

import com.gamepad.controller.data.virtual.VirtualRobotManager
import com.gamepad.controller.data.virtual.VirtualRobotStorage
import com.gamepad.controller.data.virtual.VirtualTargets
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import kotlin.random.Random

class VirtualPairingUseCaseTest {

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

    private class MemoryRobotStorage : VirtualRobotStorage {
        var value: String? = null
        override fun read(): String? = value
        override fun write(json: String) {
            value = json
        }
    }

    private class FakeKeys : PairingKeyAccess {
        private var appKeyId = ""
        override fun ensurePublicKeyBase64(): String = "app-pub"
        override fun appKeyId(): String = appKeyId
        override fun setAppKeyId(value: String) {
            appKeyId = value
        }
        override fun signBase64(message: String): String = "sig:$message"
    }

    private class FakeEndpoints(
        private var host: String = "192.168.60.1",
        private var port: Int = 9000
    ) : PairingEndpointAccess {
        override val serverHost: String get() = host
        override val serverPort: Int get() = port
        override fun setServerHost(value: String?) {
            if (!value.isNullOrBlank()) host = value
        }
        override fun setServerPort(value: Int?) {
            if (value != null && value > 0) port = value
        }
    }

    private class NoNetworkTransport : PairingTransport {
        var calls = 0
        override fun post(host: String, port: Int, path: String, body: String): String {
            calls++
            error("virtual pairing must not hit network: $path")
        }
    }

    @Test
    fun `virtual color pairing verifies locally saves binding and never touches network`() = runBlocking {
        val robots = VirtualRobotManager(MemoryRobotStorage(), { 1_000L }, Random(7))
        val profile = robots.add("客厅")
        val host = VirtualTargets.host(profile.id)
        val endpoints = FakeEndpoints(host, 9000)
        val keys = FakeKeys()
        val transport = NoNetworkTransport()
        val bindingStore = RobotBindingStore(MemoryBindingStorage())
        val useCase = PairingUseCase(
            keys = keys,
            bindingStore = bindingStore,
            endpoints = endpoints,
            client = PairingClient(5000, transport),
            deviceName = "TestPad",
            virtualRobots = robots
        )

        assertTrue(useCase.supportsColorPairing(host, 9000))
        val session = useCase.startColorPairing()
        assertEquals("color", session.method)
        assertEquals(profile.pairingSessionId, session.sessionId)
        assertTrue(session.ttl > 86_400)

        try {
            useCase.submitColors(session.sessionId, listOf("red", "red", "red", "red"))
            fail("expected invalid colors")
        } catch (e: PairingFailure) {
            assertEquals("PAIR_COLOR_INVALID", e.code)
            assertEquals(5, e.remainingAttempts)
        }

        val outcome = useCase.submitColors(session.sessionId, profile.pairingColors)
        assertEquals(VirtualTargets.serial(profile.id), outcome.serial)
        assertEquals(host, outcome.host)
        val binding = bindingStore.load()!!
        assertEquals(profile.id, binding.virtualId)
        assertEquals(host, binding.host)
        assertEquals("RP1.3", binding.model)
        assertEquals("虚拟 · 客厅", binding.hostname)
        assertTrue(binding.tlsSpkiSha256.isNotBlank())
        assertEquals(0, transport.calls)
    }

    @Test
    fun `virtual code pairing switches method and persists binding`() = runBlocking {
        val robots = VirtualRobotManager(MemoryRobotStorage(), { 2_000L }, Random(11))
        val profile = robots.add("书房")
        val host = VirtualTargets.host(profile.id)
        val endpoints = FakeEndpoints(host, VirtualTargets.DEFAULT_PORT)
        val keys = FakeKeys()
        val bindingStore = RobotBindingStore(MemoryBindingStorage())
        val useCase = PairingUseCase(
            keys = keys,
            bindingStore = bindingStore,
            endpoints = endpoints,
            client = PairingClient(5000, NoNetworkTransport()),
            deviceName = "TestPad",
            virtualRobots = robots
        )

        val session = useCase.startCodePairing()
        assertEquals("code", session.method)
        val code = robots.get(profile.id)!!.pairingCode
        val wrong = if (code == "000000") "111111" else "000000"
        try {
            useCase.submitCode(session.sessionId, wrong)
            fail("expected invalid code")
        } catch (e: PairingFailure) {
            assertEquals("PAIR_CODE_INVALID", e.code)
            assertEquals(5, e.remainingAttempts)
        }
        val outcome = useCase.submitCode(session.sessionId, code)
        assertEquals(VirtualTargets.serial(profile.id), outcome.serial)
        assertEquals(profile.id, bindingStore.load()!!.virtualId)
    }
}
