// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WifiConnectModelTest {

    private fun network(ssid: String, rssi: Int, security: String = "WPA2") =
        WifiNetworkInfo(ssid, "bssid", rssi, 3, security, 2437)

    @Test
    fun securityClassificationHandlesOpenAndPskSuites() {
        assertEquals("OPEN", WifiNetworkSecurity.classify("[ESS]"))
        assertEquals("WPA2", WifiNetworkSecurity.classify("[WPA2-PSK-CCMP][ESS]"))
        assertEquals("WPA3", WifiNetworkSecurity.classify("[WPA3-SAE-CCMP][RSN][ESS]"))
        assertEquals("WPA3/WPA2", WifiNetworkSecurity.classify("[WPA3-SAE-CCMP][WPA2-PSK-CCMP][ESS]"))
        assertEquals("WPA", WifiNetworkSecurity.classify("[WPA-PSK-TKIP][ESS]"))
        assertEquals("WEP", WifiNetworkSecurity.classify("[WEP][ESS]"))
    }

    @Test
    fun scanPrepareSortsBySignalAndKeepsStrongestPerSsid() {
        val prepared = WifiScanFormatter.prepare(
            listOf(
                network("weak", -80),
                network("robot ap", -60),
                network("", -20),
                network("robot ap", -42),
                network("open", -55, "OPEN")
            )
        )
        assertEquals(listOf("robot ap", "open", "weak"), prepared.map { it.ssid })
        assertEquals(-42, prepared.first { it.ssid == "robot ap" }.rssi)
    }

    @Test
    fun freshScanDetectionUsesNewerTimestampsOnly() {
        assertTrue(WifiScanFormatter.hasFreshResults(100L, listOf(90L, 101L)))
        assertFalse(WifiScanFormatter.hasFreshResults(100L, listOf(90L, 100L)))
        assertFalse(WifiScanFormatter.hasFreshResults(100L, emptyList()))
        assertFalse(WifiScanFormatter.hasFreshResults(0L, listOf(0L)))
        assertTrue(WifiScanFormatter.hasFreshResults(0L, listOf(5L)))
    }

    @Test
    fun statusFormatterResolvesSystemAndAppRequestStates() {
        val systemConnected = WifiStatusSnapshot(
            wifiEnabled = true,
            permissionGranted = true,
            systemSsid = "robot ap",
            systemState = "connected"
        )
        assertEquals(1, if (WifiStatusFormatter.resolveConnected(systemConnected)) 1 else 0)
        assertEquals("robot ap", WifiStatusFormatter.resolveSsid(systemConnected))
        assertEquals("connected", WifiStatusFormatter.resolveState(systemConnected))
        val formatted = WifiStatusFormatter.format(systemConnected)
        assertTrue(formatted.contains("wifi=on"))
        assertTrue(formatted.contains("connected=1"))
        assertTrue(formatted.contains("ssid=\"robot ap\""))
        assertTrue(formatted.contains("permission=ok"))

        val appOnly = WifiStatusSnapshot(
            wifiEnabled = true,
            permissionGranted = false,
            systemSsid = null,
            systemState = "unknown",
            requestSsid = "robot ap",
            requestState = "connected"
        )
        assertEquals("connected", WifiStatusFormatter.resolveState(appOnly))
        assertEquals("robot ap", WifiStatusFormatter.resolveSsid(appOnly))
        assertTrue(WifiStatusFormatter.format(appOnly).contains("request_ssid=\"robot ap\""))

        val connecting = WifiStatusSnapshot(
            wifiEnabled = true,
            permissionGranted = false,
            requestSsid = "robot ap",
            requestState = "connecting"
        )
        assertEquals("connecting", WifiStatusFormatter.resolveState(connecting))
        assertFalse(WifiStatusFormatter.resolveConnected(connecting))
        assertEquals(null, WifiStatusFormatter.resolveSsid(connecting))

        val disabled = WifiStatusSnapshot(wifiEnabled = false, permissionGranted = true)
        assertEquals("disabled", WifiStatusFormatter.resolveState(disabled))
        assertTrue(WifiStatusFormatter.format(disabled).contains("wifi=off"))
    }

    @Test
    fun connectRequestToStringNeverShowsPassword() {
        val request = WifiConnectRequest("sudo make me a sandwich", "supersecret", 15)
        val text = request.toString()
        assertFalse(text.contains("supersecret"))
        assertTrue(text.contains("password=***"))
    }
}
