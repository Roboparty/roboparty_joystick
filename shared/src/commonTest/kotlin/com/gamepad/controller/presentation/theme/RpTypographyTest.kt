// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.theme

import androidx.compose.ui.unit.em
import kotlin.test.Test
import kotlin.test.assertEquals

class RpTypographyTest {

    @Test
    fun `default typography styles use 1_45em line height`() {
        assertEquals(1.45.em, RpTypography.bodyLarge.lineHeight)
        assertEquals(1.45.em, RpTypography.bodyMedium.lineHeight)
        assertEquals(1.45.em, RpTypography.titleLarge.lineHeight)
        assertEquals(1.45.em, RpTypography.labelLarge.lineHeight)
    }
}
