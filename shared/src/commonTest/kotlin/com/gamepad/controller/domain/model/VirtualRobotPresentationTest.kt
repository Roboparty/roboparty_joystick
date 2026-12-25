// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

import com.gamepad.controller.data.virtual.VirtualRobotDebugState
import com.gamepad.controller.data.virtual.VirtualRobotManager
import com.gamepad.controller.data.virtual.VirtualRobotProfile
import com.gamepad.controller.data.virtual.VirtualRobotStorage
import com.gamepad.controller.data.virtual.VirtualTargets
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.random.Random

private class MemoryVirtualStorage(var value: String? = null) : VirtualRobotStorage {
    override fun read(): String? = value
    override fun write(json: String) {
        value = json
    }
}

class VirtualRobotPresentationTest {

    private fun manager(storage: MemoryVirtualStorage = MemoryVirtualStorage()) =
        VirtualRobotManager(storage, { 1_000L }, Random(5))

    @Test
    fun `candidates follow developer mode and paired lookup`() {
        val robots = manager()
        val first = robots.add("客厅")
        val second = robots.add("实验室")

        val hidden = VirtualRobotPresentation.candidates(
            developerModeEnabled = false,
            profiles = robots.all(),
            isPaired = { it.id == first.id }
        )
        assertTrue(hidden.isEmpty())

        val visible = VirtualRobotPresentation.candidates(
            developerModeEnabled = true,
            profiles = robots.all(),
            isPaired = { it.id == first.id }
        )
        assertEquals(listOf("1", "2"), visible.map { it.id })
        assertEquals(listOf("客厅", "实验室"), visible.map { it.name })
        assertTrue(visible.first().paired)
        assertFalse(visible.last().paired)
        assertEquals(second.id, visible.last().id)
    }

    @Test
    fun `discovery pins virtual candidates hide on empty candidates and keeps paired marker`() {
        val robots = manager()
        val first = robots.add("客厅")
        robots.add("实验室")
        val candidates = VirtualRobotPresentation.candidates(
            developerModeEnabled = true,
            profiles = robots.all(),
            isPaired = { it.id == first.id }
        )

        var state = DeviceDiscoveryReducer.reduce(
            DiscoveryUiState(),
            DiscoveryEvent.Reset(apSupported = true, virtualRobots = candidates)
        ).state
        state = DeviceDiscoveryReducer.reduce(
            state,
            DiscoveryEvent.StartScan
        ).state
        assertEquals(listOf("virtual://1", "virtual://2"), state.devices.map { it.key })
        val paired = state.devices.first()
        assertEquals("虚拟 · 客厅", paired.ssid)
        assertTrue(paired.paired)
        assertEquals(DiscoveryCopy.VIRTUAL_CONNECTION, paired.signalLabel)

        val failed = DeviceDiscoveryReducer.reduce(
            state,
            DiscoveryEvent.ScanFailed(com.gamepad.controller.data.network.WifiFailureReason.WIFI_DISABLED)
        ).state
        assertEquals(listOf("virtual://1", "virtual://2"), failed.devices.map { it.key })
        assertEquals(DiscoveryScanPhase.ERROR, failed.scanPhase)

        val hidden = DeviceDiscoveryReducer.reduce(
            failed,
            DiscoveryEvent.VirtualCandidatesChanged(emptyList())
        ).state
        assertTrue(hidden.devices.isEmpty())
        assertNull(hidden.expandedSsid)

        val clicked = DeviceDiscoveryReducer.reduce(
            state,
            DiscoveryEvent.CardClick("virtual://1")
        ).state
        val connected = DeviceDiscoveryReducer.reduce(
            clicked,
            DiscoveryEvent.ConnectClick("virtual://1", savedPassword = null, robotConnected = false)
        )
        assertEquals(
            listOf(DiscoveryEffect.LaunchVirtualConnect("1", "虚拟 · 客厅")),
            connected.effects
        )
    }

    @Test
    fun `developer state maps debug and connected host per robot`() {
        val robots = manager()
        val profile = robots.add("卧室")
        val host = VirtualTargets.host(profile.id)
        robots.updateDebug(profile.id) { it.copy(connected = true, lease = "HELD", frameCount = 3) }

        val state = VirtualRobotPresentation.developerState(
            developerModeEnabled = true,
            showVirtualDebug = true,
            profiles = robots.all(),
            isPaired = { false },
            connectedHost = host,
            debugState = { robots.debug(it) }
        )
        val item = state.robots.single()
        assertTrue(state.enabled)
        assertTrue(item.connected)
        assertFalse(item.paired)
        assertEquals("虚拟 · 卧室", item.displayName)
        assertEquals("HELD", item.debug?.lease)
        assertEquals(3L, item.debug?.frameCount)

        val hiddenDebug = VirtualRobotPresentation.developerState(
            developerModeEnabled = true,
            showVirtualDebug = false,
            profiles = robots.all(),
            isPaired = { true },
            connectedHost = "192.168.60.1",
            debugState = { robots.debug(it) }
        )
        assertNull(hiddenDebug.robots.single().debug)
        assertTrue(hiddenDebug.robots.single().paired)
        assertFalse(hiddenDebug.robots.single().connected)
    }

    @Test
    fun `manager round trips profiles through shared storage contract`() {
        val storage = MemoryVirtualStorage()
        val first = manager(storage)
        val added = first.add("书房")
        assertNotNull(storage.value)
        assertEquals("RP1.3", added.model)
        val reloaded = manager(storage)
        assertEquals("书房", reloaded.get(added.id)?.name)
        assertEquals(added.pairingCode, reloaded.get(added.id)?.pairingCode)
        assertEquals(added.pairingColors, reloaded.get(added.id)?.pairingColors)
    }
}
