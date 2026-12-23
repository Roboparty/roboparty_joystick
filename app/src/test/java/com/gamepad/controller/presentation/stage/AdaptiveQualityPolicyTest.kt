// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.stage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
}
