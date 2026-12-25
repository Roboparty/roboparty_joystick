// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.command

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CommandRouterRedactionTest {

    private class CapturingLogger : CommandLogger {
        val errors = mutableListOf<String>()
        override fun info(tag: String, message: String) = Unit
        override fun error(tag: String, message: String, throwable: Throwable?) {
            errors += message
        }
    }

    @Test
    fun `thrown errors redact password values in body and logs`() {
        val logger = CapturingLogger()
        val router = CommandRouter(
            entry = "entry",
            specs = listOf(CommandSpec(listOf("wifi", "connect"), "wifi connect", "") {
                throw IllegalStateException("failed for secret-value and --password=other-secret")
            }),
            logger = logger
        )
        val reply = router.dispatch(
            listOf("wifi", "connect", "ssid", "--password", "secret-value", "--password=other-secret")
        )
        assertEquals(CommandReply.FAILED, reply.code)
        assertFalse(reply.resultData().contains("secret-value"))
        assertFalse(reply.resultData().contains("other-secret"))
        assertTrue(reply.body.contains("***"))
        assertEquals(1, logger.errors.size)
        assertFalse(logger.errors.single().contains("secret-value"))
        assertFalse(logger.errors.single().contains("other-secret"))
    }

    @Test
    fun `unknown command redacts password tokens`() {
        val router = CommandRouter("entry", emptyList())
        val reply = router.dispatch(
            listOf("nope", "--password", "secret-value", "--password=other-secret")
        )
        assertEquals(CommandReply.UNKNOWN_CMD, reply.code)
        assertFalse(reply.body.contains("secret-value"))
        assertFalse(reply.body.contains("other-secret"))
        assertTrue(reply.body.contains("***"))
    }
}
