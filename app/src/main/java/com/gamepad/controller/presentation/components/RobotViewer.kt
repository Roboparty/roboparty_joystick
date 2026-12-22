// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.rememberLottieComposition

/** 机器人动画的目标播放帧率 */
private const val TARGET_FPS = 30

/**
 * 机器人 Lottie 动画区域 — 670px × 200px
 *
 * 从 assets/anima_bot.json 加载并循环播放。
 *
 * 不用 animateLottieCompositionAsState：它跟着 vsync 每帧推进，60Hz 屏上就是 60fps，
 * 白白和摇杆抢主线程。这里按固定 33.3ms 节拍推进进度，主线程忙时丢帧而不是掉速。
 * 进度写成 State 且只在绘制阶段读取，所以推进动画不触发重组。
 */
@Composable
fun RobotViewer(
    modifier: Modifier = Modifier,
    playing: Boolean = true
) {
    val composition by rememberLottieComposition(
        LottieCompositionSpec.Asset("anima_bot.json")
    )
    var progress by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(composition, playing) {
        if (!playing) return@LaunchedEffect
        val comp = composition ?: return@LaunchedEffect
        val totalFrames = comp.durationFrames.toInt().coerceAtLeast(1)
        val stepNanos = 1_000_000_000L / TARGET_FPS

        var frame = 0
        var lastVsync = withFrameNanos { it }
        var pendingNanos = 0L

        while (true) {
            val now = withFrameNanos { it }
            pendingNanos += now - lastVsync
            lastVsync = now

            val steps = (pendingNanos / stepNanos).toInt()
            if (steps > 0) {
                pendingNanos -= steps * stepNanos
                frame = (frame + steps) % totalFrames
                progress = frame / totalFrames.toFloat()
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth(0.65f),
        contentAlignment = Alignment.Center
    ) {
        LottieAnimation(
            composition = composition,
            progress = { progress },
            modifier = Modifier.fillMaxSize()
        )
    }
}
