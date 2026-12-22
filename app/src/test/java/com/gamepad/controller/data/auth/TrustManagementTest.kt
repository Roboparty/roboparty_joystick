// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.auth

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class TrustManagementTest {

    private class RecordingTransport(
        private val responses: Map<String, TrustHttpResponse>
    ) : TrustTransport {
        val calls = mutableListOf<Triple<String, String, String>>() // method, path, body
        val tokens = mutableListOf<String?>()
        val pins = mutableListOf<String>()

        override fun request(
            method: String,
            host: String,
            port: Int,
            path: String,
            body: String?,
            token: String?,
            pinSha256: String
        ): TrustHttpResponse {
            assertEquals("192.168.60.1", host)
            assertEquals(9000, port)
            calls += Triple(method, path, body.orEmpty())
            tokens += token
            pins += pinSha256
            return responses["$method $path"] ?: error("unexpected $method $path")
        }
    }

    @Test
    fun `app key challenge token list and revoke use pinned transport`() = runBlocking {
        val json = Json { ignoreUnknownKeys = true }
        val transport = RecordingTransport(
            mapOf(
                "POST /auth/challenge" to TrustHttpResponse(
                    200, """{"challenge":"ch1","expiresIn":10}"""
                ),
                "POST /auth/token" to TrustHttpResponse(
                    200, """{"ok":true,"token":"jwt-1","scopes":["read","control"]}"""
                ),
                "GET /api/pairing/apps" to TrustHttpResponse(
                    200,
                    """{"apps":[{"appKeyId":"k1","deviceName":"pad","scopes":["read","control"],""" +
                        """"createdAt":"t1","revoked":false},{"appKeyId":"k2","deviceName":"loss",""" +
                        """"revoked":true,"revokedReason":"revoked-by-app"}]}"""
                ),
                "DELETE /api/pairing/apps/k2" to TrustHttpResponse(
                    200,
                    """{"ok":true,"app":{"appKeyId":"k2","deviceName":"loss","revoked":true,""" +
                        """"revokedReason":"revoked-by-app"}}"""
                )
            )
        )
        val client = RobotTrustClient(5000, transport)
        val signed = mutableListOf<String>()
        val token = client.authenticate("192.168.60.1", 9000, "pin123", "k1") { message ->
            signed += message
            "SIG"
        }
        assertEquals("jwt-1", token)
        assertEquals(listOf("k1:ch1"), signed)
        val challengeBody = json.parseToJsonElement(transport.calls[0].third).jsonObject
        assertEquals("k1", challengeBody["appKeyId"]?.jsonPrimitive?.content)
        val tokenBody = json.parseToJsonElement(transport.calls[1].third).jsonObject
        assertEquals("SIG", tokenBody["signature"]?.jsonPrimitive?.content)

        val apps = client.listApps("192.168.60.1", 9000, "pin123", token)
        assertEquals(2, apps.size)
        assertEquals("k1", apps[0].appKeyId)
        assertFalse(apps[0].revoked)
        assertTrue(apps[1].revoked)
        assertEquals("revoked-by-app", apps[1].revokedReason)

        val revoked = client.revokeApp("192.168.60.1", 9000, "pin123", token, "k2")
        assertTrue(revoked.ok)
        assertEquals("k2", revoked.app?.appKeyId)
        assertTrue(revoked.app?.revoked == true)

        assertEquals(
            listOf(
                "POST /auth/challenge",
                "POST /auth/token",
                "GET /api/pairing/apps",
                "DELETE /api/pairing/apps/k2"
            ),
            transport.calls.map { "${it.first} ${it.second}" }
        )
        assertEquals(listOf(null, null, "jwt-1", "jwt-1"), transport.tokens)
        assertTrue(transport.pins.all { it == "pin123" })
    }

    @Test
    fun `trust errors keep server code and status`() = runBlocking {
        val transport = RecordingTransport(
            mapOf(
                "GET /api/pairing/apps" to TrustHttpResponse(
                    401,
                    """{"error":{"code":"UNAUTHORIZED","message":"app key is revoked"}}"""
                )
            )
        )
        val client = RobotTrustClient(5000, transport)
        try {
            client.listApps("192.168.60.1", 9000, "pin123", "jwt-bad")
            fail("expected RobotTrustException")
        } catch (e: RobotTrustException) {
            assertEquals("UNAUTHORIZED", e.code)
            assertEquals(401, e.status)
            assertTrue(e.message.orEmpty().contains("UNAUTHORIZED"))
        }
    }

    @Test
    fun `https trust transport refuses missing pin`() {
        try {
            HttpsTrustTransport().request(
                "GET", "192.168.60.1", 9000, "/api/pairing/apps", null, "tok", ""
            )
            fail("expected missing pin rejection")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message.orEmpty().contains("pin"))
        }
    }
}
