// SPDX-License-Identifier: GPL-3.0-or-later
package com.gamepad.controller.data.service

import com.gamepad.controller.domain.model.TakeoverOutcome
import com.gamepad.controller.domain.model.TakeoverRequest
import com.gamepad.controller.domain.model.TakeoverStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ControlTakeoverGateTest {

    @Test
    fun busyWithTakeoverWaitsForResultInsteadOfAutoRetrying() {
        val gate = ControlTakeoverGate()
        assertTrue(gate.allowAutoAcquire())

        gate.onBusyWithTakeover("req-1")
        assertEquals("req-1", gate.pendingId)
        assertTrue(gate.isPending("req-1"))
        assertFalse(gate.allowAutoAcquire())

        // Accepted/released lets the client acquire immediately.
        assertTrue(gate.onTakeoverResult(TakeoverStatus.ACCEPTED))
        assertNull(gate.pendingId)
        assertTrue(gate.allowAutoAcquire())
    }

    @Test
    fun rejectedOrExpiredSuppressesAutoUntilManualRetry() {
        for (status in listOf(
            TakeoverStatus.REJECTED,
            TakeoverStatus.EXPIRED,
            TakeoverStatus.SUPERSEDED,
            TakeoverStatus.CANCELLED
        )) {
            val gate = ControlTakeoverGate()
            gate.onBusyWithTakeover("req-x")
            assertFalse(gate.onTakeoverResult(status))
            assertFalse(gate.allowAutoAcquire())

            gate.onManualRetry()
            assertTrue(gate.allowAutoAcquire())
        }
    }

    @Test
    fun manualReleaseStopsAutoAcquireUntilManualRetry() {
        val gate = ControlTakeoverGate()
        gate.onHeld()
        gate.onManualRelease()
        assertFalse(gate.allowAutoAcquire())
        gate.onManualRetry()
        assertTrue(gate.allowAutoAcquire())
        gate.onHeld()
        assertTrue(gate.allowAutoAcquire())
    }

    @Test
    fun oldServerBusyWithoutTakeoverKeepsRetryAllowed() {
        val gate = ControlTakeoverGate()
        gate.onBusyWithoutTakeover()
        assertNull(gate.pendingId)
        assertTrue(gate.allowAutoAcquire())
    }

    @Test
    fun takeoverStatusWireMappingAndMessages() {
        assertEquals(TakeoverStatus.WAITING, TakeoverStatus.fromWire("waiting"))
        assertEquals(TakeoverStatus.ACCEPTED, TakeoverStatus.fromWire("accepted"))
        assertEquals(TakeoverStatus.REJECTED, TakeoverStatus.fromWire("REJECTED"))
        assertEquals(TakeoverStatus.EXPIRED, TakeoverStatus.fromWire("expired"))
        assertEquals(TakeoverStatus.RELEASED, TakeoverStatus.fromWire("released"))
        assertNull(TakeoverStatus.fromWire("unknown"))

        val rejected = TakeoverOutcome("r1", TakeoverStatus.REJECTED)
        assertTrue(rejected.displayMessage.contains("拒绝"))
        assertTrue(rejected.displayMessage.contains("手动取消操控或断连"))
        val waiting = TakeoverOutcome("r2", TakeoverStatus.WAITING)
        assertTrue(waiting.displayMessage.contains("上一个掌机正在操控"))
        assertTrue(waiting.displayMessage.contains("手动取消操控或断连"))
    }

    @Test
    fun takeoverRequestFallsBackToAppKeyWhenDeviceNameBlank() {
        assertEquals("phone", TakeoverRequest("r", "id", "phone").displayName)
        assertEquals("app-key-1", TakeoverRequest("r", "app-key-1", "").displayName)
        assertEquals("另一台设备", TakeoverRequest("r").displayName)
    }
}
