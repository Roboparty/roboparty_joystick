// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.service

import com.gamepad.controller.data.model.enums.ConnectionStatus
import com.gamepad.controller.data.model.packet.ControlPacket
import com.gamepad.controller.data.virtual.VirtualRobotManager
import com.gamepad.controller.data.virtual.VirtualRobotStorage
import com.gamepad.controller.data.virtual.VirtualTargets
import com.gamepad.controller.domain.model.LeaseState
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class VirtualControlChannelTest {

    private class MemoryRobotStorage : VirtualRobotStorage {
        var value: String? = null
        override fun read(): String? = value
        override fun write(json: String) {
            value = json
        }
    }

    private fun setup(): Pair<VirtualRobotManager, VirtualControlChannel> {
        val robots = VirtualRobotManager(MemoryRobotStorage(), { 1_000L }, Random(3))
        robots.add("客厅")
        return robots to VirtualControlChannel(robots)
    }

    private fun packet(
        sequence: Long,
        btnA: Boolean = false,
        btnB: Boolean = false,
        btnX: Boolean = false
    ) = ControlPacket(
        timestamp = 1_000L + sequence,
        sequence = sequence,
        btnA = btnA,
        btnB = btnB,
        btnX = btnX
    )

    @Test
    fun `connect exposes virtual identity capabilities inference state and defaults`() = runBlocking {
        val (robots, channel) = setup()
        val host = VirtualTargets.host("1")
        channel.connect(host, VirtualTargets.DEFAULT_PORT)

        assertEquals(ConnectionStatus.CONNECTED, channel.connectionStatus.value)
        assertTrue(channel.isConnected.value)
        assertEquals("虚拟 · 客厅", channel.identity.value?.hostname)
        assertEquals("RP1.3", channel.identity.value?.model)
        assertEquals(2, channel.negotiatedProtocolVersion.value)
        assertTrue(channel.features.value.containsAll(VirtualTargets.FEATURES))
        assertTrue(channel.checkTokenValidity())
        assertEquals("inference", channel.skillState.value?.state)
        assertEquals("default", channel.skillState.value?.activePolicy)
        assertEquals("inference", robots.debug("1").bodyState)
        assertTrue(robots.debug("1").connected)
    }

    @Test
    fun `sendControl acquires lease records frame and release blocks further frames`() = runBlocking {
        val (robots, channel) = setup()
        val host = VirtualTargets.host("1")
        channel.connect(host, VirtualTargets.DEFAULT_PORT)
        assertEquals(LeaseState.IDLE, channel.leaseState.value)
        assertFalse(channel.hasLease)

        channel.sendControl(packet(1))
        assertEquals(LeaseState.HELD, channel.leaseState.value)
        assertTrue(channel.hasLease)
        assertEquals(1L, robots.debug("1").frameCount)
        assertTrue(robots.debug("1").lastInput.contains("keys=-"))

        channel.releaseControl()
        assertEquals(LeaseState.IDLE, channel.leaseState.value)
        channel.sendControl(packet(2))
        assertEquals(1L, robots.debug("1").frameCount)

        channel.requestControl()
        assertTrue(channel.hasLease)
        channel.sendControl(packet(3, btnA = true))
        assertEquals(2L, robots.debug("1").frameCount)
        assertTrue(robots.debug("1").lastInput.contains("keys=A"))
    }

    @Test
    fun `pulse buttons drive minimal body states for control and end control`() = runBlocking {
        val (_, channel) = setup()
        channel.connect(VirtualTargets.host("1"), VirtualTargets.DEFAULT_PORT)
        channel.sendControl(packet(1))
        assertEquals("inference", channel.skillState.value?.state)

        // B exits inference -> reset.
        channel.sendControl(packet(2, btnB = true))
        channel.sendControl(packet(3))
        assertEquals("reset", channel.skillState.value?.state)

        // B enters inference again.
        channel.sendControl(packet(4, btnB = true))
        channel.sendControl(packet(5))
        assertEquals("inference", channel.skillState.value?.state)

        // X disables from inference (end-control path).
        channel.sendControl(packet(6, btnX = true))
        channel.sendControl(packet(7))
        assertEquals("disabled", channel.skillState.value?.state)
        assertEquals("", channel.skillState.value?.activePolicy)
    }

    @Test
    fun `stop latches and clears and disconnect resets flows`() = runBlocking {
        val (robots, channel) = setup()
        val host = VirtualTargets.host("1")
        channel.connect(host, VirtualTargets.DEFAULT_PORT)
        channel.sendControl(packet(1))
        assertTrue(channel.requestStop("stop-1"))
        assertEquals(LeaseState.IDLE, channel.leaseState.value)
        assertFalse(channel.hasLease)
        assertEquals("1", channel.status.value?.fieldsList?.firstOrNull { it.key == "control_stop_latched" }?.value)

        assertTrue(channel.clearEstop())
        assertEquals("0", channel.status.value?.fieldsList?.firstOrNull { it.key == "control_stop_latched" }?.value)
        assertTrue(channel.hasLease)

        channel.disconnect()
        assertEquals(ConnectionStatus.DISCONNECTED, channel.connectionStatus.value)
        assertFalse(channel.isConnected.value)
        assertNull(channel.identity.value)
        assertNull(channel.skillState.value)
        assertFalse(robots.debug("1").connected)
        channel.destroy()
    }

    @Test
    fun `probe only finds existing virtual robots`() = runBlocking {
        val (_, channel) = setup()
        assertTrue(channel.probe(VirtualTargets.host("1"), 9000))
        assertFalse(channel.probe(VirtualTargets.host("missing"), 9000))
        assertFalse(channel.probe("192.168.1.1", 9000))
    }
}
