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

class ColorPairingFlowTest {

    private class FakeBackend : PairingBackend {
        var startCalls = 0
        var submitCalls = 0
        var replayCalls = 0
        var cancelCalls = 0
        var submitted = mutableListOf<List<String>>()
        var startError: Exception? = null
        var submitError: Exception? = null
        var replayError: Exception? = null
        var cancelError: Exception? = null
        var startGate: CompletableDeferred<Unit>? = null
        var submitGate: CompletableDeferred<Unit>? = null
        var session = PairingUseCase.Session(
            sessionId = "s-color",
            method = "color",
            expiresAt = 0L,
            ttl = 60,
            timing = PairTiming()
        )
        var outcome = PairingUseCase.Outcome(
            serial = "SN-1",
            softwareSn = "SW-1",
            appKeyId = "k1",
            replaced = 0,
            tlsSpkiSha256 = "tls-1",
            host = "192.168.60.1",
            port = 9000
        )

        override suspend fun startColorPairing(): PairingUseCase.Session {
            startCalls++
            startGate?.await()
            startError?.let { throw it }
            return session
        }

        override suspend fun submitColors(
            sessionId: String,
            colors: List<String>
        ): PairingUseCase.Outcome {
            submitCalls++
            submitGate?.await()
            submitError?.let { throw it }
            submitted += colors
            return outcome
        }

        override suspend fun replayColor(sessionId: String): PairTiming {
            replayCalls++
            replayError?.let { throw it }
            return PairTiming(prepareS = 2.0, onS = 1.0, gapS = 0.25, count = 4)
        }

        override suspend fun startCodePairing(): PairingUseCase.Session =
            error("unused in color flow tests")

        override suspend fun submitCode(sessionId: String, code: String): PairingUseCase.Outcome =
            error("unused in color flow tests")

        override suspend fun cancelPairing(sessionId: String) {
            cancelCalls++
            cancelError?.let { throw it }
        }
    }

    private fun flowWith(
        backend: FakeBackend = FakeBackend(),
        coordinator: PairingSessionCoordinator = PairingSessionCoordinator(clock = { 1_000L }),
        clock: () -> Long = { 1_000L }
    ): Pair<ColorPairingFlow, FakeBackend> {
        val flow = ColorPairingFlow(backend, coordinator, clock)
        return flow to backend
    }

    @Test
    fun `initial dialog shows intro without network and can cancel silently`() = runBlocking {
        val (flow, backend) = flowWith()
        assertEquals(ColorPairingStage.INTRO, flow.state.value.stage)
        assertFalse(flow.state.value.busy)
        assertTrue(flow.state.value.canStart)
        assertEquals(0, backend.startCalls)

        val result = flow.dismiss()
        assertTrue(result.closed)
        assertFalse(result.refresh)
        assertEquals("", result.message)
        assertEquals(ColorPairingStage.CLOSED, flow.state.value.stage)
        assertEquals(0, backend.startCalls)
        assertEquals(0, backend.cancelCalls)
    }

    @Test
    fun `start pairing selects four colors allowing adjacent repeats and submits`() = runBlocking {
        val backend = FakeBackend()
        val coordinator = PairingSessionCoordinator(clock = { 1_000L })
        val flow = ColorPairingFlow(backend, coordinator, { 1_000L })

        flow.startPairing()
        val selecting = flow.state.value
        assertEquals(ColorPairingStage.SELECTING, selecting.stage)
        assertEquals("s-color", selecting.session?.sessionId)
        assertEquals(1, backend.startCalls)
        assertFalse(selecting.busy)
        assertEquals("s-color", coordinator.activeSession()?.sessionId)
        assertEquals(PairingOwner.UI, coordinator.activeSession()?.owner)
        assertNull(coordinator.snapshot().busy)

        flow.addColor("red")
        flow.addColor("RED")
        flow.undoColor()
        assertEquals(listOf("red"), flow.state.value.selectedColors)
        flow.addColor("yellow")
        flow.addColor("blue")
        flow.addColor("green")
        assertEquals(listOf("red", "yellow", "blue", "green"), flow.state.value.selectedColors)
        assertFalse(flow.state.value.canAddColor)
        flow.addColor("red")
        assertEquals(4, flow.state.value.selectedColors.size)
        assertTrue(flow.state.value.canSubmit)

        flow.submit()
        val success = flow.state.value
        assertEquals(ColorPairingStage.SUCCESS, success.stage)
        assertNull(success.session)
        assertEquals("SN-1", success.outcome?.serial)
        assertEquals(listOf(listOf("red", "yellow", "blue", "green")), backend.submitted)
        assertNull(coordinator.activeSession())
        assertNull(coordinator.snapshot().busy)
        assertEquals(true, coordinator.lastResult()?.ok)
        assertEquals("SN-1", coordinator.lastResult()?.serial)
        assertEquals("k1", coordinator.lastResult()?.appKeyId)
        assertEquals("192.168.60.1", coordinator.lastResult()?.host)

        val closed = flow.dismiss()
        assertTrue(closed.closed)
        assertTrue(closed.refresh)
        assertEquals(0, backend.cancelCalls)
        assertEquals(ColorPairingStage.CLOSED, flow.state.value.stage)
    }

    @Test
    fun `fourth selected color auto submits without separate submit action`() = runBlocking {
        val backend = FakeBackend()
        val coordinator = PairingSessionCoordinator(clock = { 1_000L })
        val flow = ColorPairingFlow(backend, coordinator, { 1_000L })
        flow.startPairing()

        flow.addColorAndAutoSubmit("red")
        flow.addColorAndAutoSubmit("yellow")
        flow.addColorAndAutoSubmit("blue")
        assertEquals(0, backend.submitCalls)
        assertEquals(ColorPairingStage.SELECTING, flow.state.value.stage)

        flow.addColorAndAutoSubmit("green")
        assertEquals(1, backend.submitCalls)
        assertEquals(listOf(listOf("red", "yellow", "blue", "green")), backend.submitted)
        assertEquals(ColorPairingStage.SUCCESS, flow.state.value.stage)
        assertNull(coordinator.activeSession())
    }

    @Test
    fun `replay requests new display and clears selected colors`() = runBlocking {
        val (flow, backend) = flowWith()
        flow.startPairing()
        flow.addColor("red")
        flow.addColor("yellow")
        flow.replay()
        assertEquals(1, backend.replayCalls)
        val state = flow.state.value
        assertEquals(ColorPairingStage.SELECTING, state.stage)
        assertTrue(state.selectedColors.isEmpty())
        assertTrue(state.message.contains("重播"))
        assertNotNull(state.session)
    }

    @Test
    fun `invalid color clears selection keeps session and allows retry`() = runBlocking {
        val backend = FakeBackend()
        val coordinator = PairingSessionCoordinator(clock = { 1_000L })
        val flow = ColorPairingFlow(backend, coordinator, { 1_000L })
        flow.startPairing()
        flow.addColor("red")
        flow.addColor("yellow")
        flow.addColor("blue")
        flow.addColor("green")
        backend.submitError = PairingFailure(
            "PAIR_COLOR_INVALID",
            "颜色序列错误，请重新观察灯板（可点“重播”）后再试，剩余 2 次尝试",
            remainingAttempts = 2
        )
        flow.submit()

        val failed = flow.state.value
        assertEquals(ColorPairingStage.SELECTING, failed.stage)
        assertEquals("s-color", failed.session?.sessionId)
        assertTrue(failed.selectedColors.isEmpty())
        assertTrue(failed.error.orEmpty().contains("颜色序列错误"))
        assertEquals("s-color", coordinator.activeSession()?.sessionId)
        assertNull(coordinator.snapshot().busy)
        assertEquals(false, coordinator.lastResult()?.ok)
        assertEquals("PAIR_COLOR_INVALID", coordinator.lastResult()?.code)
        assertTrue(failed.canSubmit == false)

        backend.submitError = null
        flow.addColor("red")
        flow.addColor("red")
        flow.addColor("blue")
        flow.addColor("green")
        flow.submit()
        assertEquals(ColorPairingStage.SUCCESS, flow.state.value.stage)
        assertNull(coordinator.activeSession())
    }

    @Test
    fun `terminal failure ends session shows ban time and keeps dialog retryable`() = runBlocking {
        val backend = FakeBackend()
        val coordinator = PairingSessionCoordinator(clock = { 1_000L })
        val flow = ColorPairingFlow(backend, coordinator, { 1_000L })
        flow.startPairing()
        listOf("red", "yellow", "blue", "green").forEach(flow::addColor)
        backend.submitError = PairingFailure(
            "PAIR_BLOCKED",
            "该设备公钥已被禁止配对，封禁剩余时间 1小时0分0秒",
            remainingSeconds = 3600
        )
        flow.submit()

        val failed = flow.state.value
        assertEquals(ColorPairingStage.ERROR, failed.stage)
        assertNull(failed.session)
        assertTrue(failed.error.orEmpty().contains("1小时0分0秒"))
        assertTrue(failed.error.orEmpty().contains("灯板已恢复默认灯色"))
        assertNull(coordinator.activeSession())
        assertNull(coordinator.snapshot().busy)
        assertEquals("PAIR_BLOCKED", coordinator.lastResult()?.code)
        assertEquals(3600L, coordinator.lastResult()?.remainingSeconds)
        assertTrue(failed.canStart)

        backend.submitError = null
        flow.startPairing()
        assertEquals(ColorPairingStage.SELECTING, flow.state.value.stage)
    }

    @Test
    fun `start failure shows error and can be retried`() = runBlocking {
        val backend = FakeBackend()
        val coordinator = PairingSessionCoordinator(clock = { 1_000L })
        val flow = ColorPairingFlow(backend, coordinator, { 1_000L })
        backend.startError = IllegalStateException("无法连接机器人: timeout")
        flow.startPairing()
        assertEquals(ColorPairingStage.ERROR, flow.state.value.stage)
        assertTrue(flow.state.value.error.orEmpty().contains("发起配对失败"))
        assertNull(coordinator.snapshot().busy)
        assertNull(coordinator.activeSession())

        backend.startError = null
        flow.startPairing()
        assertEquals(ColorPairingStage.SELECTING, flow.state.value.stage)
        assertEquals(2, backend.startCalls)
    }

    @Test
    fun `timeout cancels session restores lamp and allows retry without real delay`() = runBlocking {
        var now = 1_000L
        val backend = FakeBackend()
        val coordinator = PairingSessionCoordinator(clock = { now })
        val flow = ColorPairingFlow(backend, coordinator, { now })
        flow.startPairing()
        assertEquals(61_000L, flow.state.value.deadlineMs)

        assertFalse(flow.checkTimeout(nowMs = 60_999L))
        assertEquals(0, backend.cancelCalls)

        now = 61_000L
        assertTrue(flow.checkTimeout(nowMs = now))
        assertEquals(1, backend.cancelCalls)
        val timedOut = flow.state.value
        assertEquals(ColorPairingStage.ERROR, timedOut.stage)
        assertNull(timedOut.session)
        assertTrue(timedOut.error.orEmpty().contains("配对超时"))
        assertTrue(timedOut.error.orEmpty().contains("机器人灯板已恢复默认灯色"))
        assertNull(coordinator.activeSession())
        assertEquals("PAIR_TIMEOUT", coordinator.lastResult()?.code)
        assertTrue(timedOut.canStart)

        flow.startPairing()
        assertEquals(ColorPairingStage.SELECTING, flow.state.value.stage)
    }

    @Test
    fun `closing active session cancels pairing and closes even when cleanup fails`() = runBlocking {
        val backend = FakeBackend()
        val coordinator = PairingSessionCoordinator(clock = { 1_000L })
        val flow = ColorPairingFlow(backend, coordinator, { 1_000L })
        flow.startPairing()
        flow.addColor("red")
        val cancelled = flow.dismiss()
        assertTrue(cancelled.closed)
        assertFalse(cancelled.refresh)
        assertTrue(cancelled.message.contains("已取消配对"))
        assertEquals(1, backend.cancelCalls)
        assertEquals(ColorPairingStage.CLOSED, flow.state.value.stage)
        assertNull(coordinator.activeSession())
        assertEquals(true, coordinator.lastResult()?.canceled)

        val backend2 = FakeBackend()
        val coordinator2 = PairingSessionCoordinator(clock = { 1_000L })
        val flow2 = ColorPairingFlow(backend2, coordinator2, { 1_000L })
        flow2.startPairing()
        backend2.cancelError = IllegalStateException("网络断开")
        val failedCleanup = flow2.dismiss()
        assertTrue(failedCleanup.closed)
        assertTrue(failedCleanup.message.contains("机器人清理请求失败"))
        assertEquals(ColorPairingStage.CLOSED, flow2.state.value.stage)
        assertNull(coordinator2.activeSession())
        assertEquals(false, coordinator2.lastResult()?.ok)
        assertEquals(true, coordinator2.lastResult()?.canceled)
    }

    @Test
    fun `busy stage refuses close and duplicate actions`() = runBlocking {
        val backend = FakeBackend()
        val coordinator = PairingSessionCoordinator(clock = { 1_000L })
        val flow = ColorPairingFlow(backend, coordinator, { 1_000L })

        val startGate = CompletableDeferred<Unit>()
        backend.startGate = startGate
        val startJob = launch(start = CoroutineStart.UNDISPATCHED) { flow.startPairing() }
        assertEquals(ColorPairingStage.STARTING, flow.state.value.stage)
        assertTrue(flow.state.value.busy)
        assertFalse(flow.dismiss().closed)
        flow.startPairing()
        assertEquals(1, backend.startCalls)
        assertEquals(ColorPairingStage.STARTING, flow.state.value.stage)
        startGate.complete(Unit)
        startJob.join()
        assertEquals(ColorPairingStage.SELECTING, flow.state.value.stage)

        val submitGate = CompletableDeferred<Unit>()
        backend.submitGate = submitGate
        listOf("red", "yellow", "blue", "green").forEach(flow::addColor)
        val submitJob = launch(start = CoroutineStart.UNDISPATCHED) { flow.submit() }
        assertEquals(ColorPairingStage.SUBMITTING, flow.state.value.stage)
        assertTrue(flow.state.value.busy)
        assertFalse(flow.dismiss().closed)
        assertEquals(ColorPairingStage.SUBMITTING, flow.state.value.stage)
        submitGate.complete(Unit)
        submitJob.join()
        assertEquals(ColorPairingStage.SUCCESS, flow.state.value.stage)
    }

    @Test
    fun `clear reset and replay timing fields support page reuse`() = runBlocking {
        var now = 1_000L
        val backend = FakeBackend()
        val coordinator = PairingSessionCoordinator(clock = { now })
        val flow = ColorPairingFlow(backend, coordinator, { now })
        flow.startPairing()
        assertEquals(1_000L, flow.state.value.flashStartedAtMs)
        assertEquals(3.0, flow.state.value.flashTiming.prepareS, 0.0)
        flow.addColor("red")
        flow.addColor("red")
        assertTrue(flow.state.value.canClear)
        flow.clearColors()
        assertTrue(flow.state.value.selectedColors.isEmpty())
        assertFalse(flow.state.value.canClear)

        now = 2_500L
        flow.addColor("blue")
        flow.replay()
        val replayed = flow.state.value
        assertTrue(replayed.selectedColors.isEmpty())
        assertEquals(2_500L, replayed.flashStartedAtMs)
        assertEquals(2.0, replayed.flashTiming.prepareS, 0.0)
        assertNull(replayed.errorCode)

        flow.clearColors()
        val closed = flow.dismiss()
        assertTrue(closed.closed)
        flow.reset()
        assertEquals(ColorPairingStage.INTRO, flow.state.value.stage)
        assertNull(flow.state.value.session)
    }

    @Test
    fun `start failures expose occupied and unsupported codes for page routing`() = runBlocking {
        val backend = FakeBackend()
        val coordinator = PairingSessionCoordinator(clock = { 1_000L })
        val flow = ColorPairingFlow(backend, coordinator, { 1_000L })
        backend.startError = PairingFailure(
            "PAIR_BUSY_CONTROLLING",
            "上一个掌机正在操控机器人，请先在上一个掌机上手动取消操控或断连后再配对"
        )
        flow.startPairing()
        assertEquals(ColorPairingStage.ERROR, flow.state.value.stage)
        assertEquals("PAIR_BUSY_CONTROLLING", flow.state.value.errorCode)
        assertNull(coordinator.activeSession())

        flow.reset()
        backend.startError = PairingFailure(
            "PAIR_METHOD_UNSUPPORTED",
            "机器人不支持该配对方式"
        )
        flow.startPairing()
        assertEquals("PAIR_METHOD_UNSUPPORTED", flow.state.value.errorCode)
    }

    @Test
    fun `invalid color and block failures keep error metadata`() = runBlocking {
        val backend = FakeBackend()
        val coordinator = PairingSessionCoordinator(clock = { 1_000L })
        val flow = ColorPairingFlow(backend, coordinator, { 1_000L })
        flow.startPairing()
        listOf("red", "red", "blue", "green").forEach(flow::addColor)
        backend.submitError = PairingFailure(
            "PAIR_COLOR_INVALID",
            "颜色序列错误，剩余 2 次尝试",
            remainingAttempts = 2
        )
        flow.submit()
        assertEquals("PAIR_COLOR_INVALID", flow.state.value.errorCode)
        assertEquals(2, flow.state.value.remainingAttempts)

        listOf("red", "red", "blue", "green").forEach(flow::addColor)
        backend.submitError = PairingFailure(
            "PAIR_BLOCKED",
            "该设备公钥已被禁止配对，封禁剩余时间 2小时0分0秒",
            remainingSeconds = 7200,
            remainingAttempts = 0
        )
        flow.submit()
        assertEquals(ColorPairingStage.ERROR, flow.state.value.stage)
        assertEquals("PAIR_BLOCKED", flow.state.value.errorCode)
        assertEquals(7200L, flow.state.value.remainingSeconds)
        assertNotNull(flow.state.value.blockedUntilMs)
    }

    @Test
    fun `shared coordinator busy blocks dialog start until command finishes`() = runBlocking {
        val backend = FakeBackend()
        val coordinator = PairingSessionCoordinator(clock = { 1_000L })
        val flow = ColorPairingFlow(backend, coordinator, { 1_000L })
        assertTrue(coordinator.tryBegin(PairingOwner.COMMAND, "pair-start"))

        flow.startPairing()
        assertEquals(ColorPairingStage.ERROR, flow.state.value.stage)
        assertEquals("PAIR_BUSY", flow.state.value.errorCode)
        assertTrue(flow.state.value.error.orEmpty().contains("已有配对任务正在进行"))
        assertEquals(0, backend.startCalls)
        assertFalse(coordinator.lastResult()?.ok == true)

        coordinator.finish()
        flow.startPairing()
        assertEquals(ColorPairingStage.SELECTING, flow.state.value.stage)
        assertEquals(1, backend.startCalls)
    }
}
