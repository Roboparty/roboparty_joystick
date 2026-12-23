// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.command

import com.gamepad.controller.domain.model.RobotBodyState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SafetyCommandHandlerTest {

    private class FakeBackend(
        var snapshot: SafetyCommandSnapshot? = null
    ) : SafetyCommandBackend {
        var resetCalls = 0
        override fun snapshot(): SafetyCommandSnapshot? = snapshot
        override fun resetAcknowledgements(): CommandReply {
            resetCalls++
            return CommandReply.ok("reset-ok")
        }
    }

    private fun router(backend: SafetyCommandBackend): CommandRouter =
        CommandRouter("entry", SafetyCommandHandler(backend).specs())

    private fun dispatch(backend: SafetyCommandBackend, line: String): CommandReply =
        router(backend).dispatch(Argv.split(line))

    private fun snapshot(
        acknowledged: Boolean = false,
        visible: Boolean = false,
        checked: Int = 0,
        canConfirm: Boolean = false,
        state: RobotBodyState = RobotBodyState.DISABLED,
        connected: Boolean = true,
        busy: Boolean = false,
        protectFailed: Boolean = false
    ) = SafetyCommandSnapshot(
        robotId = "SN-1",
        robotName = "rdk-x5",
        acknowledged = acknowledged,
        modalVisible = visible,
        checkedCount = checked,
        canConfirm = canConfirm,
        focus = 0,
        connected = connected,
        bodyState = state,
        busy = busy,
        protectFailed = protectFailed
    )

    @Test
    fun helpListsSafetyCommands() {
        val help = router(FakeBackend()).help(listOf("safety"))
        assertEquals(CommandReply.OK, help.code)
        assertTrue(help.body.contains("safety status"))
        assertTrue(help.body.contains("safety reset"))
    }

    @Test
    fun statusFormatsMemoryModalAndCancelEligibility() {
        val reply = dispatch(
            FakeBackend(snapshot(acknowledged = true, visible = true, checked = 3, canConfirm = true)),
            "safety status"
        )
        assertEquals(CommandReply.OK, reply.code)
        val data = reply.resultData()
        assertTrue(data.contains("version=v2.3"))
        assertTrue(data.contains("robot_id=\"SN-1\""))
        assertTrue(data.contains("robot_name=\"rdk-x5\""))
        assertTrue(data.contains("acknowledged=1"))
        assertTrue(data.contains("modal_visible=1"))
        assertTrue(data.contains("checked=3"))
        assertTrue(data.contains("can_confirm=1"))
        assertTrue(data.contains("connected=1"))
        assertTrue(data.contains("body=disabled"))
        assertTrue(data.contains("cancel=allow_return_confirm"))
    }

    @Test
    fun statusReportsBlockedCancelReasonsFromRealState() {
        val notDisabled = dispatch(
            FakeBackend(snapshot(state = RobotBodyState.ENABLED)),
            "safety status"
        ).resultData()
        assertTrue(notDisabled.contains("cancel=block_not_disabled"))

        val disconnected = dispatch(
            FakeBackend(snapshot(connected = false)),
            "safety status"
        ).resultData()
        assertTrue(disconnected.contains("cancel=block_disconnected"))

        val busy = dispatch(
            FakeBackend(snapshot(busy = true)),
            "safety status"
        ).resultData()
        assertTrue(busy.contains("cancel=block_wait_confirm"))

        val protectFailed = dispatch(
            FakeBackend(snapshot(state = RobotBodyState.UNKNOWN, protectFailed = true)),
            "safety status"
        ).resultData()
        assertTrue(protectFailed.contains("cancel=block_protect_failed"))
    }

    @Test
    fun statusWithoutAppSessionIsNotReady() {
        val reply = dispatch(FakeBackend(snapshot = null), "safety status")
        assertEquals(CommandReply.NOT_READY, reply.code)
        assertTrue(reply.resultData().contains("App 未运行"))
    }

    @Test
    fun resetDelegatesAndExtraTokensAreRejected() {
        val backend = FakeBackend()
        assertEquals(CommandReply.OK, dispatch(backend, "safety reset").code)
        assertEquals(1, backend.resetCalls)
        assertEquals(CommandReply.BAD_ARGS, dispatch(backend, "safety reset extra").code)
        assertEquals(CommandReply.BAD_ARGS, dispatch(backend, "safety status extra").code)
        assertEquals(1, backend.resetCalls)
    }
}
