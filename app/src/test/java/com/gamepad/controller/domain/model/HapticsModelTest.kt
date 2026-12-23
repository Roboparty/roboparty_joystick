// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HapticsModelTest {

    private class FakeVibrator(
        var motor: Boolean = true,
        var fail: Boolean = false,
        var throwOnHasMotor: Boolean = false
    ) : HapticsVibrator {
        val calls = mutableListOf<List<Long>>()

        override fun hasVibrator(): Boolean {
            if (throwOnHasMotor) throw IllegalStateException("no vibrator service")
            return motor
        }

        override fun vibrate(timingsMs: LongArray): Boolean {
            calls += timingsMs.toList()
            if (fail) throw SecurityException("vibrate denied")
            return true
        }
    }

    @Test
    fun fourTriggerTypesUsePrototypePatternsAndCooldowns() {
        assertEquals("connect_success", HapticsEvent.CONNECT_SUCCESS.wire)
        assertEquals("stop_confirmed", HapticsEvent.STOP_CONFIRMED.wire)
        assertEquals("disconnect", HapticsEvent.DISCONNECT.wire)
        assertEquals("state_fail_or_block", HapticsEvent.FAIL_OR_BLOCK.wire)
        assertArrayEquals(longArrayOf(40L), HapticsEvent.CONNECT_SUCCESS.timingsMs)
        assertArrayEquals(longArrayOf(45L, 55L, 45L), HapticsEvent.STOP_CONFIRMED.timingsMs)
        assertArrayEquals(longArrayOf(220L), HapticsEvent.DISCONNECT.timingsMs)
        assertArrayEquals(longArrayOf(65L), HapticsEvent.FAIL_OR_BLOCK.timingsMs)
    }

    @Test
    fun handheldWithMotorVibratesAndSuppressesRepeatsUntilCooldownPasses() {
        val vibrator = FakeVibrator()
        var now = 1_000L
        val engine = HapticsEngine(vibrator, clock = { now })

        val first = engine.trigger(HapticsEvent.CONNECT_SUCCESS, enabled = true, TerminalType.HANDHELD)
        assertTrue(first.accepted)
        assertEquals(true, first.vibrateSucceeded)
        assertNull(first.suppressedReason)
        assertEquals(listOf(listOf(40L)), vibrator.calls)

        now = 1_500L
        val repeat = engine.trigger(HapticsEvent.CONNECT_SUCCESS, enabled = true, TerminalType.HANDHELD)
        assertFalse(repeat.accepted)
        assertEquals(HapticsSuppressReason.COOLDOWN, repeat.suppressedReason)
        assertEquals(1, vibrator.calls.size)

        // 不同事件互不阻塞，避免连接成功后的快速阻断事件被吞掉。
        val other = engine.trigger(HapticsEvent.FAIL_OR_BLOCK, enabled = true, TerminalType.HANDHELD)
        assertTrue(other.accepted)
        assertEquals(listOf(listOf(40L), listOf(65L)), vibrator.calls)

        now = 1_000L + HapticsEvent.CONNECT_SUCCESS.cooldownMs
        val afterCooldown = engine.trigger(
            HapticsEvent.CONNECT_SUCCESS,
            enabled = true,
            TerminalType.HANDHELD
        )
        assertTrue(afterCooldown.accepted)
        assertEquals(3, vibrator.calls.size)
    }

    @Test
    fun toggleOffSuppressesWithoutCallingVibratorOrConsumingCooldown() {
        val vibrator = FakeVibrator()
        val engine = HapticsEngine(vibrator, clock = { 1_000L })

        val off = engine.trigger(HapticsEvent.STOP_CONFIRMED, enabled = false, TerminalType.HANDHELD)
        assertFalse(off.accepted)
        assertEquals(HapticsSuppressReason.DISABLED, off.suppressedReason)
        assertTrue(vibrator.calls.isEmpty())

        val on = engine.trigger(HapticsEvent.STOP_CONFIRMED, enabled = true, TerminalType.HANDHELD)
        assertTrue(on.accepted)
        assertEquals(1, vibrator.calls.size)
    }

    @Test
    fun tabletAlwaysSuppressesEvenWithMotorEnabled() {
        val vibrator = FakeVibrator(motor = true)
        val engine = HapticsEngine(vibrator, clock = { 1_000L })

        for (event in HapticsEvent.entries) {
            val outcome = engine.trigger(event, enabled = true, terminal = TerminalType.TABLET)
            assertFalse(outcome.accepted)
            assertEquals(HapticsSuppressReason.TABLET, outcome.suppressedReason)
            assertNull(outcome.vibrateSucceeded)
        }
        assertTrue(vibrator.calls.isEmpty())
    }

    @Test
    fun noMotorAndHasVibratorFailureDegradeSilently() {
        val noMotor = FakeVibrator(motor = false)
        val engineNoMotor = HapticsEngine(noMotor, clock = { 1_000L })
        val outcome = engineNoMotor.trigger(
            HapticsEvent.DISCONNECT,
            enabled = true,
            terminal = TerminalType.HANDHELD
        )
        assertFalse(outcome.accepted)
        assertEquals(HapticsSuppressReason.NO_MOTOR, outcome.suppressedReason)
        assertTrue(noMotor.calls.isEmpty())

        val broken = FakeVibrator(throwOnHasMotor = true)
        val engineBroken = HapticsEngine(broken, clock = { 1_000L })
        val brokenOutcome = engineBroken.trigger(
            HapticsEvent.DISCONNECT,
            enabled = true,
            terminal = TerminalType.HANDHELD
        )
        assertFalse(brokenOutcome.accepted)
        assertEquals(HapticsSuppressReason.NO_MOTOR, brokenOutcome.suppressedReason)
    }

    @Test
    fun vibratorCallFailureIsCaughtAndSilentlyDegraded() {
        val vibrator = FakeVibrator(fail = true)
        var now = 2_000L
        val engine = HapticsEngine(vibrator, clock = { now })

        val outcome = engine.trigger(
            HapticsEvent.FAIL_OR_BLOCK,
            enabled = true,
            terminal = TerminalType.HANDHELD
        )
        assertTrue(outcome.accepted)
        assertEquals(false, outcome.vibrateSucceeded)
        assertNull(outcome.suppressedReason)
        assertEquals(1, vibrator.calls.size)

        // 失败后仍记录冷却，重复事件不会持续尝试调用失败的马达。
        now = 2_100L
        val repeat = engine.trigger(
            HapticsEvent.FAIL_OR_BLOCK,
            enabled = true,
            terminal = TerminalType.HANDHELD
        )
        assertFalse(repeat.accepted)
        assertEquals(HapticsSuppressReason.COOLDOWN, repeat.suppressedReason)
        assertEquals(1, vibrator.calls.size)
    }

    @Test
    fun resetClearsCooldownState() {
        val vibrator = FakeVibrator()
        val engine = HapticsEngine(vibrator, clock = { 3_000L })
        assertTrue(engine.trigger(HapticsEvent.CONNECT_SUCCESS, true, TerminalType.HANDHELD).accepted)
        assertFalse(engine.trigger(HapticsEvent.CONNECT_SUCCESS, true, TerminalType.HANDHELD).accepted)
        engine.reset()
        assertNotNull(engine.currentState())
        assertTrue(engine.trigger(HapticsEvent.CONNECT_SUCCESS, true, TerminalType.HANDHELD).accepted)
    }

    @Test
    fun myDevicesBlockedSwitchAndDisconnectMapToFailOrBlockOnly() {
        for (blocked in listOf(
            DeviceSwitchDecision.BLOCK_DISCONNECTED,
            DeviceSwitchDecision.BLOCK_UNSAFE,
            DeviceSwitchDecision.BLOCK_NOT_DISABLED
        )) {
            assertEquals(HapticsEvent.FAIL_OR_BLOCK, MyDevicesHapticPolicy.eventFor(blocked))
        }
        assertNull(MyDevicesHapticPolicy.eventFor(DeviceSwitchDecision.CONNECT))
        assertNull(MyDevicesHapticPolicy.eventFor(DeviceSwitchDecision.CONFIRM_SWITCH))

        for (blocked in listOf(
            DeviceDisconnectDecision.BLOCK_DISCONNECTED,
            DeviceDisconnectDecision.BLOCK_UNSAFE,
            DeviceDisconnectDecision.BLOCK_NOT_DISABLED
        )) {
            assertEquals(HapticsEvent.FAIL_OR_BLOCK, MyDevicesHapticPolicy.eventFor(blocked))
        }
        assertNull(MyDevicesHapticPolicy.eventFor(DeviceDisconnectDecision.NONE))
        assertNull(MyDevicesHapticPolicy.eventFor(DeviceDisconnectDecision.CONFIRM))
    }

    @Test
    fun myDevicesBlockedFeedbackRespectsToggleCooldownTabletAndHardwareDegradation() {
        val event = MyDevicesHapticPolicy.eventFor(DeviceSwitchDecision.BLOCK_DISCONNECTED)
        assertEquals(HapticsEvent.FAIL_OR_BLOCK, event)

        var now = 4_000L
        val handheld = FakeVibrator()
        val engine = HapticsEngine(handheld, clock = { now })
        val first = engine.trigger(event!!, enabled = true, TerminalType.HANDHELD)
        assertTrue(first.accepted)
        assertEquals(listOf(listOf(65L)), handheld.calls)
        now += 100L
        val repeat = engine.trigger(event, enabled = true, TerminalType.HANDHELD)
        assertFalse(repeat.accepted)
        assertEquals(HapticsSuppressReason.COOLDOWN, repeat.suppressedReason)

        val disabledEngine = HapticsEngine(FakeVibrator())
        assertEquals(
            HapticsSuppressReason.DISABLED,
            disabledEngine.trigger(event, enabled = false, TerminalType.HANDHELD).suppressedReason
        )

        val tabletVibrator = FakeVibrator()
        val tabletEngine = HapticsEngine(tabletVibrator)
        assertEquals(
            HapticsSuppressReason.TABLET,
            tabletEngine.trigger(event, enabled = true, TerminalType.TABLET).suppressedReason
        )
        assertTrue(tabletVibrator.calls.isEmpty())

        val noMotorEngine = HapticsEngine(FakeVibrator(motor = false))
        assertEquals(
            HapticsSuppressReason.NO_MOTOR,
            noMotorEngine.trigger(event, enabled = true, TerminalType.HANDHELD).suppressedReason
        )
    }
}
