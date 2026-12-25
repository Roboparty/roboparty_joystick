// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.components.rp

import androidx.compose.ui.text.TextStyle

/** 桌面：Skia 文本没有 Android includeFontPadding 概念，直接透传。 */
actual fun rpCenteredTextPlatform(style: TextStyle): TextStyle = style
