// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.command

import com.gamepad.controller.data.network.WifiConnectOutcome
import com.gamepad.controller.data.network.WifiConnectRequest
import com.gamepad.controller.data.network.WifiDisconnectOutcome
import com.gamepad.controller.data.network.WifiFailureReason
import com.gamepad.controller.data.network.WifiNetworkInfo
import com.gamepad.controller.data.network.WifiScanOutcome
import com.gamepad.controller.data.network.WifiStatusSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WifiCommandHandlerTest {

    private class FakeBackend : WifiCommandBackend {
        val connectRequests = mutableListOf<WifiConnectRequest>()
        var connectOutcome: (WifiConnectRequest) -> WifiConnectOutcome = {
            WifiConnectOutcome.Connected(it.ssid)
        }
        var scanOutcome: (Int) -> WifiScanOutcome = {
            WifiScanOutcome.Scanned(emptyList(), fresh = true)
        }
        var statusSnapshot: () -> WifiStatusSnapshot = {
            WifiStatusSnapshot(
                wifiEnabled = true,
                permissionGranted = true,
                systemSsid = "robot-ap",
                systemState = "connected"
            )
        }
        var disconnectOutcome: () -> WifiDisconnectOutcome = {
            WifiDisconnectOutcome.Failed(WifiFailureReason.DISCONNECT_UNSUPPORTED)
        }

        override fun connect(request: WifiConnectRequest): WifiConnectOutcome {
            connectRequests += request
            return connectOutcome(request)
        }

        override fun scan(timeoutSeconds: Int): WifiScanOutcome = scanOutcome(timeoutSeconds)

        override fun status(): WifiStatusSnapshot = statusSnapshot()

        override fun disconnect(): WifiDisconnectOutcome = disconnectOutcome()
    }

    private fun router(backend: FakeBackend): CommandRouter =
        CommandRouter("entry", WifiCommandHandler(backend).specs())

    private fun dispatch(backend: FakeBackend, line: String): CommandReply =
        router(backend).dispatch(Argv.split(line))

    @Test
    fun connectParsesQuotedSsidPasswordAndTimeout() {
        val backend = FakeBackend()
        val reply = dispatch(
            backend,
            "wifi connect \"sudo make me a sandwich\" --password secret123 --timeout 12"
        )
        assertEquals(CommandReply.OK, reply.code)
        val request = backend.connectRequests.single()
        assertEquals("sudo make me a sandwich", request.ssid)
        assertEquals("secret123", request.password)
        assertEquals(12, request.timeoutSeconds)
        assertTrue(reply.resultData().contains("ssid=\"sudo make me a sandwich\""))
        assertFalse(reply.resultData().contains("secret123"))
        assertFalse(request.toString().contains("secret123"))
    }

    @Test
    fun connectDefaultsTimeoutAndSupportsOpenNetwork() {
        val backend = FakeBackend()
        val reply = dispatch(backend, "wifi connect open-wifi")
        assertEquals(CommandReply.OK, reply.code)
        val request = backend.connectRequests.single()
        assertEquals("open-wifi", request.ssid)
        assertEquals(null, request.password)
        assertEquals(WifiCommandParser.DEFAULT_CONNECT_TIMEOUT_SECONDS, request.timeoutSeconds)
    }

    @Test
    fun connectRejectsBadArgumentsWithoutEchoingPassword() {
        val backend = FakeBackend()
        val missingSsid = dispatch(backend, "wifi connect")
        assertEquals(CommandReply.BAD_ARGS, missingSsid.code)
        assertTrue(missingSsid.resultData().contains("usage") || missingSsid.resultData().contains("用法"))

        val shortPassword = dispatch(backend, "wifi connect ap --password short")
        assertEquals(CommandReply.BAD_ARGS, shortPassword.code)
        assertFalse(shortPassword.resultData().contains("short"))

        val badTimeout = dispatch(backend, "wifi connect ap --timeout 0")
        assertEquals(CommandReply.BAD_ARGS, badTimeout.code)

        val extra = dispatch(backend, "wifi connect two words --password secret123")
        assertEquals(CommandReply.BAD_ARGS, extra.code)
        assertFalse(extra.resultData().contains("secret123"))

        val tooLongSsid = dispatch(backend, "wifi connect ${"x".repeat(33)}")
        assertEquals(CommandReply.BAD_ARGS, tooLongSsid.code)
        assertTrue(backend.connectRequests.isEmpty())
    }

    @Test
    fun connectFailureMapsReasonToNonZeroReplyAndRedactsPassword() {
        val backend = FakeBackend()
        backend.connectOutcome = { request ->
            WifiConnectOutcome.Failed(
                WifiFailureReason.TIMEOUT,
                "用户处理超时 password=${request.password}"
            )
        }
        val reply = dispatch(backend, "wifi connect robot-ap --password secret123 --timeout 30")
        assertEquals(CommandReply.FAILED, reply.code)
        val data = reply.resultData()
        assertTrue(data.startsWith("err code=6 "))
        assertTrue(data.contains("reason=timeout"))
        assertTrue(data.contains("ssid=\"robot-ap\""))
        assertTrue(data.contains("timeout=30s"))
        assertTrue(data.contains("***"))
        assertFalse(data.contains("secret123"))
    }

    @Test
    fun everyFailureReasonMapsToStableReasonCode() {
        val backend = FakeBackend()
        for (reason in WifiFailureReason.entries) {
            backend.connectOutcome = { WifiConnectOutcome.Failed(reason) }
            val reply = dispatch(backend, "wifi connect ap")
            if (reason == WifiFailureReason.SCAN_FAILED || reason == WifiFailureReason.SCAN_TIMEOUT) {
                // 这些只用于 scan；仍由通用失败映射返回非 0。
            }
            assertEquals(CommandReply.FAILED, reply.code)
            assertTrue(reply.resultData().contains("reason=${reason.code}"))
            assertFalse(reply.resultData().contains("password="))
        }
    }

    @Test
    fun statusFormatsCurrentSsidAndConnectionState() {
        val backend = FakeBackend()
        val reply = dispatch(backend, "wifi status")
        assertEquals(CommandReply.OK, reply.code)
        val data = reply.resultData()
        assertTrue(data.contains("wifi=on"))
        assertTrue(data.contains("connected=1"))
        assertTrue(data.contains("state=connected"))
        assertTrue(data.contains("ssid=\"robot-ap\""))
        assertTrue(data.contains("permission=ok"))
    }

    @Test
    fun statusKeepsWorkingWithPermissionMissing() {
        val backend = FakeBackend()
        backend.statusSnapshot = {
            WifiStatusSnapshot(
                wifiEnabled = true,
                permissionGranted = false,
                requestSsid = "robot-ap",
                requestState = "connected"
            )
        }
        val reply = dispatch(backend, "wifi status")
        assertEquals(CommandReply.OK, reply.code)
        val data = reply.resultData()
        assertTrue(data.contains("permission=missing"))
        assertTrue(data.contains("connected=1"))
        assertTrue(data.contains("ssid=\"robot-ap\""))
        assertTrue(data.contains("request_state=connected"))
    }

    @Test
    fun scanParsesTimeoutAndPrintsSortedNetworks() {
        val backend = FakeBackend()
        var seenTimeout = -1
        backend.scanOutcome = { timeout ->
            seenTimeout = timeout
            WifiScanOutcome.Scanned(
                listOf(
                    WifiNetworkInfo("strong", "aa:bb", -40, 4, "WPA2", 2437),
                    WifiNetworkInfo("weak ap", "cc:dd", -80, 1, "OPEN", 5180)
                ),
                fresh = true
            )
        }
        val reply = dispatch(backend, "wifi scan --timeout 7")
        assertEquals(CommandReply.OK, reply.code)
        assertEquals(7, seenTimeout)
        val lines = reply.body.lines()
        assertTrue(lines.first().contains("count=2"))
        assertTrue(lines.first().contains("fresh=1"))
        assertTrue(lines.first().contains("timeout=7s"))
        assertTrue(lines[1].contains("ssid=\"strong\""))
        assertTrue(lines[1].contains("rssi=-40"))
        assertTrue(lines[1].contains("security=\"WPA2\""))
        assertTrue(lines[2].contains("ssid=\"weak ap\""))
        assertTrue(lines[2].contains("security=\"OPEN\""))
    }

    @Test
    fun scanDefaultTimeoutAndFailureMapping() {
        val backend = FakeBackend()
        var seenTimeout = -1
        backend.scanOutcome = { timeout ->
            seenTimeout = timeout
            WifiScanOutcome.Failed(WifiFailureReason.SCAN_TIMEOUT)
        }
        val reply = dispatch(backend, "wifi scan")
        assertEquals(WifiCommandParser.DEFAULT_SCAN_TIMEOUT_SECONDS, seenTimeout)
        assertEquals(CommandReply.FAILED, reply.code)
        assertTrue(reply.resultData().contains("reason=scan_timeout"))
        assertTrue(reply.resultData().contains("timeout=10s"))

        val tooLarge = dispatch(backend, "wifi scan --timeout 999")
        assertEquals(CommandReply.BAD_ARGS, tooLarge.code)
        val extra = dispatch(backend, "wifi scan extra")
        assertEquals(CommandReply.BAD_ARGS, extra.code)
    }

    @Test
    fun disconnectReleasedVsUnsupported() {
        val backend = FakeBackend()
        val unsupported = dispatch(backend, "wifi disconnect")
        assertEquals(CommandReply.FAILED, unsupported.code)
        assertTrue(unsupported.resultData().contains("reason=disconnect_unsupported"))

        backend.disconnectOutcome = {
            WifiDisconnectOutcome.Released("robot-ap", wasConnected = true)
        }
        val released = dispatch(backend, "wifi disconnect")
        assertEquals(CommandReply.OK, released.code)
        val data = released.resultData()
        assertTrue(data.contains("disconnected=1"))
        assertTrue(data.contains("released_app_request=1"))
        assertTrue(data.contains("ssid=\"robot-ap\""))
    }

    @Test
    fun routerRedactsPasswordFromHelpAndErrors() {
        val backend = FakeBackend()
        val router = router(backend)
        val help = router.help(listOf("wifi"))
        assertTrue(help.body.contains("wifi connect <ssid> [--password <password>] [--timeout <seconds>]"))
        assertTrue(help.body.contains("wifi scan [--timeout <s>]"))
        assertTrue(help.body.contains("wifi status"))
        assertTrue(help.body.contains("wifi disconnect"))

        val unknown = router.dispatch(Argv.split("wifi nope --password secret123"))
        assertEquals(CommandReply.UNKNOWN_CMD, unknown.code)
        assertFalse(unknown.resultData().contains("secret123"))
        assertTrue(unknown.resultData().contains("--password ***"))

        val extra = router.dispatch(Argv.split("wifi status --password secret123"))
        assertEquals(CommandReply.BAD_ARGS, extra.code)
        assertFalse(extra.resultData().contains("secret123"))
    }
}
