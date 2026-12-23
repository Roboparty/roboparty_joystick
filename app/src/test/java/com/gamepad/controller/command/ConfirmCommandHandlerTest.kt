// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.command

import com.gamepad.controller.data.model.enums.ConnectionStatus
import com.gamepad.controller.domain.model.ConfirmFlowEvent
import com.gamepad.controller.domain.model.ConfirmFlowReducer
import com.gamepad.controller.domain.model.ConfirmFlowState
import com.gamepad.controller.domain.model.ConfirmGateFailure
import com.gamepad.controller.domain.model.ConfirmUiModelFactory
import com.gamepad.controller.domain.model.DeviceSummary
import com.gamepad.controller.domain.model.RobotBodyState
import com.gamepad.controller.domain.model.RobotBodyStatusUi
import com.gamepad.controller.domain.model.SpeedSyncState
import com.gamepad.controller.domain.model.ValidationGateKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfirmCommandHandlerTest {

    private class FakeBackend(
        var snapshot: ConfirmCommandSnapshot? = null
    ) : ConfirmCommandBackend {
        val calls = mutableListOf<String>()
        var lastMinProtocol: Int? = null
        var lastFeature: String? = null
        var lastSpeedFault: Boolean? = null
        var failure: Throwable? = null

        override fun snapshot(): ConfirmCommandSnapshot? = snapshot

        private fun record(name: String): CommandReply {
            failure?.let { throw it }
            calls += name
            return CommandReply.ok("$name-ok")
        }

        override fun startControl(): CommandReply = record("start")
        override fun retryValidation(): CommandReply = record("retry")
        override fun openCurrentDevice(): CommandReply = record("current")
        override fun endControlSession(): CommandReply = record("end")

        override fun checkConnectionGate(
            minProtocolVersion: Int?,
            additionalRequiredFeature: String?,
            speedFault: Boolean
        ): CommandReply {
            failure?.let { throw it }
            calls += "check"
            lastMinProtocol = minProtocolVersion
            lastFeature = additionalRequiredFeature
            lastSpeedFault = speedFault
            return CommandReply.ok("check-ok")
        }
    }

    private fun router(backend: ConfirmCommandBackend): CommandRouter =
        CommandRouter("entry", ConfirmCommandHandler(backend).specs())

    private fun dispatch(backend: ConfirmCommandBackend, line: String): CommandReply =
        router(backend).dispatch(Argv.split(line))

    private fun summary(
        name: String = "rdk-x5",
        model: String = "D-Robotics RDK X5 V1.0",
        id: String = "SW-1",
        firmware: String? = null
    ) = DeviceSummary(
        name = name,
        model = model,
        identifier = id,
        serial = "SN-1",
        softwareSn = "SW-1",
        machineId = "MACHINE-1",
        firmwareVersion = firmware,
        protocolVersion = 2,
        features = listOf("pair-pin-v2", "control-lock-v2", "stop-receipt-v2"),
        serverVersion = "1.7.6",
        hardwareReady = true,
        hardwareModules = emptyList(),
        hardwareProduct = emptyList(),
        spkiFingerprint = "0123456789abcdef0123456789abcdef",
        linkLabel = "WiFi 热点直连",
        bindingPresent = true,
        host = "192.168.50.1",
        port = 9000,
        appVersion = "2.3.0",
        currentStateLabel = "失能",
        batteryLabel = null
    )

    private fun snapshot(
        flow: ConfirmFlowState = ConfirmFlowReducer.reduce(
            ConfirmFlowState(),
            ConfirmFlowEvent.ValidationCompleted(
                connected = true,
                failure = null,
                speedSync = SpeedSyncState.Unavailable
            )
        ),
        device: DeviceSummary = summary(),
        connectionStatus: ConnectionStatus = ConnectionStatus.CONNECTED
    ): ConfirmCommandSnapshot {
        val body = RobotBodyStatusUi(RobotBodyState.DISABLED, "失能", "机器人已失能")
        return ConfirmCommandSnapshot(
            flow = flow,
            ui = ConfirmUiModelFactory.derive(flow, body),
            device = device,
            host = "192.168.50.1",
            port = 9000,
            connectionStatus = connectionStatus
        )
    }

    @Test
    fun helpListsConfirmCommands() {
        val help = router(FakeBackend()).help(listOf("confirm"))
        assertEquals(CommandReply.OK, help.code)
        for (usage in listOf(
            "confirm status",
            "confirm start",
            "confirm retry",
            "confirm current",
            "confirm end",
            "confirm check"
        )) {
            assertTrue("missing usage: $usage\n${help.body}", help.body.contains(usage))
        }
        assertTrue(help.body.contains("--min-protocol"))
    }

    @Test
    fun statusFormatsRealStateWithoutFakingFirmware() {
        val reply = dispatch(FakeBackend(snapshot()), "confirm status")
        assertEquals(CommandReply.OK, reply.code)
        val data = reply.resultData()
        assertTrue(data.contains("screen=confirm"))
        assertTrue(data.contains("mode=t03_confirm"))
        assertTrue(data.contains("connected=1"))
        assertTrue(data.contains("validated=1"))
        assertTrue(data.contains("failure=none"))
        assertTrue(data.contains("speed=unavailable"))
        assertTrue(data.contains("speed_mps=0.8"))
        assertTrue(data.contains("in_session=0"))
        assertTrue(data.contains("primary_enabled=1"))
        assertTrue(data.contains("retry_visible=0"))
        assertTrue(data.contains("stop_visible=0"))
        assertTrue(data.contains("name=\"rdk-x5\""))
        assertTrue(data.contains("firmware=\"未上报\""))
        assertTrue(data.contains("protocol=2"))
        assertTrue(data.contains("binding=1"))
    }

    @Test
    fun statusReportsValidationFailureAndRecoverableFlag() {
        val failure = ConfirmGateFailure(
            kind = ValidationGateKind.SPEED_SYNC,
            title = "速度设置同步失败",
            description = "无法确认速度",
            recoverable = true
        )
        val flow = ConfirmFlowReducer.reduce(
            ConfirmFlowState(),
            ConfirmFlowEvent.ValidationCompleted(
                connected = true,
                failure = failure,
                speedSync = SpeedSyncState.Failed("timeout")
            )
        )
        val reply = dispatch(FakeBackend(snapshot(flow = flow)), "confirm status")
        assertEquals(CommandReply.OK, reply.code)
        val data = reply.resultData()
        assertTrue(data.contains("mode=t03x_validation_error"))
        assertTrue(data.contains("failure=speed_sync"))
        assertTrue(data.contains("failure_recoverable=1"))
        assertTrue(data.contains("retry_visible=1"))
        assertTrue(data.contains("primary_enabled=0"))
    }

    @Test
    fun statusWithoutRunningSessionIsNotReady() {
        val reply = dispatch(FakeBackend(snapshot = null), "confirm status")
        assertEquals(CommandReply.NOT_READY, reply.code)
        assertTrue(reply.resultData().contains("App 未运行"))
    }

    @Test
    fun actionCommandsDelegateToSharedBackend() {
        val backend = FakeBackend()
        assertEquals(CommandReply.OK, dispatch(backend, "confirm start").code)
        assertEquals(CommandReply.OK, dispatch(backend, "confirm retry").code)
        assertEquals(CommandReply.OK, dispatch(backend, "confirm current").code)
        assertEquals(CommandReply.OK, dispatch(backend, "confirm end").code)
        assertEquals(listOf("start", "retry", "current", "end"), backend.calls)
    }

    @Test
    fun checkParsesControlledGateOverrides() {
        val backend = FakeBackend()
        assertEquals(
            CommandReply.OK,
            dispatch(backend, "confirm check --min-protocol 3 --require-feature speed-sync-v1 --speed-fault 1").code
        )
        assertEquals(3, backend.lastMinProtocol)
        assertEquals("speed-sync-v1", backend.lastFeature)
        assertEquals(true, backend.lastSpeedFault)

        assertEquals(CommandReply.OK, dispatch(backend, "confirm check").code)
        assertEquals(null, backend.lastMinProtocol)
        assertEquals(null, backend.lastFeature)
        assertEquals(false, backend.lastSpeedFault)

        assertEquals(CommandReply.OK, dispatch(backend, "confirm check --speed-fault 0").code)
        assertEquals(false, backend.lastSpeedFault)
    }

    @Test
    fun badCheckArgsAreRejectedWithoutCallingBackend() {
        val backend = FakeBackend()
        val r = router(backend)
        assertTrue(r.dispatch(Argv.split("confirm check --min-protocol x")).code == CommandReply.BAD_ARGS)
        assertTrue(r.dispatch(Argv.split("confirm check --min-protocol 0")).code == CommandReply.BAD_ARGS)
        assertTrue(r.dispatch(Argv.split("confirm check --require-feature \"bad feature!\"")).code == CommandReply.BAD_ARGS)
        assertTrue(r.dispatch(Argv.split("confirm check --speed-fault maybe")).code == CommandReply.BAD_ARGS)
        assertTrue(r.dispatch(Argv.split("confirm check extra")).code == CommandReply.BAD_ARGS)
        assertTrue(backend.calls.isEmpty())
    }

    @Test
    fun noArgConfirmCommandsRejectExtraTokens() {
        val backend = FakeBackend()
        val r = router(backend)
        assertEquals(CommandReply.BAD_ARGS, r.dispatch(Argv.split("confirm status extra")).code)
        assertEquals(CommandReply.BAD_ARGS, r.dispatch(Argv.split("confirm start extra")).code)
        assertTrue(backend.calls.isEmpty())
        assertFalse(backend.calls.contains("start"))
    }
}
