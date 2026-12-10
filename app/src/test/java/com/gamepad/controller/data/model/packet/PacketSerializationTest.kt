// SPDX-License-Identifier: GPL-3.0-or-later
package com.gamepad.controller.data.model.packet

import com.gamepad.controller.data.proto.EnvelopeMapping
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import roboparty.v1.Commands.Axis
import roboparty.v1.Commands.Button
import roboparty.v1.Commands.ButtonState

class PacketSerializationTest {
    private val json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    private fun axes(packet: ControlPacket) =
        EnvelopeMapping.controlEnvelope(packet).control.axesList
            .associate { it.axis to it.value }

    private fun buttons(packet: ControlPacket) =
        EnvelopeMapping.controlEnvelope(packet).control.buttonsList
            .associate { it.button to it.state }

    @Test
    fun controlPacketMapsToControlFrame() {
        val packet = ControlPacket(
            timestamp = 1L,
            sequence = 2L,
            leftStickX = 0.5f,
            btnA = true
        )
        val envelope = EnvelopeMapping.controlEnvelope(packet)
        assertEquals(1L, envelope.header.timestampMs)
        assertEquals(2, envelope.header.sequence)
        // The server authorises from the session token; the frame must not carry one.
        assertEquals("", envelope.control.token)

        val axes = axes(packet)
        assertEquals(0.5f, axes.getValue(Axis.AXIS_LX), 1e-6f)
        assertEquals(0f, axes.getValue(Axis.AXIS_LY), 1e-6f)

        val buttons = buttons(packet)
        assertEquals(ButtonState.BUTTON_STATE_DOWN, buttons[Button.BUTTON_A])
        assertEquals(ButtonState.BUTTON_STATE_UP, buttons[Button.BUTTON_B])
    }

    @Test
    fun analogTriggersGoOutNegative() {
        val axes = axes(ControlPacket(timestamp = 0L, sequence = 0L, lt = 0.25f, rt = 1f))
        assertEquals(-0.25f, axes.getValue(Axis.AXIS_LT), 1e-6f)
        assertEquals(-1f, axes.getValue(Axis.AXIS_RT), 1e-6f)
    }

    @Test
    fun triggerButtonIsTheFallbackWhenAnalogIsZero() {
        val axes = axes(ControlPacket(timestamp = 0L, sequence = 0L, btnLt = true))
        assertEquals(-1f, axes.getValue(Axis.AXIS_LT), 1e-6f)
    }

    @Test
    fun idleTriggersEncodeAsZeroSoProtoOmitsThem() {
        val axes = axes(ControlPacket(timestamp = 0L, sequence = 0L))
        // -0.0f has the sign bit set, so proto3 would still encode it.
        assertEquals(0, axes.getValue(Axis.AXIS_LT).toBits())
        assertEquals(0, axes.getValue(Axis.AXIS_RT).toBits())
    }

    @Test
    fun stickValuesAreClampedAndSequenceWrapsToUint32() {
        val packet = ControlPacket(
            timestamp = 0L,
            sequence = (1L shl 32) + 5L,
            leftStickX = 2f,
            leftStickY = -2f
        )
        val envelope = EnvelopeMapping.controlEnvelope(packet)
        assertEquals(5, envelope.header.sequence)
        val axes = axes(packet)
        assertEquals(1f, axes.getValue(Axis.AXIS_LX), 1e-6f)
        assertEquals(-1f, axes.getValue(Axis.AXIS_LY), 1e-6f)
    }

    @Test
    fun stopEnvelopeCarriesStatusAndRequestIdWithoutToken() {
        val stop = EnvelopeMapping.stopEnvelope("request", "joy-1").stop
        assertEquals("request", stop.status)
        assertEquals("joy-1", stop.requestId)
        assertEquals("", stop.token)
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
