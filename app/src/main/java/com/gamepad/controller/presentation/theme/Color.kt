// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.theme

import androidx.compose.ui.graphics.Color

/**
 * RP UX/UI V0.1 深色设计系统 token（Duo surface + tesla-ui-kit）。
 *
 * 颜色取自原型最终生效的 CSS 变量；语义色与配对灯色保持独立。
 */
object RpColors {
    val Canvas = Color(0xFF17181A)
    val Sidebar = Color(0xFF111214)
    val Surface = Color(0xFF222224)
    val Raise = Color(0xFF2D2D2D)
    val Control = Color(0xFF333333)
    val Line = Color(0xFF2E2F33)
    val Edge = Color(0xFF46474B)

    val TextPrimary = Color(0xFFF3F3F3)
    val TextSecondary = Color(0xFF9B9CA1)
    val TextMuted = Color(0xFF75767B)
    val TextSoft = Color(0xFFC9CACD)

    val Brand = Color(0xFF3567F6)
    val BrandHover = Color(0xFF4473F7)
    val BrandDeep = Color(0xFF24366A)
    val BrandSoft = Color(0x333567F6)
    val BrandText = Color(0xFF93C5FD)

    val Ok = Color(0xFF0CD881)
    val OkFg = Color(0xFF61E4AD)
    val OkSoft = Color(0x260CD881)
    val Warn = Color(0xFFFFBA55)
    val WarnFg = Color(0xFFFFCF86)
    val WarnSoft = Color(0xFF3B2427)
    val Danger = Color(0xFFD63141)
    val DangerHover = Color(0xFFF24B55)
    val DangerFg = Color(0xFFFFB9BC)
    val DangerText = Color(0xFFFF858F)
    val DangerSoft = Color(0xFF40252B)

    val KeycapBg = Color(0xFFF4F4F5)
    val KeycapFg = Color(0xFF17181A)
    val Scrim = Color(0xB3000000)
    val AlertBg = Canvas // 首页 alert 用暗红样式在组件内单独绘制

    /** 配对灯四色：真实 LED 颜色，不跟品牌高亮蓝混用。 */
    val PairRed = Color(0xFFEF4444)
    val PairBlue = Color(0xFF3B82F6)
    val PairGreen = Color(0xFF22C55E)
    val PairYellow = Color(0xFFEAB308)
}

// 兼容旧代码引用的语义命名，统一指向新 token。
val DarkBackground = RpColors.Canvas
val DarkSurface = RpColors.Surface
val DarkCard = RpColors.Raise
val Primary = RpColors.Brand
val PrimaryVariant = RpColors.BrandDeep
val Secondary = RpColors.Ok
val Error = RpColors.Danger
val Warning = RpColors.Warn
val Success = RpColors.Ok
val ConnectedGreen = RpColors.OkFg
val DisconnectedGray = RpColors.TextSecondary
val ReconnectingYellow = RpColors.Warn
val FailedRed = RpColors.DangerHover
val TextPrimary = RpColors.TextPrimary
val TextSecondary = RpColors.TextSecondary
val TextDisabled = RpColors.TextMuted
