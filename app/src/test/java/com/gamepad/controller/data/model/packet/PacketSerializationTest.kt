// SPDX-License-Identifier: GPL-3.0-or-later
package com.gamepad.controller.data.model.packet

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PacketSerializationTest {
    private val json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    @Test
    fun controlPacketUsesJsonWireNames() {
        val packet = ControlPacket(
            timestamp = 1L,
            sequence = 2L,
            leftStickX = 0.5f,
            btnA = true
        )
        val encoded = json.encodeToString(packet)
        assertTrue(encoded.contains("\"left_stick_x\":0.5"))
        assertTrue(encoded.contains("\"btn_a\":true"))
        assertEquals(packet, json.decodeFromString<ControlPacket>(encoded))
    }

    @Test
    fun otaResponseAcceptsSha256AndLegacyMd5() {
        val response = json.decodeFromString<OtaVersionCheckResponse>(
            """{"has_update":true,"sha256":"abc","md5":"def"}"""
        )
        assertEquals("abc", response.sha256)
        assertEquals("def", response.md5)
        assertTrue(response.hasUpdate)
    }

    @Test
    fun skillAckDecodesStatus() {
        val ack = json.decodeFromString<SkillActionAckCompleted>(
            """{"request_id":"r1","status":"success","execution_time_ms":42}"""
        )
        assertEquals("success", ack.status)
        assertEquals(42L, ack.executionTimeMs)
    }
}
