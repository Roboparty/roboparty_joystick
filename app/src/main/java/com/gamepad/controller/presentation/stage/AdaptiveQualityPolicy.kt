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
 * 首页查看器沿用 proven 1024 级 + MSAA4 基线，通过 homeResolution/homeMsaa 字段按同一阶梯降档。
 */
data class QualityTier(
    val id: QualityTierId,
    val renderScale: Float,
    val msaa: Int,
    val shadow: String,
    val background: String,
    /** HOME 查看器内部竖屏分辨率（1024 -> 688x1270）。 */
    val homeResolution: Int = 1024,
    /** HOME 查看器 MSAA（proven 配置为 4）。 */
    val homeMsaa: Int = 4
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
        // HOME ladder: FULL(1024/4) -> BALANCED(768/4 降分辨率) -> HIGH_RES(768/2 降MSAA)
        // -> LOW_MSAA(768/0 再降MSAA) -> LOW_SHADOW(768/0/none) -> MINIMAL(768/0/none/flat)
        val FULL = QualityTier(
            QualityTierId.FULL, 1.00f, 2, "blob", "simple",
            homeResolution = 1024, homeMsaa = 4
        )
        val BALANCED = QualityTier(
            QualityTierId.BALANCED, 0.75f, 2, "blob", "simple",
            homeResolution = 768, homeMsaa = 4
        )
        val HIGH_RES = QualityTier(
            QualityTierId.HIGH_RES, 0.50f, 2, "blob", "simple",
            homeResolution = 768, homeMsaa = 2
        )
        val LOW_MSAA = QualityTier(
            QualityTierId.LOW_MSAA, 0.50f, 0, "blob", "simple",
            homeResolution = 768, homeMsaa = 0
        )
        val LOW_SHADOW = QualityTier(
            QualityTierId.LOW_SHADOW, 0.50f, 0, "none", "simple",
            homeResolution = 768, homeMsaa = 0
        )
        val MINIMAL = QualityTier(
            QualityTierId.MINIMAL, 0.50f, 0, "none", "flat",
            homeResolution = 768, homeMsaa = 0
        )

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

data class PacingTickDecision(
    val sendTick: Boolean,
    val nextTickNs: Long,
    val periodNs: Long
)

object StageQualityPolicy {
    /** 运行时降档阈值：连续窗口平均帧率低于目标 88% 才降档。 */
    const val DEGRADE_FPS_RATIO = 0.88
    const val DEGRADE_CONSECUTIVE_WINDOWS = 2

    private fun normalizedGpu(caps: DeviceCapabilities): String =
        caps.gpuText.lowercase()
            .replace("(tm)", "")
            .replace("(r)", "")
            .replace(Regex("\\s+"), " ")

    private fun isLowEndCapability(caps: DeviceCapabilities): Boolean {
        val gpu = normalizedGpu(caps)
        val lowGpu = listOf(
            "adreno 3", "adreno 4", "mali-4", "mali-t", "powervr", "swiftshader", "android emulator"
        ).any { gpu.contains(it) }
        // 未知/探测失败不当作低端：保持 proven 默认配置。
        val glesBad = caps.glEsVersion.isNotBlank() && caps.glEsMajor < 3
        val memBad = caps.totalMemoryMb > 0L && caps.totalMemoryMb < 3072L
        val apiBad = caps.apiLevel > 0 && caps.apiLevel < 30
        return lowGpu || glesBad || memBad || apiBad
    }

    fun selectTier(caps: DeviceCapabilities): QualityTier {
        val longEdge = caps.longEdgePx
        return when {
            longEdge <= 0 -> QualityTier.BALANCED
            longEdge >= 2400 -> if (isLowEndCapability(caps)) QualityTier.LOW_MSAA else QualityTier.HIGH_RES
            longEdge >= 1800 -> if (isLowEndCapability(caps)) QualityTier.LOW_MSAA
                else QualityTier.BALANCED
            isLowEndCapability(caps) -> QualityTier.LOW_MSAA
            // 高刷屏优先锁 60/30，控制 GPU 余量，不到 FULL 档。
            caps.refreshHz > 65.0 -> QualityTier.BALANCED
            else -> QualityTier.FULL
        }
    }

    /**
     * 首页查看器画质选择：能力足够的设备保持 proven HOME 配置（1024 + MSAA4 + blob/simple），
     * 低端设备从 768 + MSAA2 起步；探测失败/无信息时回退到 proven 默认，不阻塞无 GL 静态兜底。
     */
    fun selectHomeTier(caps: DeviceCapabilities): QualityTier = when {
        caps.longEdgePx <= 0 -> QualityTier.FULL
        isLowEndCapability(caps) -> QualityTier.HIGH_RES
        else -> QualityTier.FULL
    }

    /** 将质量档转换到 HOME 场景的 StageQuality（homeResolution/homeMsaa，scale 保持 1.0）。 */
    fun toHomeStageQuality(tier: QualityTier): StageQuality = StageQuality(
        homeResolution = tier.homeResolution,
        homeMsaa = tier.homeMsaa,
        renderScale = null,
        shadow = tier.shadow,
        background = tier.background,
        renderMsaa = null
    )

    /** 用能力档位覆盖普通 HOME StageConfig（保留原有 targetFps/renderNice 等）。 */
    fun applyHomeTier(
        base: StageConfig,
        tier: QualityTier,
        displayRefreshHz: Double,
        configRevision: Int = base.configRevision
    ): StageConfig = base.copy(
        scene = StageScene.HOME,
        quality = toHomeStageQuality(tier),
        displayRefreshHz = displayRefreshHz,
        configRevision = configRevision
    )

    /** 用能力档位覆盖普通控制 StageConfig（T14 场景，保留 60/30 目标帧率）。 */
    fun applyControlTier(
        base: StageConfig,
        tier: QualityTier,
        displayRefreshHz: Double,
        configRevision: Int = base.configRevision
    ): StageConfig = base.copy(
        scene = StageScene.CONTROL,
        quality = StageQuality(
            homeResolution = tier.homeResolution,
            homeMsaa = tier.homeMsaa,
            renderScale = tier.renderScale,
            shadow = tier.shadow,
            background = tier.background,
            renderMsaa = tier.msaa
        ),
        displayRefreshHz = displayRefreshHz,
        configRevision = configRevision
    )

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

    /**
     * 基于 Choreographer 帧时间戳的时间分频决策：高刷屏（90/120Hz）按 60/30 目标时间累加 deadline 发 tick，
     * 既不按固定 vsync 分频（90Hz 上 30fps 会变 45fps），也不重复 pacing（60Hz 60fps 时 paced=false）。
     */
    fun nextPacingTick(
        frameTimeNanos: Long,
        nextTickNs: Long,
        lastPeriodNs: Long,
        targetFps: Int,
        refreshHz: Double
    ): PacingTickDecision {
        val policy = pacingFor(targetFps, refreshHz)
        if (!policy.paced) return PacingTickDecision(false, 0L, 0L)
        var next = nextTickNs
        var period = lastPeriodNs
        if (period != policy.periodNanos || next == 0L) {
            period = policy.periodNanos
            next = frameTimeNanos
        }
        if (frameTimeNanos + 1_500_000L < next) {
            return PacingTickDecision(false, next, period)
        }
        next += period
        if (next < frameTimeNanos) next = frameTimeNanos + period
        return PacingTickDecision(true, next, period)
    }
}

/**
 * 首页/普通 RobotStage 的运行时帧时间降档跟踪器（纯 JVM 可测）。
 * 仅在观察到实际渲染帧的窗口内判断；空闲零帧窗口重置计数，避免静止首页误降档。
 */
class HomeFrameTimeDegradeTracker(
    initialTier: QualityTier,
    private val targetFps: Int,
    private val enabled: Boolean = true,
    private val requiredWindows: Int = StageQualityPolicy.DEGRADE_CONSECUTIVE_WINDOWS
) {
    var tier: QualityTier = initialTier
        private set
    var lowWindows: Int = 0
        private set

    fun observe(frames: Int, elapsedSeconds: Double): QualityTier? {
        if (!enabled) return null
        if (frames <= 0 || elapsedSeconds <= 0.0) {
            lowWindows = 0
            return null
        }
        val fps = frames / elapsedSeconds
        if (!StageQualityPolicy.isBelowBudget(fps, targetFps)) {
            lowWindows = 0
            return null
        }
        lowWindows++
        if (!StageQualityPolicy.shouldDowngrade(lowWindows, requiredWindows)) return null
        lowWindows = 0
        val next = StageQualityPolicy.nextLower(tier) ?: return null
        tier = next
        return next
    }

    fun reset() {
        lowWindows = 0
    }
}
