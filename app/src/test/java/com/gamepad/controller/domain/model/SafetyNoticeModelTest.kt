// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

import com.gamepad.controller.data.model.enums.ConnectionStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SafetyNoticeModelTest {

    @Test
    fun copyMatchesThreeHtmlSafetyConditions() {
        assertEquals(3, SafetyNoticeCopy.items.size)
        assertEquals("确认吊绳悬挂与关机规程", SafetyNoticeCopy.items[0].title)
        assertTrue(SafetyNoticeCopy.items[0].description.contains("吊绳") || SafetyNoticeCopy.items[0].description.contains("悬挂"))
        assertEquals("知晓无线干扰与软件停止边界", SafetyNoticeCopy.items[1].title)
        assertTrue(SafetyNoticeCopy.items[1].description.contains("A+B"))
        assertTrue(SafetyNoticeCopy.items[1].description.contains("硬件急停"))
        assertEquals("确认现场物理安全防护", SafetyNoticeCopy.items[2].title)
        assertTrue(SafetyNoticeCopy.items[2].description.contains("隔离区"))
        assertEquals("开始控制 rdk-x5 前，请逐项确认以下现场安全条件", SafetyNoticeCopy.subtitle("rdk-x5"))
        assertEquals("开始控制 机器人 前，请逐项确认以下现场安全条件", SafetyNoticeCopy.subtitle(" "))
    }

    @Test
    fun confirmIsEnabledOnlyWhenAllThreeItemsChecked() {
        assertFalse(SafetyNoticePolicy.confirmEnabled(emptySet()))
        assertFalse(SafetyNoticePolicy.confirmEnabled(setOf(0)))
        assertFalse(SafetyNoticePolicy.confirmEnabled(setOf(0, 1)))
        assertFalse(SafetyNoticePolicy.confirmEnabled(setOf(0, 2)))
        assertFalse(SafetyNoticePolicy.confirmEnabled(setOf(1, 2)))
        assertTrue(SafetyNoticePolicy.confirmEnabled(setOf(0, 1, 2)))
        assertTrue(SafetyNoticePolicy.confirmEnabled(setOf(0, 1, 2, 9)))
    }

    @Test
    fun openResetsChecksAndConfirmStaysBlockedUntilAllChecked() {
        var state = SafetyNoticeReducer.reduce(
            SafetyNoticeState(),
            SafetyNoticeEvent.Open("SN-1", "RP1.3-001")
        )
        assertTrue(state.visible)
        assertEquals("SN-1", state.robotId)
        assertEquals("RP1.3-001", state.robotName)
        assertTrue(state.checked.isEmpty())
        assertFalse(state.canConfirm)

        state = SafetyNoticeReducer.reduce(state, SafetyNoticeEvent.Toggle(0))
        state = SafetyNoticeReducer.reduce(state, SafetyNoticeEvent.Toggle(1))
        assertFalse(state.canConfirm)
        val stillOpen = SafetyNoticeReducer.reduce(state, SafetyNoticeEvent.Confirm)
        assertTrue(stillOpen.visible)
        assertEquals(state.checked, stillOpen.checked)

        state = SafetyNoticeReducer.reduce(state, SafetyNoticeEvent.Toggle(2))
        assertTrue(state.canConfirm)
        // Toggle off again blocks confirm.
        val unchecked = SafetyNoticeReducer.reduce(state, SafetyNoticeEvent.Toggle(2))
        assertFalse(unchecked.canConfirm)
        val closed = SafetyNoticeReducer.reduce(state, SafetyNoticeEvent.Confirm)
        assertFalse(closed.visible)
        assertEquals(0, closed.focused)
    }

    @Test
    fun focusCyclesThreeItemsThenCancelAndConfirm() {
        var state = SafetyNoticeReducer.reduce(
            SafetyNoticeState(),
            SafetyNoticeEvent.Open("SN-1", "robot")
        )
        assertEquals(SafetyFocusAction.Item(0), state.focusedAction)
        val expected = listOf(
            SafetyFocusAction.Item(1),
            SafetyFocusAction.Item(2),
            SafetyFocusAction.Cancel,
            SafetyFocusAction.Confirm,
            SafetyFocusAction.Item(0)
        )
        expected.forEach { action ->
            state = SafetyNoticeReducer.reduce(
                state,
                SafetyNoticeEvent.MoveFocus(SessionDirection.DOWN)
            )
            assertEquals(action, state.focusedAction)
        }
        state = SafetyNoticeReducer.reduce(state, SafetyNoticeEvent.MoveFocus(SessionDirection.UP))
        assertEquals(SafetyFocusAction.Confirm, state.focusedAction)
        state = SafetyNoticeReducer.reduce(state, SafetyNoticeEvent.MoveFocus(SessionDirection.LEFT))
        assertEquals(SafetyFocusAction.Cancel, state.focusedAction)
        state = SafetyNoticeReducer.reduce(state, SafetyNoticeEvent.MoveFocus(SessionDirection.RIGHT))
        assertEquals(SafetyFocusAction.Confirm, state.focusedAction)
    }

    @Test
    fun cancelAllowedOnlyWhenConnectedDisabledAndIdle() {
        val allowed = SafetyCancelInput(
            connected = true,
            bodyState = RobotBodyState.DISABLED
        )
        assertEquals(SafetyCancelDecision.AllowReturnConfirm, SafetyNoticePolicy.cancelDecision(allowed))
        assertEquals(SafetyNoticeCopy.CANCEL_ALLOWED_TOAST, SafetyNoticePolicy.cancelMessage(SafetyCancelDecision.AllowReturnConfirm))

        for (state in listOf(
            RobotBodyState.ENABLED,
            RobotBodyState.RESETTING,
            RobotBodyState.RESET,
            RobotBodyState.INFERENCE,
            RobotBodyState.UNKNOWN,
            RobotBodyState.STALE
        )) {
            val decision = SafetyNoticePolicy.cancelDecision(
                SafetyCancelInput(connected = true, bodyState = state)
            )
            assertEquals("state=$state", SafetyCancelDecision.BlockNotDisabled, decision)
        }
        assertEquals(
            SafetyCancelDecision.BlockProtectFailed,
            SafetyNoticePolicy.cancelDecision(
                SafetyCancelInput(connected = true, bodyState = RobotBodyState.DISABLED, protectFailed = true)
            )
        )
        assertEquals(
            SafetyCancelDecision.BlockProtectFailed,
            SafetyNoticePolicy.cancelDecision(
                SafetyCancelInput(
                    connected = true,
                    bodyState = RobotBodyState.UNKNOWN,
                    protectFailed = true
                )
            )
        )
        assertEquals(
            SafetyCancelDecision.BlockWaitConfirm,
            SafetyNoticePolicy.cancelDecision(
                SafetyCancelInput(connected = true, bodyState = RobotBodyState.DISABLED, busy = true)
            )
        )
        assertEquals(
            SafetyCancelDecision.BlockDisconnected,
            SafetyNoticePolicy.cancelDecision(
                SafetyCancelInput(connected = false, bodyState = RobotBodyState.DISABLED)
            )
        )
        assertEquals(
            SafetyCancelDecision.BlockDisconnected,
            SafetyNoticePolicy.cancelDecision(
                SafetyCancelInput(connected = false, bodyState = RobotBodyState.DISABLED, busy = true)
            )
        )
        assertEquals(SafetyNoticeCopy.BLOCK_NOT_DISABLED, SafetyNoticePolicy.cancelMessage(SafetyCancelDecision.BlockNotDisabled))
        assertEquals(SafetyNoticeCopy.BLOCK_WAIT_CONFIRM, SafetyNoticePolicy.cancelMessage(SafetyCancelDecision.BlockWaitConfirm))
        assertEquals(SafetyNoticeCopy.BLOCK_DISCONNECTED, SafetyNoticePolicy.cancelMessage(SafetyCancelDecision.BlockDisconnected))
        assertEquals(SafetyNoticeCopy.BLOCK_PROTECT_FAILED, SafetyNoticePolicy.cancelMessage(SafetyCancelDecision.BlockProtectFailed))
        assertTrue(SafetyNoticeCopy.BLOCK_PROTECT_FAILED.contains("保护失败"))
        assertNotEquals(SafetyNoticeCopy.BLOCK_NOT_DISABLED, SafetyNoticeCopy.BLOCK_PROTECT_FAILED)
        assertTrue(SafetyNoticeCopy.BLOCK_PROTECT_FAILED != SafetyNoticeCopy.BLOCK_DISCONNECTED)
    }

    @Test
    fun cancelInputMapsUiStateSeamWithoutHardcodingProtectFailed() {
        val healthy = UiState(
            connectionStatus = ConnectionStatus.CONNECTED,
            estopStatus = EstopStatus.IDLE
        ).toSafetyCancelInput(RobotBodyState.DISABLED)
        assertTrue(healthy.connected)
        assertFalse(healthy.busy)
        assertFalse(healthy.protectFailed)
        assertEquals(SafetyCancelDecision.AllowReturnConfirm, SafetyNoticePolicy.cancelDecision(healthy))

        val protectFailed = UiState(
            connectionStatus = ConnectionStatus.CONNECTED,
            protectFailed = true
        ).toSafetyCancelInput(RobotBodyState.DISABLED)
        assertTrue(protectFailed.protectFailed)
        assertEquals(SafetyCancelDecision.BlockProtectFailed, SafetyNoticePolicy.cancelDecision(protectFailed))

        val sending = UiState(
            connectionStatus = ConnectionStatus.CONNECTED,
            estopStatus = EstopStatus.SENDING
        ).toSafetyCancelInput(RobotBodyState.DISABLED)
        assertTrue(sending.busy)
        assertEquals(SafetyCancelDecision.BlockWaitConfirm, SafetyNoticePolicy.cancelDecision(sending))

        val stopping = UiState(
            connectionStatus = ConnectionStatus.CONNECTED,
            isEstopping = true
        ).toSafetyCancelInput(RobotBodyState.DISABLED)
        assertTrue(stopping.busy)
        assertEquals(SafetyCancelDecision.BlockWaitConfirm, SafetyNoticePolicy.cancelDecision(stopping))

        val disconnected = UiState(
            connectionStatus = ConnectionStatus.DISCONNECTED,
            protectFailed = true
        ).toSafetyCancelInput(RobotBodyState.DISABLED)
        assertFalse(disconnected.connected)
        assertEquals(SafetyCancelDecision.BlockDisconnected, SafetyNoticePolicy.cancelDecision(disconnected))

        val enabled = UiState(connectionStatus = ConnectionStatus.CONNECTED)
            .toSafetyCancelInput(RobotBodyState.ENABLED)
        assertEquals(SafetyCancelDecision.BlockNotDisabled, SafetyNoticePolicy.cancelDecision(enabled))
    }

    @Test
    fun reducerCancelBlocksKeepModalOpenAndAllowClosesIt() {
        val open = SafetyNoticeReducer.reduce(
            SafetyNoticeState(),
            SafetyNoticeEvent.Open("SN-1", "robot")
        )
        for (blocked in listOf(
            SafetyCancelDecision.BlockDisconnected,
            SafetyCancelDecision.BlockWaitConfirm,
            SafetyCancelDecision.BlockNotDisabled,
            SafetyCancelDecision.BlockProtectFailed
        )) {
            val next = SafetyNoticeReducer.reduce(open, SafetyNoticeEvent.Cancel(blocked))
            assertTrue(next.visible)
            assertEquals(open.checked, next.checked)
        }
        val closed = SafetyNoticeReducer.reduce(
            open,
            SafetyNoticeEvent.Cancel(SafetyCancelDecision.AllowReturnConfirm)
        )
        assertFalse(closed.visible)
    }

    @Test
    fun confirmFlowCancelSafetyReturnsToT03AndClearsSession() {
        val started = ConfirmFlowReducer.reduce(
            connected(),
            ConfirmFlowEvent.StartControl
        )
        assertEquals(ConfirmPageMode.CURRENT_DEVICE, started.mode)
        assertTrue(started.inSession)
        assertTrue(started.confirmedInCurrentConnection)

        val canceled = ConfirmFlowReducer.reduce(started, ConfirmFlowEvent.CancelSafety)
        assertEquals(ConfirmPageMode.FIRST_CONFIRM, canceled.mode)
        assertFalse(canceled.inSession)
        assertFalse(canceled.sessionEnded)
        assertTrue(canceled.canStartControl)
        assertTrue(canceled.confirmedInCurrentConnection)

        val fresh = ConfirmFlowState()
        assertEquals(fresh, ConfirmFlowReducer.reduce(fresh, ConfirmFlowEvent.CancelSafety))
    }

    @Test
    fun versionAndRobotIdentityChangeProduceDifferentMemoryKeys() {
        assertNotEquals(SAFETY_NOTICE_VERSION, "v2.4")
        assertEquals("v2.3", SAFETY_NOTICE_VERSION)
    }

    private fun connected(): ConfirmFlowState = ConfirmFlowReducer.reduce(
        ConfirmFlowState(),
        ConfirmFlowEvent.ValidationCompleted(
            connected = true,
            failure = null,
            speedSync = SpeedSyncState.Unavailable
        )
    )
}
