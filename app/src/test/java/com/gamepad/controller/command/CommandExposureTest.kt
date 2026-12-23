// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.command

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CommandExposureTest {

    @Test
    fun onlyDebugBuildsExposeCommands() {
        assertTrue(CommandExposure.isExposed(debugBuild = true))
        assertFalse(CommandExposure.isExposed(debugBuild = false))
    }

    @Test
    fun rejectionUsesNotExposedCodeAndMessage() {
        val reply = CommandExposure.rejection()
        assertEquals(CommandReply.NOT_EXPOSED, reply.code)
        assertTrue(reply.resultData().startsWith("err code=4 "))
        assertTrue(reply.body.contains("NOT_EXPOSED"))
        assertTrue(reply.body.contains("debug"))
    }
}
