// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.command

import com.gamepad.controller.domain.model.OtaState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OtaCommandHandlerTest {

    private class FakeBackend(
        var state: OtaState? = OtaState(currentVersion = "1.3.0")
    ) : OtaCommandBackend {
        val calls = mutableListOf<String>()

        override fun snapshot(): OtaState? = state
        override fun startCheck() {
            calls += "check"
        }

        override fun startDownload() {
            calls += "download"
        }

        override fun startInstall() {
            calls += "install"
        }
    }

    private fun router(backend: OtaCommandBackend): CommandRouter =
        CommandRouter("entry", OtaCommandHandler(backend).specs())

    private fun dispatch(backend: OtaCommandBackend, line: String): CommandReply =
        router(backend).dispatch(Argv.split(line))

    @Test
    fun statusFormatsOtaStateWithQuotedErrors() {
        val backend = FakeBackend(
            OtaState(
                currentVersion = "1.3.0",
                isChecking = false,
                hasUpdate = true,
                latestVersion = "1.4.0",
                downloadUrl = "http://example/app.apk",
                fileSize = 2048L,
                isDownloading = true,
                downloadProgress = 0.5f,
                downloadedBytes = 1024L,
                checkError = "timeout",
                downloadError = "network down",
                changelog = "fix one"
            )
        )
        val reply = dispatch(backend, "ota status")
        assertEquals(CommandReply.OK, reply.code)
        assertEquals(
            "current=1.3.0 checking=0 has_update=1 latest=1.4.0 downloading=1 complete=0 " +
                "progress=0.50 downloaded=1024 size=2048 url_set=1 apk_ready=0 " +
                "check_error=\"timeout\" download_error=\"network down\" changelog=\"fix one\"",
            reply.body
        )
    }

    @Test
    fun checkStartsWhenIdleAndBusyWhenCheckingOrDownloading() {
        val backend = FakeBackend()
        val started = dispatch(backend, "ota check")
        assertEquals(CommandReply.OK, started.code)
        assertEquals(listOf("check"), backend.calls)

        val checking = FakeBackend(OtaState(isChecking = true))
        assertEquals(CommandReply.BUSY, dispatch(checking, "ota check").code)
        val downloading = FakeBackend(OtaState(isDownloading = true))
        assertEquals(CommandReply.BUSY, dispatch(downloading, "ota check").code)
        assertTrue(checking.calls.isEmpty())
        assertTrue(downloading.calls.isEmpty())
    }

    @Test
    fun downloadRequiresAvailableUpdateAndIsIdempotentWhenComplete() {
        assertEquals(CommandReply.NOT_READY, dispatch(FakeBackend(), "ota download").code)
        val busy = FakeBackend(OtaState(isDownloading = true, hasUpdate = true))
        assertEquals(CommandReply.BUSY, dispatch(busy, "ota download").code)
        val complete = FakeBackend(OtaState(isDownloadComplete = true, hasUpdate = true))
        val done = dispatch(complete, "ota download")
        assertEquals(CommandReply.OK, done.code)
        assertTrue(done.body.contains("already downloaded"))
        assertTrue(complete.calls.isEmpty())

        val backend = FakeBackend(
            OtaState(hasUpdate = true, downloadUrl = "http://example/app.apk")
        )
        val reply = dispatch(backend, "ota download")
        assertEquals(CommandReply.OK, reply.code)
        assertEquals(listOf("download"), backend.calls)
    }

    @Test
    fun installRequiresDownloadedApk() {
        assertEquals(CommandReply.NOT_READY, dispatch(FakeBackend(), "ota install").code)
        val backend = FakeBackend(
            OtaState(isDownloadComplete = true, apkFilePath = "/tmp/app-update.apk")
        )
        val reply = dispatch(backend, "ota install")
        assertEquals(CommandReply.OK, reply.code)
        assertTrue(reply.body.contains("install requested"))
        assertEquals(listOf("install"), backend.calls)
    }

    @Test
    fun worksOnlyWithRunningAppAndRejectsExtraArgs() {
        val offline = FakeBackend(null)
        assertEquals(CommandReply.NOT_READY, dispatch(offline, "ota status").code)
        assertEquals(CommandReply.NOT_READY, dispatch(offline, "ota check").code)
        assertEquals(CommandReply.NOT_READY, dispatch(offline, "ota download").code)
        assertEquals(CommandReply.NOT_READY, dispatch(offline, "ota install").code)

        val ready = FakeBackend()
        listOf("ota status", "ota check", "ota download", "ota install").forEach { cmd ->
            assertEquals(CommandReply.BAD_ARGS, dispatch(ready, "$cmd extra").code)
        }
    }

    @Test
    fun helpListsOtaCommands() {
        val help = router(FakeBackend()).help(listOf("ota"))
        assertEquals(CommandReply.OK, help.code)
        listOf("ota status", "ota check", "ota download", "ota install")
            .forEach { usage -> assertTrue(help.body.contains(usage)) }
    }
}
