// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.proto

import com.gamepad.controller.domain.service.StopReceiptStage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import roboparty.v1.Auth.StopAck

class StopAckMappingTest {

    @Test
    fun mapsFourStopStagesFromStopAck() {
        val received = StopAckMapping.receipt(
            StopAck.newBuilder()
                .setStatus("received")
                .setRequestId("r1")
                .setReceived(true)
                .setReceivedAtMs(1234L)
                .setConfirmed(false)
                .build()
        )!!
        assertEquals(StopReceiptStage.RECEIVED, received.stage)
        assertEquals("r1", received.requestId)
        assertTrue(received.receivedAtMs == 1234L)
        assertTrue(!received.confirmed)

        val stopped = StopAckMapping.receipt(
            StopAck.newBuilder()
                .setStatus("stopped")
                .setRequestId("r1")
                .setReceived(true)
                .setConfirmed(true)
                .setSoftwareStopped(true)
                .setMotorState("unknown")
                .setEstopState("unknown")
                .setConfirmedAtMs(4321L)
                .build()
        )!!
        assertEquals(StopReceiptStage.STOPPED, stopped.stage)
        assertTrue(stopped.confirmed && stopped.softwareStopped)
        assertEquals("unknown", stopped.motorState)
        assertEquals("unknown", stopped.estopState)

        val failed = StopAckMapping.receipt(
            StopAck.newBuilder().setStatus("failed").setRequestId("r2").build()
        )!!
        assertEquals(StopReceiptStage.FAILED, failed.stage)

        val cleared = StopAckMapping.receipt(
            StopAck.newBuilder().setStatus("cleared").setRequestId("r3").build()
        )!!
        assertEquals(StopReceiptStage.CLEARED, cleared.stage)

        // Unknown/free-form status without received flag is ignored.
        assertNull(StopAckMapping.stage("bogus", received = false))
        // Backward compatibility: legacy server with received=true but empty status.
        assertEquals(StopReceiptStage.RECEIVED, StopAckMapping.stage("", received = true))
    }
}
