// SPDX-License-Identifier: GPL-3.0-or-later
package com.gamepad.controller.command

import org.junit.Assert.assertEquals
import org.junit.Test

class ArgvTest {

    @Test
    fun splitsOnWhitespace() {
        assertEquals(listOf("config", "set", "server.host", "1.2.3.4"), Argv.split("config set server.host 1.2.3.4"))
    }

    @Test
    fun keepsQuotedWhitespace() {
        assertEquals(listOf("log", "mark", "two words"), Argv.split("log mark \"two words\""))
        assertEquals(listOf("log", "mark", "two words"), Argv.split("log mark 'two words'"))
    }

    @Test
    fun keepsUriIntact() {
        val uri = "roboparty://pair?data=abc&x=1"
        assertEquals(listOf("pair", "--uri", uri), Argv.split("pair --uri \"$uri\""))
    }

    @Test
    fun emptyQuotesProduceEmptyArgument() {
        assertEquals(listOf("pair", "--uri", ""), Argv.split("pair --uri \"\""))
    }

    @Test
    fun blankLineIsEmpty() {
        assertEquals(emptyList<String>(), Argv.split("   "))
    }
}
