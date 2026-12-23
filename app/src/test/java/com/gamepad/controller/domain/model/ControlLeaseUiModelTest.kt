// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ControlLeaseUiModelTest {

    @Test
    fun heldIsSilentAndConnectedNoLeaseShowsExactWarning() {
        assertEquals(
            ControlLeaseBanner.NONE,
            ControlLeaseUiPolicy.mainBanner(
                LeaseState.HELD,
                connected = true,
                appBlocked = false
            )
        )
        for (lease in listOf(LeaseState.IDLE, LeaseState.LOST)) {
            assertEquals(
                ControlLeaseBanner.NO_LEASE,
                ControlLeaseUiPolicy.mainBanner(
                    lease,
                    connected = true,
                    appBlocked = false
                )
            )
        }
        assertEquals("未获取到控制权，不允许控制", ControlLeaseUiPolicy.NO_LEASE_MESSAGE)
    }

    @Test
    fun disconnectedIsSilentForEveryLeaseState() {
        for (lease in LeaseState.entries) {
            assertEquals(
                ControlLeaseBanner.NONE,
                ControlLeaseUiPolicy.mainBanner(
                    lease,
                    connected = false,
                    appBlocked = false
                )
            )
            assertEquals(
                ControlLeaseBanner.NONE,
                ControlLeaseUiPolicy.mainBanner(
                    lease,
                    connected = false,
                    appBlocked = true
                )
            )
        }
    }

    @Test
    fun physicalGamepadBlockUsesItsOwnNoticeWithoutLeaseBanner() {
        for (lease in LeaseState.entries) {
            assertEquals(
                ControlLeaseBanner.NONE,
                ControlLeaseUiPolicy.mainBanner(
                    lease,
                    connected = true,
                    appBlocked = true
                )
            )
        }
    }

    @Test
    fun busyByOtherShowsOccupiedBannerInsteadOfStackingNoLease() {
        assertEquals(
            ControlLeaseBanner.BUSY_BY_OTHER,
            ControlLeaseUiPolicy.mainBanner(
                LeaseState.BUSY,
                connected = true,
                appBlocked = false
            )
        )
        // 手柄占用时由手柄提示表达，不再重复提示“其他控制端”。
        assertEquals(
            ControlLeaseBanner.NONE,
            ControlLeaseUiPolicy.mainBanner(
                LeaseState.BUSY,
                connected = true,
                appBlocked = true
            )
        )
        assertTrue(ControlLeaseUiPolicy.BUSY_BY_OTHER_MESSAGE.contains("释放控制权"))
    }

    @Test
    fun controlsRequireHeldConnectedLeaseAndAllOtherGatesClear() {
        assertTrue(
            ControlLeaseUiPolicy.controlsEnabled(
                LeaseState.HELD,
                connected = true,
                appBlocked = false,
                skillLocked = false,
                skillBusy = false
            )
        )
        for (lease in listOf(LeaseState.IDLE, LeaseState.LOST, LeaseState.BUSY)) {
            assertFalse(
                ControlLeaseUiPolicy.controlsEnabled(
                    lease,
                    connected = true,
                    appBlocked = false,
                    skillLocked = false,
                    skillBusy = false
                )
            )
        }
        assertFalse(
            ControlLeaseUiPolicy.controlsEnabled(
                LeaseState.HELD,
                connected = true,
                appBlocked = true,
                skillLocked = false,
                skillBusy = false
            )
        )
        assertFalse(
            ControlLeaseUiPolicy.controlsEnabled(
                LeaseState.HELD,
                connected = true,
                appBlocked = false,
                skillLocked = true,
                skillBusy = false
            )
        )
        assertFalse(
            ControlLeaseUiPolicy.controlsEnabled(
                LeaseState.HELD,
                connected = true,
                appBlocked = false,
                skillLocked = false,
                skillBusy = true
            )
        )
    }

    @Test
    fun disconnectedControlsKeepExistingGatesWithoutLeaseDisable() {
        for (lease in LeaseState.entries) {
            assertTrue(
                ControlLeaseUiPolicy.controlsEnabled(
                    lease,
                    connected = false,
                    appBlocked = false,
                    skillLocked = false,
                    skillBusy = false
                )
            )
        }
        assertFalse(
            ControlLeaseUiPolicy.controlsEnabled(
                LeaseState.IDLE,
                connected = false,
                appBlocked = true,
                skillLocked = false,
                skillBusy = false
            )
        )
        assertFalse(
            ControlLeaseUiPolicy.controlsEnabled(
                LeaseState.IDLE,
                connected = false,
                appBlocked = false,
                skillLocked = true,
                skillBusy = false
            )
        )
        assertFalse(
            ControlLeaseUiPolicy.controlsEnabled(
                LeaseState.IDLE,
                connected = false,
                appBlocked = false,
                skillLocked = false,
                skillBusy = true
            )
        )
    }

    @Test
    fun heldShowsReleaseAndAfterReleaseShowsRequest() {
        val held = ControlLeaseUiPolicy.action(LeaseState.HELD, connected = true)
        assertEquals(ControlLeaseAction.RELEASE, held.action)
        assertEquals("释放控制权", held.label)
        assertTrue(held.enabled)
        assertTrue(held.description.contains("释放控制权"))
        assertFalse(held.description.contains("断开"))

        // 释放后通道进入 IDLE 且保持连接，按钮变为重新获取。
        val released = ControlLeaseUiPolicy.action(LeaseState.IDLE, connected = true)
        assertEquals(ControlLeaseAction.REQUEST, released.action)
        assertEquals("重新获取控制权", released.label)
        assertTrue(released.enabled)
        assertTrue(released.description.contains("重新获取"))
        assertFalse(released.description.contains("断开"))
    }

    @Test
    fun busyAndLostOfferRequestAgain() {
        for (lease in listOf(LeaseState.BUSY, LeaseState.LOST)) {
            val action = ControlLeaseUiPolicy.action(lease, connected = true)
            assertEquals(ControlLeaseAction.REQUEST, action.action)
            assertEquals("重新获取控制权", action.label)
            assertTrue(action.enabled)
        }
    }

    @Test
    fun disconnectedDisablesControlLeaseAction() {
        val action = ControlLeaseUiPolicy.action(LeaseState.IDLE, connected = false)
        assertFalse(action.enabled)
        assertTrue(action.description.contains("未连接"))
        assertFalse(action.description.contains("断开"))
    }
}
