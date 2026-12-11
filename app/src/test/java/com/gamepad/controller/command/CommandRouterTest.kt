// SPDX-License-Identifier: GPL-3.0-or-later
package com.gamepad.controller.command

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CommandRouterTest {

    private val calls = mutableListOf<List<String>>()

    private fun spec(vararg path: String) = CommandSpec(path.toList(), path.joinToString(" "), "test") {
        calls += it
        CommandReply.ok("ran ${path.joinToString(" ")} ${it.joinToString(" ")}".trim())
    }

    private fun router() = CommandRouter(
        entry = "am broadcast -n pkg/.command.CommandReceiver -e cmd \"<command>\"",
        specs = listOf(
            spec("status"),
            spec("config", "dump"),
            spec("config", "set"),
            spec("help")
        )
    )

    @Test
    fun longestPathWins() {
        assertEquals(CommandReply.OK, router().dispatch(listOf("config", "set", "server.host", "x")).code)
        assertEquals(listOf("server.host", "x"), calls.last())
    }

    @Test
    fun shorterPathDoesNotSwallowLongerOne() {
        val reply = router().dispatch(listOf("config", "dump"))
        assertEquals("ran config dump", reply.body)
    }

    @Test
    fun emptyLineReturnsHelp() {
        val reply = router().dispatch(emptyList())
        assertEquals(CommandReply.OK, reply.code)
        assertTrue(reply.body.contains("entry:"))
        assertTrue(reply.body.contains("config set"))
    }

    @Test
    fun helpWithPathFilters() {
        val reply = router().help(listOf("config"))
        assertTrue(reply.body.contains("config dump"))
        assertTrue(!reply.body.contains("status"))
    }

    @Test
    fun dashHelpAnywhereReturnsHelp() {
        val reply = router().dispatch(listOf("config", "set", "--help"))
        assertTrue(reply.body.contains("config set"))
        assertTrue(calls.isEmpty())
    }

    @Test
    fun unknownCommandIsCode2() {
        assertEquals(CommandReply.UNKNOWN_CMD, router().dispatch(listOf("nope")).code)
    }

    @Test
    fun badArgsIsCode1() {
        val router = CommandRouter("entry", listOf(CommandSpec(listOf("x"), "x", "") {
            throw CommandBadArgs("bad")
        }))
        assertEquals(CommandReply.BAD_ARGS, router.dispatch(listOf("x")).code)
    }

    @Test
    fun notReadyIsCode3() {
        val router = CommandRouter("entry", listOf(CommandSpec(listOf("x"), "x", "") {
            throw CommandNotReady("no app")
        }))
        assertEquals(CommandReply.NOT_READY, router.dispatch(listOf("x")).code)
    }

    @Test
    fun noArgCommandRejectsExtraTokens() {
        val router = CommandRouter("entry", listOf(
            CommandSpec(listOf("status"), "status", "", acceptsArgs = false) { CommandReply.ok("ran") }
        ))
        assertEquals(CommandReply.BAD_ARGS, router.dispatch(listOf("status", "--foo")).code)
        assertEquals(CommandReply.OK, router.dispatch(listOf("status")).code)
    }

    @Test
    fun trailingHelpReturnsGroupHelp() {
        val reply = router().dispatch(listOf("config", "help"))
        assertTrue(reply.body.contains("config dump"))
    }
}
