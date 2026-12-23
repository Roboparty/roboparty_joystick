// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.command

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HapticsCommandHandlerTest {

    private class FakeBackend(
        var enabled: Boolean? = true
    ) : HapticsCommandBackend {
        val setCalls = mutableListOf<Boolean>()

        override fun snapshot(): Boolean? = enabled

        override fun setEnabled(enabled: Boolean) {
            setCalls += enabled
            this.enabled = enabled
        }
    }

    private fun router(backend: HapticsCommandBackend): CommandRouter =
        CommandRouter("entry", HapticsCommandHandler(backend).specs())

    private fun dispatch(backend: HapticsCommandBackend, line: String): CommandReply =
        router(backend).dispatch(Argv.split(line))

    @Test
    fun helpListsHapticsCommands() {
        val help = router(FakeBackend()).help(listOf("haptics"))
        assertEquals(CommandReply.OK, help.code)
        assertTrue(help.body.contains("haptics status"))
        assertTrue(help.body.contains("haptics set <on|off>"))
    }

    @Test
    fun statusFormatsOnAndOffFromSharedState() {
        val on = dispatch(FakeBackend(enabled = true), "haptics status")
        assertEquals(CommandReply.OK, on.code)
        assertEquals("enabled=1 state=on", on.body)

        val off = dispatch(FakeBackend(enabled = false), "haptics status")
        assertEquals(CommandReply.OK, off.code)
        assertEquals("enabled=0 state=off", off.body)
    }

    @Test
    fun statusWithoutAppSessionIsNotReady() {
        val reply = dispatch(FakeBackend(enabled = null), "haptics status")
        assertEquals(CommandReply.NOT_READY, reply.code)
        assertTrue(reply.resultData().contains("App 未运行"))
    }

    @Test
    fun setOnOffDelegatesAndUpdatesSharedState() {
        val backend = FakeBackend(enabled = true)
        val off = dispatch(backend, "haptics set off")
        assertEquals(CommandReply.OK, off.code)
        assertEquals("enabled=0 state=off", off.body)
        assertEquals(listOf(false), backend.setCalls)
        assertEquals("enabled=0 state=off", dispatch(backend, "haptics status").body)

        val on = dispatch(backend, "haptics set ON")
        assertEquals(CommandReply.OK, on.code)
        assertEquals("enabled=1 state=on", on.body)
        assertEquals(listOf(false, true), backend.setCalls)
        assertEquals("enabled=1 state=on", dispatch(backend, "haptics status").body)
    }

    @Test
    fun invalidArgsAreRejectedWithoutChangingState() {
        val backend = FakeBackend(enabled = true)
        assertEquals(CommandReply.BAD_ARGS, dispatch(backend, "haptics status extra").code)
        assertEquals(CommandReply.BAD_ARGS, dispatch(backend, "haptics set").code)
        assertEquals(CommandReply.BAD_ARGS, dispatch(backend, "haptics set maybe").code)
        assertEquals(CommandReply.BAD_ARGS, dispatch(backend, "haptics set on extra").code)
        assertTrue(backend.setCalls.isEmpty())
        assertTrue(backend.enabled == true)
    }
}
