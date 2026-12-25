// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.painter.Painter
import com.gamepad.controller.platform.AppClock

/** 当前平台时钟：设置/我的设备等页面手势计时统一读取，不在共享 UI 直接使用 SystemClock。 */
val LocalAppClock = staticCompositionLocalOf<AppClock> {
    error("LocalAppClock 未提供")
}

/** 平台注入的机器人静态首帧图；桌面无资源时为空，由共享占位绘制兜底。 */
val LocalRobotFrontPainter = staticCompositionLocalOf<Painter?> { null }

/** 平台返回键接缝：Android 走系统返回，桌面无系统返回（暂不处理）。 */
@Composable
expect fun PlatformBackHandler(enabled: Boolean = true, onBack: () -> Unit)
