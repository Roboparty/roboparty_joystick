// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.command

import com.gamepad.controller.data.auth.PairedApp
import com.gamepad.controller.data.auth.PairTiming
import com.gamepad.controller.data.auth.PairingFailure
import com.gamepad.controller.data.auth.PairingOperationResult
import com.gamepad.controller.data.auth.PairingOwner
import com.gamepad.controller.data.auth.PairingSessionCoordinator
import com.gamepad.controller.data.auth.PairingSessionInfo
import com.gamepad.controller.data.auth.PairingUseCase
import com.gamepad.controller.data.auth.RobotBindingStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun testSession(
    id: String,
    method: String,
    ttl: Int = 60
) = PairingUseCase.Session(
    sessionId = id,
    method = method,
    expiresAt = 123L,
    ttl = ttl,
    timing = PairTiming()
)

private fun testOutcome(serial: String) = PairingUseCase.Outcome(
    serial = serial,
    softwareSn = "SW-$serial",
    appKeyId = "key-$serial",
    replaced = 1,
    tlsSpkiSha256 = "tls-pin",
    host = "10.0.0.1",
    port = 9000
)

class PairingCommandHandlerTest {

    private var now = 1_000_000L

    private class FakeBackend : PairingCommandBackend {
        val submittedCodes = mutableListOf<Pair<String, String>>()
        val submittedColorSequences = mutableListOf<List<String>>()
        val calls = mutableListOf<String>()

        var codeStart: suspend () -> PairingUseCase.Session = {
            testSession("code-s1", "code")
        }
        var colorStart: suspend () -> PairingUseCase.Session = {
            testSession("color-s1", "color")
        }
        var codeSubmit: suspend (String, String) -> PairingUseCase.Outcome = { _, _ ->
            testOutcome("SN-CODE")
        }
        var colorSubmit: suspend (String, List<String>) -> PairingUseCase.Outcome = { _, colors ->
            submittedColorSequences += colors
            testOutcome("SN-COLOR")
        }
        var colorReplay: suspend (String) -> PairTiming = {
            PairTiming(prepareS = 3.0, onS = 1.5, gapS = 0.5, count = 4)
        }
        var colorCancel: suspend (String) -> Unit = {}

        var appKeyIdValue: String = "own-key"
        var bindingList: MutableList<RobotBindingStore.Binding> = mutableListOf()
        var active: RobotBindingStore.Binding? = null
        var devices: List<PairedApp> = emptyList()
        var revoked: PairedApp? = null

        override fun appKeyId(): String = appKeyIdValue

        override fun bindings(): List<RobotBindingStore.Binding> = bindingList

        override fun activeBinding(): RobotBindingStore.Binding? =
            active ?: bindingList.firstOrNull()

        override fun findBinding(ref: String): RobotBindingStore.Binding? =
            bindingList.firstOrNull {
                it.serial == ref || it.host == ref || "${it.host}:${it.port}" == ref
            }

        override fun selectBinding(ref: String): RobotBindingStore.Binding? {
            val found = findBinding(ref) ?: return null
            active = found
            return found
        }

        override fun removeBinding(ref: String): Boolean {
            val found = findBinding(ref) ?: return false
            bindingList.remove(found)
            if (active == found) active = bindingList.firstOrNull()
            return true
        }

        override suspend fun startCodePairing(): PairingUseCase.Session {
            calls += "code-start"
            return codeStart()
        }

        override suspend fun submitCode(
            sessionId: String,
            code: String
        ): PairingUseCase.Outcome {
            calls += "code-submit"
            submittedCodes += sessionId to code
            return codeSubmit(sessionId, code)
        }

        override suspend fun startColorPairing(): PairingUseCase.Session {
            calls += "color-start"
            return colorStart()
        }

        override suspend fun submitColors(
            sessionId: String,
            colors: List<String>
        ): PairingUseCase.Outcome {
            calls += "color-submit"
            return colorSubmit(sessionId, colors)
        }

        override suspend fun replayColor(sessionId: String): PairTiming {
            calls += "color-replay"
            return colorReplay(sessionId)
        }

        override suspend fun cancelPairing(sessionId: String) {
            calls += "color-cancel:$sessionId"
            colorCancel(sessionId)
        }

        override suspend fun listPairedDevices(
            target: RobotBindingStore.Binding?
        ): List<PairedApp> {
            calls += "devices"
            return devices
        }

        override suspend fun revokePairedDevice(
            appKeyId: String,
            target: RobotBindingStore.Binding?
        ): PairedApp? {
            calls += "revoke"
            return revoked ?: PairedApp(appKeyId = appKeyId, revoked = true)
        }
    }

    private class Harness(
        val backend: FakeBackend,
        val coordinator: PairingSessionCoordinator,
        val handler: PairingCommandHandler
    ) {
        val router = CommandRouter("entry", handler.specs())
        fun run(line: String): CommandReply = router.dispatch(Argv.split(line))
    }

    private fun harness(
        backend: FakeBackend = FakeBackend(),
        coordinator: PairingSessionCoordinator = PairingSessionCoordinator(clock = { now })
    ): Harness {
        val handler = PairingCommandHandler(
            backend = backend,
            coordinator = coordinator,
            scope = CoroutineScope(Dispatchers.Unconfined),
            clock = { now }
        )
        return Harness(backend, coordinator, handler)
    }

    private fun binding(
        serial: String,
        host: String = "192.168.60.1",
        port: Int = 9000
    ) = RobotBindingStore.Binding(
        serial = serial,
        softwareSn = "SW-$serial",
        tlsSpkiSha256 = "pin",
        host = host,
        port = port
    )

    private fun sessionInfo(
        id: String,
        method: String,
        owner: PairingOwner
    ) = PairingSessionInfo(
        sessionId = id,
        method = method,
        owner = owner,
        ttl = 60,
        expiresAt = now + 60_000,
        timing = PairTiming(),
        startedAtMs = now
    )

    @Test
    fun `help lists new color pairing commands with usage`() {
        val h = harness()
        val reply = h.run("help")
        assertEquals(CommandReply.OK, reply.code)
        assertTrue(reply.body.contains("pair color start"))
        assertTrue(reply.body.contains("pair color submit <颜色序列>"))
        assertTrue(reply.body.contains("pair color replay"))
        assertTrue(reply.body.contains("pair color cancel"))
        assertTrue(reply.body.contains("pair start"))

        val group = h.run("pair color help")
        assertEquals(CommandReply.OK, group.code)
        assertTrue(group.body.contains("pair color start"))
        assertFalse(group.body.contains("pair devices"))
    }

    @Test
    fun `color start is async busy while running and shares coordinator`() {
        val h = harness()
        val gate = CompletableDeferred<Unit>()
        h.backend.colorStart = {
            gate.await()
            testSession("color-s1", "color")
        }

        val accepted = h.run("pair color start")
        assertEquals(CommandReply.OK, accepted.code)
        assertEquals("accepted job=pair-color-start; poll: pair status", accepted.body)

        val busy = h.run("pair status")
        assertEquals(CommandReply.BUSY, busy.code)
        assertTrue(busy.body.startsWith("running age="))
        assertEquals(CommandReply.BUSY, h.run("pair color start").code)
        assertFalse(h.coordinator.tryBegin(PairingOwner.UI, "pair-color-start"))

        now += 1_500
        gate.complete(Unit)

        val done = h.run("pair status")
        assertEquals(CommandReply.OK, done.code)
        assertTrue(done.body.contains("session=color-s1"))
        assertTrue(done.body.contains("method=color"))
        assertTrue(done.body.contains("ttl=60s"))
        val active = h.coordinator.activeSession()
        assertEquals("color-s1", active?.sessionId)
        assertEquals(PairingOwner.COMMAND, active?.owner)
        assertFalse(h.coordinator.isBusy())
    }

    @Test
    fun `color status reports running age from coordinator busy start`() {
        val h = harness()
        val gate = CompletableDeferred<Unit>()
        h.backend.colorStart = {
            gate.await()
            testSession("color-s1", "color")
        }
        h.run("pair color start")
        now += 2_400
        val busy = h.run("pair status")
        assertEquals(CommandReply.BUSY, busy.code)
        assertEquals("running age=2.4s", busy.body)
        gate.complete(Unit)
    }

    @Test
    fun `color submit parses sequence clears session and reports paired fields`() {
        val h = harness()
        assertEquals("idle", h.run("pair status").body)
        h.run("pair color start")

        val accepted = h.run("pair color submit RYBG")
        assertEquals(CommandReply.OK, accepted.code)
        assertEquals("accepted job=pair-color-submit; poll: pair status", accepted.body)
        assertEquals(listOf("red", "yellow", "blue", "green"), h.backend.submittedColorSequences.single())

        val status = h.run("pair status")
        assertEquals(CommandReply.OK, status.code)
        assertTrue(status.body.contains("paired serial=SN-COLOR"))
        assertTrue(status.body.contains("softwareSn=SW-SN-COLOR"))
        assertTrue(status.body.contains("replaced=1"))
        assertTrue(status.body.contains("appKeyId=key-SN-COLOR"))
        assertTrue(status.body.contains("tlsPin=saved"))
        assertTrue(status.body.contains("host=10.0.0.1:9000"))
        assertNull(h.coordinator.activeSession())
    }

    @Test
    fun `color submit accepts full names and separated initials`() {
        val h = harness()
        h.run("pair color start")
        h.run("pair color submit red yellow blue green")
        assertEquals(
            listOf("red", "yellow", "blue", "green"),
            h.backend.submittedColorSequences.last()
        )

        h.run("pair color start")
        h.run("pair color submit g b y r")
        assertEquals(
            listOf("green", "blue", "yellow", "red"),
            h.backend.submittedColorSequences.last()
        )
    }

    @Test
    fun `color submit rejects invalid sequence and missing session`() {
        val h = harness()
        val noSession = h.run("pair color submit RYBG")
        assertEquals(CommandReply.BAD_ARGS, noSession.code)
        assertTrue(h.backend.calls.isEmpty())

        h.run("pair color start")
        assertEquals(CommandReply.BAD_ARGS, h.run("pair color submit red yellow blue").code)
        assertEquals(CommandReply.BAD_ARGS, h.run("pair color submit red yellow blue purple").code)
        assertEquals(CommandReply.BAD_ARGS, h.run("pair color submit red y blue green").code)
        assertEquals(CommandReply.BAD_ARGS, h.run("pair color submit").code)
        assertEquals("color-s1", h.coordinator.activeSession()?.sessionId)
        assertTrue(h.backend.submittedColorSequences.isEmpty())
    }

    @Test
    fun `color invalid keeps session for retry while terminal error clears it`() {
        val h = harness()
        h.run("pair color start")
        h.backend.colorSubmit = { _, _ ->
            throw PairingFailure(
                "PAIR_COLOR_INVALID",
                "颜色序列错误",
                remainingAttempts = 2
            )
        }
        h.run("pair color submit RYBG")
        val failed = h.run("pair status")
        assertEquals(CommandReply.FAILED, failed.code)
        assertTrue(failed.body.contains("pair color submit failed"))
        assertTrue(failed.body.contains("PAIR_COLOR_INVALID"))
        assertTrue(failed.body.contains("remaining_attempts=2"))
        assertEquals("color-s1", h.coordinator.activeSession()?.sessionId)

        h.backend.colorSubmit = { _, _ -> testOutcome("SN-RETRY") }
        h.run("pair color submit RYBG")
        assertEquals(CommandReply.OK, h.run("pair status").code)
        assertNull(h.coordinator.activeSession())

        h.run("pair color start")
        h.backend.colorSubmit = { _, _ ->
            throw PairingFailure(
                "PAIR_BLOCKED",
                "禁止配对",
                remainingSeconds = 3600
            )
        }
        h.run("pair color submit RYBG")
        val blocked = h.run("pair status")
        assertEquals(CommandReply.FAILED, blocked.code)
        assertTrue(blocked.body.contains("remaining=3600s"))
        assertTrue(blocked.body.contains("PAIR_BLOCKED"))
        assertNull(h.coordinator.activeSession())
    }

    @Test
    fun `replay keeps session and cancel clears it`() {
        val h = harness()
        h.run("pair color start")

        val replay = h.run("pair color replay")
        assertEquals(CommandReply.OK, replay.code)
        assertEquals("accepted job=pair-color-replay; poll: pair status", replay.body)
        val replayed = h.run("pair status")
        assertEquals(CommandReply.OK, replayed.code)
        assertTrue(replayed.body.contains("replayed session=color-s1"))
        assertTrue(replayed.body.contains("method=color"))
        assertTrue(replayed.body.contains("prepare=3.0s"))
        assertTrue(replayed.body.contains("count=4"))
        assertEquals("color-s1", h.coordinator.activeSession()?.sessionId)

        val cancel = h.run("pair color cancel")
        assertEquals(CommandReply.OK, cancel.code)
        assertEquals("accepted job=pair-color-cancel; poll: pair status", cancel.body)
        val canceled = h.run("pair status")
        assertEquals(CommandReply.OK, canceled.code)
        assertTrue(canceled.body.contains("canceled session=color-s1"))
        assertNull(h.coordinator.activeSession())
        assertTrue(h.backend.calls.contains("color-cancel:color-s1"))

        val missing = h.run("pair color cancel")
        assertEquals(CommandReply.BAD_ARGS, missing.code)
        assertEquals(CommandReply.BAD_ARGS, h.run("pair color replay").code)
    }

    @Test
    fun `ui-owned color session allows replay and cancel but submit is rejected`() {
        val h = harness()
        h.coordinator.bindSession(sessionInfo("ui-s", "color", PairingOwner.UI))
        assertEquals(CommandReply.BUSY, h.run("pair color start").code)
        assertEquals(CommandReply.BAD_ARGS, h.run("pair color submit RYBG").code)

        val replay = h.run("pair color replay")
        assertEquals(CommandReply.OK, replay.code)
        val replayed = h.run("pair status")
        assertEquals(CommandReply.OK, replayed.code)
        assertTrue(replayed.body.contains("replayed session=ui-s"))
        assertEquals("ui-s", h.coordinator.activeSession()?.sessionId)

        val cancel = h.run("pair color cancel")
        assertEquals(CommandReply.OK, cancel.code)
        assertNull(h.coordinator.activeSession())
        assertTrue(h.backend.calls.contains("color-cancel:ui-s"))
    }

    @Test
    fun `expired active session no longer blocks starts or management commands`() {
        val h = harness()
        h.backend.bindingList = mutableListOf(binding("SN-1"))
        assertEquals(CommandReply.OK, h.run("pair color start").code)
        assertEquals("color-s1", h.coordinator.activeSession()?.sessionId)

        now += 60_000L
        assertNull(h.coordinator.activeSession())
        val codeStart = h.run("pair start")
        assertEquals(CommandReply.OK, codeStart.code)
        assertEquals("code-s1", h.coordinator.activeSession()?.sessionId)

        now += 60_000L
        val colorStart = h.run("pair color start")
        assertEquals(CommandReply.OK, colorStart.code)
        assertEquals("color-s1", h.coordinator.activeSession()?.sessionId)

        now += 60_000L
        assertNull(h.coordinator.activeSession())
        assertEquals(CommandReply.OK, h.run("pair robots").code)
        assertEquals(CommandReply.OK, h.run("pair devices").code)
    }

    @Test
    fun `management commands allow idle active session but still reject busy task`() {
        val h = harness()
        h.backend.bindingList = mutableListOf(binding("SN-1"))
        h.coordinator.bindSession(sessionInfo("ui-s", "color", PairingOwner.UI))

        assertEquals(CommandReply.OK, h.run("pair robots").code)
        assertEquals(CommandReply.OK, h.run("pair select SN-1").code)
        assertEquals(CommandReply.OK, h.run("pair devices").code)
        assertEquals(CommandReply.OK, h.run("pair revoke other-key").code)
        assertEquals(CommandReply.OK, h.run("pair unbind SN-1").code)
        assertEquals("ui-s", h.coordinator.activeSession()?.sessionId)

        h.backend.bindingList = mutableListOf(binding("SN-1"))
        assertTrue(
            h.coordinator.tryBegin(
                PairingOwner.UI,
                "pair-color-submit",
                allowActiveSession = true
            )
        )
        assertEquals(CommandReply.BUSY, h.run("pair robots").code)
        assertEquals(CommandReply.BUSY, h.run("pair select SN-1").code)
        assertEquals(CommandReply.BUSY, h.run("pair unbind SN-1").code)
        assertEquals(CommandReply.BUSY, h.run("pair devices").code)
        assertEquals(CommandReply.BUSY, h.run("pair revoke other-key").code)
        h.coordinator.finish()
    }

    @Test
    fun `ui result is visible through pair status with unified fields`() {
        val h = harness()
        h.coordinator.publishResult(
            PairingOperationResult(
                ok = true,
                source = PairingOwner.UI,
                message = "配对成功，已保存该机器人绑定",
                method = "color",
                sessionId = "ui-s",
                serial = "SN-UI",
                softwareSn = "SW-UI",
                replaced = 0,
                appKeyId = "key-ui",
                tlsPin = "pin",
                host = "192.168.60.1",
                port = 9000,
                atMs = now
            )
        )
        val status = h.run("pair status")
        assertEquals(CommandReply.OK, status.code)
        assertTrue(status.body.contains("配对成功"))
        assertTrue(status.body.contains("paired serial=SN-UI"))
        assertTrue(status.body.contains("softwareSn=SW-UI"))
        assertTrue(status.body.contains("appKeyId=key-ui"))
        assertTrue(status.body.contains("tlsPin=saved"))
        assertTrue(status.body.contains("host=192.168.60.1:9000"))
        assertTrue(status.body.contains("method=color"))
        assertTrue(status.body.contains("session=ui-s"))

        h.coordinator.publishResult(
            PairingOperationResult(
                ok = true,
                source = PairingOwner.UI,
                message = "已取消配对，机器人灯板将恢复默认灯色",
                method = "color",
                sessionId = "ui-s2",
                canceled = true,
                atMs = now
            )
        )
        val canceled = h.run("pair status")
        assertEquals(CommandReply.OK, canceled.code)
        assertTrue(canceled.body.contains("canceled=1"))
        assertTrue(canceled.body.contains("session=ui-s2"))
    }

    @Test
    fun `ui busy blocks broadcast commands and command busy blocks ui`() {
        val h = harness()
        h.backend.bindingList = mutableListOf(binding("SN-1"))
        assertTrue(h.coordinator.tryBegin(PairingOwner.UI, "pair-color-start"))
        assertEquals(CommandReply.BUSY, h.run("pair color start").code)
        assertEquals(CommandReply.BUSY, h.run("pair devices").code)
        h.coordinator.finish()

        val gate = CompletableDeferred<Unit>()
        h.backend.colorStart = {
            gate.await()
            testSession("color-s1", "color")
        }
        h.run("pair color start")
        assertFalse(h.coordinator.tryBegin(PairingOwner.UI, "pair-color-start"))
        gate.complete(Unit)
        assertTrue(h.coordinator.tryBegin(PairingOwner.UI, "pair-color-cancel", allowActiveSession = true))
        h.coordinator.finish()
    }

    @Test
    fun `code pairing commands keep legacy results and share mutex`() {
        val h = harness()
        val accepted = h.run("pair start")
        assertEquals(CommandReply.OK, accepted.code)
        assertEquals("accepted job=pair-start; poll: pair status", accepted.body)
        val started = h.run("pair status")
        assertEquals(CommandReply.OK, started.code)
        assertTrue(started.body.contains("session=code-s1"))
        assertTrue(started.body.contains("method=code"))
        assertTrue(started.body.contains("ttl=60s"))
        assertEquals(PairingOwner.COMMAND, h.coordinator.activeSession()?.owner)

        assertEquals(CommandReply.BUSY, h.run("pair color start").code)
        assertEquals(CommandReply.BAD_ARGS, h.run("pair submit 12345").code)
        assertEquals(CommandReply.BAD_ARGS, h.run("pair submit notacode").code)

        val submit = h.run("pair submit 123456")
        assertEquals(CommandReply.OK, submit.code)
        assertEquals("accepted job=pair-submit; poll: pair status", submit.body)
        assertEquals("code-s1" to "123456", h.backend.submittedCodes.single())
        val status = h.run("pair status")
        assertEquals(CommandReply.OK, status.code)
        assertTrue(status.body.contains("paired serial=SN-CODE"))
        assertTrue(status.body.contains("softwareSn=SW-SN-CODE"))
        assertTrue(status.body.contains("replaced=1"))
        assertTrue(status.body.contains("appKeyId=key-SN-CODE"))
        assertTrue(status.body.contains("tlsPin=saved"))
        assertTrue(status.body.contains("host=10.0.0.1:9000"))
        assertNull(h.coordinator.activeSession())
    }

    @Test
    fun `device management commands still work and use shared coordinator`() {
        val h = harness()
        val robot1 = binding("SN-1")
        val robot2 = binding("SN-2", host = "192.168.60.2", port = 9001)
        h.backend.bindingList = mutableListOf(robot1, robot2)
        h.backend.active = robot1
        h.backend.devices = listOf(
            PairedApp(appKeyId = "own-key", deviceName = "Pad", revoked = false)
        )

        val robots = h.run("pair robots")
        assertEquals(CommandReply.OK, robots.code)
        assertTrue(robots.body.contains("count=2 active=SN-1"))
        assertTrue(robots.body.contains("robot active=1 serial=SN-1"))

        val select = h.run("pair select SN-2")
        assertEquals(CommandReply.OK, select.code)
        assertTrue(select.body.contains("selected serial=SN-2"))
        assertEquals("SN-2", h.backend.active?.serial)

        val devices = h.run("pair devices")
        assertEquals(CommandReply.OK, devices.code)
        assertEquals("accepted job=pair-devices; poll: pair status", devices.body)
        val devicesStatus = h.run("pair status")
        assertTrue(devicesStatus.body.contains("robot=SN-2 host=192.168.60.2:9001 count=1"))
        assertTrue(devicesStatus.body.contains("device appKeyId=own-key name=Pad state=active current=1"))

        val revoke = h.run("pair revoke other-key")
        assertEquals(CommandReply.OK, revoke.code)
        assertEquals("accepted job=pair-revoke; poll: pair status", revoke.body)
        val revokeStatus = h.run("pair status")
        assertTrue(revokeStatus.body.contains("revoked appKeyId=other-key state=revoked"))
        assertTrue(revokeStatus.body.contains("robot=SN-2"))
        assertTrue(revokeStatus.body.contains("current=0"))

        assertTrue(h.coordinator.tryBegin(PairingOwner.UI, "pair-color-start"))
        assertEquals(CommandReply.BUSY, h.run("pair devices").code)
        assertEquals(CommandReply.BUSY, h.run("pair robots").code)
        assertEquals(CommandReply.BUSY, h.run("pair select SN-1").code)
        h.coordinator.finish()

        val unbind = h.run("pair unbind SN-1")
        assertEquals(CommandReply.OK, unbind.code)
        assertTrue(unbind.body.contains("unbound=SN-1 remaining=1 appKeyPreserved=1"))
        assertEquals(1, h.backend.bindingList.size)
    }
}
