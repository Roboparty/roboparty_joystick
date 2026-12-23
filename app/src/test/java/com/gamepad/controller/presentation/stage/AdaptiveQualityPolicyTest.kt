// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.stage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class AdaptiveQualityPolicyTest {

    private fun caps(
        gpu: String = "Adreno (TM) 610",
        vendor: String = "Qualcomm",
        gles: String = "3.2",
        width: Int = 1920,
        height: Int = 1080,
        hz: Double = 60.0,
        api: Int = 34,
        memMb: Long = 4096L
    ) = DeviceCapabilities(
        gpuVendor = vendor,
        gpuRenderer = gpu,
        glEsVersion = gles,
        widthPx = width,
        heightPx = height,
        refreshHz = hz,
        apiLevel = api,
        totalMemoryMb = memMb
    )

    @Test
    fun handheld1080pSelectsBalancedReferenceTier() {
        val tier = StageQualityPolicy.selectTier(caps())
        assertEquals(QualityTierId.BALANCED, tier.id)
        assertEquals(0.75f, tier.renderScale, 0.001f)
        assertEquals(2, tier.msaa)
        assertEquals("blob", tier.shadow)
        assertEquals("simple", tier.background)
    }

    @Test
    fun tablet2560HighRefreshSelectsScale050Msaa2() {
        val tier = StageQualityPolicy.selectTier(
            caps(
                gpu = "Mali-G57 MC2",
                vendor = "ARM",
                width = 2560,
                height = 1600,
                hz = 90.0,
                api = 36,
                memMb = 8192L
            )
        )
        assertEquals(QualityTierId.HIGH_RES, tier.id)
        assertEquals(0.50f, tier.renderScale, 0.001f)
        assertEquals(2, tier.msaa)
        assertEquals("blob", tier.shadow)
        assertEquals("simple", tier.background)
    }

    @Test
    fun lowEndGpuLowMemoryOrOldApiFallsBackToLowMsaa() {
        assertEquals(QualityTierId.LOW_MSAA, StageQualityPolicy.selectTier(caps(gpu = "Adreno (TM) 308")).id)
        assertEquals(QualityTierId.LOW_MSAA, StageQualityPolicy.selectTier(caps(memMb = 2048L)).id)
        assertEquals(QualityTierId.LOW_MSAA, StageQualityPolicy.selectTier(caps(api = 28)).id)
        assertEquals(QualityTierId.LOW_MSAA, StageQualityPolicy.selectTier(caps(gles = "2.0")).id)
    }

    @Test
    fun highRefreshSmallScreenCapsAtBalanced() {
        val tier = StageQualityPolicy.selectTier(caps(width = 1280, height = 720, hz = 120.0, memMb = 8192L))
        assertEquals(QualityTierId.BALANCED, tier.id)
    }

    @Test
    fun resolveTierSupportsExplicitTierAndOverrides() {
        val resolved = StageQualityPolicy.resolveTier(
            requested = "balanced",
            caps = caps(),
            scaleOverride = 0.9f,
            msaaOverride = 4,
            shadowOverride = "full",
            backgroundOverride = "proc"
        )
        assertEquals(QualityTierId.BALANCED, resolved.id)
        assertEquals(0.9f, resolved.renderScale, 0.001f)
        assertEquals(4, resolved.msaa)
        assertEquals("full", resolved.shadow)
        assertEquals("proc", resolved.background)

        val auto = StageQualityPolicy.resolveTier("auto", caps(width = 1920, height = 1080))
        assertEquals(0.75f, auto.renderScale, 0.001f)
        try {
            StageQualityPolicy.resolveTier("ultra", caps())
            fail("unknown tier should fail")
        } catch (expected: IllegalStateException) {
            // expected
        }
    }

    @Test
    fun downgradeLadderFollowsResolutionMsaaShadowBackground() {
        val ladder = listOf(
            QualityTier.FULL to QualityTier.BALANCED, // resolution
            QualityTier.BALANCED to QualityTier.HIGH_RES, // resolution
            QualityTier.HIGH_RES to QualityTier.LOW_MSAA, // MSAA
            QualityTier.LOW_MSAA to QualityTier.LOW_SHADOW, // shadow
            QualityTier.LOW_SHADOW to QualityTier.MINIMAL // background
        )
        for ((from, to) in ladder) {
            assertEquals(to, StageQualityPolicy.nextLower(from))
        }
        assertNull(StageQualityPolicy.nextLower(QualityTier.MINIMAL))
        assertEquals(1.0f, QualityTier.FULL.renderScale, 0.001f)
        assertEquals(0, QualityTier.MINIMAL.msaa)
        assertEquals("none", QualityTier.MINIMAL.shadow)
        assertEquals("flat", QualityTier.MINIMAL.background)
    }

    @Test
    fun pacingLocks60Or30AndNeverAllows90() {
        val h60On90 = StageQualityPolicy.pacingFor(60, 90.0)
        assertTrue(h60On90.paced)
        assertEquals(16_666_666L, h60On90.periodNanos)

        val h60On60 = StageQualityPolicy.pacingFor(60, 60.0)
        assertFalse(h60On60.paced)
        assertEquals(16_666_666L, h60On60.periodNanos)

        val h30On90 = StageQualityPolicy.pacingFor(30, 90.0)
        assertTrue(h30On90.paced)
        assertEquals(33_333_333L, h30On90.periodNanos)

        val h30On120 = StageQualityPolicy.pacingFor(30, 120.0)
        assertTrue(h30On120.paced)

        try {
            StageQualityPolicy.pacingFor(90, 90.0)
            fail("90fps must be rejected")
        } catch (expected: IllegalArgumentException) {
            // expected
        }
    }

    @Test
    fun runtimeBudgetUsesHysteresis() {
        assertTrue(StageQualityPolicy.isBelowBudget(50.0, 60))
        assertFalse(StageQualityPolicy.isBelowBudget(54.0, 60))
        assertTrue(StageQualityPolicy.isBelowBudget(25.0, 30))
        assertFalse(StageQualityPolicy.isBelowBudget(0.0, 60))
        assertFalse(StageQualityPolicy.isBelowBudget(59.0, 60))

        assertFalse(StageQualityPolicy.shouldDowngrade(1))
        assertTrue(StageQualityPolicy.shouldDowngrade(2))
        assertTrue(StageQualityPolicy.shouldDowngrade(3))
    }

    @Test
    fun capabilitiesSummaryListsProbeInputsAndFallbacks() {
        val c = caps().copy(fallbacks = listOf("kgsl"))
        val s = c.summary
        assertTrue(s.contains("Adreno"))
        assertTrue(s.contains("gles=3.2"))
        assertTrue(s.contains("1920x1080"))
        assertTrue(s.contains("refresh=60.0Hz"))
        assertTrue(s.contains("api=34"))
        assertTrue(s.contains("mem=4096MB"))
        assertTrue(s.contains("fallbacks=kgsl"))
    }

    @Test
    fun homeSelectionPreservesProven1024Msaa4OnCapableDevices() {
        val handheldTier = StageQualityPolicy.selectHomeTier(caps())
        val tabletTier = StageQualityPolicy.selectHomeTier(
            caps(
                gpu = "Mali-G57 MC2",
                vendor = "ARM",
                width = 2560,
                height = 1600,
                hz = 90.0,
                api = 36,
                memMb = 8192L
            )
        )
        assertEquals(QualityTier.FULL, handheldTier)
        assertEquals(QualityTier.FULL, tabletTier)
        val quality = StageQualityPolicy.toHomeStageQuality(handheldTier)
        assertEquals(1024, quality.homeResolution)
        assertEquals(4, quality.homeMsaa)
        assertEquals("blob", quality.shadow)
        assertEquals("simple", quality.background)
        assertEquals(null, quality.renderScale)
        assertEquals(null, quality.renderMsaa)

        val native = StageQualityPolicy.applyHomeTier(
            StageConfig(),
            handheldTier,
            displayRefreshHz = 90.0,
            configRevision = 3
        ).nativeConfigString(1920)
        assertTrue(native.contains("scene=home"))
        assertTrue(native.contains("homeRes=1024"))
        assertTrue(native.contains("msaa=4"))
        assertTrue(native.contains("scale=1.00"))
        assertTrue(native.contains("fps=60"))
        assertTrue(native.contains("paced=1"))
        assertTrue(native.contains("shadow=blob"))
        assertTrue(native.contains("bg=simple"))

        // 探测失败/能力未知时仍回退 proven HOME 默认，不阻塞无 GL 静态兜底。
        assertEquals(QualityTier.FULL, StageQualityPolicy.selectHomeTier(DeviceCapabilities()))
        assertEquals(QualityTier.FULL, StageQualityPolicy.selectHomeTier(caps(width = 0, height = 0)))
    }

    @Test
    fun homeLowEndStartsReducedAndLadderKeepsOrder() {
        val lowTier = StageQualityPolicy.selectHomeTier(caps(gpu = "Adreno (TM) 308"))
        assertEquals(QualityTier.HIGH_RES, lowTier)
        assertEquals(768, lowTier.homeResolution)
        assertEquals(2, lowTier.homeMsaa)

        val fullNative = StageQualityPolicy.applyHomeTier(StageConfig(), QualityTier.FULL, 60.0)
            .nativeConfigString(1920)
        val balancedNative = StageQualityPolicy.applyHomeTier(StageConfig(), QualityTier.BALANCED, 60.0)
            .nativeConfigString(1920)
        val highResNative = StageQualityPolicy.applyHomeTier(StageConfig(), QualityTier.HIGH_RES, 60.0)
            .nativeConfigString(1920)
        assertTrue(fullNative.contains("homeRes=1024"))
        assertTrue(fullNative.contains("msaa=4"))
        assertTrue(balancedNative.contains("homeRes=768"))
        assertTrue(balancedNative.contains("msaa=4"))
        assertTrue(highResNative.contains("homeRes=768"))
        assertTrue(highResNative.contains("msaa=2"))

        // 严格按 分辨率 -> MSAA -> 阴影 -> 背景 降档，每一步只改一个维度。
        val t1 = QualityTier.FULL
        val t2 = StageQualityPolicy.nextLower(t1)!!
        assertEquals(t1.homeMsaa, t2.homeMsaa)
        assertEquals(t1.shadow, t2.shadow)
        assertEquals(t1.background, t2.background)
        assertTrue(t2.homeResolution < t1.homeResolution)

        val t3 = StageQualityPolicy.nextLower(t2)!!
        assertEquals(t2.homeResolution, t3.homeResolution)
        assertEquals(t2.shadow, t3.shadow)
        assertEquals(t2.background, t3.background)
        assertTrue(t3.homeMsaa < t2.homeMsaa)

        val t4 = StageQualityPolicy.nextLower(t3)!!
        assertEquals(t3.homeResolution, t4.homeResolution)
        assertEquals(t3.shadow, t4.shadow)
        assertEquals(t3.background, t4.background)
        assertTrue(t4.homeMsaa < t3.homeMsaa)

        val t5 = StageQualityPolicy.nextLower(t4)!!
        assertEquals(t4.homeMsaa, t5.homeMsaa)
        assertEquals(t4.background, t5.background)
        assertNotEquals(t4.shadow, t5.shadow)

        val t6 = StageQualityPolicy.nextLower(t5)!!
        assertEquals(t5.homeResolution, t6.homeResolution)
        assertEquals(t5.homeMsaa, t6.homeMsaa)
        assertEquals(t5.shadow, t6.shadow)
        assertNotEquals(t5.background, t6.background)
        assertNull(StageQualityPolicy.nextLower(t6))
    }

    @Test
    fun timeBasedPacingTicksAt60Or30On90And120Hz() {
        fun simulate(refreshHz: Int, targetFps: Int, seconds: Int = 3): Int {
            val framePeriodNs = 1_000_000_000L / refreshHz
            var nextTickNs = 0L
            var lastPeriodNs = 0L
            var ticks = 0
            var t = 0L
            val end = seconds * 1_000_000_000L
            while (t < end) {
                val d = StageQualityPolicy.nextPacingTick(
                    t, nextTickNs, lastPeriodNs, targetFps, refreshHz.toDouble()
                )
                nextTickNs = d.nextTickNs
                lastPeriodNs = d.periodNs
                if (d.sendTick) ticks++
                t += framePeriodNs
            }
            return ticks
        }
        val ticks60On90 = simulate(90, 60)
        val ticks30On90 = simulate(90, 30)
        val ticks60On120 = simulate(120, 60)
        val ticks30On120 = simulate(120, 30)
        assertTrue("90Hz/60 ticks=$ticks60On90", ticks60On90 in 177..183)
        assertTrue("90Hz/30 ticks=$ticks30On90", ticks30On90 in 87..93)
        assertTrue("120Hz/60 ticks=$ticks60On120", ticks60On120 in 177..183)
        assertTrue("120Hz/30 ticks=$ticks30On120", ticks30On120 in 87..93)
        // 绝不按 90/120 满帧发送 tick（3s 窗口每秒约 60/30，不是 90/120）
        assertTrue(ticks60On90 / 3.0 < 65.0)
        assertTrue(ticks30On90 / 3.0 < 35.0)

        // 60Hz 60fps 由 eglSwapInterval(1) 锁帧，不再发 tick，避免双重 pacing。
        assertEquals(0, simulate(60, 60))
        val nonPaced = StageQualityPolicy.nextPacingTick(
            1_000_000_000L, 0L, 0L, targetFps = 60, refreshHz = 60.0
        )
        assertFalse(nonPaced.sendTick)
        assertFalse(StageQualityPolicy.pacingFor(60, 60.0).paced)
        assertTrue(StageQualityPolicy.pacingFor(30, 60.0).paced)
        assertTrue(StageQualityPolicy.pacingFor(60, 120.0).paced)
    }

    @Test
    fun homeRuntimeDegradeTrackerUsesRenderedWindowsOnly() {
        val tracker = HomeFrameTimeDegradeTracker(QualityTier.FULL, targetFps = 60)
        // 低帧连续两个窗口才降档，且顺序为 FULL -> BALANCED（只降分辨率）
        assertNull(tracker.observe(frames = 10, elapsedSeconds = 0.5)) // 20fps
        assertEquals(1, tracker.lowWindows)
        val degraded = tracker.observe(frames = 10, elapsedSeconds = 0.5)
        assertEquals(QualityTier.BALANCED, degraded)
        assertEquals(0, tracker.lowWindows)
        assertNull(tracker.observe(frames = 30, elapsedSeconds = 0.5)) // 60fps 正常
        assertEquals(0, tracker.lowWindows)
        // 空闲零帧窗口不计为低帧，重置累计
        assertNull(tracker.observe(frames = 0, elapsedSeconds = 0.5))
        assertEquals(0, tracker.lowWindows)
        assertNull(tracker.observe(frames = 10, elapsedSeconds = 0.5))
        assertNull(tracker.observe(frames = 0, elapsedSeconds = 0.5))
        assertEquals(0, tracker.lowWindows)

        // 关闭自动降档时不改变档位
        val disabled = HomeFrameTimeDegradeTracker(QualityTier.FULL, targetFps = 60, enabled = false)
        repeat(5) { assertNull(disabled.observe(1, 0.5)) }
        assertEquals(QualityTier.FULL, disabled.tier)

        // 降到最低档后不再返回新档位
        val bottom = HomeFrameTimeDegradeTracker(QualityTier.MINIMAL, targetFps = 60)
        repeat(4) { assertNull(bottom.observe(1, 0.5)) }
        assertEquals(QualityTier.MINIMAL, bottom.tier)
    }
}
