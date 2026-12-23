// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.stage

/** 设备能力探测结果（纯数据，便于 JVM 单测；缺失项以空/0 表示回退）。 */
data class DeviceCapabilities(
    val gpuVendor: String = "",
    val gpuRenderer: String = "",
    val glEsVersion: String = "",
    val widthPx: Int = 0,
    val heightPx: Int = 0,
    val refreshHz: Double = 60.0,
    val apiLevel: Int = 0,
    val totalMemoryMb: Long = 0L,
    val fallbacks: List<String> = emptyList()
) {
    val longEdgePx: Int get() = maxOf(widthPx, heightPx)
    val glEsMajor: Int get() = glEsVersion.substringBefore('.').toIntOrNull() ?: 0
    val gpuText: String get() = listOf(gpuVendor, gpuRenderer).filter { it.isNotBlank() }.joinToString(" ")
    val resolutionText: String get() = "${widthPx}x${heightPx}"
    val summary: String
        get() = "gpu=${gpuText.ifBlank { "unknown" }} gles=${glEsVersion.ifBlank { "unknown" }} " +
            "res=$resolutionText longEdge=${longEdgePx}px refresh=${"%.1f".format(refreshHz)}Hz " +
            "api=${apiLevel} mem=${totalMemoryMb}MB" +
            if (fallbacks.isEmpty()) "" else " fallbacks=${fallbacks.joinToString(",")}"
}

enum class QualityTierId(val key: String, val label: String) {
    FULL("full", "全画质"),
    BALANCED("balanced", "均衡"),
    HIGH_RES("high_res", "高分辨率屏"),
    LOW_MSAA("low_msaa", "低分辨率/低内存"),
    LOW_SHADOW("low_shadow", "去 MSAA+去阴影"),
    MINIMAL("minimal", "最低档")
}

/**
 * 画质档位。降档顺序固定为：分辨率 -> MSAA -> 阴影 -> 背景（不降网格/贴图质量）。
 * 掌机 1920 长边参考 0.75x + MSAA2 + blob + simple；平板 2560 长边参考 0.50x + MSAA2。
 */
data class QualityTier(
    val id: QualityTierId,
    val renderScale: Float,
    val msaa: Int,
    val shadow: String,
    val background: String
) {
    val key: String get() = id.key
    val label: String get() = id.label

    fun withOverrides(
        scaleOverride: Float? = null,
        msaaOverride: Int? = null,
        shadowOverride: String? = null,
        backgroundOverride: String? = null
    ): QualityTier = copy(
        renderScale = scaleOverride ?: renderScale,
        msaa = msaaOverride ?: msaa,
        shadow = shadowOverride ?: shadow,
        background = backgroundOverride ?: background
    )

    companion object {
        val FULL = QualityTier(QualityTierId.FULL, 1.00f, 2, "blob", "simple")
        val BALANCED = QualityTier(QualityTierId.BALANCED, 0.75f, 2, "blob", "simple")
        val HIGH_RES = QualityTier(QualityTierId.HIGH_RES, 0.50f, 2, "blob", "simple")
        val LOW_MSAA = QualityTier(QualityTierId.LOW_MSAA, 0.50f, 0, "blob", "simple")
        val LOW_SHADOW = QualityTier(QualityTierId.LOW_SHADOW, 0.50f, 0, "none", "simple")
        val MINIMAL = QualityTier(QualityTierId.MINIMAL, 0.50f, 0, "none", "flat")

        val ORDER: List<QualityTier> = listOf(FULL, BALANCED, HIGH_RES, LOW_MSAA, LOW_SHADOW, MINIMAL)
        // 显式档名到档位的别名（广播命令/测试用）。
        val BY_KEY: Map<String, QualityTier> = mapOf(
            "full" to FULL,
            "high" to FULL,
            "balanced" to BALANCED,
            "high_res" to HIGH_RES,
            "highres" to HIGH_RES,
            "tablet" to HIGH_RES,
            "low_msaa" to LOW_MSAA,
            "no_msaa" to LOW_MSAA,
            "low_shadow" to LOW_SHADOW,
            "no_shadow" to LOW_SHADOW,
            "minimal" to MINIMAL
        )
    }
}

/** 时间节拍：高刷屏锁 60/30 由 Java Choreographer 时间分频，不依赖固定 vsync 分频。 */
data class PacingPolicy(val paced: Boolean, val periodNanos: Long)

object StageQualityPolicy {
    /** 运行时降档阈值：连续窗口平均帧率低于目标 88% 才降档。 */
    const val DEGRADE_FPS_RATIO = 0.88
    const val DEGRADE_CONSECUTIVE_WINDOWS = 2

    fun selectTier(caps: DeviceCapabilities): QualityTier {
        val longEdge = caps.longEdgePx
        val gpu = caps.gpuText.lowercase()
            .replace("(tm)", "")
            .replace("(r)", "")
            .replace(Regex("\\s+"), " ")
        val lowGpu = listOf(
            "adreno 3", "adreno 4", "mali-4", "mali-t", "powervr", "swiftshader", "android emulator"
        ).any { gpu.contains(it) }
        val glesOk = caps.glEsVersion.isBlank() || caps.glEsMajor >= 3
        val memOk = caps.totalMemoryMb <= 0L || caps.totalMemoryMb >= 3072L
        val apiOk = caps.apiLevel <= 0 || caps.apiLevel >= 30

        return when {
            longEdge <= 0 -> QualityTier.BALANCED
            longEdge >= 2400 -> if (!glesOk || lowGpu) QualityTier.LOW_MSAA else QualityTier.HIGH_RES
            longEdge >= 1800 -> if (!glesOk || lowGpu || !memOk || !apiOk) QualityTier.LOW_MSAA
                else QualityTier.BALANCED
            !glesOk || lowGpu || !memOk || !apiOk -> QualityTier.LOW_MSAA
            // 高刷屏优先锁 60/30，控制 GPU 余量，不到 FULL 档。
            caps.refreshHz > 65.0 -> QualityTier.BALANCED
            else -> QualityTier.FULL
        }
    }

    fun resolveTier(
        requested: String,
        caps: DeviceCapabilities,
        scaleOverride: Float? = null,
        msaaOverride: Int? = null,
        shadowOverride: String? = null,
        backgroundOverride: String? = null
    ): QualityTier {
        val key = requested.trim().lowercase()
        val base = when {
            key.isBlank() || key == "auto" -> selectTier(caps)
            else -> QualityTier.BY_KEY[key] ?: error("未知画质档: $requested")
        }
        return base.withOverrides(scaleOverride, msaaOverride, shadowOverride, backgroundOverride)
    }

    fun nextLower(tier: QualityTier): QualityTier? {
        val index = QualityTier.ORDER.indexOfFirst { it.id == tier.id && it.msaa == tier.msaa &&
            it.shadow == tier.shadow && it.background == tier.background && it.renderScale == tier.renderScale }
        val currentIndex = if (index >= 0) index else QualityTier.ORDER.indexOfFirst { it.id == tier.id }
        return QualityTier.ORDER.getOrNull(currentIndex + 1)
    }

    fun isBelowBudget(avgFps: Double, targetFps: Int): Boolean =
        targetFps in 1..120 && avgFps > 0.0 && avgFps < targetFps * DEGRADE_FPS_RATIO

    fun shouldDowngrade(
        consecutiveLowWindows: Int,
        requiredWindows: Int = DEGRADE_CONSECUTIVE_WINDOWS
    ): Boolean = consecutiveLowWindows >= requiredWindows

    fun pacingFor(targetFps: Int, refreshHz: Double): PacingPolicy {
        require(targetFps == 60 || targetFps == 30) { "targetFps must be 60 or 30, got $targetFps" }
        val paced = targetFps == 30 || (targetFps == 60 && refreshHz > 65.0)
        return PacingPolicy(paced = paced, periodNanos = 1_000_000_000L / targetFps)
    }
}
