// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.command

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BatteryCommandHandlerTest {

    private class FakeBackend(
        var realSoc: Float? = 82.4f,
        var injectedSoc: Float? = null
    ) : BatteryCommandBackend {
        override fun snapshot(): BatteryCommandSnapshot? = BatteryCommandSnapshot(
            realSoc = realSoc,
            injectedSoc = injectedSoc,
            effectiveSoc = injectedSoc ?: realSoc?.takeIf { it.isFinite() && it >= 0f }
        )

        override fun setInjected(percent: Float) {
            injectedSoc = percent
        }

        override fun clearInjected() {
            injectedSoc = null
        }
    }

    private fun router(backend: BatteryCommandBackend): CommandRouter =
        CommandRouter("entry", BatteryCommandHandler(backend).specs())

    private fun dispatch(backend: BatteryCommandBackend, line: String): CommandReply =
        router(backend).dispatch(Argv.split(line))

    @Test
    fun statusReportsRealInjectedAndEffectiveSoc() {
        val backend = FakeBackend(realSoc = 82.4f)
        assertEquals(
            "real_soc=82.4 injected_soc=none effective_soc=82.4 source=real",
            dispatch(backend, "battery status").body
        )

        val injected = dispatch(backend, "battery set 9.5")
        assertEquals(CommandReply.OK, injected.code)
        assertEquals(
            "real_soc=82.4 injected_soc=9.5 effective_soc=9.5 source=injected",
            injected.body
        )
        assertEquals(9.5f, backend.injectedSoc)

        val cleared = dispatch(backend, "battery clear")
        assertEquals(CommandReply.OK, cleared.code)
        assertEquals(
            "real_soc=82.4 injected_soc=none effective_soc=82.4 source=real",
            cleared.body
        )
    }

    @Test
    fun unavailableRealSocIsShownTruthfullyAsNone() {
        val backend = FakeBackend(realSoc = -1f)
        val reply = dispatch(backend, "battery status")
        assertEquals(CommandReply.OK, reply.code)
        assertEquals(
            "real_soc=none injected_soc=none effective_soc=none source=unavailable",
            reply.body
        )
    }

    @Test
    fun statusWithoutAppSessionIsNotReady() {
        val backend = object : BatteryCommandBackend {
            override fun snapshot(): BatteryCommandSnapshot? = null
            override fun setInjected(percent: Float) = Unit
            override fun clearInjected() = Unit
        }
        assertEquals(CommandReply.NOT_READY, dispatch(backend, "battery status").code)
        assertEquals(CommandReply.NOT_READY, dispatch(backend, "battery set 15").code)
        assertEquals(CommandReply.NOT_READY, dispatch(backend, "battery clear").code)
    }

    @Test
    fun invalidArgsAreRejectedWithoutChangingInjectedState() {
        val backend = FakeBackend()
        assertEquals(CommandReply.BAD_ARGS, dispatch(backend, "battery status extra").code)
        assertEquals(CommandReply.BAD_ARGS, dispatch(backend, "battery set").code)
        assertEquals(CommandReply.BAD_ARGS, dispatch(backend, "battery set abc").code)
        assertEquals(CommandReply.BAD_ARGS, dispatch(backend, "battery set -1").code)
        assertEquals(CommandReply.BAD_ARGS, dispatch(backend, "battery set 101").code)
        assertEquals(CommandReply.BAD_ARGS, dispatch(backend, "battery set 15 extra").code)
        assertEquals(CommandReply.BAD_ARGS, dispatch(backend, "battery clear extra").code)
        assertEquals(null, backend.injectedSoc)
    }

    @Test
    fun helpListsBatteryCommands() {
        val help = router(FakeBackend()).help(listOf("battery"))
        assertEquals(CommandReply.OK, help.code)
        assertTrue(help.body.contains("battery status"))
        assertTrue(help.body.contains("battery set <0..100>"))
        assertTrue(help.body.contains("battery clear"))
    }
}
