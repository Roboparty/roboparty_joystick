// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.loadtest

import com.gamepad.controller.presentation.stage.DeviceCapabilities
import com.gamepad.controller.presentation.stage.QualityTier
import com.gamepad.controller.presentation.stage.StageConfig
import com.gamepad.controller.presentation.stage.StageLoadOptions
import com.gamepad.controller.presentation.stage.StageQuality
import com.gamepad.controller.presentation.stage.StageQualityPolicy
import com.gamepad.controller.presentation.stage.StageScene
import java.util.Locale

enum class LoadTestScene(val key: String, val stageScene: StageScene) {
    T14("t14", StageScene.CONTROL),
    HOME("home", StageScene.HOME);

    companion object {
        fun parse(raw: String): LoadTestScene? = entries.firstOrNull {
            it.key.equals(raw.trim(), ignoreCase = true)
        }
    }
}

/**
 * 隐藏渲染负载测试配置。默认不启动：只有广播 `loadtest start` 后才创建隐藏页和额外负载。
 * 所有参数可经广播 `loadtest config key=value ...` 修改。
 */
data class LoadTestConfig(
    val scene: LoadTestScene = LoadTestScene.T14,
    val targetFps: Int = 60,
    val hud: Boolean = true,
    val quality: String = "auto",
    val scaleOverride: Float? = null,
    val msaaOverride: Int? = null,
    val shadowOverride: String? = null,
    val backgroundOverride: String? = null,
    val controlEnabled: Boolean = true,
    val controlHz: Int = 50,
    val inputEnabled: Boolean = true,
    val inputHz: Int = 200,
    val commEnabled: Boolean = true,
    val jointHz: Int = 50,
    val jointDropEvery: Int = 0,
    val renderNice: Int = 5,
    val renderCpuMask: Long = 0L,
    val autodrag: Boolean? = null,
    val paused: Boolean = false,
    val autoDegrade: Boolean = true,
    val label: String = "loadtest"
) {
    init {
        require(targetFps == 60 || targetFps == 30) { "targetFps 只允许 60 或 30（禁止 90）: $targetFps" }
        require(controlHz in 1..200) { "controlHz 范围 1..200: $controlHz" }
        require(inputHz in 1..1000) { "inputHz 范围 1..1000: $inputHz" }
        require(jointHz in 0..200) { "jointHz 范围 0..200: $jointHz" }
        require(jointDropEvery in 0..100) { "jointDropEvery 范围 0..100: $jointDropEvery" }
        require(renderNice in -20..19) { "renderNice 范围 -20..19: $renderNice" }
        require(renderCpuMask >= 0) { "renderCpuMask 不能为负" }
        scaleOverride?.let { require(it in 0.2f..2.0f) { "scale 范围 0.2..2.0: $it" } }
        msaaOverride?.let { require(it == 0 || it == 2 || it == 4) { "msaa 只允许 0/2/4: $it" } }
        shadowOverride?.let { require(it in SHADOWS) { "shadow 只允许 full/blob/none: $it" } }
        backgroundOverride?.let { require(it in BACKGROUNDS) { "bg 只允许 proc/simple/flat/baked: $it" } }
    }

    fun resolveTier(caps: DeviceCapabilities): QualityTier = StageQualityPolicy.resolveTier(
        requested = quality,
        caps = caps,
        scaleOverride = scaleOverride,
        msaaOverride = msaaOverride,
        shadowOverride = shadowOverride,
        backgroundOverride = backgroundOverride
    )

    fun withTier(qualityKey: String): LoadTestConfig = copy(
        quality = qualityKey,
        scaleOverride = null,
        msaaOverride = null,
        shadowOverride = null,
        backgroundOverride = null
    )

    fun toStageConfig(displayRefreshHz: Double, tier: QualityTier): StageConfig {
        val isHome = scene == LoadTestScene.HOME
        val stageQuality = StageQuality(
            homeResolution = 1024,
            homeMsaa = tier.msaa,
            renderScale = tier.renderScale,
            shadow = tier.shadow,
            background = tier.background,
            renderMsaa = tier.msaa
        )
        return StageConfig(
            scene = scene.stageScene,
            targetFps = targetFps,
            quality = stageQuality,
            renderNice = renderNice,
            label = label,
            displayRefreshHz = displayRefreshHz,
            load = StageLoadOptions(
                enabled = true,
                controlEnabled = controlEnabled,
                controlHz = controlHz,
                inputEnabled = inputEnabled,
                inputHz = inputHz,
                comm = commEnabled,
                jointHz = jointHz,
                jointDropEvery = jointDropEvery,
                renderCpuMask = renderCpuMask,
                autodrag = autodrag ?: isHome,
                benchLabel = label
            )
        )
    }

    fun describe(tier: QualityTier): String = String.format(
        Locale.US,
        "scene=%s fps=%d hud=%d quality=%s tier=%s scale=%.2f msaa=%d shadow=%s bg=%s " +
            "3d=%s control=%d:%dHz input=%d:%dHz comm=%d joint=%dHz dropEvery=%d nice=%d mask=0x%x autoDegrade=%d label=%s",
        scene.key, targetFps, if (hud) 1 else 0, quality, tier.key, tier.renderScale, tier.msaa,
        tier.shadow, tier.background, if (paused) "paused" else "running",
        if (controlEnabled) 1 else 0, controlHz,
        if (inputEnabled) 1 else 0, inputHz,
        if (commEnabled) 1 else 0, jointHz, jointDropEvery, renderNice,
        renderCpuMask, if (autoDegrade) 1 else 0, label
    )

    companion object {
        val SHADOWS = setOf("full", "blob", "none")
        val BACKGROUNDS = setOf("proc", "simple", "flat", "baked")

        fun parseBool(key: String, raw: String): Boolean = when (raw.trim().lowercase()) {
            "1", "on", "true", "yes", "enable", "enabled" -> true
            "0", "off", "false", "no", "disable", "disabled" -> false
            else -> throw IllegalArgumentException("$key 需要 0/1（或 on/off）: $raw")
        }

        /**
         * 解析广播命令里的 `key=value` 参数并覆盖配置；未知 key/非法值抛 [IllegalArgumentException]。
         */
        fun applyArgs(base: LoadTestConfig, tokens: List<String>): LoadTestConfig {
            if (tokens.isEmpty()) return base
            var c = base
            for (token in tokens) {
                val eq = token.indexOf('=')
                if (eq <= 0 || eq == token.length - 1) {
                    throw IllegalArgumentException("参数需要 key=value 形式: $token")
                }
                val key = token.substring(0, eq).trim()
                val raw = token.substring(eq + 1).trim()
                c = when (key.lowercase()) {
                    "scene" -> c.copy(scene = LoadTestScene.parse(raw)
                        ?: throw IllegalArgumentException("scene 只允许 t14/home: $raw"))
                    "fps", "targetfps" -> {
                        val fps = raw.toIntOrNull() ?: throw IllegalArgumentException("fps 需要整数: $raw")
                        if (fps != 60 && fps != 30) throw IllegalArgumentException("fps 只允许 60 或 30（禁止 90）: $raw")
                        c.copy(targetFps = fps)
                    }
                    "hud" -> c.copy(hud = parseBool(key, raw))
                    "quality", "tier" -> {
                        val keyLower = raw.lowercase()
                        if (keyLower != "auto" && keyLower !in QualityTier.BY_KEY) {
                            throw IllegalArgumentException("quality 只允许 auto/${QualityTier.BY_KEY.keys.sorted().joinToString("/")}: $raw")
                        }
                        c.copy(quality = keyLower)
                    }
                    "scale", "renderscale" -> if (raw.equals("auto", true)) c.copy(scaleOverride = null)
                        else c.copy(scaleOverride = raw.toFloatOrNull()
                            ?: throw IllegalArgumentException("scale 需要 auto 或 0.2..2.0: $raw"))
                    "msaa" -> if (raw.equals("auto", true)) c.copy(msaaOverride = null)
                        else c.copy(msaaOverride = raw.toIntOrNull()
                            ?: throw IllegalArgumentException("msaa 需要 auto/0/2/4: $raw"))
                    "shadow" -> if (raw.equals("auto", true)) c.copy(shadowOverride = null)
                        else c.copy(shadowOverride = raw.lowercase())
                    "bg", "background" -> if (raw.equals("auto", true)) c.copy(backgroundOverride = null)
                        else c.copy(backgroundOverride = raw.lowercase())
                    "3d" -> when (raw.lowercase()) {
                        "1", "on", "run", "resume" -> c.copy(paused = false)
                        "0", "off", "pause", "paused" -> c.copy(paused = true)
                        else -> throw IllegalArgumentException("3d 需要 0/1/pause/resume: $raw")
                    }
                    "paused", "pause" -> c.copy(paused = parseBool(key, raw))
                    "control" -> c.copy(controlEnabled = parseBool(key, raw))
                    "controlhz" -> c.copy(controlHz = raw.toIntOrNull()
                        ?: throw IllegalArgumentException("controlHz 需要整数: $raw"))
                    "input" -> c.copy(inputEnabled = parseBool(key, raw))
                    "inputhz" -> c.copy(inputHz = raw.toIntOrNull()
                        ?: throw IllegalArgumentException("inputHz 需要整数: $raw"))
                    "comm" -> c.copy(commEnabled = parseBool(key, raw))
                    "jointhz", "joint" -> {
                        if (raw.equals("off", true) || raw.equals("0", true)) c.copy(jointHz = 0)
                        else c.copy(jointHz = raw.toIntOrNull()
                            ?: throw IllegalArgumentException("jointHz 需要整数或 off: $raw"))
                    }
                    "jointdropevery", "dropevery" -> c.copy(jointDropEvery = raw.toIntOrNull()
                        ?: throw IllegalArgumentException("jointDropEvery 需要整数: $raw"))
                    "niceness", "nice", "rendernice" -> c.copy(renderNice = raw.toIntOrNull()
                        ?: throw IllegalArgumentException("nice 需要整数: $raw"))
                    "mask", "rendercpumask", "cpumask" -> c.copy(renderCpuMask = parseLong(raw, key))
                    "autodrag" -> c.copy(autodrag = parseBool(key, raw))
                    "autodegrade" -> c.copy(autoDegrade = parseBool(key, raw))
                    "label" -> c.copy(label = raw.take(48))
                    else -> throw IllegalArgumentException("未知负载测试参数: $key")
                }
            }
            return c
        }

        private fun parseLong(raw: String, key: String): Long {
            val text = raw.trim()
            val value = if (text.startsWith("0x", true)) {
                text.substring(2).toLongOrNull(16)
            } else {
                text.toLongOrNull()
            }
            return value ?: throw IllegalArgumentException("$key 需要整数或 0x 十六进制: $raw")
        }
    }
}
