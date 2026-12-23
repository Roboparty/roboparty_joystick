// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.command

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VolumeCommandHandlerTest {

    private class FakeBackend(
        var current: Int = 5,
        var max: Int = 15
    ) : VolumeCommandBackend {
        override fun snapshot(): VolumeSnapshot = VolumeSnapshot(current, max)

        override fun setVolume(level: Int) {
            current = level
        }
    }

    private fun router(backend: VolumeCommandBackend): CommandRouter =
        CommandRouter("entry", VolumeCommandHandler(backend).specs())

    private fun dispatch(backend: VolumeCommandBackend, line: String): CommandReply =
        router(backend).dispatch(Argv.split(line))

    @Test
    fun statusSetUpDownAndClampToRange() {
        val backend = FakeBackend(current = 5, max = 15)
        assertEquals("stream=music volume=5 max=15", dispatch(backend, "volume status").body)

        val set = dispatch(backend, "volume set 9")
        assertEquals(CommandReply.OK, set.code)
        assertEquals("stream=music volume=9 max=15", set.body)
        assertEquals(9, backend.current)

        assertEquals("stream=music volume=10 max=15", dispatch(backend, "volume up").body)
        assertEquals("stream=music volume=7 max=15", dispatch(backend, "volume down 3").body)
        assertEquals("stream=music volume=15 max=15", dispatch(backend, "volume up 99").body)
        assertEquals("stream=music volume=0 max=15", dispatch(backend, "volume down 99").body)
    }

    @Test
    fun invalidArgumentsAreRejectedWithoutChangingVolume() {
        val backend = FakeBackend(current = 5, max = 15)
        val invalid = listOf(
            "volume set",
            "volume set -1",
            "volume set 16",
            "volume set abc",
            "volume set 5 6",
            "volume up 0",
            "volume up -1",
            "volume up 101",
            "volume up 2 3",
            "volume down abc",
            "volume status extra"
        )
        invalid.forEach { line ->
            assertEquals(line, CommandReply.BAD_ARGS, dispatch(backend, line).code)
        }
        assertEquals(5, backend.current)
    }

    @Test
    fun helpListsVolumeCommands() {
        val help = router(FakeBackend()).help(listOf("volume"))
        assertEquals(CommandReply.OK, help.code)
        listOf("volume status", "volume set", "volume up", "volume down")
            .forEach { usage -> assertTrue(help.body.contains(usage)) }
    }
}
