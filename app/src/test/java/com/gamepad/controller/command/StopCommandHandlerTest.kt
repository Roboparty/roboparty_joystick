// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) [cenliey]

package com.gamepad.controller.command

import com.gamepad.controller.domain.model.EndControlState
import com.gamepad.controller.domain.model.EndControlStep
import com.gamepad.controller.domain.model.LeaseState
import com.gamepad.controller.domain.model.ProtectionState
import com.gamepad.controller.domain.model.RobotBodyState
import com.gamepad.controller.domain.model.StopFeedbackState
import com.gamepad.controller.domain.model.StopStage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StopCommandHandlerTest {

    private class FakeBackend(
        private val snapshot: StopCommandSnapshot? = null,
        private val holdMsResult: MutableList<Long> = mutableListOf()
    ) : StopCommandBackend {
        override fun snapshot(): StopCommandSnapshot? = snapshot
        override fun requestStop(): CommandReply = CommandReply.ok("stop requested")
        override fun resync(): CommandReply = CommandReply.ok("resync requested")
        override fun clearStop(): CommandReply = CommandReply.ok("clear requested")
        override fun endControl(): CommandReply = CommandReply.ok("end started")
        override fun confirmHoist(): CommandReply = CommandReply.ok("hoist confirmed")
        override fun abHold(holdMs: Long): CommandReply {
            holdMsResult += holdMs
            return CommandReply.ok("ab injected hold_ms=$holdMs")
        }
    }

    private fun dispatch(backend: StopCommandBackend, line: String): CommandReply =
        CommandRouter("entry", StopCommandHandler(backend).specs()).dispatch(Argv.split(line))

    @Test
    fun statusFormatsStopProtectionEndControlAndReconnectFields() {
        val snapshot = StopCommandSnapshot(
            connected = true,
            leaseState = LeaseState.HELD,
            bodyState = RobotBodyState.INFERENCE,
            stop = StopFeedbackState(
                stage = StopStage.UNCONFIRMED,
                requestId = "stop-1",
                unreachable = false,
                stoppedLocked = false
            ),
            endControl = EndControlState(
                active = true,
                step = EndControlStep.STOPPING
            ),
            protectionState = ProtectionState.PROTECT_FAILED,
            protectFailed = true,
            stateUnknown = true,
            resyncPending = true,
            foreground = true,
            requiresRecenter = true,
            serverStopLatched = true
        )
        val reply = dispatch(FakeBackend(snapshot), "stop status")
        assertEquals(CommandReply.OK, reply.code)
        val data = reply.resultData()
        assertTrue(data.contains("stop_stage=unconfirmed"))
        assertTrue(data.contains("stop_mode=unconfirmed"))
        assertTrue(data.contains("server_stop_latched=1"))
        assertTrue(data.contains("protect_failed=1"))
        assertTrue(data.contains("protection=protect_failed"))
        assertTrue(data.contains("state_unknown=1"))
        assertTrue(data.contains("resync_pending=1"))
        assertTrue(data.contains("requires_recenter=1"))
        assertTrue(data.contains("end_step=stopping"))
        assertTrue(data.contains("end_active=1"))
    }

    @Test
    fun statusKeepsConfirmedStopWhenConnectionDropsLater() {
        val snapshot = StopCommandSnapshot(
            connected = false,
            leaseState = LeaseState.IDLE,
            bodyState = RobotBodyState.UNKNOWN,
            stop = StopFeedbackState(
                stage = StopStage.CONFIRMED,
                requestId = "stop-1",
                unreachable = true,
                stoppedLocked = true
            ),
            endControl = EndControlState(),
            protectionState = ProtectionState.NONE,
            protectFailed = false,
            stateUnknown = true,
            resyncPending = false,
            foreground = true,
            requiresRecenter = true,
            serverStopLatched = true
        )
        val reply = dispatch(FakeBackend(snapshot), "stop status")
        assertEquals(CommandReply.OK, reply.code)
        val data = reply.resultData()
        assertTrue(data.contains("stop_stage=confirmed"))
        assertTrue(data.contains("stop_mode=confirmed"))
        assertTrue(data.contains("stopped_locked=1"))
        assertTrue(data.contains("stop_unreachable=0"))
        assertTrue(data.contains("connection_interrupted=1"))
        assertTrue(!data.contains("stop_mode=unreachable"))
    }

    @Test
    fun abCommandParsesHoldMsAndDefaultsToLongEnoughForCombo() {
        val holds = mutableListOf<Long>()
        val reply = dispatch(FakeBackend(holdMsResult = holds), "stop ab --hold-ms 1200")
        assertEquals(CommandReply.OK, reply.code)
        assertEquals(listOf(1200L), holds)

        dispatch(FakeBackend(holdMsResult = holds), "stop ab")
        assertEquals(1100L, holds.last())

        assertEquals(
            CommandReply.BAD_ARGS,
            dispatch(FakeBackend(holdMsResult = holds), "stop ab --hold-ms 10").code
        )
    }

    @Test
    fun handlerExposesAllStopSubcommands() {
        val usage = StopCommandHandler(FakeBackend()).specs().map { it.usage }
        assertTrue(usage.any { it.startsWith("stop status") })
        assertTrue(usage.any { it.startsWith("stop request") })
        assertTrue(usage.any { it.startsWith("stop resync") })
        assertTrue(usage.any { it.startsWith("stop clear") })
        assertTrue(usage.any { it.startsWith("stop end") })
        assertTrue(usage.any { it.startsWith("stop end-confirm") })
        assertTrue(usage.any { it.startsWith("stop ab") })
    }
}
