// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.service

import com.gamepad.controller.data.model.enums.ConnectionStatus
import com.gamepad.controller.data.model.packet.ControlPacket
import com.gamepad.controller.data.virtual.VirtualRobotManager
import com.gamepad.controller.data.virtual.VirtualRobotStorage
import com.gamepad.controller.data.virtual.VirtualStateFault
import com.gamepad.controller.data.virtual.VirtualStopMode
import com.gamepad.controller.data.virtual.VirtualTargets
import com.gamepad.controller.domain.model.LeaseState
import com.gamepad.controller.domain.model.ProtectionStatePolicy
import com.gamepad.controller.domain.model.RobotBodyState
import com.gamepad.controller.domain.model.RobotBodyStateMapper
import com.gamepad.controller.domain.model.TakeoverStatus
import com.gamepad.controller.domain.service.StopReceipt
import com.gamepad.controller.domain.service.StopReceiptStage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VirtualControlChannelSimulationTest {

    private class MemoryStorage : VirtualRobotStorage {
        var value: String? = null
        override fun read(): String? = value
        override fun write(json: String) {
            value = json
        }
    }

    private fun setup(): Pair<VirtualRobotManager, VirtualControlChannel> {
        val robots = VirtualRobotManager(MemoryStorage(), { 1_000L }, Random(3))
        robots.add("客厅")
        return robots to VirtualControlChannel(robots)
    }

    private fun packet(sequence: Long, btnA: Boolean = false, btnX: Boolean = false) =
        ControlPacket(
            timestamp = 1_000L + sequence,
            sequence = sequence,
            btnA = btnA,
            btnX = btnX
        )

    @Test
    fun `default normal state has no fake telemetry or skills until explicitly injected`() = runBlocking {
        val (robots, channel) = setup()
        channel.connect(VirtualTargets.host("1"), VirtualTargets.DEFAULT_PORT)
        try {
            assertNull(channel.telemetry.value)
            assertNull(channel.skillCatalog.value)
            assertEquals("inference", channel.skillState.value?.state)
            assertEquals("default", channel.skillState.value?.activePolicy)
            assertFalse(channel.skillState.value!!.stale)
            assertEquals("", channel.skillState.value!!.protectState)
            assertEquals(VirtualStopMode.NORMAL, channel.simSnapshot("1").stopMode)
            assertEquals("none", robots.debug("1").protection)
            assertEquals("none", robots.debug("1").telemetry)
            assertEquals("catalog=0 idle", robots.debug("1").skill)
        } finally {
            channel.destroy()
        }
    }

    @Test
    fun `telemetry battery imu motors are injected cleared and reflected in debug snapshot`() = runBlocking {
        val (robots, channel) = setup()
        channel.connect(VirtualTargets.host("1"), VirtualTargets.DEFAULT_PORT)
        try {
            channel.simSetBattery("1", soc = 14.5f, voltage = 47.8f, current = -2.2f, temp = 35.5f)
            channel.simSetImu("1", roll = 0f, pitch = 0f, yaw = 30f, temp = 28f)
            channel.simSetMotors("1", count = 4, temp = 41f, errorCode = 5, mode = 1)
            val telemetry = channel.telemetry.value
            assertNotNull(telemetry)
            assertEquals(14.5f, telemetry.battery?.soc)
            assertEquals(47.8f, telemetry.battery?.voltage)
            assertEquals(-2.2f, telemetry.battery?.current)
            assertEquals(35.5f, telemetry.battery?.temp)
            assertEquals(30f, telemetry.imu?.euler?.yaw ?: 0f, 0.5f)
            assertEquals(4, telemetry.motors.size)
            assertEquals(4, telemetry.motorCount)
            assertEquals(5, telemetry.motors.first().errorCode)
            assertEquals(41f, telemetry.motors.first().temperature)
            val snapshot = channel.simSnapshot("1")
            assertEquals(14.5f, snapshot.telemetry.battery?.soc)
            assertTrue(robots.debug("1").telemetry.contains("battery=soc=14.5"))
            assertTrue(robots.debug("1").telemetry.contains("motors=4/4"))

            channel.simClearTelemetry("1")
            assertNull(channel.telemetry.value)
            assertEquals("none", robots.debug("1").telemetry)
        } finally {
            channel.destroy()
        }
    }

    @Test
    fun `skill catalog execute progress complete abort and error codes`() = runBlocking {
        val (robots, channel) = setup()
        channel.connect(VirtualTargets.host("1"), VirtualTargets.DEFAULT_PORT)
        try {
            // 没有目录时拒绝执行。
            val noCatalog = channel.executeSkill("wave/motion/wave")
            assertNotNull(noCatalog)
            assertFalse(noCatalog.accepted)
            assertEquals(21, noCatalog.code)

            channel.simSetSkillCatalog("1", listOf("wave/motion/wave", "reach/motion/reach"))
            assertEquals(2, channel.skillCatalog.value?.entriesCount)
            assertEquals(
                listOf("wave/motion/wave", "reach/motion/reach"),
                channel.skillState.value?.executableSkillsList
            )
            val unknown = channel.executeSkill("dance0/motion/dance0")
            assertEquals(20, unknown?.code)
            val started = channel.executeSkill("wave/motion/wave")
            assertNotNull(started)
            assertTrue(started.accepted)
            assertEquals(0, started.code)
            assertEquals("wave/motion/wave", channel.skillState.value?.activeSkill)
            assertEquals(0f, channel.skillState.value?.playbackProgress)
            assertTrue(robots.debug("1").skill.contains("active=wave/motion/wave"))

            val busy = channel.executeSkill("reach/motion/reach")
            assertEquals(23, busy?.code)
            assertTrue(channel.simSkillProgress("1", 0.4f))
            assertEquals(0.4f, channel.skillState.value?.playbackProgress)
            assertTrue(channel.simSkillProgress("1", 1f))
            assertTrue(channel.skillState.value!!.activeSkill.isNotBlank())
            assertEquals(1f, channel.skillState.value?.playbackProgress)
            assertTrue(robots.debug("1").skill.contains("progress=1.00"))

            val aborted = channel.abortSkill()
            assertNotNull(aborted)
            assertTrue(aborted.accepted)
            assertEquals(0, aborted.code)
            assertEquals("", channel.skillState.value?.activeSkill)
            val abortEmpty = channel.abortSkill()
            assertEquals(21, abortEmpty?.code)

            // 非推理态不可执行。
            channel.simSetBodyState("1", "reset", null)
            val notInference = channel.executeSkill("wave/motion/wave")
            assertEquals(1, notInference?.code)
        } finally {
            channel.destroy()
        }
    }

    @Test
    fun `link drop disconnects and restore reconnects with fresh normal state`() = runBlocking {
        val (robots, channel) = setup()
        channel.connect(VirtualTargets.host("1"), VirtualTargets.DEFAULT_PORT)
        try {
            assertTrue(channel.simDropLink("1"))
            assertFalse(channel.isConnected.value)
            assertEquals(ConnectionStatus.DISCONNECTED, channel.connectionStatus.value)
            assertNull(channel.status.value)
            assertNull(channel.skillState.value)
            assertNull(channel.telemetry.value)
            assertFalse(robots.debug("1").connected)
            assertEquals("dropped", robots.debug("1").link)
            assertTrue(channel.simSnapshot("1").linkDropped)

            assertTrue(channel.simRestoreLink("1"))
            assertTrue(channel.isConnected.value)
            assertEquals(ConnectionStatus.CONNECTED, channel.connectionStatus.value)
            assertEquals("inference", channel.skillState.value?.state)
            assertEquals("default", channel.skillState.value?.activePolicy)
            assertTrue(channel.checkTokenValidity())
            assertTrue(robots.debug("1").connected)
            assertEquals("up", robots.debug("1").link)
        } finally {
            channel.destroy()
        }
    }

    @Test
    fun `lease lost busy and takeover injection persist until explicit request or response`() = runBlocking {
        val (robots, channel) = setup()
        channel.connect(VirtualTargets.host("1"), VirtualTargets.DEFAULT_PORT)
        try {
            channel.sendControl(packet(1))
            assertEquals(LeaseState.HELD, channel.leaseState.value)
            val frames = robots.debug("1").frameCount

            channel.simLease("1", "LOST")
            assertEquals(LeaseState.LOST, channel.leaseState.value)
            assertFalse(channel.hasLease)
            // 50Hz 控制帧不能把注入的 LOST 自动抢回覆盖。
            channel.sendControl(packet(2))
            assertEquals(LeaseState.LOST, channel.leaseState.value)
            assertEquals(frames, robots.debug("1").frameCount)
            channel.requestControl()
            assertEquals(LeaseState.HELD, channel.leaseState.value)
            assertTrue(channel.hasLease)

            channel.simLease("1", "BUSY")
            assertEquals(LeaseState.BUSY, channel.leaseState.value)
            channel.sendControl(packet(3))
            assertEquals(LeaseState.BUSY, channel.leaseState.value)
            channel.requestControl()
            assertEquals(LeaseState.HELD, channel.leaseState.value)

            val request = channel.simTakeoverRequest("1", "平板", "take-1")
            assertNotNull(request)
            assertEquals("take-1", channel.takeoverRequest.value?.requestId)
            assertTrue(channel.respondTakeover("take-1", accept = true))
            assertNull(channel.takeoverRequest.value)
            assertEquals(LeaseState.IDLE, channel.leaseState.value)
            assertEquals(TakeoverStatus.ACCEPTED, channel.takeoverOutcome.value?.status)

            val outcome = channel.simTakeoverOutcome("1", TakeoverStatus.REJECTED, "r-2")
            assertEquals("r-2", outcome?.requestId)
            assertEquals(TakeoverStatus.REJECTED, channel.takeoverOutcome.value?.status)
            assertTrue(channel.simClearTakeover("1"))
            assertNull(channel.takeoverOutcome.value)

            channel.simLease("1", "RELEASE")
            assertEquals(LeaseState.IDLE, channel.leaseState.value)
            channel.requestControl()
            assertEquals(LeaseState.HELD, channel.leaseState.value)
        } finally {
            channel.destroy()
        }
    }

    @Test
    fun `state stale unknown protection inference and reset drive UI models`() = runBlocking {
        val (robots, channel) = setup()
        channel.connect(VirtualTargets.host("1"), VirtualTargets.DEFAULT_PORT)
        try {
            channel.simSetStateFault("1", VirtualStateFault.STALE)
            assertTrue(channel.skillState.value!!.stale)
            assertEquals(RobotBodyState.STALE, RobotBodyStateMapper.map(channel.skillState.value).state)
            // 重同步不清除显式注入的过期状态。
            channel.requestStateResync("r1")
            assertTrue(channel.skillState.value!!.stale)

            channel.simSetStateFault("1", VirtualStateFault.UNKNOWN)
            assertEquals("unknown", channel.skillState.value?.state)
            assertEquals(RobotBodyState.UNKNOWN, RobotBodyStateMapper.map(channel.skillState.value).state)
            channel.simSetStateFault("1", VirtualStateFault.NONE)
            assertFalse(channel.skillState.value!!.stale)
            assertEquals(RobotBodyState.INFERENCE, RobotBodyStateMapper.map(channel.skillState.value).state)

            channel.simSetProtection("1", "protect_failed")
            assertEquals("protect_failed", channel.skillState.value?.protectState)
            assertEquals(
                com.gamepad.controller.domain.model.ProtectionState.PROTECT_FAILED,
                ProtectionStatePolicy.fromSkillState(channel.skillState.value)
            )
            assertTrue(robots.debug("1").protection.contains("protect_failed"))
            channel.simSetProtection("1", "disabled")
            assertEquals("disabled", channel.skillState.value?.protectState)
            assertEquals("disabled", channel.skillState.value?.state)
            channel.simSetProtection("1", "none")
            assertEquals("", channel.skillState.value?.protectState)

            channel.simReset("1")
            assertEquals("inference", channel.skillState.value?.state)
            assertEquals("default", channel.skillState.value?.activePolicy)
            assertEquals("", channel.skillState.value?.protectState)

            val beforeStart = channel.status.value?.inference?.startedAtMs ?: 0L
            channel.simInferenceStop("1")
            assertEquals("reset", channel.skillState.value?.state)
            assertEquals("STATE_STOPPED", channel.status.value?.inference?.state?.name)
            assertFalse(channel.simInferencePolicy("1", "amp"))
            assertTrue(channel.simInferenceStart("1", "amp"))
            assertEquals("inference", channel.skillState.value?.state)
            assertEquals("amp", channel.skillState.value?.activePolicy)
            assertEquals("STATE_RUNNING", channel.status.value?.inference?.state?.name)
            assertNotEquals(beforeStart, channel.status.value?.inference?.startedAtMs)
            assertTrue(channel.simInferencePolicy("1", "soft"))
            assertEquals("soft", channel.skillState.value?.activePolicy)
            val beforeRestart = channel.status.value?.inference?.startedAtMs ?: 0L
            channel.sendPolicyStart("amp")
            assertNotEquals(beforeRestart, channel.status.value?.inference?.startedAtMs)
            assertEquals("amp", channel.skillState.value?.activePolicy)
        } finally {
            channel.destroy()
        }
    }

    @Test
    fun `stop failure and unreachable injection change receipts and delivery`() = runBlocking {
        val (_, channel) = setup()
        channel.connect(VirtualTargets.host("1"), VirtualTargets.DEFAULT_PORT)
        try {
            channel.simSetStopMode("1", VirtualStopMode.FAIL)
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
            val failedReceipts = mutableListOf<StopReceipt>()
            val job = scope.launch {
                channel.stopReceipts.take(2).toList(failedReceipts)
            }
            assertTrue(channel.requestStop("stop-fail"))
            withTimeout(2_000L) {
                while (failedReceipts.size < 2) kotlinx.coroutines.delay(10)
            }
            job.cancel()
            assertEquals(StopReceiptStage.RECEIVED, failedReceipts[0].stage)
            assertEquals(StopReceiptStage.FAILED, failedReceipts[1].stage)
            assertEquals("virtual_stop_failed", failedReceipts[1].reason)
            assertFalse(channel.status.value!!.fieldsList.first { it.key == "control_stop_latched" }.value == "1")

            channel.simSetStopMode("1", VirtualStopMode.UNREACHABLE)
            assertFalse(channel.requestStop("stop-unreachable"))
            assertFalse(channel.sendEstop())

            channel.simSetStopMode("1", VirtualStopMode.NORMAL)
            val normalReceipts = mutableListOf<StopReceipt>()
            val job2 = scope.launch {
                channel.stopReceipts.take(2).toList(normalReceipts)
            }
            assertTrue(channel.requestStop("stop-ok"))
            withTimeout(2_000L) {
                while (normalReceipts.size < 2) kotlinx.coroutines.delay(10)
            }
            job2.cancel()
            assertEquals(StopReceiptStage.STOPPED, normalReceipts[1].stage)
            assertTrue(channel.clearEstop())
            assertEquals(LeaseState.HELD, channel.leaseState.value)
            scope.cancel()
        } finally {
            channel.destroy()
        }
    }
}
