// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation

import com.gamepad.controller.data.service.VirtualControlChannel
import com.gamepad.controller.data.virtual.VirtualRobotManager
import com.gamepad.controller.data.virtual.VirtualRobotStorage
import com.gamepad.controller.data.virtual.VirtualTargets
import com.gamepad.controller.domain.model.ConfirmFlowState
import com.gamepad.controller.domain.model.ControlMotionKind
import com.gamepad.controller.domain.model.ControlWorkspacePolicy
import com.gamepad.controller.domain.model.LeaseState
import com.gamepad.controller.domain.model.ProtectionState
import com.gamepad.controller.domain.model.RobotBodyState
import com.gamepad.controller.domain.model.StopFeedbackMode
import com.gamepad.controller.domain.model.StopFeedbackUiFactory
import com.gamepad.controller.domain.model.StopSafetyPolicy
import com.gamepad.controller.domain.model.StopStage
import com.gamepad.controller.domain.model.TakeoverStatus
import com.gamepad.controller.platform.AppClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private fun awaitCondition(timeoutMs: Long = 3_000L, condition: () -> Boolean) {
    val start = System.currentTimeMillis()
    while (!condition()) {
        if (System.currentTimeMillis() - start > timeoutMs) {
            error("condition not met within ${timeoutMs}ms")
        }
        Thread.sleep(10L)
    }
}

class VirtualInjectionControlTest {

    private class MemoryStorage : VirtualRobotStorage {
        var value: String? = null
        override fun read(): String? = value
        override fun write(json: String) {
            value = json
        }
    }

    private object TestClock : AppClock {
        private val origin = System.nanoTime()
        override fun uptimeMs(): Long = (System.nanoTime() - origin) / 1_000_000L
        override fun nowMs(): Long = System.currentTimeMillis()
    }

    private class Harness {
        val robots = VirtualRobotManager(MemoryStorage(), { 1_000L }, Random(3))
        val channel: VirtualControlChannel
        val controller: RobotControlController
        val toasts = java.util.concurrent.CopyOnWriteArrayList<String>()
        var confirm = ConfirmFlowState(
            connected = true,
            validated = true,
            confirmedInCurrentConnection = true,
            inSession = true
        )

        init {
            robots.add("客厅")
            channel = VirtualControlChannel(robots)
            controller = RobotControlController(
                channel = channel,
                scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
                clock = TestClock,
                confirmState = { confirm },
                updateConfirmState = { confirm = it },
                isControlRoute = { true },
                safetyModalVisible = { false },
                inSession = { confirm.inSession },
                skillBusy = { false },
                onToast = { message, _ -> toasts += message },
                sendIntervalMs = 5L
            )
        }

        fun connect() {
            runBlocking { channel.connect(VirtualTargets.host("1"), VirtualTargets.DEFAULT_PORT) }
            awaitCondition { controller.state.value.leaseState == LeaseState.HELD && controller.state.value.connected }
        }

        fun close() {
            controller.close()
            channel.destroy()
        }
    }

    @Test
    fun `protection stale unknown lease takeover and inference injection drive workspace UI`() {
        val h = Harness()
        try {
            h.connect()
            val ch = h.channel
            val cc = h.controller
            awaitCondition { cc.currentControlWorkspaceUi().canDrive }
            assertEquals(
                ControlMotionKind.FOLLOW,
                ControlWorkspacePolicy.modeUi(
                    ch.skillState.value?.toBuilder()?.setActivePolicy("soft")?.build()
                ).motion
            )
            assertTrue(cc.currentControlWorkspaceUi().canDrive)

            ch.simSetProtection("1", "protecting")
            awaitCondition { cc.state.value.protectionState == ProtectionState.PROTECTING }
            var ui = cc.currentControlWorkspaceUi()
            assertFalse(ui.canDrive)
            assertNotNull(ui.protection)
            assertTrue(ui.protection!!.title.contains("报错保护"))
            assertTrue(ui.alert!!.contains("报错保护处理中"))

            ch.simSetProtection("1", "protect_failed")
            awaitCondition { cc.state.value.protectionState == ProtectionState.PROTECT_FAILED }
            ui = cc.currentControlWorkspaceUi()
            assertTrue(ui.protection!!.title.contains("保护失败"))
            assertTrue(ui.protection!!.danger)
            assertTrue(ui.rejectReason!!.contains("失能失败"))

            ch.simSetProtection("1", "none")
            awaitCondition { cc.state.value.protectionState == ProtectionState.NONE }
            awaitCondition { cc.currentControlWorkspaceUi().canDrive }

            ch.simSetStateFault("1", com.gamepad.controller.data.virtual.VirtualStateFault.STALE)
            awaitCondition { cc.state.value.skillState?.stale == true }
            ui = cc.currentControlWorkspaceUi()
            assertFalse(ui.canDrive)
            assertTrue(ui.staleSyncing)
            assertTrue(ui.body.state == RobotBodyState.STALE)

            ch.simSetStateFault("1", com.gamepad.controller.data.virtual.VirtualStateFault.UNKNOWN)
            awaitCondition { cc.currentControlWorkspaceUi().body.state == RobotBodyState.UNKNOWN }
            ui = cc.currentControlWorkspaceUi()
            assertTrue(ui.stateErrorVisible)
            assertTrue(ui.alert!!.contains("状态未知"))
            assertFalse(ui.canDrive)

            ch.simSetStateFault("1", com.gamepad.controller.data.virtual.VirtualStateFault.NONE)
            awaitCondition { cc.currentControlWorkspaceUi().canDrive }

            ch.simLease("1", "BUSY")
            awaitCondition { cc.state.value.leaseState == LeaseState.BUSY }
            ui = cc.currentControlWorkspaceUi()
            assertFalse(ui.canDrive)
            assertEquals(
                com.gamepad.controller.domain.model.ControlLeaseUiPolicy.BUSY_BY_OTHER_MESSAGE,
                ui.rejectReason
            )
            cc.requestControl()
            awaitCondition { cc.state.value.leaseState == LeaseState.HELD }

            ch.simLease("1", "LOST")
            awaitCondition { cc.state.value.leaseState == LeaseState.LOST }
            assertEquals(
                com.gamepad.controller.domain.model.ControlLeaseUiPolicy.NO_LEASE_MESSAGE,
                cc.currentControlWorkspaceUi().rejectReason
            )
            cc.requestControl()
            awaitCondition { cc.currentControlWorkspaceUi().canDrive }

            val request = ch.simTakeoverRequest("1", "平板", "t-1")
            assertNotNull(request)
            awaitCondition { cc.state.value.takeoverRequest?.requestId == "t-1" }
            cc.respondTakeover("t-1", accept = true)
            awaitCondition { cc.state.value.takeoverRequest == null }
            assertEquals(LeaseState.IDLE, cc.state.value.leaseState)
            assertEquals(TakeoverStatus.ACCEPTED, cc.state.value.takeoverOutcome?.status)
            cc.requestControl()
            awaitCondition { cc.state.value.takeoverOutcome == null && cc.state.value.leaseState == LeaseState.HELD }

            ch.simInferenceStop("1")
            awaitCondition { cc.state.value.skillState?.state == "reset" }
            assertFalse(cc.currentControlWorkspaceUi().canDrive)
            ch.simInferenceStart("1", "amp")
            awaitCondition {
                cc.state.value.skillState?.state == "inference" &&
                    cc.state.value.skillState?.activePolicy == "amp"
            }
            ch.simInferencePolicy("1", "soft")
            awaitCondition { cc.state.value.skillState?.activePolicy == "soft" }
            assertEquals(ControlMotionKind.FOLLOW, cc.currentControlWorkspaceUi().mode.motion)
            awaitCondition { cc.currentControlWorkspaceUi().canDrive }

            // 技能播放锁定摇杆，完成保持末帧，中止后恢复。
            ch.simSetSkillCatalog("1", listOf("wave/motion/wave"))
            val result = runBlocking { ch.executeSkill("wave/motion/wave") }
            assertTrue(result?.accepted == true)
            awaitCondition { cc.currentControlWorkspaceUi().rejectReason?.contains("动作执行中") == true }
            assertFalse(cc.currentControlWorkspaceUi().canDrive)
            ch.simSkillComplete("1")
            awaitCondition { cc.state.value.skillState?.playbackProgress == 1f }
            assertTrue(cc.currentControlWorkspaceUi().rejectReason?.contains("动作执行中") == true)
            ch.simAbortSkill("1")
            awaitCondition { cc.state.value.skillState?.activeSkill.isNullOrEmpty() }
            awaitCondition { cc.currentControlWorkspaceUi().canDrive }
        } finally {
            h.close()
        }
    }

    @Test
    fun `stop failure unreachable and link drop recovery update stop UI`() {
        val h = Harness()
        try {
            h.connect()
            val ch = h.channel
            val cc = h.controller
            awaitCondition { cc.currentControlWorkspaceUi().canDrive }

            ch.simSetStopMode("1", com.gamepad.controller.data.virtual.VirtualStopMode.FAIL)
            assertTrue(cc.requestExternalStop())
            awaitCondition { cc.stopFeedback.value.stage == StopStage.UNCONFIRMED }
            var stopUi = StopFeedbackUiFactory.derive(cc.stopFeedback.value, connected = true)
            assertEquals(StopFeedbackMode.UNCONFIRMED, stopUi.mode)
            assertTrue(cc.currentControlWorkspaceUi().alert!!.contains("未收到停止确认"))
            assertFalse(cc.currentControlWorkspaceUi().canDrive)

            ch.simSetStopMode("1", com.gamepad.controller.data.virtual.VirtualStopMode.NORMAL)
            assertTrue(cc.requestExternalStop())
            awaitCondition { cc.stopFeedback.value.stage == StopStage.CONFIRMED }
            stopUi = StopFeedbackUiFactory.derive(cc.stopFeedback.value, connected = true)
            assertEquals(StopFeedbackMode.CONFIRMED, stopUi.mode)
            assertTrue(cc.stopFeedback.value.stoppedLocked)
            cc.releaseEstop()
            awaitCondition {
                cc.stopFeedback.value.stage == StopStage.IDLE &&
                    cc.state.value.leaseState == LeaseState.HELD
            }

            ch.simSetStopMode("1", com.gamepad.controller.data.virtual.VirtualStopMode.UNREACHABLE)
            assertFalse(cc.requestExternalStop())
            awaitCondition { cc.stopFeedback.value.unreachable }
            stopUi = StopFeedbackUiFactory.derive(cc.stopFeedback.value, connected = true)
            assertEquals(StopFeedbackMode.UNREACHABLE, stopUi.mode)
            assertEquals("无法送达", StopSafetyPolicy.stopButtonLabel(true, cc.stopFeedback.value))

            ch.simSetStopMode("1", com.gamepad.controller.data.virtual.VirtualStopMode.NORMAL)
            assertTrue(cc.requestExternalStop())
            awaitCondition { cc.stopFeedback.value.stage == StopStage.CONFIRMED }
            cc.releaseEstop()
            awaitCondition {
                cc.stopFeedback.value.stage == StopStage.IDLE &&
                    cc.currentControlWorkspaceUi().canDrive
            }

            assertTrue(ch.simDropLink("1"))
            awaitCondition { !cc.state.value.connected && cc.state.value.stateUnknown }
            var ui = cc.currentControlWorkspaceUi()
            assertFalse(ui.canDrive)
            assertTrue(ui.stateErrorVisible)
            assertTrue(ui.alert!!.contains("连接已中断"))
            assertTrue(StopFeedbackUiFactory.derive(cc.stopFeedback.value, connected = false).unreachable)
            assertEquals("无法送达", StopSafetyPolicy.stopButtonLabel(false, cc.stopFeedback.value))

            assertTrue(ch.simRestoreLink("1"))
            awaitCondition {
                cc.state.value.connected && !cc.state.value.stateUnknown &&
                    cc.state.value.leaseState == LeaseState.HELD
            }
            awaitCondition { cc.currentControlWorkspaceUi().canDrive }
            ui = cc.currentControlWorkspaceUi()
            assertTrue(ui.canDrive)
            assertNull(ui.alert)
            assertNull(cc.state.value.takeoverRequest)
        } finally {
            h.close()
        }
    }
}
