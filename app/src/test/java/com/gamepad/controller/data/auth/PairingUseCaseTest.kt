// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.auth

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.Signature
import java.util.Base64

class PairingUseCaseTest {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true; encodeDefaults = true }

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

    private class FakeKeys(private var appKeyId: String = "") : PairingKeyAccess {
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

    private class RecordingTransport(
        private val handler: (String, String) -> String
    ) : PairingTransport {
        val calls = mutableListOf<Triple<String, Int, Pair<String, String>>>()

        override fun post(host: String, port: Int, path: String, body: String): String {
            calls += Triple(host, port, path to body)
            return handler(path, body)
        }
    }

    private fun signedIdentity(
        serial: String,
        softwareSn: String,
        tlsSpkiSha256: String,
        appKeyId: String
    ): PairingIdentity {
        val keys = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        val publicB64 = Base64.getEncoder().encodeToString(keys.public.encoded)
        val payload =
            """{"appKeyId":"$appKeyId","devicePublicKey":"$publicB64",""" +
                """"deviceSpkiSha256":"device-spki","machineId":"machine-1",""" +
                """"serial":"$serial","softwareSn":"$softwareSn",""" +
                """"tlsEnabled":true,"tlsSpkiSha256":"$tlsSpkiSha256","version":1}"""
        val bytes = payload.toByteArray(Charsets.UTF_8)
        val signer = Signature.getInstance("Ed25519")
        signer.initSign(keys.private)
        signer.update(bytes)
        val signature = Base64.getEncoder().encodeToString(signer.sign())
        return PairingIdentity(
            version = 1,
            tlsEnabled = true,
            tlsSpkiSha256 = tlsSpkiSha256,
            deviceSpkiSha256 = "device-spki",
            devicePublicKey = publicB64,
            softwareSn = softwareSn,
            serial = serial,
            machineId = "machine-1",
            appKeyId = appKeyId,
            signedPayload = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes),
            signature = signature
        )
    }

    private fun pairResult(identity: PairingIdentity): String =
        json.encodeToString(
            PairResult(
                ok = true,
                appKeyId = identity.appKeyId,
                scopes = listOf("read", "control"),
                replaced = listOf("old-key"),
                identity = identity
            )
        )

    private fun useCase(
        keys: FakeKeys,
        endpoints: FakeEndpoints,
        transport: RecordingTransport,
        bindingStore: RobotBindingStore = RobotBindingStore(MemoryBindingStorage()),
        identityProbe: suspend (String, Int, String) -> Boolean = { _, _, _ -> false }
    ): PairingUseCase = PairingUseCase(
        keys = keys,
        bindingStore = bindingStore,
        endpoints = endpoints,
        client = PairingClient(5000, transport),
        deviceName = "TestPad",
        identityProbe = identityProbe
    )

    @Test
    fun `code pairing success saves app key tls pin and robot binding`() = runBlocking {
        val keys = FakeKeys()
        val endpoints = FakeEndpoints()
        val transport = RecordingTransport { path, _ ->
            when (path) {
                "/pair/session/start" ->
                    """{"sessionId":"s-code","method":"code","expiresAt":123,"ttl":60}"""
                "/pair/session/verify" -> {
                    val identity = signedIdentity(
                        serial = "SN-1",
                        softwareSn = "SW-1",
                        tlsSpkiSha256 = "tls-pin-1",
                        appKeyId = "k1"
                    )
                    pairResult(identity)
                }
                else -> error("unexpected path $path")
            }
        }
        val useCase = useCase(keys, endpoints, transport)

        val session = useCase.startCodePairing()
        assertEquals("s-code", session.sessionId)
        assertEquals("code", session.method)
        assertEquals(60, session.ttl)

        val outcome = useCase.submitCode("s-code", " 012345 ")
        assertEquals("SN-1", outcome.serial)
        assertEquals("SW-1", outcome.softwareSn)
        assertEquals("k1", outcome.appKeyId)
        assertEquals("tls-pin-1", outcome.tlsSpkiSha256)
        assertEquals(1, outcome.replaced)
        assertEquals("192.168.60.1", outcome.host)
        assertEquals(9000, outcome.port)

        assertEquals("k1", keys.appKeyId())
        val binding = useCase.activeBinding()!!
        assertEquals("SN-1", binding.serial)
        assertEquals("SW-1", binding.softwareSn)
        assertEquals("machine-1", binding.machineId)
        assertEquals("device-spki", binding.spkiSha256)
        assertEquals("tls-pin-1", binding.tlsSpkiSha256)
        assertEquals("192.168.60.1", binding.host)
        assertEquals(9000, binding.port)
        assertEquals("192.168.60.1", endpoints.serverHost)
        assertEquals(9000, endpoints.serverPort)

        assertEquals(
            listOf("/pair/session/start", "/pair/session/verify"),
            transport.calls.map { it.third.first }
        )
        assertTrue(transport.calls.all { it.first == "192.168.60.1" && it.second == 9000 })
        val startBody = json.parseToJsonElement(transport.calls[0].third.second).jsonObject
        assertEquals("app-pub", startBody["appPublicKey"]?.jsonPrimitive?.content)
        assertEquals("TestPad", startBody["deviceName"]?.jsonPrimitive?.content)
        val verifyBody = json.parseToJsonElement(transport.calls[1].third.second).jsonObject
        assertEquals("s-code", verifyBody["sessionId"]?.jsonPrimitive?.content)
        assertEquals("012345", verifyBody["code"]?.jsonPrimitive?.content)
        assertEquals("app-pub", verifyBody["appPublicKey"]?.jsonPrimitive?.content)
        assertEquals("TestPad", verifyBody["deviceName"]?.jsonPrimitive?.content)
    }

    @Test
    fun `color pairing and replay save tls pin and binding through use case`() = runBlocking {
        val keys = FakeKeys()
        val endpoints = FakeEndpoints(host = "192.168.60.2", port = 9001)
        val transport = RecordingTransport { path, _ ->
            when (path) {
                "/pair/session/start" ->
                    """{"sessionId":"s-color","method":"color","expiresAt":456,"ttl":120,""" +
                        """"timing":{"prepareS":3.0,"onS":1.5,"gapS":0.5,"count":4}}"""
                "/pair/session/replay" ->
                    """{"ok":true,"timing":{"prepareS":2.0,"onS":1.0,"gapS":0.25,"count":4}}"""
                "/pair/session/verify" -> {
                    val identity = signedIdentity(
                        serial = "SN-2",
                        softwareSn = "SW-2",
                        tlsSpkiSha256 = "tls-pin-2",
                        appKeyId = "k2"
                    )
                    pairResult(identity)
                }
                else -> error("unexpected path $path")
            }
        }
        val useCase = useCase(keys, endpoints, transport)

        val session = useCase.startColorPairing()
        assertEquals("s-color", session.sessionId)
        assertEquals("color", session.method)

        val timing = useCase.replayColor("s-color")
        assertEquals(2.0, timing.prepareS, 0.0)
        assertEquals(1.0, timing.onS, 0.0)
        assertEquals(0.25, timing.gapS, 0.0)
        assertEquals(4, timing.count)

        val outcome = useCase.submitColors(
            "s-color", listOf("RED", "red", "Blue", "green")
        )
        assertEquals("SN-2", outcome.serial)
        assertEquals("k2", outcome.appKeyId)
        assertEquals("tls-pin-2", outcome.tlsSpkiSha256)
        assertEquals("192.168.60.2", outcome.host)
        assertEquals(9001, outcome.port)

        assertEquals("k2", keys.appKeyId())
        val binding = useCase.activeBinding()!!
        assertEquals("SN-2", binding.serial)
        assertEquals("SW-2", binding.softwareSn)
        assertEquals("tls-pin-2", binding.tlsSpkiSha256)
        assertEquals("192.168.60.2", binding.host)
        assertEquals(9001, binding.port)
        assertEquals("192.168.60.2", endpoints.serverHost)
        assertEquals(9001, endpoints.serverPort)

        assertEquals(
            listOf("/pair/session/start", "/pair/session/replay", "/pair/session/verify"),
            transport.calls.map { it.third.first }
        )
        val verifyBody = json.parseToJsonElement(transport.calls[2].third.second).jsonObject
        assertEquals(
            listOf("red", "red", "blue", "green"),
            verifyBody["colors"]?.jsonArray?.map { it.jsonPrimitive.content }
        )
        val replayBody = json.parseToJsonElement(transport.calls[1].third.second).jsonObject
        assertEquals("s-color", replayBody["sessionId"]?.jsonPrimitive?.content)
        assertEquals("app-pub", replayBody["appPublicKey"]?.jsonPrimitive?.content)
    }

    @Test
    fun `failed identity verification leaves app key and binding untouched`() = runBlocking {
        val keys = FakeKeys()
        val endpoints = FakeEndpoints()
        val transport = RecordingTransport { path, _ ->
            when (path) {
                "/pair/session/verify" -> {
                    val identity = signedIdentity(
                        serial = "SN-1",
                        softwareSn = "SW-1",
                        tlsSpkiSha256 = "tls-pin-1",
                        appKeyId = "k1"
                    ).copy(serial = "SN-TAMPERED")
                    pairResult(identity)
                }
                else -> error("unexpected path $path")
            }
        }
        val useCase = useCase(keys, endpoints, transport)

        try {
            useCase.submitCode("s-code", "012345")
            throw AssertionError("expected verification failure")
        } catch (e: IllegalStateException) {
            assertTrue(e.message.orEmpty().contains("配对负载校验失败"))
        }
        assertEquals("", keys.appKeyId())
        assertNull(useCase.activeBinding())
        assertTrue(useCase.bindings().isEmpty())
    }

    @Test
    fun `probe trusted binding matches pin and activate uses reachable host`() = runBlocking {
        val keys = FakeKeys()
        val endpoints = FakeEndpoints(host = "192.168.50.1", port = 9000)
        val transport = RecordingTransport { _, _ -> error("no HTTP expected for probe") }
        val store = RobotBindingStore(MemoryBindingStorage())
        store.savePairing(
            serial = "OLD",
            machineId = "m-old",
            deviceSpkiSha256 = "d-old",
            tlsSpkiSha256 = "pin-old",
            host = "10.0.0.2",
            port = 9000,
            softwareSn = "sw-old"
        )
        Thread.sleep(4)
        store.savePairing(
            serial = "NEW",
            machineId = "m-new",
            deviceSpkiSha256 = "d-new",
            tlsSpkiSha256 = "pin-new",
            host = "10.0.0.3",
            port = 9000,
            softwareSn = "sw-new"
        )
        store.select("OLD")
        val probed = mutableListOf<String>()
        val useCase = useCase(
            keys = keys,
            endpoints = endpoints,
            transport = transport,
            bindingStore = store,
            identityProbe = { host, port, pin ->
                probed += "$host:$port:$pin"
                pin == "pin-new"
            }
        )
        val trusted = useCase.probeTrustedBinding("192.168.50.1", 9000)
        assertEquals("NEW", trusted?.serial)
        // 按绑定时间从新到旧探测，命中后立即返回。
        assertEquals(listOf("192.168.50.1:9000:pin-new"), probed)

        useCase.activateBinding(trusted!!, host = "192.168.50.1", port = 9000)
        assertEquals("NEW", store.load()?.serial)
        assertEquals("192.168.50.1", endpoints.serverHost)
        assertEquals(9000, endpoints.serverPort)

        val allProbed = mutableListOf<String>()
        val failingProbe = useCase(
            keys = keys,
            endpoints = FakeEndpoints(),
            transport = transport,
            bindingStore = store,
            identityProbe = { host, port, pin ->
                allProbed += "$host:$port:$pin"
                false
            }
        )
        assertNull(failingProbe.probeTrustedBinding("192.168.50.1", 9000))
        assertEquals(
            listOf("192.168.50.1:9000:pin-new", "192.168.50.1:9000:pin-old"),
            allProbed
        )
    }

    @Test
    fun `formatRemaining handles zero negative and boundary values`() {
        assertEquals("0秒", PairFailureCodes.formatRemaining(0))
        assertEquals("0秒", PairFailureCodes.formatRemaining(-5))
        assertEquals("1秒", PairFailureCodes.formatRemaining(1))
        assertEquals("59秒", PairFailureCodes.formatRemaining(59))
        assertEquals("1分0秒", PairFailureCodes.formatRemaining(60))
        assertEquals("1分59秒", PairFailureCodes.formatRemaining(119))
        assertEquals("59分59秒", PairFailureCodes.formatRemaining(3599))
        assertEquals("1小时0分0秒", PairFailureCodes.formatRemaining(3600))
        assertEquals("23小时59分59秒", PairFailureCodes.formatRemaining(86399))
        assertEquals("24小时0分0秒", PairFailureCodes.formatRemaining(86400))
    }
}
