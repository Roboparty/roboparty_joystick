// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.components.rp

import androidx.compose.ui.text.TextStyle

/** 平台排版接缝：Android 关闭 includeFontPadding，桌面透传。 */
expect fun rpCenteredTextPlatform(style: TextStyle): TextStyle
