// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.auth

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class PairingColorTest {

    private class RecordingTransport(
        private val responses: Map<String, String>
    ) : PairingTransport {
        val calls = mutableListOf<Triple<String, Int, Pair<String, String>>>()

        override fun post(host: String, port: Int, path: String, body: String): String {
            calls += Triple(host, port, path to body)
            return responses[path] ?: error("unexpected path $path")
        }
    }

    @Test
    fun `color session sends method, colors, replay and cancel to expected routes`() = runBlocking {
        val identityJson = """{"ok":true,"appKeyId":"k1","scopes":["read","control"],""" +
            """"replaced":[],"identity":{"version":1,"tlsEnabled":true}}"""
        val transport = RecordingTransport(
            mapOf(
                "/pair/session/start" to
                    """{"sessionId":"s1","method":"color","expiresAt":123,"ttl":60,""" +
                    """"timing":{"prepareS":3.0,"onS":1.5,"gapS":0.5,"count":4}}""",
                "/pair/session/verify" to identityJson,
                "/pair/session/replay" to
                    """{"ok":true,"timing":{"prepareS":3.0,"onS":1.5,"gapS":0.5,"count":4}}""",
                "/pair/session/cancel" to """{"ok":true}"""
            )
        )
        val client = PairingClient(5000, transport)

        val session = client.startSession("192.168.60.1", 9000, "pub", "pad", "color")
        assertEquals("s1", session.sessionId)
        assertEquals("color", session.method)
        assertEquals(3.0, session.timing.prepareS, 0.0)
        assertEquals(1.5, session.timing.onS, 0.0)
        assertEquals(0.5, session.timing.gapS, 0.0)
        assertEquals(4, session.timing.count)

        val verify = client.verifyColors(
            "192.168.60.1", 9000, "s1",
            listOf("red", "red", "blue", "green"), "pub", "pad"
        )
        assertTrue(verify.ok)
        assertEquals("k1", verify.appKeyId)

        val replay = client.replay("192.168.60.1", 9000, "s1", "pub")
        assertTrue(replay.ok)
        assertEquals(3.0, replay.timing.prepareS, 0.0)

        val cancel = client.cancel("192.168.60.1", 9000, "s1", "pub")
        assertTrue(cancel.ok)

        assertEquals(
            listOf(
                "/pair/session/start",
                "/pair/session/verify",
                "/pair/session/replay",
                "/pair/session/cancel"
            ),
            transport.calls.map { it.third.first }
        )
        assertTrue(transport.calls.all { it.first == "192.168.60.1" && it.second == 9000 })
        val json = Json { ignoreUnknownKeys = true; isLenient = true }
        val startBody = json.parseToJsonElement(transport.calls[0].third.second).jsonObject
        assertEquals("color", startBody["method"]?.jsonPrimitive?.content)
        assertEquals("pub", startBody["appPublicKey"]?.jsonPrimitive?.content)
        val verifyBody = json.parseToJsonElement(transport.calls[1].third.second).jsonObject
        assertEquals(
            listOf("red", "red", "blue", "green"),
            verifyBody["colors"]?.jsonArray?.map { it.jsonPrimitive.content }
        )
        assertFalse(verifyBody.containsKey("code"))
        val replayBody = json.parseToJsonElement(transport.calls[2].third.second).jsonObject
        assertEquals("s1", replayBody["sessionId"]?.jsonPrimitive?.content)
        assertEquals("pub", replayBody["appPublicKey"]?.jsonPrimitive?.content)
        val cancelBody = json.parseToJsonElement(transport.calls[3].third.second).jsonObject
        assertEquals("s1", cancelBody["sessionId"]?.jsonPrimitive?.content)
    }

    @Test
    fun `code session response without timing keeps backward-compatible defaults`() = runBlocking {
        val transport = RecordingTransport(
            mapOf(
                "/pair/session/start" to
                    """{"sessionId":"s2","method":"code","expiresAt":10,"ttl":2}"""
            )
        )
        val session = PairingClient(5000, transport)
            .startSession("host", 9000, "pub", "pad", "code")
        assertEquals("code", session.method)
        assertEquals(2, session.ttl)
        assertEquals(3.0, session.timing.prepareS, 0.0)
        assertEquals(4, session.timing.count)
    }

    @Test
    fun `color invalid error code propagates as pairing exception`() = runBlocking {
        val transport = object : PairingTransport {
            override fun post(host: String, port: Int, path: String, body: String): String {
                throw PairingException("PAIR_COLOR_INVALID", "color sequence is incorrect")
            }
        }
        try {
            PairingClient(5000, transport).verifyColors(
                "host", 9000, "s1", listOf("red", "yellow", "blue", "green"), "pub", "pad"
            )
            fail("expected PairingException")
        } catch (e: PairingException) {
            assertEquals("PAIR_COLOR_INVALID", e.code)
        }
        assertFalse("PAIR_COLOR_INVALID" in PairFailureCodes.TERMINAL)
        assertTrue("PAIR_COLOR_LOCKED" in PairFailureCodes.TERMINAL)
        assertTrue("PAIR_SESSION_EXPIRED" in PairFailureCodes.TERMINAL)
    }

    @Test
    fun `blocked error is terminal and formats remaining ban time`() {
        assertTrue("PAIR_BLOCKED" in PairFailureCodes.TERMINAL)
        assertEquals("2小时0分0秒", PairFailureCodes.formatRemaining(7200))
        assertEquals("1小时1分1秒", PairFailureCodes.formatRemaining(3661))
        assertEquals("1分5秒", PairFailureCodes.formatRemaining(65))
        assertEquals("59秒", PairFailureCodes.formatRemaining(59))
        val error = PairingException(
            "PAIR_BLOCKED", "pairing blocked for 7200 seconds",
            7200L, 7300.0, 0
        )
        assertEquals("PAIR_BLOCKED", error.code)
        assertEquals(7200L, error.remainingSeconds)
        assertEquals(7300.0, error.blockedUntil ?: 0.0, 0.0)
        assertEquals(0, error.remainingAttempts)
    }

    @Test
    fun `color selection allows adjacent repeats and stops at four slots`() {
        var selected = emptyList<String>()
        selected = PairingColors.append(selected, PairingColors.RED)!!
        selected = PairingColors.append(selected, PairingColors.RED)!!
        assertEquals(listOf("red", "red"), selected)
        selected = PairingColors.append(selected, "BLUE")!!
        selected = PairingColors.append(selected, " green ")!!
        assertEquals(listOf("red", "red", "blue", "green"), selected)
        assertNull(PairingColors.append(selected, PairingColors.YELLOW))
        assertNull(PairingColors.append(emptyList(), "purple"))
        assertEquals(listOf("red", "red", "blue"), PairingColors.undo(selected))
        assertEquals(listOf("red", "red", "blue", "green"),
            PairingColors.normalizeSequence(listOf("RED", "red", "Blue", "green")))
        assertNull(PairingColors.normalizeSequence(listOf("red", "red", "red")))
        assertNull(PairingColors.normalizeSequence(listOf("red", "red", "red", "purple")))
        assertTrue(PairingColors.summary(selected).contains("红"))
        assertTrue(PairingColors.summary(selected).contains("绿"))
        assertTrue(PairingColors.summary(emptyList()).contains("_"))
    }

    @Test
    fun `command color sequence parser accepts full names initials and compact forms`() {
        val expected = listOf("red", "yellow", "blue", "green")
        assertEquals(expected, PairingColors.parseSequence(listOf("red", "yellow", "blue", "green")))
        assertEquals(expected, PairingColors.parseSequence(listOf("RED", "Yellow", "BLUE", "green")))
        assertEquals(expected, PairingColors.parseSequence(listOf("r", "y", "b", "g")))
        assertEquals(expected, PairingColors.parseSequence(listOf("R", "Y", "B", "G")))
        assertEquals(expected, PairingColors.parseSequence(listOf("RYBG")))
        assertEquals(expected, PairingColors.parseSequence(listOf("rybg")))
        assertEquals(
            listOf("green", "green", "red", "blue"),
            PairingColors.parseSequence(listOf("ggRB"))
        )
    }

    @Test
    fun `command color sequence parser rejects invalid colors counts and mixed forms`() {
        assertNull(PairingColors.parseSequence(emptyList()))
        assertNull(PairingColors.parseSequence(listOf("red", "yellow", "blue")))
        assertNull(PairingColors.parseSequence(listOf("red", "yellow", "blue", "green", "red")))
        assertNull(PairingColors.parseSequence(listOf("red", "yellow", "blue", "purple")))
        assertNull(PairingColors.parseSequence(listOf("r", "y", "b", "x")))
        assertNull(PairingColors.parseSequence(listOf("RYBX")))
        assertNull(PairingColors.parseSequence(listOf("RYB")))
        assertNull(PairingColors.parseSequence(listOf("RRYBG")))
        assertNull(PairingColors.parseSequence(listOf("red", "yellow", "blue", "g")))
        assertNull(PairingColors.parseSequence(listOf("red", "y", "b", "green")))
    }
}
