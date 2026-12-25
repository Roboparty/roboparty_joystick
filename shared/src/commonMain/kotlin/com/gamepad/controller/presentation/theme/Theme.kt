// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

private val RpDarkColorScheme = darkColorScheme(
    primary = RpColors.Brand,
    onPrimary = Color.White,
    primaryContainer = RpColors.BrandDeep,
    onPrimaryContainer = RpColors.TextPrimary,
    secondary = RpColors.Ok,
    onSecondary = RpColors.Canvas,
    background = RpColors.Canvas,
    surface = RpColors.Surface,
    surfaceVariant = RpColors.Raise,
    error = RpColors.Danger,
    onError = Color.White,
    onBackground = RpColors.TextPrimary,
    onSurface = RpColors.TextPrimary,
    onSurfaceVariant = RpColors.TextSecondary,
    outline = RpColors.Edge,
    outlineVariant = RpColors.Line
)

internal val RpTypography = Typography(
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 1.45.em
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 1.45.em
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp,
        lineHeight = 1.45.em
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 1.45.em
    )
)

private val RpShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(10.dp),
    large = RoundedCornerShape(12.dp)
)

@Composable
fun GamepadControllerTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = RpDarkColorScheme,
        typography = RpTypography,
        shapes = RpShapes,
        content = content
    )
}
