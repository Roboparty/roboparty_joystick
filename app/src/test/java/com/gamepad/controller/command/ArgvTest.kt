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
    fun keepsQuotedSpecialCharsIntact() {
        val value = "a&b?c=1"
        assertEquals(listOf("config", "set", "server.host", value),
            Argv.split("config set server.host \"$value\""))
    }

    @Test
    fun emptyQuotesProduceEmptyArgument() {
        assertEquals(listOf("config", "set", "server.host", ""),
            Argv.split("config set server.host \"\""))
    }

    @Test
    fun blankLineIsEmpty() {
        assertEquals(emptyList<String>(), Argv.split("   "))
    }
}
