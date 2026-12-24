// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.command

import com.gamepad.controller.data.network.WifiNetworkInfo
import com.gamepad.controller.domain.model.DeviceDiscoveryReducer
import com.gamepad.controller.domain.model.DiscoveredAp
import com.gamepad.controller.domain.model.DiscoveryEffect
import com.gamepad.controller.domain.model.DiscoveryEvent
import com.gamepad.controller.domain.model.DiscoveryScanPhase
import com.gamepad.controller.domain.model.DiscoveryScreen
import com.gamepad.controller.domain.model.DiscoveryUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiscoveryCommandHandlerTest {

    private class FakeBackend(
        var state: DiscoveryUiState? = DiscoveryUiState()
    ) : DiscoveryCommandBackend {
        val calls = mutableListOf<String>()
        var lastPassword: String? = null
        var lastRemember: Boolean? = null
        var failure: Throwable? = null

        override fun state(): DiscoveryUiState? = state

        override fun scan(): CommandReply {
            failure?.let { throw it }
            calls += "scan"
            return CommandReply.ok("scanning; poll: discover status")
        }

        override fun select(ssid: String): CommandReply {
            failure?.let { throw it }
            calls += "select:$ssid"
            return CommandReply.ok("expanded=\"$ssid\"")
        }

        override fun connect(ssid: String, password: String?, remember: Boolean?): CommandReply {
            failure?.let { throw it }
            calls += "connect:$ssid"
            lastPassword = password
            lastRemember = remember
            return CommandReply.ok("connecting")
        }

        override fun password(password: String, remember: Boolean?): CommandReply {
            failure?.let { throw it }
            calls += "password"
            lastPassword = password
            lastRemember = remember
            return CommandReply.ok("connecting")
        }

        override fun cancelPassword(): CommandReply {
            failure?.let { throw it }
            calls += "cancel"
            return CommandReply.ok("screen=list")
        }
    }

    private fun router(backend: DiscoveryCommandBackend): CommandRouter =
        CommandRouter("entry", DiscoveryCommandHandler(backend).specs())

    private fun dispatch(backend: DiscoveryCommandBackend, line: String): CommandReply =
        router(backend).dispatch(Argv.split(line))

    @Test
    fun helpListsDiscoverCommandsAndKeepsExistingNamespace() {
        val help = router(FakeBackend()).help(listOf("discover"))
        assertEquals(CommandReply.OK, help.code)
        for (usage in listOf(
            "discover scan",
            "discover status",
            "discover select <ssid>",
            "discover connect <ssid>",
            "discover password --password <password>",
            "discover cancel"
        )) {
            assertTrue("missing usage: $usage\n${help.body}", help.body.contains(usage))
        }
    }

    @Test
    fun scanStatusSelectConnectPasswordCancelDelegateToSharedBackend() {
        val backend = FakeBackend()
        assertEquals(CommandReply.OK, dispatch(backend, "discover scan").code)
        assertEquals(CommandReply.OK, dispatch(backend, "discover select \"robot ap\"").code)
        assertEquals(
            CommandReply.OK,
            dispatch(backend, "discover connect \"robot ap\" --password secret123 --remember 0").code
        )
        assertEquals(CommandReply.OK, dispatch(backend, "discover password --password otherpass --remember 1").code)
        assertEquals(CommandReply.OK, dispatch(backend, "discover cancel").code)
        assertEquals(
            listOf("scan", "select:robot ap", "connect:robot ap", "password", "cancel"),
            backend.calls
        )
        assertEquals("otherpass", backend.lastPassword)
        assertEquals(true, backend.lastRemember)
    }

    @Test
    fun connectWithoutPasswordLeavesSavedPasswordBranchToSharedBackend() {
        val backend = FakeBackend()
        val reply = dispatch(backend, "discover connect \"robot ap\"")
        assertEquals(CommandReply.OK, reply.code)
        assertEquals(listOf("connect:robot ap"), backend.calls)
        assertEquals(null, backend.lastPassword)
        assertEquals(null, backend.lastRemember)
    }

    @Test
    fun statusReportsCandidatesHonestlyWithoutRobotClaimsOrPassword() {
        val state = DiscoveryUiState(
            screen = DiscoveryScreen.LIST,
            scanPhase = DiscoveryScanPhase.DONE,
            devices = listOf(
                DiscoveredAp("home-ap", -40, 4, "WPA2", remembered = true),
                DiscoveredAp("weak-ap", -82, 1, "OPEN", remembered = false)
            ),
            expandedSsid = "home-ap",
            password = "secret123"
        )
        val reply = dispatch(FakeBackend(state), "discover status")
        assertEquals(CommandReply.OK, reply.code)
        val data = reply.resultData()
        assertTrue(data.contains("screen=list"))
        assertTrue(data.contains("scan=done"))
        assertTrue(data.contains("candidates=2"))
        assertTrue(data.contains("candidate_kind=wifi_hotspot"))
        assertTrue(data.contains("candidate ssid=\"home-ap\""))
        assertTrue(data.contains("remembered=1"))
        assertTrue(data.contains("links=ap"))
        assertFalse(data.contains("verified"))
        assertFalse(data.contains("secret123"))
    }

    @Test
    fun statusReportsVirtualCandidatesWithStableKeyAndKind() {
        val state = DiscoveryUiState(
            screen = DiscoveryScreen.LIST,
            scanPhase = DiscoveryScanPhase.ERROR,
            scanMessage = "等待 Wi-Fi 扫描超时，请稍后重试",
            devices = listOf(
                DiscoveredAp("虚拟 · 客厅", 0, 0, "", virtualId = "1"),
                DiscoveredAp("home-ap", -40, 4, "WPA2", remembered = true)
            ),
            expandedSsid = "virtual://1"
        )
        val reply = dispatch(FakeBackend(state), "discover status")
        assertEquals(CommandReply.OK, reply.code)
        val data = reply.resultData()
        assertTrue(data.contains("scan=error"))
        assertTrue(data.contains("candidates=2"))
        assertTrue(data.contains("candidate_kind=mixed"))
        assertTrue(data.contains("virtual_candidates=1"))
        assertTrue(data.contains("expanded=\"虚拟 · 客厅\""))
        assertTrue(data.contains("candidate ssid=\"虚拟 · 客厅\" kind=virtual virtual_id=\"1\" key=\"virtual://1\""))
        assertTrue(data.contains("links=virtual"))
        assertTrue(data.contains("candidate ssid=\"home-ap\" kind=wifi_hotspot"))
    }

    @Test
    fun virtualDisplayNameLongerThanWifiSsidLimitIsAcceptedForSelectAndConnect() {
        val backend = FakeBackend()
        val name = "虚拟 · 一二三四五六七八九十甲乙丙丁戊己庚辛壬癸"
        assertTrue(name.toByteArray(Charsets.UTF_8).size > 32)
        assertEquals(CommandReply.OK, dispatch(backend, "discover select \"$name\"").code)
        assertEquals(CommandReply.OK, dispatch(backend, "discover connect \"virtual://1\"").code)
        assertEquals(listOf("select:$name", "connect:virtual://1"), backend.calls)
    }

    @Test
    fun statusInApPasswordStepNeverOutputsEnteredPassword() {
        val state = DiscoveryUiState(
            screen = DiscoveryScreen.AP_PASSWORD,
            scanPhase = DiscoveryScanPhase.DONE,
            passwordTargetSsid = "home-ap",
            password = "secret123",
            passwordVisible = true,
            rememberPassword = false,
            passwordError = "密码错误，请重新输入",
            passwordFocusRequest = 2
        )
        val reply = dispatch(FakeBackend(state), "discover status")
        val data = reply.resultData()
        assertTrue(data.contains("screen=ap_password"))
        assertTrue(data.contains("target=\"home-ap\""))
        assertTrue(data.contains("password_visible=1"))
        assertTrue(data.contains("remember=0"))
        assertTrue(data.contains("password_focus=2"))
        assertTrue(data.contains("password_error=\"密码错误，请重新输入\""))
        assertFalse(data.contains("secret123"))
    }

    @Test
    fun statusWithoutRunningSessionIsNotReady() {
        val reply = dispatch(FakeBackend(state = null), "discover status")
        assertEquals(CommandReply.NOT_READY, reply.code)
        assertTrue(reply.resultData().contains("App 未在运行"))
    }

    @Test
    fun badArgsNeverEchoPassword() {
        val backend = FakeBackend()
        val router = router(backend)

        val missingSsid = router.dispatch(Argv.split("discover connect --password secret123"))
        assertEquals(CommandReply.BAD_ARGS, missingSsid.code)
        assertFalse(missingSsid.resultData().contains("secret123"))

        val shortPassword = router.dispatch(Argv.split("discover connect ap --password short"))
        assertEquals(CommandReply.BAD_ARGS, shortPassword.code)
        assertFalse(shortPassword.resultData().contains("short"))

        val missingPasswordFlag = router.dispatch(Argv.split("discover password"))
        assertEquals(CommandReply.BAD_ARGS, missingPasswordFlag.code)

        val badRemember = router.dispatch(
            Argv.split("discover password --password secret123 --remember maybe")
        )
        assertEquals(CommandReply.BAD_ARGS, badRemember.code)
        assertFalse(badRemember.resultData().contains("secret123"))

        val extra = router.dispatch(Argv.split("discover status --password secret123"))
        assertEquals(CommandReply.BAD_ARGS, extra.code)
        assertFalse(extra.resultData().contains("secret123"))
        assertTrue(backend.calls.isEmpty())
    }

    @Test
    fun routerRedactsPasswordFromBackendErrorsAndUnknownCommands() {
        val backend = FakeBackend()
        backend.failure = CommandBadArgs("connect failed password=secret123")
        val router = router(backend)

        val failed = router.dispatch(Argv.split("discover connect ap --password secret123"))
        assertEquals(CommandReply.BAD_ARGS, failed.code)
        assertFalse(failed.resultData().contains("secret123"))
        assertTrue(failed.resultData().contains("***"))

        val unknown = router.dispatch(Argv.split("discover nope --password secret123"))
        assertEquals(CommandReply.UNKNOWN_CMD, unknown.code)
        assertFalse(unknown.resultData().contains("secret123"))
        assertTrue(unknown.resultData().contains("--password ***"))
    }

    /** 命令后端只转发状态变更；用真实 reducer 模拟 ViewModel 侧共享实现。 */
    private class ReducerBackend : DiscoveryCommandBackend {
        var current = DiscoveryUiState()
        var submitted: List<DiscoveryEffect> = emptyList()

        override fun state(): DiscoveryUiState = current

        override fun scan(): CommandReply {
            current = DeviceDiscoveryReducer.reduce(current, DiscoveryEvent.StartScan).state
            val network = WifiNetworkInfo("home-ap", "aa:bb", -45, 4, "WPA2", 2437)
            current = DeviceDiscoveryReducer.reduce(
                current,
                DiscoveryEvent.ScanFinished(listOf(network))
            ).state
            return CommandReply.ok("scanning; poll: discover status")
        }

        override fun select(ssid: String): CommandReply {
            current = DeviceDiscoveryReducer.reduce(current, DiscoveryEvent.CardClick(ssid)).state
            return CommandReply.ok("expanded=\"${current.expandedSsid.orEmpty()}\"")
        }

        override fun connect(ssid: String, password: String?, remember: Boolean?): CommandReply {
            current = DeviceDiscoveryReducer.reduce(
                current,
                DiscoveryEvent.ConnectClick(ssid, savedPassword = null, robotConnected = false)
            ).state
            if (password == null) {
                return CommandReply.ok("screen=ap_password target=\"$ssid\"")
            }
            return submitPassword(password, remember)
        }

        override fun password(password: String, remember: Boolean?): CommandReply =
            submitPassword(password, remember)

        private fun submitPassword(password: String, remember: Boolean?): CommandReply {
            current = DeviceDiscoveryReducer.reduce(
                current,
                DiscoveryEvent.PasswordChanged(password)
            ).state
            if (remember != null) {
                current = DeviceDiscoveryReducer.reduce(
                    current,
                    DiscoveryEvent.RememberPasswordChanged(remember)
                ).state
            }
            val transition = DeviceDiscoveryReducer.reduce(
                current,
                DiscoveryEvent.SubmitPassword
            )
            current = transition.state
            submitted = transition.effects
            return CommandReply.ok("connecting; poll: discover status")
        }

        override fun cancelPassword(): CommandReply {
            current = DeviceDiscoveryReducer.reduce(current, DiscoveryEvent.CancelPassword).state
            return CommandReply.ok("screen=list")
        }
    }

    @Test
    fun broadcastFlowDrivesTheSameDiscoveryReducerAsUiWithoutLeakingPassword() {
        val backend = ReducerBackend()
        val router = router(backend)

        assertEquals(CommandReply.OK, router.dispatch(Argv.split("discover scan")).code)
        val scanState = backend.state()
        assertEquals(DiscoveryScanPhase.DONE, scanState.scanPhase)
        assertEquals(listOf("home-ap"), scanState.devices.map { it.ssid })

        assertEquals(CommandReply.OK, router.dispatch(Argv.split("discover connect home-ap")).code)
        val passwordState = backend.state()
        assertEquals(DiscoveryScreen.AP_PASSWORD, passwordState.screen)
        assertEquals("home-ap", passwordState.passwordTargetSsid)
        assertTrue(
            dispatch(backend, "discover status").body.contains("screen=ap_password")
        )

        val submit = router.dispatch(
            Argv.split("discover password --password rp123456 --remember 0")
        )
        assertEquals(CommandReply.OK, submit.code)
        assertFalse(submit.resultData().contains("rp123456"))
        val connecting = backend.state()
        assertTrue(connecting.passwordConnecting)
        assertFalse(connecting.rememberPassword)
        assertFalse(dispatch(backend, "discover status").resultData().contains("rp123456"))
        val launch = backend.submitted.single() as DiscoveryEffect.LaunchApConnect
        assertEquals("rp123456", launch.password)
        assertFalse(launch.remember)

        assertEquals(CommandReply.OK, router.dispatch(Argv.split("discover cancel")).code)
        // 连接中取消会被 reducer 拒绝（与界面一致）。
        assertEquals(DiscoveryScreen.AP_PASSWORD, backend.state().screen)
    }

}
