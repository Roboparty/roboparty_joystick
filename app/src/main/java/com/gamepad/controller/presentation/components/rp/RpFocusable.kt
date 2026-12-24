// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.components.rp

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import com.gamepad.controller.presentation.theme.RpLayoutMetrics

/** 统一焦点底色（选中的页面入口用低对比灰底，手柄/触摸当前焦点用更亮灰底）。 */
val RpFocusBg = Color(0x28FFFFFF)
val RpSelectedBg = Color(0x14FFFFFF)

/** 统一焦点高亮：严格画在控件自身 bounds + shape 上，不额外包 padding。 */
fun Modifier.rpFocusSurface(focused: Boolean, shape: Shape): Modifier =
    if (focused) clip(shape).background(RpFocusBg, shape) else this

/**
 * 统一键帽提示槽：有实体手柄时始终预留固定宽度，未聚焦偏灰半透明、聚焦白色实心；
 * 没有实体手柄时不占位。
 */
@Composable
fun RpKeycapHint(
    label: String,
    metrics: RpLayoutMetrics,
    highlighted: Boolean,
    modifier: Modifier = Modifier
) {
    if (!metrics.hasGamepad || !highlighted) return
    val slot = metrics.keycapSizeDp * 0.86f
    Row(
        modifier = modifier.size(slot.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        RpKeycap(label = label, sizeDp = slot, highlighted = highlighted)
    }
}

/** 多个手柄键帽的固定预留槽（例如 A + B、← →）。 */
@Composable
fun RpKeycapHints(
    labels: List<String>,
    metrics: RpLayoutMetrics,
    highlighted: Boolean,
    modifier: Modifier = Modifier
) {
    if (!metrics.hasGamepad || !highlighted || labels.isEmpty()) return
    val slot = metrics.keycapSizeDp * 0.86f
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        labels.forEachIndexed { index, label ->
            if (index > 0) Spacer(Modifier.width(1.dp))
            RpKeycap(label = label, sizeDp = slot, highlighted = highlighted)
        }
    }
}

/** 统一弹窗按钮焦点枚举。 */
enum class RpDialogAction { PRIMARY, SECONDARY }
