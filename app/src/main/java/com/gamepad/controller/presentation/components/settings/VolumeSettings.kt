// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.components.settings

import android.content.Context
import android.media.AudioManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material.icons.automirrored.filled.VolumeMute
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gamepad.controller.presentation.components.settings.navigation.LocalSettingsNavController
import com.gamepad.controller.presentation.components.settings.navigation.settingsNavItem
import kotlin.math.roundToInt

/**
 * 音量设置
 */
@Composable
fun VolumeSettings(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }

    val maxVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
    var currentVolume by remember {
        mutableFloatStateOf(audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat())
    }

    val navController = LocalSettingsNavController.current

    val applyVolume: (Float) -> Unit = { raw ->
        val value = raw.coerceIn(0f, maxVolume.toFloat())
        currentVolume = value
        audioManager.setStreamVolume(
            AudioManager.STREAM_MUSIC,
            value.roundToInt(),
            0
        )
    }
    val adjustVolume: (Int) -> Unit = { delta ->
        val next = (currentVolume.roundToInt() + delta).coerceIn(0, maxVolume)
        applyVolume(next.toFloat())
    }

    Column(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = "音量设置",
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            color = Color(0xFF1A1A2E)
        )

        // 系统音量调节
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xFFF8F9FA))
                .settingsNavItem(
                    id = "volume-system-card",
                    shape = RoundedCornerShape(16.dp),
                    onConfirm = { navController?.startAdjusting("volume-system") }
                )
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "系统音量",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color(0xFF1A1A2E)
                )
                Text(
                    text = "${currentVolume.toInt()}",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFF2D7FF9)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = if (currentVolume == 0f) Icons.AutoMirrored.Filled.VolumeMute
                    else if (currentVolume < maxVolume / 2f) Icons.AutoMirrored.Filled.VolumeDown
                    else Icons.AutoMirrored.Filled.VolumeUp,
                    contentDescription = null,
                    modifier = Modifier.size(24.dp),
                    tint = Color(0xFF2D7FF9)
                )
                Slider(
                    value = currentVolume,
                    onValueChange = { applyVolume(it) },
                    valueRange = 0f..maxVolume.toFloat(),
                    steps = (maxVolume - 1).coerceAtLeast(0),
                    modifier = Modifier
                        .weight(1f)
                        .settingsNavItem(
                            id = "volume-system",
                            shape = RoundedCornerShape(12.dp),
                            focusable = false,
                            onAdjustLeft = { adjustVolume(-1) },
                            onAdjustRight = { adjustVolume(1) }
                        ),
                    colors = SliderDefaults.colors(
                        thumbColor = Color(0xFF2D7FF9),
                        activeTrackColor = Color(0xFF2D7FF9)
                    )
                )
            }
        }
    }
}
