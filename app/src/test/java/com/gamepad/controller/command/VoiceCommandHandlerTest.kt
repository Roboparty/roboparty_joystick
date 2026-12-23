// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.command

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceCommandHandlerTest {

    private class FakeBackend(
        var state: VoiceSettingsSnapshot = VoiceSettingsSnapshot()
    ) : VoiceCommandBackend {
        override fun snapshot(): VoiceSettingsSnapshot = state

        override fun setDisabled(disabled: Boolean) {
            state = state.copy(disabled = disabled)
        }

        override fun setLanguage(language: String) {
            state = state.copy(language = language)
        }

        override fun setTimbre(timbre: String) {
            state = state.copy(timbre = timbre)
        }

        override fun setListenSeconds(seconds: Int) {
            state = state.copy(listenSeconds = seconds)
        }
    }

    private fun router(backend: VoiceCommandBackend): CommandRouter =
        CommandRouter("entry", VoiceCommandHandler(backend).specs())

    private fun dispatch(backend: VoiceCommandBackend, line: String): CommandReply =
        router(backend).dispatch(Argv.split(line))

    @Test
    fun statusAndSetUpdateStoredVoiceSettings() {
        val backend = FakeBackend()
        val initial = dispatch(backend, "voice status")
        assertEquals(CommandReply.OK, initial.code)
        assertEquals(
            "disabled=0 language=zh timbre=default_female listen_seconds=5",
            initial.body
        )

        val disabled = dispatch(backend, "voice set disabled ON")
        assertEquals(CommandReply.OK, disabled.code)
        assertTrue(disabled.body.startsWith("disabled=1 "))
        assertEquals(true, backend.state.disabled)

        dispatch(backend, "voice set language EN")
        dispatch(backend, "voice set timbre default_male")
        val listen = dispatch(backend, "voice set listen 12")
        assertEquals(
            "disabled=1 language=en timbre=default_male listen_seconds=12",
            listen.body
        )
        assertEquals(12, backend.state.listenSeconds)

        val reenabled = dispatch(backend, "voice set disabled off")
        assertTrue(reenabled.body.startsWith("disabled=0 "))
    }

    @Test
    fun invalidArgumentDoesNotChangeState() {
        val backend = FakeBackend()
        val invalid = listOf(
            "voice set",
            "voice set disabled maybe",
            "voice set language fr",
            "voice set timbre robot",
            "voice set listen 0",
            "voice set listen 61",
            "voice set listen abc",
            "voice set unknown on",
            "voice set disabled on extra"
        )
        invalid.forEach { line ->
            assertEquals(line, CommandReply.BAD_ARGS, dispatch(backend, line).code)
        }
        assertEquals(VoiceSettingsSnapshot(), backend.state)
        assertEquals(CommandReply.BAD_ARGS, dispatch(backend, "voice status extra").code)
    }

    @Test
    fun helpListsVoiceCommands() {
        val help = router(FakeBackend()).help(listOf("voice"))
        assertEquals(CommandReply.OK, help.code)
        assertTrue(help.body.contains("voice status"))
        assertTrue(help.body.contains("voice set <key> <value>"))
    }
}
