// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material3.Icon
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.gamepad.controller.presentation.platform.LocalRobotFrontPainter
import com.gamepad.controller.presentation.theme.RpColors
import com.gamepad.controller.presentation.theme.RpLayoutMetrics

/**
 * 首页机器人舞台的静态首帧兜底（来自原型 RP1_FRONT）。
 *
 * 正常由原生 GLES 3D 舞台（[com.gamepad.controller.presentation.stage.HomeRobotStage]）渲染；
 * 首帧就绪前/无 GL/原生失败时回退到本静态首帧，上层布局不依赖具体渲染实现。
 */
@Composable
fun RobotStagePlaceholder(
    detailMode: Boolean,
    metrics: RpLayoutMetrics,
    modifier: Modifier = Modifier
) {
    BoxWithConstraints(
        modifier = modifier.clipToBounds(),
        contentAlignment = Alignment.BottomCenter
    ) {
        val imageHeight = maxHeight * metrics.sceneImageHeightFraction
        val imageWidth = imageHeight * (530f / 1183f)
        val bottomPadding = maxHeight * metrics.sceneImageBottomFraction
        val glowWidth = imageHeight * 0.62f
        val glowHeight = imageHeight * 0.075f

        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = (bottomPadding - glowHeight * 0.35f).coerceAtLeast(0.dp))
                .width(glowWidth)
                .height(glowHeight)
                .background(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.10f),
                            Color.White.copy(alpha = 0.035f),
                            Color.Transparent
                        )
                    ),
                    shape = RoundedCornerShape(50)
                )
        )

        val painter = LocalRobotFrontPainter.current
        if (painter != null) {
            Image(
                painter = painter,
                contentDescription = "RP1.3 机器人（静态首帧占位）",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .padding(bottom = bottomPadding)
                    .width(imageWidth)
                    .height(imageHeight)
                    .graphicsLayer {
                        val zoom = if (detailMode) 1.35f else 1f
                        scaleX = zoom
                        scaleY = zoom
                        transformOrigin = TransformOrigin(0.5f, 0.18f)
                    }
            )
        } else {
            Box(
                modifier = Modifier
                    .padding(bottom = bottomPadding + imageHeight * 0.16f)
                    .size(imageHeight * 0.38f)
                    .clip(RoundedCornerShape((imageHeight.value * 0.18f).dp))
                    .background(RpColors.Raise),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.Devices,
                    contentDescription = "RP1.3 机器人（静态首帧占位）",
                    tint = RpColors.TextSecondary,
                    modifier = Modifier.fillMaxSize(0.62f)
                )
            }
        }
    }
}
