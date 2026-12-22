// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PairingSessionCoordinatorTest {

    private fun session(id: String = "s1") = PairingSessionInfo(
        sessionId = id,
        method = "color",
        owner = PairingOwner.UI,
        ttl = 60,
        expiresAt = 123L,
        timing = PairTiming(),
        startedAtMs = 10L
    )

    @Test
    fun `mutual exclusion rejects second operation regardless of owner`() {
        val coordinator = PairingSessionCoordinator(clock = { 10L })
        assertTrue(coordinator.tryBegin(PairingOwner.COMMAND, "pair-start"))
        assertTrue(coordinator.isBusy())
        assertFalse(coordinator.tryBegin(PairingOwner.UI, "pair-color-start"))
        assertEquals("pair-start", coordinator.snapshot().busy?.operation)
        assertEquals(PairingOwner.COMMAND, coordinator.snapshot().busy?.owner)

        coordinator.finish()
        assertFalse(coordinator.isBusy())
        assertTrue(coordinator.tryBegin(PairingOwner.UI, "pair-color-start"))
    }

    @Test
    fun `active session blocks new pairing but allows session-scoped operations`() {
        val coordinator = PairingSessionCoordinator(clock = { 10L })
        coordinator.bindSession(session("s1"))
        assertFalse(coordinator.tryBegin(PairingOwner.UI, "pair-color-start"))
        assertTrue(
            coordinator.tryBegin(
                PairingOwner.UI,
                "pair-color-submit",
                allowActiveSession = true
            )
        )
        coordinator.finish()
        assertNotNull(coordinator.activeSession())
        assertEquals("s1", coordinator.activeSession()?.sessionId)
    }

    @Test
    fun `expired active session is dropped on read and no longer blocks new pairing`() {
        var now = 10L
        val coordinator = PairingSessionCoordinator(clock = { now })
        coordinator.bindSession(session("s1").copy(ttl = 60))

        now = 10L + 60_000L - 1L
        assertNotNull(coordinator.activeSession())
        assertFalse(coordinator.tryBegin(PairingOwner.UI, "pair-color-start"))

        now = 10L + 60_000L
        assertNull(coordinator.activeSession())
        assertNull(coordinator.snapshot().activeSession)
        assertFalse(coordinator.isBusy())
        assertTrue(coordinator.tryBegin(PairingOwner.COMMAND, "pair-start"))
        coordinator.finish()
        assertTrue(coordinator.tryBegin(PairingOwner.UI, "pair-color-start"))
    }

    @Test
    fun `tryBegin drops expired session before enforcing active session block`() {
        var now = 100L
        val coordinator = PairingSessionCoordinator(clock = { now })
        coordinator.bindSession(session("s1").copy(ttl = 5))
        assertFalse(coordinator.tryBegin(PairingOwner.COMMAND, "pair-start"))

        now = 100L + 5_000L
        assertTrue(coordinator.tryBegin(PairingOwner.COMMAND, "pair-start"))
        assertNull(coordinator.activeSession())
        coordinator.finish()
    }

    @Test
    fun `session clear and result publishing are shared`() {
        val coordinator = PairingSessionCoordinator(clock = { 10L })
        coordinator.bindSession(session("s1"))
        coordinator.clearSession("other")
        assertEquals("s1", coordinator.activeSession()?.sessionId)
        coordinator.clearSession("s1")
        assertNull(coordinator.activeSession())

        val result = PairingOperationResult(
            ok = true,
            source = PairingOwner.UI,
            message = "paired",
            serial = "SN-1",
            atMs = 12L
        )
        coordinator.publishResult(result)
        assertEquals(result, coordinator.lastResult())
        coordinator.clearResult()
        assertNull(coordinator.lastResult())
    }
}
