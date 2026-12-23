// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.command

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthCommandHandlerTest {

    private class FakeBackend(
        var appKeyId: String = "key-123",
        var bindingCount: Int = 2,
        var activeBinding: String? = "serial-1"
    ) : AuthCommandBackend {
        var clearCalls = 0

        override fun snapshot(): AuthCommandSnapshot =
            AuthCommandSnapshot(appKeyId, bindingCount, activeBinding)

        override fun clearKey() {
            clearCalls++
            appKeyId = ""
        }
    }

    private fun router(backend: AuthCommandBackend): CommandRouter =
        CommandRouter("entry", AuthCommandHandler(backend).specs())

    private fun dispatch(backend: AuthCommandBackend, line: String): CommandReply =
        router(backend).dispatch(Argv.split(line))

    @Test
    fun statusShowsKeyBindingsAndActiveRobot() {
        val reply = dispatch(FakeBackend(), "auth status")
        assertEquals(CommandReply.OK, reply.code)
        assertEquals("app_key_id=key-123 bindings=2 active=serial-1", reply.body)

        val empty = dispatch(
            FakeBackend(appKeyId = "", bindingCount = 0, activeBinding = null),
            "auth status"
        )
        assertEquals("app_key_id=none bindings=0 active=none", empty.body)
    }

    @Test
    fun clearKeyOnlyClearsLocalKeyAndKeepsBindings() {
        val backend = FakeBackend()
        val reply = dispatch(backend, "auth clear-key")
        assertEquals(CommandReply.OK, reply.code)
        assertEquals(1, backend.clearCalls)
        assertTrue(reply.body.contains("cleared=1"))
        assertTrue(reply.body.contains("app_key_id=none"))
        assertTrue(reply.body.contains("bindings=2"))
        assertTrue(reply.body.contains("pair revoke"))

        val after = dispatch(backend, "auth status")
        assertEquals("app_key_id=none bindings=2 active=serial-1", after.body)
    }

    @Test
    fun rejectsExtraArgsAndListsHelp() {
        val backend = FakeBackend()
        assertEquals(CommandReply.BAD_ARGS, dispatch(backend, "auth status extra").code)
        assertEquals(CommandReply.BAD_ARGS, dispatch(backend, "auth clear-key extra").code)
        assertEquals(0, backend.clearCalls)

        val help = router(backend).help(listOf("auth"))
        assertEquals(CommandReply.OK, help.code)
        assertTrue(help.body.contains("auth status"))
        assertTrue(help.body.contains("auth clear-key"))
    }
}
