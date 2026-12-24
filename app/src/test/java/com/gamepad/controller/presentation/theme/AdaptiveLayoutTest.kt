// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.theme

import com.gamepad.controller.domain.model.TerminalType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class AdaptiveLayoutTest {

    @Test
    fun terminalTypeUsesSmallestWidthOrWideLandscapeWithoutHardcodedDevices() {
        assertEquals(TerminalType.HANDHELD, RpLayout.resolveTerminal(411, 731))
        assertEquals(TerminalType.TABLET, RpLayout.resolveTerminal(800, 1280))
        assertEquals(TerminalType.TABLET, RpLayout.resolveTerminal(600, 960))
        assertEquals(TerminalType.TABLET, RpLayout.resolveTerminal(480, 960))
    }

    @Test
    fun handheldAndTabletUseSingleMetricSetWithReadableSizes() {
        val handheld9 = RpLayout.resolve(731f, 411f, TerminalType.HANDHELD)
        val handheld10 = RpLayout.resolve(800f, 500f, TerminalType.HANDHELD)
        val tablet9 = RpLayout.resolve(1280f, 720f, TerminalType.TABLET)
        val tablet10 = RpLayout.resolve(1280f, 800f, TerminalType.TABLET)

        assertEquals(TerminalType.HANDHELD, handheld9.terminal)
        assertEquals(TerminalType.TABLET, tablet10.terminal)
        assertTrue(handheld9.baseSp in 13f..18f)
        assertTrue(handheld9.titleSp > handheld9.baseSp)
        assertTrue(handheld10.baseSp >= handheld9.baseSp)
        assertTrue(tablet9.baseSp >= handheld9.baseSp)
        assertTrue(tablet10.baseSp >= tablet9.baseSp)
        assertTrue(tablet10.baseSp > handheld9.baseSp)
        assertTrue(tablet10.baseSp <= 24f)
        assertTrue(tablet9.sceneImageHeightFraction > 0f && tablet9.sceneImageHeightFraction < 1f)
        assertTrue(tablet10.sceneImageHeightFraction > 0f && tablet10.sceneImageHeightFraction < 1f)
        assertTrue(handheld9.navWidthFraction + 0.5f <= 1f)
        assertTrue(tablet10.navWidthFraction + 0.5f <= 1f)
        // 16:9 与 16:10 使用同一套度量公式，不出现非等比拉伸标记。
        assertTrue(abs(tablet10.scale - tablet9.scale) > 0f)
    }

    @Test
    fun gamepadHintsDecoupleFromScreenSizeCategory() {
        val tabletNoGamepad = RpLayout.resolve(1280f, 800f, TerminalType.TABLET, hasGamepad = false)
        val tabletWithGamepad = RpLayout.resolve(1280f, 800f, TerminalType.TABLET, hasGamepad = true)
        val handheld = RpLayout.resolve(731f, 411f, TerminalType.HANDHELD, hasGamepad = true)

        assertTrue(!tabletNoGamepad.hasGamepad)
        assertTrue(tabletWithGamepad.hasGamepad)
        assertTrue(handheld.hasGamepad)
        assertEquals(TerminalType.TABLET, tabletWithGamepad.terminal)
        assertEquals(tabletNoGamepad.baseSp, tabletWithGamepad.baseSp, 0.0001f)
    }

    @Test
    fun handheldShrinksWhenHeightIsInsufficientInsteadOfOverflowing() {
        val regular = RpLayout.resolve(731f, 411f, TerminalType.HANDHELD)
        val short = RpLayout.resolve(731f, 360f, TerminalType.HANDHELD)
        assertTrue(short.scale < regular.scale)
        assertTrue(short.baseSp < regular.baseSp)
        assertTrue(short.navRowHeightDp < regular.navRowHeightDp)
    }
}
