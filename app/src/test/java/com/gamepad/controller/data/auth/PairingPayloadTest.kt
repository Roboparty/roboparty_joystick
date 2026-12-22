// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.Signature
import java.util.Base64

class PairingPayloadTest {

    private fun signedIdentity(
        serial: String = "SN-1",
        softwareSn: String = "SW-SN-1",
        tlsSpkiSha256: String = "tls-pin-hex",
        tlsEnabled: Boolean = true,
        appKeyId: String = "app-key-1"
    ): PairingIdentity {
        val keys = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        val publicB64 = Base64.getEncoder().encodeToString(keys.public.encoded)
        val payload =
            """{"appKeyId":"$appKeyId","devicePublicKey":"$publicB64",""" +
                """"deviceSpkiSha256":"device-spki","machineId":"machine-1",""" +
                """"serial":"$serial","softwareSn":"$softwareSn",""" +
                """"tlsEnabled":$tlsEnabled,"tlsSpkiSha256":"$tlsSpkiSha256","version":1}"""
        val bytes = payload.toByteArray(Charsets.UTF_8)
        val signer = Signature.getInstance("Ed25519")
        signer.initSign(keys.private)
        signer.update(bytes)
        val signature = Base64.getEncoder().encodeToString(signer.sign())
        val signedPayload = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        return PairingIdentity(
            version = 1,
            tlsEnabled = tlsEnabled,
            tlsSpkiSha256 = tlsSpkiSha256,
            deviceSpkiSha256 = "device-spki",
            devicePublicKey = publicB64,
            softwareSn = softwareSn,
            serial = serial,
            machineId = "machine-1",
            appKeyId = appKeyId,
            signedPayload = signedPayload,
            signature = signature
        )
    }

    @Test
    fun `valid signed identity is verified and exposes signed fields`() {
        val verified = PairingIdentityVerifier.verify(signedIdentity())
        assertEquals("SN-1", verified.serial)
        assertEquals("SW-SN-1", verified.softwareSn)
        assertEquals("machine-1", verified.machineId)
        assertEquals("tls-pin-hex", verified.tlsSpkiSha256)
        assertEquals("device-spki", verified.deviceSpkiSha256)
        assertEquals("app-key-1", verified.appKeyId)
        assertTrue(verified.tlsEnabled)
    }

    @Test
    fun `tampered outer field is rejected`() {
        try {
            PairingIdentityVerifier.verify(signedIdentity().copy(serial = "SN-2"))
            fail("expected mismatch rejection")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message.orEmpty().contains("不一致"))
        }
    }

    @Test
    fun `tampered payload fails signature check`() {
        val original = signedIdentity()
        val tampered = original.copy(
            serial = "SN-2",
            signedPayload = original.signedPayload.dropLast(1) + "A"
        )
        try {
            PairingIdentityVerifier.verify(tampered)
            fail("expected signature rejection")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message.orEmpty().isNotEmpty())
        }
    }

    @Test
    fun `identity without tls pin or disabled tls is rejected`() {
        for (identity in listOf(
            signedIdentity(tlsEnabled = false),
            signedIdentity(tlsSpkiSha256 = "")
        )) {
            try {
                PairingIdentityVerifier.verify(identity)
                fail("expected rejection")
            } catch (e: IllegalArgumentException) {
                assertTrue(e.message.orEmpty().isNotEmpty())
            }
        }
    }

    @Test
    fun `pairing code must be exactly six digits`() {
        assertEquals("012345", PairingCode.normalize(" 012345 "))
        assertNull(PairingCode.normalize("12345"))
        assertNull(PairingCode.normalize("1234567"))
        assertNull(PairingCode.normalize("12ab56"))
        assertNull(PairingCode.normalize(""))
    }
}
