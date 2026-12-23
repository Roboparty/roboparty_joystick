// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrustedConnectBusyGateTest {

    private val target = PairingTarget("robo-ap", "192.168.50.1", 9000)
    private val waiting = TakeoverOutcome(
        requestId = "req-1",
        status = TakeoverStatus.WAITING,
        message = "上一个掌机正在操控，请先在上一个掌机上释放控制权后再连接"
    )

    @Test
    fun `confirmed busy and takeover waiting after trusted connect routes occupied once`() {
        val gate = TrustedConnectBusyGate()
        gate.arm(target)
        assertEquals(target, gate.pendingTarget)

        val decision = gate.onLeaseState(
            leaseState = LeaseState.BUSY,
            connected = true,
            takeoverOutcome = waiting
        )
        assertTrue(decision is TrustedConnectBusyDecision.Occupied)
        assertEquals(target, (decision as TrustedConnectBusyDecision.Occupied).target)
        assertNull(gate.pendingTarget)

        // Replay of the same busy state cannot trigger a second route.
        assertEquals(
            TrustedConnectBusyDecision.None,
            gate.onLeaseState(LeaseState.BUSY, connected = true, takeoverOutcome = waiting)
        )
    }

    @Test
    fun `busy without takeover waiting does not fake occupied`() {
        val gate = TrustedConnectBusyGate()
        gate.arm(target)
        // Physical gamepad busy: lease BUSY but no other-handheld takeover waiting.
        assertEquals(
            TrustedConnectBusyDecision.None,
            gate.onLeaseState(LeaseState.BUSY, connected = true, takeoverOutcome = null)
        )
        assertEquals(
            TrustedConnectBusyDecision.None,
            gate.onLeaseState(
                LeaseState.BUSY,
                connected = true,
                takeoverOutcome = waiting.copy(status = TakeoverStatus.REJECTED)
            )
        )
        assertEquals(target, gate.pendingTarget)

        // Once takeover waiting is confirmed, route T-04.
        val decision = gate.onLeaseState(LeaseState.BUSY, connected = true, takeoverOutcome = waiting)
        assertTrue(decision is TrustedConnectBusyDecision.Occupied)
    }

    @Test
    fun `lease held clears pending so later busy keeps normal lease flow`() {
        val gate = TrustedConnectBusyGate()
        gate.arm(target)
        assertEquals(
            TrustedConnectBusyDecision.Clear,
            gate.onLeaseState(LeaseState.HELD, connected = true, takeoverOutcome = null)
        )
        assertNull(gate.pendingTarget)
        assertEquals(
            TrustedConnectBusyDecision.None,
            gate.onLeaseState(LeaseState.BUSY, connected = true, takeoverOutcome = waiting)
        )
    }

    @Test
    fun `unarmed or disconnected busy keeps existing lease banner behavior`() {
        val gate = TrustedConnectBusyGate()
        assertEquals(
            TrustedConnectBusyDecision.None,
            gate.onLeaseState(LeaseState.BUSY, connected = true, takeoverOutcome = waiting)
        )

        gate.arm(target)
        assertEquals(
            TrustedConnectBusyDecision.None,
            gate.onLeaseState(LeaseState.BUSY, connected = false, takeoverOutcome = waiting)
        )
        assertEquals(target, gate.pendingTarget)

        gate.clear()
        assertNull(gate.pendingTarget)
    }
}
