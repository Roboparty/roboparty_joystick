// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.service

import com.gamepad.controller.domain.model.ControlLeaseAction
import com.gamepad.controller.domain.model.ControlLeaseUiPolicy
import com.gamepad.controller.domain.model.LeaseState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ControlLeaseModeTest {

    @Test
    fun initiallyAllowsControlAndAutoAcquire() {
        val mode = ControlLeaseMode()
        assertTrue(mode.canSendControl)
        assertTrue(mode.canAutoAcquire)
    }

    @Test
    fun releaseSuppressesControlAndAutoAcquireUntilRequest() {
        val mode = ControlLeaseMode()

        mode.release()
        assertTrue(mode.released)
        assertFalse(mode.canSendControl)
        assertFalse(mode.canAutoAcquire)

        mode.request()
        assertFalse(mode.released)
        assertTrue(mode.canSendControl)
        assertTrue(mode.canAutoAcquire)
    }

    @Test
    fun acquiredLeaseClearsManualReleaseSuppression() {
        val mode = ControlLeaseMode()
        mode.release()
        mode.onLeaseAcquired()
        assertFalse(mode.released)
        assertTrue(mode.canSendControl)
    }

    @Test
    fun resetClearsReleaseOnReconnect() {
        val mode = ControlLeaseMode()
        mode.release()
        mode.reset()
        assertFalse(mode.released)
        assertTrue(mode.canSendControl)
        assertTrue(mode.canAutoAcquire)
    }

    @Test
    fun releaseRequestFlowMatchesSettingsActionLabels() {
        val mode = ControlLeaseMode()
        var lease = LeaseState.HELD
        assertEquals(
            ControlLeaseAction.RELEASE,
            ControlLeaseUiPolicy.action(lease, connected = true).action
        )

        // 释放控制权：本地抑制自动申请与控制帧，租约状态变 IDLE，连接本身不动。
        mode.release()
        lease = LeaseState.IDLE
        assertFalse(mode.canSendControl)
        assertFalse(mode.canAutoAcquire)
        val releasedAction = ControlLeaseUiPolicy.action(lease, connected = true)
        assertEquals(ControlLeaseAction.REQUEST, releasedAction.action)
        assertEquals("重新获取控制权", releasedAction.label)

        // 重新获取：清除抑制并重新申请；拿到租约后回到释放入口。
        mode.request()
        assertTrue(mode.canAutoAcquire)
        mode.onLeaseAcquired()
        lease = LeaseState.HELD
        assertEquals(
            ControlLeaseAction.RELEASE,
            ControlLeaseUiPolicy.action(lease, connected = true).action
        )
    }
}
