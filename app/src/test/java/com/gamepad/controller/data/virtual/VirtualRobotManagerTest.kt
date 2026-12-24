// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.virtual

import com.gamepad.controller.data.auth.PairingColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class VirtualRobotManagerTest {

    private class MemoryStorage(var value: String? = null) : VirtualRobotStorage {
        override fun read(): String? = value
        override fun write(json: String) {
            value = json
        }
    }

    private class StepRandom : Random() {
        private var next = 1
        override fun nextBits(bitCount: Int): Int {
            if (bitCount == 0) return 0
            val mask = if (bitCount >= 31) Int.MAX_VALUE else (1 shl bitCount) - 1
            val value = next and mask
            next += 1
            return value
        }
    }

    private fun manager(
        storage: MemoryStorage = MemoryStorage(),
        now: () -> Long = { 1_000L }
    ): VirtualRobotManager = VirtualRobotManager(storage, now, StepRandom())

    @Test
    fun `add auto creates persistent color prompt and default model`() {
        val storage = MemoryStorage()
        val robots = manager(storage)
        val profile = robots.add("客厅")

        assertEquals("1", profile.id)
        assertEquals("客厅", profile.name)
        assertEquals("RP1.3", profile.model)
        assertEquals(VirtualMethods.COLOR, profile.pairingMethod)
        assertEquals(4, profile.pairingColors.size)
        assertTrue(profile.pairingColors.all { it in PairingColors.ORDER })
        assertTrue(profile.pairingCode.matches(Regex("""\d{6}""")))
        assertTrue(profile.pairingSessionId.isNotBlank())
        assertNotNull(storage.value)

        val reloaded = manager(storage)
        val restored = reloaded.get("1")!!
        assertEquals(profile.pairingColors, restored.pairingColors)
        assertEquals(profile.pairingCode, restored.pairingCode)
        assertEquals(profile.pairingSessionId, restored.pairingSessionId)
    }

    @Test
    fun `blank add uses default name`() {
        val robots = manager()
        assertEquals("虚拟机器人 1", robots.add("").name)
        assertEquals("虚拟机器人 2", robots.add("   ").name)
    }

    @Test
    fun `name validation rejects empty and too long`() {
        val robots = manager()
        assertNotNull(robots.validateName(""))
        assertNotNull(robots.validateName("  "))
        assertNotNull(robots.validateName("一".repeat(VirtualTargets.NAME_MAX_LENGTH + 1)))
        assertNull(robots.validateName("一".repeat(VirtualTargets.NAME_MAX_LENGTH)))
    }

    @Test
    fun `multiple robots rename remove clear and display prefix`() {
        val robots = manager()
        val first = robots.add("甲")
        val second = robots.add("乙")
        assertEquals(listOf("1", "2"), robots.all().map { it.id })

        val renamed = robots.rename(second.id, "客厅")!!
        assertEquals("客厅", renamed.name)
        assertEquals("虚拟 · 客厅", robots.identity(VirtualTargets.host(second.id))!!.hostname)

        assertTrue(robots.remove(first.id))
        assertNull(robots.get(first.id))
        assertTrue(robots.remove(second.id))
        assertTrue(robots.all().isEmpty())

        robots.add("甲")
        assertEquals(1, robots.clear().size)
        assertTrue(robots.all().isEmpty())
    }

    @Test
    fun `refresh prompt changes challenge but keeps session and resets attempts`() {
        val robots = manager()
        val profile = robots.add("甲")
        val session = robots.startSession(VirtualTargets.host(profile.id), VirtualMethods.COLOR)!!
        val wrong = List(4) { PairingColors.RED }
        val failed = robots.verifyColors(VirtualTargets.host(profile.id), session.sessionId, wrong)
        assertTrue(failed is VirtualVerifyResult.Failure)
        assertEquals(5, (failed as VirtualVerifyResult.Failure).remainingAttempts)

        val refreshed = robots.refreshPrompt(profile.id)!!
        assertEquals(profile.pairingSessionId, refreshed.pairingSessionId)
        assertEquals(0, refreshed.pairingAttempts)
        assertNotEquals(profile.pairingColors, refreshed.pairingColors)

        val ok = robots.verifyColors(
            VirtualTargets.host(profile.id),
            session.sessionId,
            refreshed.pairingColors
        )
        assertTrue(ok is VirtualVerifyResult.Ok)
    }

    @Test
    fun `switching method starts code session and verifies code`() {
        val robots = manager()
        val host = VirtualTargets.host(robots.add("甲").id)
        val color = robots.startSession(host, VirtualMethods.COLOR)!!
        val code = robots.startSession(host, VirtualMethods.CODE)!!
        assertEquals(VirtualMethods.CODE, code.method)
        assertNotEquals(color.sessionId, code.sessionId)
        assertTrue(code.prompt.pairingCode.matches(Regex("""\d{6}""")))

        val invalid = robots.verifyCode(host, code.sessionId, "000000".takeIf { it != code.prompt.pairingCode } ?: "111111")
        assertTrue(invalid is VirtualVerifyResult.Failure)
        val ok = robots.verifyCode(host, code.sessionId, code.prompt.pairingCode)
        assertTrue(ok is VirtualVerifyResult.Ok)
    }

    @Test
    fun `about and identity reflect fixed model prefix and capabilities`() {
        val robots = manager()
        val profile = robots.add("卧室")
        val host = VirtualTargets.host(profile.id)

        val identity = robots.identity(host)!!
        assertEquals("RP1.3", identity.model)
        assertEquals("虚拟 · 卧室", identity.hostname)
        assertEquals(2, identity.protocolVersion)
        assertTrue(identity.features.containsAll(VirtualTargets.FEATURES))
        assertTrue(identity.features.contains("pair-color-v1"))

        val full = robots.fullAbout(host)!!
        assertEquals("RP1.3", full.identity.model)
        assertEquals("虚拟 · 卧室", full.identity.hostname)
        assertNull(full.firmwareVersion)
        assertEquals(VirtualTargets.serial(profile.id), full.identity.serial)

        val pub = robots.publicAbout(host)!!
        assertEquals("RP1.3", pub.model)
        assertEquals(VirtualTargets.FEATURES, pub.features)
        assertNull(robots.fullAbout("virtual://missing"))
    }

    @Test
    fun `debug state defaults and updates per robot`() {
        val robots = manager()
        val id = robots.add("甲").id
        assertFalse(robots.debug(id).connected)
        robots.updateDebug(id) { it.copy(connected = true, frameCount = 3, lease = "HELD") }
        assertEquals(3L, robots.debug(id).frameCount)
        assertTrue(robots.debug(id).connected)
        assertEquals("HELD", robots.debug(id).lease)
    }
}
