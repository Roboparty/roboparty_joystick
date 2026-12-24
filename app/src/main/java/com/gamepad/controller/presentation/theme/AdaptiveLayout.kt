// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.theme

import com.gamepad.controller.domain.model.TerminalType
import kotlin.math.min

/**
 * 单一自适应布局的度量结果（全部是 dp/sp 基准数值，由 UI 再转成 Dp/TextUnit）。
 *
 * 规则：
 * - 掌机基于 16:9 / 16:10 参考尺寸等比放大/缩小，装不下时收敛字号与间距；
 * - 平板字号不小于掌机，屏幕留白多时整体适度放大；
 * - 只缩放统一比例，不对位图或布局做非等比拉伸。
 */
data class RpLayoutMetrics(
    val terminal: TerminalType,
    val scale: Float,
    val baseSp: Float,
    val smallSp: Float,
    val titleSp: Float,
    val subtitleSp: Float,
    val navWidthFraction: Float,
    val navPaddingHorizontalDp: Float,
    val navPaddingVerticalDp: Float,
    val navRowHeightDp: Float,
    val ctaHeightDp: Float,
    val deviceHeaderHeightDp: Float,
    val iconSizeDp: Float,
    val keycapSizeDp: Float,
    val buttonHeightDp: Float,
    val cornerRadiusDp: Float,
    val sceneImageHeightFraction: Float,
    val sceneImageBottomFraction: Float,
    val contentPaddingDp: Float,
    /** 当前是否有实体手柄输入（掌机内置或外接手柄）；键帽/焦点提示只看它，不看掌机/平板标签。 */
    val hasGamepad: Boolean = false
)

object RpLayout {
    const val TABLET_SMALLEST_WIDTH_DP = 600

    fun resolveTerminal(smallestWidthDp: Int, widthDp: Int): TerminalType =
        if (smallestWidthDp >= TABLET_SMALLEST_WIDTH_DP || widthDp >= 960) {
            TerminalType.TABLET
        } else {
            TerminalType.HANDHELD
        }

    fun resolve(
        widthDp: Float,
        heightDp: Float,
        terminal: TerminalType,
        hasGamepad: Boolean = false
    ): RpLayoutMetrics {
        val safeWidth = widthDp.coerceAtLeast(1f)
        val safeHeight = heightDp.coerceAtLeast(1f)
        val scale = when (terminal) {
            TerminalType.HANDHELD -> {
                // 参考 760x420dp（16:9 5.5 寸掌机量级）；高度不足时优先保证内容装得下。
                val fit = min(safeWidth / 760f, safeHeight / 420f)
                fit.coerceIn(0.82f, 1.10f)
            }
            TerminalType.TABLET -> {
                // 参考 1000x600dp；平板字号下限高于掌机，空间多时可放大到 1.4x。
                val fit = min(safeWidth / 1000f, safeHeight / 600f)
                fit.coerceIn(1.16f, 1.40f)
            }
        }
        val handheld = terminal == TerminalType.HANDHELD
        return RpLayoutMetrics(
            terminal = terminal,
            scale = scale,
            baseSp = 16f * scale,
            smallSp = 12f * scale,
            titleSp = 22f * scale,
            subtitleSp = 13f * scale,
            navWidthFraction = if (handheld) 0.34f else 0.30f,
            navPaddingHorizontalDp = 12f * scale,
            navPaddingVerticalDp = 8f * scale,
            navRowHeightDp = 46f * scale,
            ctaHeightDp = 62f * scale,
            deviceHeaderHeightDp = 46f * scale,
            iconSizeDp = 21f * scale,
            keycapSizeDp = 22f * scale,
            buttonHeightDp = 44f * scale,
            cornerRadiusDp = 12f * scale,
            sceneImageHeightFraction = if (handheld) 0.64f else 0.70f,
            sceneImageBottomFraction = if (handheld) 0.19f else 0.17f,
            contentPaddingDp = 12f * scale,
            hasGamepad = hasGamepad
        )
    }
}
