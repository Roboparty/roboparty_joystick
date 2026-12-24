// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

import com.gamepad.controller.data.network.WifiConnectOutcome
import com.gamepad.controller.data.network.WifiFailureReason
import com.gamepad.controller.data.network.WifiNetworkInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceDiscoveryModelTest {

    private fun network(ssid: String, rssi: Int, security: String = "WPA2") =
        WifiNetworkInfo(
            ssid = ssid,
            bssid = "aa:bb:cc:dd:ee:ff",
            rssi = rssi,
            level = if (rssi >= -55) 4 else if (rssi >= -70) 2 else 1,
            security = security,
            frequency = 2437
        )

    private fun reduce(
        state: DiscoveryUiState,
        event: DiscoveryEvent
    ): DiscoveryTransition = DeviceDiscoveryReducer.reduce(state, event)

    private fun scanned(
        savedSsids: Set<String> = emptySet(),
        networks: List<WifiNetworkInfo> = listOf(
            network("robo-test-222", -42),
            network("office-wifi", -75)
        )
    ): DiscoveryUiState =
        reduce(
            DiscoveryUiState(),
            DiscoveryEvent.ScanFinished(networks, savedSsids)
        ).state

    @Test
    fun scanStateCoversScanningDoneEmptyAndError() {
        val scanning = reduce(DiscoveryUiState(), DiscoveryEvent.StartScan)
        assertEquals(DiscoveryScanPhase.SCANNING, scanning.state.scanPhase)
        assertTrue(scanning.state.scanning)

        val done = reduce(scanning.state, DiscoveryEvent.ScanFinished(listOf(network("r", -50))))
        assertEquals(DiscoveryScanPhase.DONE, done.state.scanPhase)
        assertEquals(listOf("r"), done.state.devices.map { it.ssid })
        assertEquals("r", done.state.expandedSsid)

        val empty = reduce(DiscoveryUiState(), DiscoveryEvent.ScanFinished(emptyList()))
        assertEquals(DiscoveryScanPhase.EMPTY, empty.state.scanPhase)
        assertTrue(empty.state.devices.isEmpty())
        assertNull(empty.state.expandedSsid)

        val failed = reduce(
            DiscoveryUiState(),
            DiscoveryEvent.ScanFailed(WifiFailureReason.LOCATION_DISABLED)
        )
        assertEquals(DiscoveryScanPhase.ERROR, failed.state.scanPhase)
        assertTrue(failed.state.scanMessage!!.contains("定位"))
        assertTrue(failed.state.devices.isEmpty())
    }

    @Test
    fun scanResultsAreSortedBySignalAndOnlyRealWifiWithApCapability() {
        val state = scanned(
            savedSsids = setOf("robo-test-222"),
            networks = listOf(
                network("", -20),
                network("office-wifi", -75),
                network("robo-test-222", -42)
            )
        )
        assertEquals(listOf("robo-test-222", "office-wifi"), state.devices.map { it.ssid })
        val robot = state.devices.first()
        assertTrue(robot.remembered)
        assertFalse(state.devices.last().remembered)
        assertEquals("强", robot.signalLabel)
        assertEquals(3, robot.signalBars)
        assertEquals("弱", state.devices.last().signalLabel)
        assertEquals(1, state.devices.last().signalBars)
        // 蓝牙未实现：能力清单只有 AP，UI 据此不渲染蓝牙入口。
        assertEquals(setOf(DiscoveryLink.AP), robot.supportedLinks)
    }


    @Test
    fun discoveryCopyTreatsScannedSsidsAsNearbyRobotsForNow() {
        assertEquals("附近的机器人", DiscoveryCopy.TITLE)
        assertEquals("发现 3 台机器人", DiscoveryCopy.scanStatus(DiscoveryScanPhase.DONE, 3))
        assertEquals("未发现机器人", DiscoveryCopy.scanStatus(DiscoveryScanPhase.EMPTY, 0))
        assertTrue(DiscoveryCopy.scanStatus(DiscoveryScanPhase.SCANNING, 0).contains("扫描附近机器人"))
        assertEquals("信号强 · 可连接", DiscoveryCopy.deviceMeta("强"))
        assertTrue(DiscoveryCopy.deviceMeta("中").contains("可连接"))
        assertEquals("目标机器人", DiscoveryCopy.TARGET_HOTSPOT_LABEL)
        assertEquals("输入机器人的 Wi-Fi 密码", DiscoveryCopy.AP_SUBTITLE)
        assertEquals("暂未发现附近的机器人", DiscoveryCopy.EMPTY_TITLE)
        assertTrue(DiscoveryCopy.EMPTY_DESCRIPTION.contains("下方「重新搜索」"))
        assertTrue(DiscoveryCopy.SCANNING_DESCRIPTION.contains("机器人"))
        assertTrue(DiscoveryCopy.ERROR_TITLE.contains("附近机器人"))

        // 扫描结果只保留真实 Wi-Fi 字段与记住密码标记，不含伪造的机器人名称/验证状态。
        val state = scanned(networks = listOf(network("home-ap", -45)))
        val candidate = state.devices.single()
        assertEquals("home-ap", candidate.ssid)
        assertEquals(setOf(DiscoveryLink.AP), candidate.supportedLinks)
        assertFalse(candidate.remembered)
    }

    @Test
    fun unsupportedWifiShowsErrorInsteadOfFakeDevices() {
        val state = reduce(
            DiscoveryUiState(apSupported = false),
            DiscoveryEvent.StartScan
        ).state
        assertEquals(DiscoveryScanPhase.ERROR, state.scanPhase)
        assertEquals(DiscoveryCopy.WIFI_UNSUPPORTED, state.scanMessage)
        assertTrue(state.devices.isEmpty())
        val connect = reduce(
            state.copy(devices = listOf(DiscoveredAp("ap", -40, 4, "WPA2"))),
            DiscoveryEvent.ConnectClick("ap", null, false)
        )
        assertTrue(connect.effects.isEmpty())
    }

    @Test
    fun cardExpandsCollapsesAndCollapseClearsNothingElse() {
        val base = scanned().copy(expandedSsid = "robo-test-222")
        val clickedOther = reduce(base, DiscoveryEvent.CardClick("office-wifi")).state
        assertEquals("office-wifi", clickedOther.expandedSsid)
        assertEquals(DiscoveryLink.AP, clickedOther.selectedLink)

        val collapsed = reduce(clickedOther, DiscoveryEvent.CardClick("office-wifi")).state
        assertNull(collapsed.expandedSsid)

        val same = reduce(base, DiscoveryEvent.CardClick("robo-test-222")).state
        assertNull(same.expandedSsid)
    }

    @Test
    fun connectWithoutSavedPasswordOpensApPasswordPage() {
        val state = scanned().copy(expandedSsid = "robo-test-222")
        val next = reduce(
            state,
            DiscoveryEvent.ConnectClick("robo-test-222", savedPassword = null, robotConnected = false)
        )
        assertTrue(next.effects.isEmpty())
        assertEquals(DiscoveryScreen.AP_PASSWORD, next.state.screen)
        assertEquals("robo-test-222", next.state.passwordTargetSsid)
        assertEquals("", next.state.password)
        assertFalse(next.state.passwordVisible)
        assertTrue(next.state.rememberPassword)
        assertNull(next.state.passwordError)
    }

    @Test
    fun connectWithSavedPasswordSkipsPasswordPageAndLaunchesRealConnect() {
        val state = scanned(savedSsids = setOf("robo-test-222"))
        val next = reduce(
            state,
            DiscoveryEvent.ConnectClick("robo-test-222", savedPassword = "pw", robotConnected = false)
        )
        assertEquals(DiscoveryScreen.LIST, next.state.screen)
        assertEquals("robo-test-222", next.state.connectingSsid)
        val effect = next.effects.single() as DiscoveryEffect.LaunchApConnect
        assertEquals("robo-test-222", effect.ssid)
        assertEquals("pw", effect.password)
        assertTrue(effect.fromSavedPassword)
    }

    @Test
    fun connectIsBlockedWhileRobotAlreadyConnected() {
        val next = reduce(
            scanned(),
            DiscoveryEvent.ConnectClick("robo-test-222", savedPassword = "pw", robotConnected = true)
        )
        assertTrue(next.effects.isEmpty())
        assertEquals(DiscoveryCopy.CONNECTED_BLOCKED, next.state.connectError)
        assertEquals("robo-test-222", next.state.connectErrorSsid)
        assertNull(next.state.connectingSsid)
    }

    @Test
    fun cardConnectionSuccessProceedsAndResetsDiscoveryState() {
        val scanning = reduce(
            scanned(savedSsids = setOf("robo-test-222")),
            DiscoveryEvent.ConnectClick("robo-test-222", "pw", false)
        ).state
        val result = reduce(
            scanning,
            DiscoveryEvent.ApConnectResult(
                "robo-test-222",
                WifiConnectOutcome.Connected("robo-test-222")
            )
        )
        assertEquals(listOf(DiscoveryEffect.ProceedAfterLinkEstablished), result.effects)
        assertEquals(DiscoveryScreen.LIST, result.state.screen)
        assertNull(result.state.connectingSsid)
        assertTrue(result.state.devices.isEmpty())
    }

    @Test
    fun savedPasswordFailureForgetsCredentialAndShowsRetryableCardError() {
        val scanning = reduce(
            scanned(savedSsids = setOf("robo-test-222")),
            DiscoveryEvent.ConnectClick("robo-test-222", "old", false)
        ).state
        val failed = reduce(
            scanning,
            DiscoveryEvent.ApConnectResult(
                "robo-test-222",
                WifiConnectOutcome.Failed(WifiFailureReason.UNAVAILABLE)
            )
        )
        assertNull(failed.state.connectingSsid)
        assertEquals("robo-test-222", failed.state.connectErrorSsid)
        assertEquals(DiscoveryCopy.SAVED_PASSWORD_INVALID, failed.state.connectError)
        assertEquals(listOf(DiscoveryEffect.ForgetPassword("robo-test-222")), failed.effects)
        assertFalse(failed.state.devices.first { it.ssid == "robo-test-222" }.remembered)

        // 忘记后重试会回到 AP 密码页重新输入。
        val retry = reduce(
            failed.state,
            DiscoveryEvent.RetryConnect(savedPassword = null, robotConnected = false)
        )
        assertEquals(DiscoveryScreen.AP_PASSWORD, retry.state.screen)
        assertTrue(retry.effects.isEmpty())
    }

    @Test
    fun savedPasswordTimeoutDoesNotForgetCredential() {
        val scanning = reduce(
            scanned(savedSsids = setOf("robo-test-222")),
            DiscoveryEvent.ConnectClick("robo-test-222", "pw", false)
        ).state
        val failed = reduce(
            scanning,
            DiscoveryEvent.ApConnectResult(
                "robo-test-222",
                WifiConnectOutcome.Failed(WifiFailureReason.TIMEOUT)
            )
        )
        assertTrue(failed.effects.isEmpty())
        assertTrue(failed.state.connectError!!.contains("超时"))
        assertTrue(failed.state.devices.first { it.ssid == "robo-test-222" }.remembered)
    }

    @Test
    fun apPasswordPageVisibilityRememberAndCancelRules() {
        var state = reduce(
            scanned(),
            DiscoveryEvent.ConnectClick("robo-test-222", null, false)
        ).state
        state = reduce(state, DiscoveryEvent.TogglePasswordVisibility).state
        assertTrue(state.passwordVisible)
        state = reduce(state, DiscoveryEvent.TogglePasswordVisibility).state
        assertFalse(state.passwordVisible)
        state = reduce(state, DiscoveryEvent.RememberPasswordChanged(false)).state
        assertFalse(state.rememberPassword)
        state = reduce(state, DiscoveryEvent.PasswordChanged("secret")).state
        assertEquals("secret", state.password)

        val cancelled = reduce(state, DiscoveryEvent.CancelPassword).state
        assertEquals(DiscoveryScreen.LIST, cancelled.screen)
        assertNull(cancelled.passwordTargetSsid)
        assertEquals("", cancelled.password)
        assertFalse(cancelled.passwordVisible)
        assertTrue(cancelled.rememberPassword)
        assertNull(cancelled.passwordError)
        assertEquals(0, cancelled.passwordFocusRequest)
        // 取消后仍保留列表与展开卡，不重新扫描。
        assertEquals(2, cancelled.devices.size)
        assertEquals("robo-test-222", cancelled.expandedSsid)
    }

    @Test
    fun emptyPasswordShowsErrorAndRequestsFocusSelect() {
        val state = reduce(
            scanned(),
            DiscoveryEvent.ConnectClick("robo-test-222", null, false)
        ).state
        val submit = reduce(state, DiscoveryEvent.SubmitPassword)
        assertEquals(DiscoveryCopy.PASSWORD_ERROR, submit.state.passwordError)
        assertEquals(1, submit.state.passwordFocusRequest)
        assertEquals(listOf(DiscoveryEffect.FocusPassword), submit.effects)
        assertFalse(submit.state.passwordConnecting)
    }

    @Test
    fun submitTrimsPasswordAndRememberTruePersistsAfterSuccess() {
        var state = reduce(
            scanned(),
            DiscoveryEvent.ConnectClick("robo-test-222", null, false)
        ).state
        state = reduce(state, DiscoveryEvent.PasswordChanged("  rp123456  ")).state
        val submit = reduce(state, DiscoveryEvent.SubmitPassword)
        assertTrue(submit.state.passwordConnecting)
        assertEquals("robo-test-222", submit.state.connectingSsid)
        val launch = submit.effects.single() as DiscoveryEffect.LaunchApConnect
        assertEquals("rp123456", launch.password)
        assertFalse(launch.fromSavedPassword)
        assertTrue(launch.remember)

        // 连接中禁止继续编辑/提交/取消。
        val locked = reduce(submit.state, DiscoveryEvent.PasswordChanged("x"))
        assertEquals("  rp123456  ", locked.state.password)
        assertTrue(reduce(submit.state, DiscoveryEvent.CancelPassword).state.screen == DiscoveryScreen.AP_PASSWORD)

        val success = reduce(
            submit.state,
            DiscoveryEvent.ApConnectResult(
                "robo-test-222",
                WifiConnectOutcome.Connected("robo-test-222")
            )
        )
        assertEquals(
            listOf(
                DiscoveryEffect.PersistPassword("robo-test-222", "rp123456"),
                DiscoveryEffect.ProceedAfterLinkEstablished
            ),
            success.effects
        )
        assertEquals(DiscoveryScreen.LIST, success.state.screen)
    }

    @Test
    fun submitWithRememberFalseForgetsSavedPasswordOnSuccess() {
        var state = reduce(
            scanned(),
            DiscoveryEvent.ConnectClick("robo-test-222", null, false)
        ).state
        state = reduce(state, DiscoveryEvent.RememberPasswordChanged(false)).state
        state = reduce(state, DiscoveryEvent.TogglePasswordVisibility).state
        state = reduce(state, DiscoveryEvent.PasswordChanged("rp123456")).state
        val submit = reduce(state, DiscoveryEvent.SubmitPassword)
        val launch = submit.effects.single() as DiscoveryEffect.LaunchApConnect
        assertFalse(launch.remember)
        assertTrue(submit.state.passwordVisible)
        val success = reduce(
            submit.state,
            DiscoveryEvent.ApConnectResult(
                "robo-test-222",
                WifiConnectOutcome.Connected("robo-test-222")
            )
        )
        assertEquals(
            listOf(
                DiscoveryEffect.ForgetPassword("robo-test-222"),
                DiscoveryEffect.ProceedAfterLinkEstablished
            ),
            success.effects
        )
        assertFalse(success.state.passwordVisible)
    }

    @Test
    fun passwordFailureShowsInlineErrorAndRefocusesForCredentialAndTimeout() {
        val base = reduce(
            scanned(),
            DiscoveryEvent.ConnectClick("robo-test-222", null, false)
        ).state.let { reduce(it, DiscoveryEvent.PasswordChanged("bad")).state }
        val submit = reduce(base, DiscoveryEvent.SubmitPassword).state

        val wrong = reduce(
            submit,
            DiscoveryEvent.ApConnectResult(
                "robo-test-222",
                WifiConnectOutcome.Failed(WifiFailureReason.UNAVAILABLE)
            )
        )
        assertFalse(wrong.state.passwordConnecting)
        assertEquals(DiscoveryCopy.PASSWORD_ERROR, wrong.state.passwordError)
        assertEquals(1, wrong.state.passwordFocusRequest)
        assertEquals(listOf(DiscoveryEffect.FocusPassword), wrong.effects)

        val retrySubmit = reduce(wrong.state, DiscoveryEvent.SubmitPassword).state
        val timeout = reduce(
            retrySubmit,
            DiscoveryEvent.ApConnectResult(
                "robo-test-222",
                WifiConnectOutcome.Failed(WifiFailureReason.TIMEOUT)
            )
        ).state
        assertTrue(timeout.passwordError!!.contains("超时"))
        assertEquals(2, timeout.passwordFocusRequest)
        assertTrue(timeout.passwordConnecting.not())
    }

    @Test
    fun permissionFailureShowsMessageWithoutStealingFocus() {
        val submit = reduce(
            reduce(
                reduce(scanned(), DiscoveryEvent.ConnectClick("robo-test-222", null, false)).state,
                DiscoveryEvent.PasswordChanged("pw")
            ).state,
            DiscoveryEvent.SubmitPassword
        ).state
        val failed = reduce(
            submit,
            DiscoveryEvent.ApConnectResult(
                "robo-test-222",
                WifiConnectOutcome.Failed(WifiFailureReason.PERMISSION_DENIED)
            )
        )
        assertTrue(failed.effects.isEmpty())
        assertEquals(0, failed.state.passwordFocusRequest)
        assertTrue(failed.state.passwordError!!.contains("权限"))
    }

    @Test
    fun staleConnectResultIsIgnored() {
        val state = DiscoveryUiState()
        val result = reduce(
            state,
            DiscoveryEvent.ApConnectResult(
                "robo-test-222",
                WifiConnectOutcome.Connected("robo-test-222")
            )
        )
        assertEquals(state, result.state)
        assertTrue(result.effects.isEmpty())
    }

    @Test
    fun virtualCandidatesArePinnedAndSurviveRealScanStates() {
        val reset = reduce(
            DiscoveryUiState(),
            DiscoveryEvent.Reset(
                apSupported = true,
                virtualRobots = listOf(
                    VirtualRobotCandidate("1", "客厅"),
                    VirtualRobotCandidate("2", "实验室")
                )
            )
        ).state
        assertEquals(listOf("虚拟 · 客厅", "虚拟 · 实验室"), reset.devices.map { it.ssid })
        assertEquals(listOf("virtual://1", "virtual://2"), reset.devices.map { it.key })
        assertTrue(reset.devices.all { it.isVirtual })
        assertTrue(reset.devices.all { it.supportedLinks.isEmpty() })

        val done = reduce(
            reset,
            DiscoveryEvent.ScanFinished(listOf(network("office-wifi", -75)))
        ).state
        assertEquals(DiscoveryScanPhase.DONE, done.scanPhase)
        assertEquals(
            listOf("虚拟 · 客厅", "虚拟 · 实验室", "office-wifi"),
            done.devices.map { it.ssid }
        )
        // 虚拟项置顶且默认展开第一台虚拟机器人。
        assertEquals("virtual://1", done.expandedSsid)
        assertEquals("虚拟 · 客厅", done.selectedDevice?.ssid)

        val scanning = reduce(done, DiscoveryEvent.StartScan).state
        assertEquals(DiscoveryScanPhase.SCANNING, scanning.scanPhase)
        assertEquals(listOf("虚拟 · 客厅", "虚拟 · 实验室"), scanning.devices.map { it.ssid })
        assertEquals("virtual://1", scanning.expandedSsid)

        val failed = reduce(
            scanning,
            DiscoveryEvent.ScanFailed(WifiFailureReason.LOCATION_DISABLED)
        ).state
        assertEquals(DiscoveryScanPhase.ERROR, failed.scanPhase)
        assertEquals(listOf("虚拟 · 客厅", "虚拟 · 实验室"), failed.devices.map { it.ssid })
        assertEquals("virtual://1", failed.expandedSsid)

        val empty = reduce(scanning, DiscoveryEvent.ScanFinished(emptyList())).state
        assertEquals(DiscoveryScanPhase.EMPTY, empty.scanPhase)
        assertEquals(listOf("虚拟 · 客厅", "虚拟 · 实验室"), empty.devices.map { it.ssid })
        assertEquals("virtual://1", empty.expandedSsid)
        assertEquals("发现 2 台机器人", DiscoveryCopy.scanStatus(empty.scanPhase, empty.devices.size))
    }

    @Test
    fun virtualDeviceSkipsPairingWhenPairedOtherwiseLaunchesPairingPage() {
        val base = reduce(
            DiscoveryUiState(),
            DiscoveryEvent.Reset(
                apSupported = true,
                virtualRobots = listOf(VirtualRobotCandidate("1", "客厅"))
            )
        ).state
        val clicked = reduce(base, DiscoveryEvent.CardClick("虚拟 · 客厅")).state
        assertEquals("virtual://1", clicked.expandedSsid)
        assertEquals("虚拟 · 客厅", clicked.selectedDevice?.ssid)
        assertFalse(clicked.selectedDevice!!.paired)

        val byKey = reduce(
            clicked,
            DiscoveryEvent.ConnectClick("virtual://1", savedPassword = "ignored", robotConnected = false)
        )
        assertEquals(DiscoveryScreen.LIST, byKey.state.screen)
        assertEquals(
            listOf(DiscoveryEffect.LaunchVirtualPairing("1", "虚拟 · 客厅")),
            byKey.effects
        )

        val byName = reduce(
            clicked,
            DiscoveryEvent.ConnectClick("虚拟 · 客厅", savedPassword = null, robotConnected = false)
        )
        assertEquals(
            listOf(DiscoveryEffect.LaunchVirtualPairing("1", "虚拟 · 客厅")),
            byName.effects
        )

        val blocked = reduce(
            clicked,
            DiscoveryEvent.ConnectClick("virtual://1", savedPassword = null, robotConnected = true)
        )
        assertTrue(blocked.effects.isEmpty())
        assertEquals(DiscoveryCopy.CONNECTED_BLOCKED, blocked.state.connectError)
        assertEquals("virtual://1", blocked.state.connectErrorSsid)
        assertNull(blocked.state.connectingSsid)

        val pairedBase = reduce(
            DiscoveryUiState(),
            DiscoveryEvent.Reset(
                apSupported = true,
                virtualRobots = listOf(VirtualRobotCandidate("1", "客厅", paired = true))
            )
        ).state
        val pairedDevice = pairedBase.devices.single()
        assertTrue(pairedDevice.paired)
        val pairedClick = reduce(pairedBase, DiscoveryEvent.CardClick("virtual://1")).state
        val connected = reduce(
            pairedClick,
            DiscoveryEvent.ConnectClick("virtual://1", savedPassword = null, robotConnected = false)
        )
        assertEquals(
            listOf(DiscoveryEffect.LaunchVirtualConnect("1", "虚拟 · 客厅")),
            connected.effects
        )
        val retried = reduce(
            pairedClick.copy(connectErrorSsid = "virtual://1", connectError = "error"),
            DiscoveryEvent.RetryConnect(savedPassword = null, robotConnected = false)
        )
        assertEquals(
            listOf(DiscoveryEffect.LaunchVirtualConnect("1", "虚拟 · 客厅")),
            retried.effects
        )

        val updated = reduce(
            pairedBase,
            DiscoveryEvent.VirtualCandidatesChanged(
                listOf(VirtualRobotCandidate("1", "客厅", paired = false))
            )
        ).state
        assertFalse(updated.devices.single().paired)
    }

    @Test
    fun virtualCandidatesUpdateKeepsValidExpansionAndClearsRemovedSelection() {
        val base = reduce(
            DiscoveryUiState(),
            DiscoveryEvent.Reset(
                apSupported = true,
                virtualRobots = listOf(
                    VirtualRobotCandidate("1", "客厅"),
                    VirtualRobotCandidate("2", "实验室")
                )
            )
        ).state.let { reduce(it, DiscoveryEvent.ScanFinished(listOf(network("office-wifi", -70)))).state }
        val renamed = reduce(
            base,
            DiscoveryEvent.VirtualCandidatesChanged(
                listOf(VirtualRobotCandidate("1", "会议室"), VirtualRobotCandidate("2", "实验室"))
            )
        ).state
        assertEquals("virtual://1", renamed.expandedSsid)
        assertEquals("虚拟 · 会议室", renamed.selectedDevice?.ssid)
        assertEquals(listOf("虚拟 · 会议室", "虚拟 · 实验室", "office-wifi"), renamed.devices.map { it.ssid })

        val removed = reduce(
            base,
            DiscoveryEvent.VirtualCandidatesChanged(listOf(VirtualRobotCandidate("2", "实验室")))
        ).state
        assertNull(removed.expandedSsid)
        assertEquals(listOf("虚拟 · 实验室", "office-wifi"), removed.devices.map { it.ssid })
    }
}
