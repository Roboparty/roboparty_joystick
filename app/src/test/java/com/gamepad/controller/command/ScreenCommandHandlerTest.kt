// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.command

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenCommandHandlerTest {

    private class FakeBackend(
        var snapshot: ScreenCommandSnapshot = ScreenCommandSnapshot(60_000L, false, true),
        var writable: Boolean = true
    ) : ScreenCommandBackend {
        val appliedMs = mutableListOf<Long>()

        override fun snapshot(): ScreenCommandSnapshot = snapshot

        override fun applyMs(ms: Long): Boolean {
            if (!writable) return false
            appliedMs += ms
            snapshot = snapshot.copy(timeoutMs = ms, alwaysOn = ms == 0L)
            return true
        }

        override fun grantCommand(): String = "adb shell appops set pkg WRITE_SETTINGS allow"
    }

    private fun router(backend: ScreenCommandBackend): CommandRouter =
        CommandRouter("entry", ScreenCommandHandler(backend).specs())

    private fun dispatch(backend: ScreenCommandBackend, line: String): CommandReply =
        router(backend).dispatch(Argv.split(line))

    @Test
    fun statusReportsOffAlwaysOnAndWritable() {
        val backend = FakeBackend()
        assertEquals(
            "screen_off=60s always_on=0 writable=1",
            dispatch(backend, "screen status").body
        )
        backend.snapshot = ScreenCommandSnapshot(0L, alwaysOn = true, writable = false)
        assertEquals(
            "screen_off=off always_on=1 writable=0",
            dispatch(backend, "screen status").body
        )
        backend.snapshot = ScreenCommandSnapshot(-1L, alwaysOn = false, writable = true)
        assertEquals(
            "screen_off=system=-1ms always_on=0 writable=1",
            dispatch(backend, "screen status").body
        )
    }

    @Test
    fun timeoutPreservesLegacyOutputAndValidation() {
        val backend = FakeBackend()
        val seconds = dispatch(backend, "screen timeout 15")
        assertEquals(CommandReply.OK, seconds.code)
        assertEquals("screen_off=15s", seconds.body)
        assertEquals(listOf(15_000L), backend.appliedMs)

        val off = dispatch(backend, "screen timeout off")
        assertEquals(CommandReply.OK, off.code)
        assertEquals("screen_off=off", off.body)
        assertEquals(0L, backend.appliedMs.last())

        val invalid = listOf(
            "screen timeout",
            "screen timeout later",
            "screen timeout 86401",
            "screen timeout 10 extra"
        )
        invalid.forEach { line ->
            assertEquals(line, CommandReply.BAD_ARGS, dispatch(backend, line).code)
        }
        assertEquals(CommandReply.BAD_ARGS, dispatch(backend, "screen status extra").code)
    }

    @Test
    fun timeoutFailurePointsToWriteSettingsGrant() {
        val backend = FakeBackend(writable = false)
        val reply = dispatch(backend, "screen timeout 30")
        assertEquals(CommandReply.FAILED, reply.code)
        assertTrue(reply.body.contains("缺少 WRITE_SETTINGS"))
        assertTrue(reply.body.contains("WRITE_SETTINGS allow"))
    }

    @Test
    fun helpListsScreenCommands() {
        val help = router(FakeBackend()).help(listOf("screen"))
        assertEquals(CommandReply.OK, help.code)
        assertTrue(help.body.contains("screen status"))
        assertTrue(help.body.contains("screen timeout <sec|off>"))
    }
}
