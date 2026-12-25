// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.roboparty.desktop

import com.gamepad.controller.domain.model.HapticsEvent
import com.gamepad.controller.domain.model.HapticsSuppressReason
import com.gamepad.controller.domain.model.TerminalType
import com.gamepad.controller.platform.AppLogger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList

class DesktopHapticsTest {

    private class RecordingLogger : AppLogger {
        val lines = CopyOnWriteArrayList<String>()
        override fun debug(tag: String, message: String) { lines += "D $tag: $message" }
        override fun info(tag: String, message: String) { lines += "I $tag: $message" }
        override fun warn(tag: String, message: String) { lines += "W $tag: $message" }
        override fun error(tag: String, message: String, throwable: Throwable?) {
            lines += "E $tag: $message"
        }
    }

    private class ManualScheduler {
        val steps = mutableListOf<Triple<Long, () -> Unit, Boolean>>()
        fun schedule(delayMs: Long, action: () -> Unit): () -> Unit {
            val entry = Triple(delayMs, action, false)
            steps += entry
            return {
                val index = steps.indexOf(entry)
                if (index >= 0) steps[index] = Triple(delayMs, action, true)
            }
        }

        fun runAll() {
            val ordered = steps.sortedBy { it.first }
            ordered.forEach { (_, action, cancelled) -> if (!cancelled) action() }
        }
    }

    @Test
    fun `handheld with gamepad maps timings to segmented fake rumble on and off`() {
        val logger = RecordingLogger()
        val hub = DesktopGamepadHub(null, logger, { it() })
        hub.setFakeConnected(true)
        val scheduler = ManualScheduler()
        val vibrator = DesktopHapticsVibrator(hub, logger, scheduler::schedule)
        val controller = DesktopHapticsController(logger, TerminalType.HANDHELD, vibrator)
        try {
            val outcome = controller.trigger(HapticsEvent.STOP_CONFIRMED, enabled = true)
            assertTrue(outcome.accepted)
            assertEquals(true, outcome.vibrateSucceeded)
            assertNull(outcome.suppressedReason)

            // 第一段 0ms 振动立即执行；其余 45/100/145ms 分段由调度器触发。
            assertTrue(logger.lines.any { it.contains("FakeRumble") && it.contains("duration_ms=45") })
            assertEquals(listOf(45L, 100L, 145L), scheduler.steps.map { it.first })
            scheduler.runAll()
            val rumbleLines = logger.lines.filter { it.contains("FakeRumble") }
            assertEquals(4, rumbleLines.size)
            assertTrue(rumbleLines[0].contains("left=1.00 right=1.00 duration_ms=45"))
            assertTrue(rumbleLines[1].contains("left=0.00 right=0.00 duration_ms=0"))
            assertTrue(rumbleLines[2].contains("left=1.00 right=1.00 duration_ms=45"))
            assertTrue(rumbleLines[3].contains("left=0.00 right=0.00 duration_ms=0"))
            assertTrue(controller.statusLine().contains("last_result=vibrated"))
        } finally {
            controller.close()
        }
    }

    @Test
    fun `no gamepad degrades silently with log and no rumble`() {
        val logger = RecordingLogger()
        val hub = DesktopGamepadHub(null, logger, { it() })
        val vibrator = DesktopHapticsVibrator(hub, logger, ManualScheduler()::schedule)
        val controller = DesktopHapticsController(logger, TerminalType.HANDHELD, vibrator)
        try {
            assertFalse(vibrator.hasVibrator())
            val outcome = controller.trigger(HapticsEvent.DISCONNECT, enabled = true)
            assertFalse(outcome.accepted)
            assertEquals(HapticsSuppressReason.NO_MOTOR, outcome.suppressedReason)
            assertTrue(logger.lines.any { it.contains("result=suppressed_no_motor") })
            assertFalse(logger.lines.any { it.contains("FakeRumble") })
            assertTrue(controller.statusLine().contains("last_result=suppressed_no_motor"))
        } finally {
            controller.close()
        }
    }

    @Test
    fun `switch off and tablet terminal suppress before rumble`() {
        val logger = RecordingLogger()
        val hub = DesktopGamepadHub(null, logger, { it() })
        hub.setFakeConnected(true)

        val offController = DesktopHapticsController(
            logger,
            TerminalType.HANDHELD,
            DesktopHapticsVibrator(hub, logger, ManualScheduler()::schedule)
        )
        try {
            val outcome = offController.trigger(HapticsEvent.STOP_CONFIRMED, enabled = false)
            assertFalse(outcome.accepted)
            assertEquals(HapticsSuppressReason.DISABLED, outcome.suppressedReason)
            assertTrue(offController.statusLine().contains("last_result=suppressed_disabled"))
        } finally {
            offController.close()
        }

        val tabletController = DesktopHapticsController(
            logger,
            TerminalType.TABLET,
            DesktopHapticsVibrator(hub, logger, ManualScheduler()::schedule)
        )
        try {
            val outcome = tabletController.trigger(HapticsEvent.STOP_CONFIRMED, enabled = true)
            assertFalse(outcome.accepted)
            assertEquals(HapticsSuppressReason.TABLET, outcome.suppressedReason)
            assertTrue(tabletController.statusLine().contains("last_result=suppressed_tablet"))
        } finally {
            tabletController.close()
        }
        assertFalse(logger.lines.any { it.contains("FakeRumble") })
    }

    @Test
    fun `desktop warning toast triggers fail or block haptics and normal toast does not`() {
        val logger = RecordingLogger()
        val hub = DesktopGamepadHub(null, logger, { it() })
        hub.setFakeConnected(true)
        val haptics = DesktopHapticsController(
            logger,
            TerminalType.HANDHELD,
            DesktopHapticsVibrator(hub, logger, ManualScheduler()::schedule)
        )
        val dir = Files.createTempDirectory("rp-desktop-toast-haptics")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val profile = windowProfiles.first { it.id == "handheld" }
        val session = DesktopWindowSession(profile, dir)
        val controller = DesktopSessionController(
            session = session,
            profile = profile,
            scope = scope,
            hapticsController = haptics
        )
        try {
            controller.showToast("普通提示")
            assertTrue(haptics.statusLine().contains("last_event=none"))

            controller.showToast("警告提示", warning = true)
            assertTrue(haptics.statusLine().contains("last_event=state_fail_or_block"))
            assertTrue(haptics.statusLine().contains("last_result=vibrated"))
            assertTrue(logger.lines.any { it.contains("FakeRumble") })

            // 关闭振动开关后 warning toast 走统一策略静默降级。
            controller.setHapticsEnabled(false)
            controller.showToast("再次警告", warning = true)
            assertTrue(haptics.statusLine().contains("last_result=suppressed_disabled"))
        } finally {
            controller.closeDesktopExtras()
            haptics.close()
            hub.close()
            scope.cancel()
            dir.toFile().deleteRecursively()
        }
    }
}
