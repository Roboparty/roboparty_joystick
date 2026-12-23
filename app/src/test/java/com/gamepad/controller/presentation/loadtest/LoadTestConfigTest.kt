// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.loadtest

import com.gamepad.controller.presentation.stage.DeviceCapabilities
import com.gamepad.controller.presentation.stage.QualityTier
import com.gamepad.controller.presentation.stage.StageConfig
import com.gamepad.controller.presentation.stage.StageLoadOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class LoadTestConfigTest {

    private val handheld = DeviceCapabilities(
        gpuVendor = "Qualcomm",
        gpuRenderer = "Adreno (TM) 610",
        glEsVersion = "3.2",
        widthPx = 1920,
        heightPx = 1080,
        refreshHz = 60.0,
        apiLevel = 34,
        totalMemoryMb = 4096L
    )

    private val tablet = handheld.copy(
        widthPx = 2560,
        heightPx = 1600,
        refreshHz = 90.0,
        gpuRenderer = "Mali-G57 MC2",
        gpuVendor = "ARM",
        totalMemoryMb = 8192L,
        apiLevel = 36
    )

    @Test
    fun defaultStageConfigDoesNotEnableHiddenLoads() {
        val cfg = StageConfig()
        assertFalse(cfg.load.enabled)
        val native = cfg.nativeConfigString(1920)
        assertFalse(native.contains("bench=1"))
        assertTrue(native.contains("scene=home"))
        assertEquals(StageLoadOptions(), cfg.load)
    }

    @Test
    fun applyArgsParsesAllConfigurableFields() {
        val cfg = LoadTestConfig.applyArgs(
            LoadTestConfig(),
            listOf(
                "scene=home", "fps=30", "hud=0", "quality=balanced", "scale=0.6",
                "msaa=0", "shadow=none", "bg=flat", "3d=0", "control=0",
                "controlHz=30", "input=0", "inputHz=100", "comm=0", "jointHz=100",
                "jointDropEvery=20", "nice=10", "mask=0xF0", "autodrag=0",
                "autoDegrade=0", "label=t14_heavy"
            )
        )
        assertEquals(LoadTestScene.HOME, cfg.scene)
        assertEquals(30, cfg.targetFps)
        assertFalse(cfg.hud)
        assertEquals("balanced", cfg.quality)
        assertEquals(0.6f, cfg.scaleOverride!!, 0.001f)
        assertEquals(0, cfg.msaaOverride)
        assertEquals("none", cfg.shadowOverride)
        assertEquals("flat", cfg.backgroundOverride)
        assertTrue(cfg.paused)
        assertFalse(cfg.controlEnabled)
        assertEquals(30, cfg.controlHz)
        assertFalse(cfg.inputEnabled)
        assertEquals(100, cfg.inputHz)
        assertFalse(cfg.commEnabled)
        assertEquals(100, cfg.jointHz)
        assertEquals(20, cfg.jointDropEvery)
        assertEquals(10, cfg.renderNice)
        assertEquals(0xF0L, cfg.renderCpuMask)
        assertFalse(cfg.autoDegrade)
        assertEquals("t14_heavy", cfg.label)
    }

    @Test
    fun invalidArgsAreRejectedBeforeChangingState() {
        val bad = listOf(
            listOf("fps=90"),
            listOf("msaa=3"),
            listOf("scene=unknown"),
            listOf("quality=ultra"),
            listOf("scale=5"),
            listOf("nice=99"),
            listOf("jointHz=500"),
            listOf("mask=zzz"),
            listOf("hud"),
            listOf("nope=1")
        )
        for (args in bad) {
            try {
                LoadTestConfig.applyArgs(LoadTestConfig(), args)
                fail("expected bad args: $args")
            } catch (expected: IllegalArgumentException) {
                // expected
            }
        }
    }

    @Test
    fun autoTierAndStageConfigEmitBenchAndPacing() {
        val tabletCfg = LoadTestConfig(scene = LoadTestScene.T14, targetFps = 60)
        val tier = tabletCfg.resolveTier(tablet)
        assertEquals(QualityTier.HIGH_RES, tier)
        val native60 = tabletCfg.toStageConfig(90.0, tier).nativeConfigString(2560)
        assertTrue(native60.contains("scene=t14"))
        assertTrue(native60.contains("scale=0.50"))
        assertTrue(native60.contains("msaa=2"))
        assertTrue(native60.contains("fps=60"))
        assertTrue(native60.contains("paced=1"))
        assertTrue(native60.contains("bench=1"))
        assertTrue(native60.contains("control=1;controlHz=50"))
        assertTrue(native60.contains("input=1;inputHz=200"))
        assertTrue(native60.contains("comm=1"))
        assertTrue(native60.contains("jointHz=50"))
        assertTrue(native60.contains("renderNice=5"))
        assertFalse(native60.contains("fps=90"))

        val native30 = tabletCfg.copy(targetFps = 30).toStageConfig(90.0, tier).nativeConfigString(2560)
        assertTrue(native30.contains("fps=30"))
        assertTrue(native30.contains("paced=1"))

        val handheldTier = tabletCfg.resolveTier(handheld)
        assertEquals(QualityTier.BALANCED, handheldTier)
        val nativeHandheld = tabletCfg.toStageConfig(60.0, handheldTier).nativeConfigString(1920)
        assertTrue(nativeHandheld.contains("scale=0.75"))
        assertTrue(nativeHandheld.contains("paced=0"))
    }

    @Test
    fun overridesAndHomeSceneConfig() {
        val cfg = LoadTestConfig(
            scene = LoadTestScene.HOME,
            targetFps = 60,
            scaleOverride = 0.5f,
            msaaOverride = 0,
            shadowOverride = "none",
            backgroundOverride = "flat",
            jointHz = 0,
            controlEnabled = false,
            inputEnabled = false,
            commEnabled = false,
            renderNice = 0,
            renderCpuMask = 0L
        )
        val tier = cfg.resolveTier(handheld)
        assertEquals(0.5f, tier.renderScale, 0.001f)
        assertEquals(0, tier.msaa)
        val native = cfg.toStageConfig(60.0, tier).nativeConfigString(1920)
        assertTrue(native.contains("scene=home"))
        assertTrue(native.contains("autodrag=1"))
        assertTrue(native.contains("route=0"))
        assertTrue(native.contains("jointHz=0"))
        assertTrue(native.contains("control=0"))
        assertTrue(native.contains("input=0"))
        assertTrue(native.contains("comm=0"))
        assertTrue(native.contains("renderNice=0"))
        assertTrue(native.contains("shadow=none"))
        assertTrue(native.contains("bg=flat"))

        val autoDragExplicit = cfg.copy(autodrag = false).toStageConfig(60.0, tier).nativeConfigString(1920)
        assertTrue(autoDragExplicit.contains("autodrag=0"))
    }

    @Test
    fun tierLadderAndDescribeReflectConfig() {
        val cfg = LoadTestConfig(scene = LoadTestScene.T14, targetFps = 60, renderNice = 5)
        val desc = cfg.describe(QualityTier.BALANCED)
        assertTrue(desc.contains("scene=t14"))
        assertTrue(desc.contains("fps=60"))
        assertTrue(desc.contains("tier=balanced"))
        assertTrue(desc.contains("scale=0.75"))
        assertTrue(desc.contains("msaa=2"))
        assertTrue(desc.contains("joint=50Hz"))
        assertTrue(desc.contains("nice=5"))
        assertTrue(desc.contains("mask=0x0"))

        val degraded = cfg.withTier(QualityTier.LOW_SHADOW.key)
        assertEquals("low_shadow", degraded.quality)
        assertNull(degraded.scaleOverride)
        assertNull(degraded.msaaOverride)
    }
}
