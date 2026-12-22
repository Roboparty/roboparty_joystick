// SPDX-License-Identifier: GPL-3.0-or-later
package com.gamepad.controller.data.model

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceAboutTest {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    @Test
    fun parsesPublicAboutAndIgnoresUnknownFields() {
        val about = json.decodeFromString<PublicAbout>(
            """{"server":"rp_server","serverVersion":"1.7.5","protocolVersion":2,
                "features":["pair-pin-v2"],"model":"robopi2","serial":"must-be-ignored"}"""
        )
        assertEquals("rp_server", about.server)
        assertEquals("1.7.5", about.serverVersion)
        assertEquals("robopi2", about.model)
        assertEquals(listOf("pair-pin-v2"), about.features)
    }

    @Test
    fun parsesFullAboutWithPackagesHardwareAndProduct() {
        val about = json.decodeFromString<FullAbout>(
            """{
              "server":"rp_server","serverVersion":"1.7.5","protocolVersion":2,
              "features":["pair-pin-v2"],
              "identity":{"serial":"SN-1","serialSource":"device-tree","softwareSn":"SW-1",
                          "machineId":"m","model":"robopi2","hostname":"rdk-x5","identitySource":"tui"},
              "keys":{"spkiSha256":"abc","devicePublicKey":"pub","tlsSpkiSha256":"tls"},
              "firmwareVersion":null,
              "debPackages":[{"name":"roboparty-rp-server","version":"1.7.5-1"}],
              "debPackagesStatus":"ok",
              "hardware":{"ready":true,"required":["motors"],"status":{"motors":true,"imu":false}},
              "product":{"board":"rdkx5","product":"rpo","dof":0},
              "futureField":123
            }"""
        )
        assertEquals("SW-1", about.identity.softwareSn)
        assertEquals("robopi2", about.identity.model)
        assertEquals(listOf("ROBOPARTY-RP-SERVER"), about.debPackages.map { it.name.uppercase() })
        assertEquals("1.7.5-1", about.debPackages.single().version)
        assertNull(about.firmwareVersion)
        assertTrue(about.hardware.ready)
        assertEquals(false, about.hardware.status["imu"])
        assertEquals("rdkx5", about.product?.get("board")?.toString()?.trim('"'))
    }

    @Test
    fun missingOptionalFieldsUseSafeDefaults() {
        val about = json.decodeFromString<FullAbout>("""{"server":"rp_server"}""")
        assertEquals("unavailable", about.debPackagesStatus)
        assertTrue(about.debPackages.isEmpty())
        assertEquals("", about.identity.serial)
        assertNull(about.product)
        val identity = json.decodeFromString<DeviceIdentity>(
            """{"server":"rp_server","protocolVersion":2,"features":["pair-pin-v2"],
                "spkiSha256":"abc","tlsSpkiSha256":"tls","tlsEnabled":true}"""
        )
        assertEquals("abc", identity.spkiSha256)
        assertEquals("", identity.serial)
    }
}
