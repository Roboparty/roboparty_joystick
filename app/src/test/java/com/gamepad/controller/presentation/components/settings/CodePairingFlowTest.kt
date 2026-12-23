// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.components.settings

import com.gamepad.controller.data.auth.PairTiming
import com.gamepad.controller.data.auth.PairingBackend
import com.gamepad.controller.data.auth.PairingFailure
import com.gamepad.controller.data.auth.PairingOwner
import com.gamepad.controller.data.auth.PairingSessionCoordinator
import com.gamepad.controller.data.auth.PairingUseCase
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CodePairingFlowTest {

    private class FakeBackend : PairingBackend {
        var startCalls = 0
        var submitCalls = 0
        var cancelCalls = 0
        val submitted = mutableListOf<String>()
        var startError: Exception? = null
        var submitError: Exception? = null
        var cancelError: Exception? = null
        var startGate: CompletableDeferred<Unit>? = null
        var submitGate: CompletableDeferred<Unit>? = null
        var session = PairingUseCase.Session(
            sessionId = "s-code",
            method = "code",
            expiresAt = 0L,
            ttl = 120,
            timing = PairTiming()
        )
        var outcome = PairingUseCase.Outcome(
            serial = "SN-CODE",
            softwareSn = "SW-CODE",
            appKeyId = "k-code",
            replaced = 0,
            tlsSpkiSha256 = "tls-code",
            host = "192.168.50.1",
            port = 9000
        )

        override suspend fun startColorPairing(): PairingUseCase.Session =
            error("unused in code flow tests")

        override suspend fun submitColors(
            sessionId: String,
            colors: List<String>
        ): PairingUseCase.Outcome = error("unused in code flow tests")

        override suspend fun replayColor(sessionId: String): PairTiming =
            error("unused in code flow tests")

        override suspend fun startCodePairing(): PairingUseCase.Session {
            startCalls++
            startGate?.await()
            startError?.let { throw it }
            return session
        }

        override suspend fun submitCode(
            sessionId: String,
            code: String
        ): PairingUseCase.Outcome {
            submitCalls++
            submitGate?.await()
            submitError?.let { throw it }
            submitted += code
            return outcome
        }

        override suspend fun cancelPairing(sessionId: String) {
            cancelCalls++
            cancelError?.let { throw it }
        }
    }

    private fun flowWith(
        backend: FakeBackend = FakeBackend(),
        coordinator: PairingSessionCoordinator = PairingSessionCoordinator(clock = { 1_000L }),
        clock: () -> Long = { 1_000L }
    ): Pair<CodePairingFlow, FakeBackend> {
        val flow = CodePairingFlow(backend, coordinator, clock)
        return flow to backend
    }

    @Test
    fun `start filters input and completes real code pairing`() = runBlocking {
        val backend = FakeBackend()
        val coordinator = PairingSessionCoordinator(clock = { 1_000L })
        val flow = CodePairingFlow(backend, coordinator, { 1_000L })
        assertEquals(CodePairingStage.IDLE, flow.state.value.stage)
        flow.startPairing()
        val entering = flow.state.value
        assertEquals(CodePairingStage.ENTERING, entering.stage)
        assertEquals("s-code", entering.session?.sessionId)
        assertEquals(120_000L + 1_000L, entering.deadlineMs)
        assertEquals(PairingOwner.UI, coordinator.activeSession()?.owner)
        assertEquals("code", coordinator.activeSession()?.method)

        flow.updateCode("12ab34-56789")
        assertEquals("123456", flow.state.value.code)
        flow.updateCode("1234567")
        assertEquals("123456", flow.state.value.code)

        flow.submit()
        val success = flow.state.value
        assertEquals(CodePairingStage.SUCCESS, success.stage)
        assertEquals("SN-CODE", success.outcome?.serial)
        assertEquals(listOf("123456"), backend.submitted)
        assertNull(coordinator.activeSession())
        assertEquals("SN-CODE", coordinator.lastResult()?.serial)
        assertEquals("k-code", coordinator.lastResult()?.appKeyId)
        assertEquals("192.168.50.1", coordinator.lastResult()?.host)

        val closed = flow.dismiss()
        assertTrue(closed.closed)
        assertTrue(closed.refresh)
        assertEquals(CodePairingStage.CLOSED, flow.state.value.stage)
    }

    @Test
    fun `wrong code clears input keeps session and reports remaining attempts`() = runBlocking {
        val backend = FakeBackend()
        val coordinator = PairingSessionCoordinator(clock = { 1_000L })
        val flow = CodePairingFlow(backend, coordinator, { 1_000L })
        flow.startPairing()
        flow.updateCode("000000")
        backend.submitError = PairingFailure(
            "PAIR_CODE_INVALID",
            "配对码错误，请检查后重试，剩余 4 次尝试",
            remainingAttempts = 4
        )
        flow.submit()

        val failed = flow.state.value
        assertEquals(CodePairingStage.ENTERING, failed.stage)
        assertEquals("s-code", failed.session?.sessionId)
        assertEquals("", failed.code)
        assertEquals("PAIR_CODE_INVALID", failed.errorCode)
        assertEquals(4, failed.remainingAttempts)
        assertTrue(failed.error.orEmpty().contains("剩余 4 次尝试"))
        assertEquals("s-code", coordinator.activeSession()?.sessionId)
        assertEquals(false, coordinator.lastResult()?.ok)

        backend.submitError = null
        flow.updateCode("123456")
        assertNull(flow.state.value.errorCode)
        flow.submit()
        assertEquals(CodePairingStage.SUCCESS, flow.state.value.stage)
    }

    @Test
    fun `sixth failure blocks key for two hours with remaining time`() = runBlocking {
        val backend = FakeBackend()
        val coordinator = PairingSessionCoordinator(clock = { 1_000L })
        val flow = CodePairingFlow(backend, coordinator, { 1_000L })
        flow.startPairing()
        for (index in 0 until 5) {
            flow.updateCode("000000")
            backend.submitError = PairingFailure(
                "PAIR_CODE_INVALID",
                "配对码错误，剩余 ${5 - index} 次尝试",
                remainingAttempts = 5 - index
            )
            flow.submit()
            assertEquals(CodePairingStage.ENTERING, flow.state.value.stage)
        }
        flow.updateCode("111111")
        backend.submitError = PairingFailure(
            "PAIR_BLOCKED",
            "该设备公钥已被禁止配对，封禁剩余时间 2小时0分0秒",
            remainingSeconds = 7200,
            remainingAttempts = 0
        )
        flow.submit()
        val blocked = flow.state.value
        assertEquals(CodePairingStage.ERROR, blocked.stage)
        assertNull(blocked.session)
        assertEquals("PAIR_BLOCKED", blocked.errorCode)
        assertEquals(7200L, blocked.remainingSeconds)
        assertEquals(1_000L + 7_200_000L, blocked.blockedUntilMs)
        assertTrue(blocked.error.orEmpty().contains("2小时0分0秒"))
        assertNull(coordinator.activeSession())
        assertEquals("PAIR_BLOCKED", coordinator.lastResult()?.code)
        assertEquals(7200L, coordinator.lastResult()?.remainingSeconds)
        assertNull(coordinator.snapshot().busy)
    }

    @Test
    fun `terminal mismatch locked and expired sessions end with feedback`() = runBlocking {
        for ((code, text) in listOf(
            "PAIR_SESSION_MISMATCH" to "配对会话与当前设备不匹配，请重新发起配对",
            "PAIR_SESSION_EXPIRED" to "配对会话已过期或失效，请重新发起配对",
            "PAIR_SESSION_INVALID" to "配对会话已过期或失效，请重新发起配对",
            "PAIR_CODE_LOCKED" to "尝试次数过多，请重新发起配对"
        )) {
            val backend = FakeBackend()
            val coordinator = PairingSessionCoordinator(clock = { 1_000L })
            val flow = CodePairingFlow(backend, coordinator, { 1_000L })
            flow.startPairing()
            flow.updateCode("123456")
            backend.submitError = PairingFailure(code, text)
            flow.submit()
            val state = flow.state.value
            assertEquals(CodePairingStage.ERROR, state.stage)
            assertEquals(code, state.errorCode)
            assertNull(state.session)
            assertTrue(state.error.orEmpty().contains(text))
            assertNull(coordinator.activeSession())
            assertEquals(code, coordinator.lastResult()?.code)
        }
    }

    @Test
    fun `start failure exposes occupied unsupported and block codes`() = runBlocking {
        val backend = FakeBackend()
        val coordinator = PairingSessionCoordinator(clock = { 1_000L })
        val flow = CodePairingFlow(backend, coordinator, { 1_000L })
        backend.startError = PairingFailure(
            "PAIR_BUSY_CONTROLLING",
            "上一个掌机正在操控机器人，请先在上一个掌机上手动取消操控或断连后再配对"
        )
        flow.startPairing()
        assertEquals(CodePairingStage.ERROR, flow.state.value.stage)
        assertEquals("PAIR_BUSY_CONTROLLING", flow.state.value.errorCode)
        assertNull(coordinator.snapshot().busy)

        backend.startError = PairingFailure(
            "PAIR_BLOCKED",
            "该设备公钥已被禁止配对，封禁剩余时间 1小时59分59秒",
            remainingSeconds = 7199
        )
        flow.startPairing()
        assertEquals("PAIR_BLOCKED", flow.state.value.errorCode)
        assertEquals(7199L, flow.state.value.remainingSeconds)
        assertNotNull(flow.state.value.blockedUntilMs)
    }

    @Test
    fun `timeout cancels session and allows retry`() = runBlocking {
        var now = 1_000L
        val backend = FakeBackend()
        val coordinator = PairingSessionCoordinator(clock = { now })
        val flow = CodePairingFlow(backend, coordinator, { now })
        flow.startPairing()
        assertEquals(121_000L, flow.state.value.deadlineMs)
        assertFalse(flow.checkTimeout(nowMs = 120_999L))
        assertEquals(0, backend.cancelCalls)

        now = 121_000L
        assertTrue(flow.checkTimeout(nowMs = now))
        assertEquals(1, backend.cancelCalls)
        val timedOut = flow.state.value
        assertEquals(CodePairingStage.ERROR, timedOut.stage)
        assertNull(timedOut.session)
        assertEquals("PAIR_TIMEOUT", timedOut.errorCode)
        assertTrue(timedOut.error.orEmpty().contains("配对超时"))
        assertNull(coordinator.activeSession())
        assertEquals("PAIR_TIMEOUT", coordinator.lastResult()?.code)

        flow.startPairing()
        assertEquals(CodePairingStage.ENTERING, flow.state.value.stage)
    }

    @Test
    fun `closing active code session cancels even when cleanup fails`() = runBlocking {
        val backend = FakeBackend()
        val coordinator = PairingSessionCoordinator(clock = { 1_000L })
        val flow = CodePairingFlow(backend, coordinator, { 1_000L })
        flow.startPairing()
        flow.updateCode("123456")
        val cancelled = flow.dismiss()
        assertTrue(cancelled.closed)
        assertFalse(cancelled.refresh)
        assertTrue(cancelled.message.contains("已取消配对"))
        assertEquals(1, backend.cancelCalls)
        assertEquals(CodePairingStage.CLOSED, flow.state.value.stage)
        assertNull(coordinator.activeSession())
        assertEquals(true, coordinator.lastResult()?.canceled)

        val backend2 = FakeBackend()
        val coordinator2 = PairingSessionCoordinator(clock = { 1_000L })
        val flow2 = CodePairingFlow(backend2, coordinator2, { 1_000L })
        flow2.startPairing()
        backend2.cancelError = IllegalStateException("网络断开")
        val failed = flow2.dismiss()
        assertTrue(failed.closed)
        assertTrue(failed.message.contains("机器人清理请求失败"))
        assertNull(coordinator2.activeSession())
        assertEquals(false, coordinator2.lastResult()?.ok)
    }

    @Test
    fun `busy stage refuses close and shared coordinator blocks start`() = runBlocking {
        val backend = FakeBackend()
        val coordinator = PairingSessionCoordinator(clock = { 1_000L })
        val flow = CodePairingFlow(backend, coordinator, { 1_000L })
        val startGate = CompletableDeferred<Unit>()
        backend.startGate = startGate
        val startJob = launch(start = CoroutineStart.UNDISPATCHED) { flow.startPairing() }
        assertEquals(CodePairingStage.STARTING, flow.state.value.stage)
        assertTrue(flow.state.value.busy)
        assertFalse(flow.dismiss().closed)
        startGate.complete(Unit)
        startJob.join()
        assertEquals(CodePairingStage.ENTERING, flow.state.value.stage)

        val submitGate = CompletableDeferred<Unit>()
        backend.submitGate = submitGate
        flow.updateCode("123456")
        val submitJob = launch(start = CoroutineStart.UNDISPATCHED) { flow.submit() }
        assertEquals(CodePairingStage.SUBMITTING, flow.state.value.stage)
        assertFalse(flow.dismiss().closed)
        submitGate.complete(Unit)
        submitJob.join()
        assertEquals(CodePairingStage.SUCCESS, flow.state.value.stage)

        val coordinator2 = PairingSessionCoordinator(clock = { 1_000L })
        val flow2 = CodePairingFlow(FakeBackend(), coordinator2, { 1_000L })
        assertTrue(coordinator2.tryBegin(PairingOwner.COMMAND, "pair-start"))
        flow2.startPairing()
        assertEquals(CodePairingStage.ERROR, flow2.state.value.stage)
        assertEquals("PAIR_BUSY", flow2.state.value.errorCode)
        assertTrue(flow2.state.value.error.orEmpty().contains("已有配对任务正在进行"))
        coordinator2.finish()
        flow2.startPairing()
        assertEquals(CodePairingStage.ENTERING, flow2.state.value.stage)
    }
}
