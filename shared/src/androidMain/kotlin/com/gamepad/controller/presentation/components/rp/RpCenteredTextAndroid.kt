// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.components.rp

import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle

/** Android：关闭字体默认上下留白，避免 CJK 文字在按钮/keycap 中视觉偏下。 */
actual fun rpCenteredTextPlatform(style: TextStyle): TextStyle =
    style.copy(platformStyle = PlatformTextStyle(includeFontPadding = false))
