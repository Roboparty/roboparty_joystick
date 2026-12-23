// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.stage

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.view.WindowManager

/** 平台能力探测：GPU/GLES/分辨率/长边/刷新率/API/内存，失败项记录到 fallbacks。 */
object AndroidDeviceCapabilityProbe {
    fun probe(
        context: Context,
        gpuInfoProvider: () -> String = { NativeGlSceneHost().probeGpuInfo() }
    ): DeviceCapabilities {
        val fallbacks = mutableListOf<String>()
        val dm = context.resources.displayMetrics
        val width = dm.widthPixels
        val height = dm.heightPixels

        val refreshHz = runCatching {
            val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
            @Suppress("DEPRECATION")
            val hz = (wm?.defaultDisplay?.refreshRate ?: 60f).toDouble()
            if (hz in 30.0..240.0) hz else 60.0
        }.getOrElse {
            fallbacks += "refresh"
            60.0
        }

        val apiLevel = Build.VERSION.SDK_INT

        val totalMemMb = runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            val info = ActivityManager.MemoryInfo()
            am?.getMemoryInfo(info)
            if (info.totalMem > 0) info.totalMem / (1024L * 1024L) else -1L
        }.getOrElse { -1L }
        if (totalMemMb <= 0L) fallbacks += "memory"

        var glEsVersion = runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            am?.deviceConfigurationInfo?.glEsVersion ?: ""
        }.getOrDefault("")
        if (glEsVersion.isBlank()) fallbacks += "gles"

        var vendor = ""
        var renderer = ""
        val gpuRaw = runCatching { gpuInfoProvider() }.getOrDefault("")
        if (gpuRaw.isNotBlank()) {
            gpuRaw.split(';').forEach { part ->
                val k = part.substringBefore('=')
                val v = part.substringAfter('=', "")
                when (k) {
                    "vendor" -> vendor = v
                    "renderer" -> renderer = v
                    "version" -> if (glEsVersion.isBlank()) {
                        Regex("""(\d+\.\d+)""").find(v)?.groupValues?.getOrNull(1)?.let { glEsVersion = it }
                    }
                }
            }
        }
        if (renderer.isBlank()) fallbacks += "gpu"

        return DeviceCapabilities(
            gpuVendor = vendor,
            gpuRenderer = renderer,
            glEsVersion = glEsVersion,
            widthPx = width,
            heightPx = height,
            refreshHz = refreshHz,
            apiLevel = apiLevel,
            totalMemoryMb = totalMemMb.coerceAtLeast(0L),
            fallbacks = fallbacks
        )
    }
}
