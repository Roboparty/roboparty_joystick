// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.stage

import java.io.File
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** 桌面 3D 舞台可配置参数（可随掌机/平板/软件渲染环境调整，默认沿用原型验证值）。 */
data class DesktopStageParams(
    val homeMaxWidthPx: Int = 480,
    val controlMaxWidthPx: Int = 640,
    val homeResolution: Int = 512,
    val homeMsaa: Int = 0,
    val homeShadow: String = "blob",
    val homeBackground: String = "simple",
    val controlScale: Float = 0.75f,
    val controlMsaa: Int = 0,
    val controlShadow: String = "blob",
    val controlBackground: String = "simple",
    val targetFpsHome: Int = 60,
    val targetFpsControl: Int = 30
)

private fun envInt(env: Map<String, String>, key: String, default: Int, range: IntRange): Int {
    val raw = env[key]?.trim()?.toIntOrNull() ?: return default
    return raw.coerceIn(range)
}

private fun envFloat(env: Map<String, String>, key: String, default: Float, range: ClosedFloatingPointRange<Float>): Float {
    val raw = env[key]?.trim()?.toFloatOrNull() ?: return default
    return raw.coerceIn(range)
}

private fun envEnum(env: Map<String, String>, key: String, default: String, allowed: Set<String>): String {
    val raw = env[key]?.trim()?.lowercase() ?: return default
    return if (raw in allowed) raw else default
}

fun resolveDesktopStageParams(env: Map<String, String> = System.getenv()): DesktopStageParams {
    val defaults = DesktopStageParams()
    val msaaValues = setOf(0, 2, 4)
    fun msaa(key: String, default: Int): Int =
        envInt(env, key, default, 0..4).let { if (it in msaaValues) it else default }
    return DesktopStageParams(
        homeMaxWidthPx = envInt(env, "ROBOPARTY_DESKTOP_STAGE_HOME_PX", defaults.homeMaxWidthPx, 160..1280),
        controlMaxWidthPx = envInt(env, "ROBOPARTY_DESKTOP_STAGE_CONTROL_PX", defaults.controlMaxWidthPx, 160..1280),
        homeResolution = envInt(env, "ROBOPARTY_DESKTOP_STAGE_HOME_RES", defaults.homeResolution, 256..2130),
        homeMsaa = msaa("ROBOPARTY_DESKTOP_STAGE_HOME_MSAA", defaults.homeMsaa),
        homeShadow = envEnum(env, "ROBOPARTY_DESKTOP_STAGE_HOME_SHADOW", defaults.homeShadow, setOf("full", "blob", "none")),
        homeBackground = envEnum(env, "ROBOPARTY_DESKTOP_STAGE_HOME_BG", defaults.homeBackground, setOf("proc", "simple", "flat", "baked")),
        controlScale = envFloat(env, "ROBOPARTY_DESKTOP_STAGE_CONTROL_SCALE", defaults.controlScale, 0.2f..1.0f),
        controlMsaa = msaa("ROBOPARTY_DESKTOP_STAGE_CONTROL_MSAA", defaults.controlMsaa),
        controlShadow = envEnum(env, "ROBOPARTY_DESKTOP_STAGE_CONTROL_SHADOW", defaults.controlShadow, setOf("full", "blob", "none")),
        controlBackground = envEnum(env, "ROBOPARTY_DESKTOP_STAGE_CONTROL_BG", defaults.controlBackground, setOf("proc", "simple", "flat", "baked")),
        targetFpsHome = 60,
        targetFpsControl = 30
    )
}

/** 由舞台区域宽高比计算离屏渲染高度（宽度按档位上限，避免软件渲染像素过大）。 */
fun computeDesktopStageHeightPx(maxWidthPx: Int, viewportWidthDp: Float, viewportHeightDp: Float): Int {
    if (viewportWidthDp <= 0f || viewportHeightDp <= 0f) return 1
    val w = maxWidthPx.coerceAtLeast(1)
    return max(1, (w * (viewportHeightDp / viewportWidthDp)).roundToInt().coerceAtMost(2048))
}

fun buildDesktopStageConfig(scene: StageScene, params: DesktopStageParams): StageConfig = when (scene) {
    StageScene.HOME -> StageConfig(
        scene = StageScene.HOME,
        targetFps = params.targetFpsHome,
        quality = StageQuality(
            homeResolution = params.homeResolution,
            homeMsaa = params.homeMsaa,
            shadow = params.homeShadow,
            background = params.homeBackground
        ),
        renderNice = 0,
        label = "home-desktop",
        displayRefreshHz = 60.0
    )
    StageScene.CONTROL -> StageConfig(
        scene = StageScene.CONTROL,
        targetFps = params.targetFpsControl,
        quality = StageQuality(
            renderScale = params.controlScale,
            renderMsaa = params.controlMsaa,
            shadow = params.controlShadow,
            background = params.controlBackground
        ),
        renderNice = 0,
        label = "control-desktop",
        displayRefreshHz = 60.0
    )
}

/** 桌面原生库/资源路径解析：Gradle 系统属性、环境变量与仓库相对候选，不写死机器路径。 */
object DesktopNativePaths {
    fun libraryFileName(osName: String): String {
        val os = osName.lowercase()
        return when {
            os.contains("win") -> "rpstage.dll"
            os.contains("mac") || os.contains("darwin") -> "librpstage.dylib"
            else -> "librpstage.so"
        }
    }

    fun resolveNativeLibrary(
        osName: String = System.getProperty("os.name").orEmpty(),
        env: Map<String, String> = System.getenv(),
        props: Map<String, String> = System.getProperties().entries.associate { it.key.toString() to it.value.toString() },
        cwd: File = File(System.getProperty("user.dir").orEmpty())
    ): File? {
        val fileName = libraryFileName(osName)
        val explicitFile = props["roboparty.native.lib"] ?: env["ROBOPARTY_DESKTOP_NATIVE_LIB"]
        if (!explicitFile.isNullOrBlank()) {
            val f = File(explicitFile)
            if (f.isFile) return f
        }
        val nativeDir = props["roboparty.native.dir"] ?: env["ROBOPARTY_DESKTOP_NATIVE_DIR"]
        val candidates = mutableListOf<File>()
        if (!nativeDir.isNullOrBlank()) candidates += File(nativeDir).resolve(fileName)
        candidates += listOf(
            cwd.resolve("desktop/build/native/$fileName"),
            cwd.resolve("build/native/$fileName"),
            cwd.parentFile?.resolve("desktop/build/native/$fileName") ?: File(""),
            cwd.parentFile?.resolve("build/native/$fileName") ?: File("")
        )
        return candidates.firstOrNull { it.isFile }
    }

    fun resolveAssetsDir(
        env: Map<String, String> = System.getenv(),
        props: Map<String, String> = System.getProperties().entries.associate { it.key.toString() to it.value.toString() },
        cwd: File = File(System.getProperty("user.dir").orEmpty())
    ): String? {
        val candidates = mutableListOf<File>()
        (props["roboparty.assets.dir"] ?: env["ROBOPARTY_DESKTOP_ASSETS_DIR"])?.takeIf { it.isNotBlank() }?.let {
            candidates += File(it)
        }
        candidates += listOf(
            cwd.resolve("app/src/main/assets"),
            cwd.resolve("../app/src/main/assets"),
            cwd.parentFile?.resolve("app/src/main/assets") ?: File("")
        )
        return candidates.firstOrNull { dir ->
            dir.isDirectory && dir.resolve("mesh_full.bin").isFile && dir.resolve("gait.bin").isFile
        }?.canonicalPath
    }

    /** Windows/macOS ANGLE 库目录（预留；本次 Linux 未使用/未验证）。 */
    fun resolveAngleLibDir(
        env: Map<String, String> = System.getenv(),
        props: Map<String, String> = System.getProperties().entries.associate { it.key.toString() to it.value.toString() },
        cwd: File = File(System.getProperty("user.dir").orEmpty())
    ): File? {
        val raw = props["roboparty.angle.dir"] ?: env["ROBOPARTY_ANGLE_LIB_DIR"] ?: env["ROBOPARTY_ANGLE_SDK"]
        if (raw.isNullOrBlank()) return null
        val dir = File(raw)
        return dir.takeIf { it.isDirectory }
    }
}

/** 桌面原生宿主边界（便于 JVM 单测用 fake 绑定验证多窗口/生命周期/帧拷贝）。 */
interface DesktopNativeBinding {
    fun create(width: Int, height: Int, assetDir: String, config: String): Long
    fun destroy(handle: Long)
    fun setSceneState(handle: Long, state: Int)
    fun setControlDrive(handle: Long, x: Float, y: Float, yaw: Float)
    fun homeSetView(handle: Long, yaw: Double, pitch: Double, zoom: Double, pan: Double, eventTimeNanos: Long)
    fun resetView(handle: Long)
    fun vsyncTick(handle: Long)
    fun frameSeq(handle: Long): Long
    fun copyFrame(handle: Long, dst: ByteArray): Int
    fun status(handle: Long): Int
    fun error(handle: Long): String
    fun width(handle: Long): Int
    fun height(handle: Long): Int
}

/**
 * 桌面 JNI 宿主：JNI 符号名与 C++ `DesktopNativeHost_nativeDesktop*` 对齐。
 * 库路径由 [DesktopNativePaths] 解析；Windows/macOS 预留先加载 ANGLE 库再加载 rpstage。
 */
class DesktopNativeHost : DesktopNativeBinding {
    companion object {
        @Volatile private var loaded = false
        @Volatile private var loadError: String? = null

        @Synchronized
        fun ensureLoaded(): String? {
            if (loaded) return null
            loadError?.let { return it }
            val osName = System.getProperty("os.name").orEmpty()
            val lib = DesktopNativePaths.resolveNativeLibrary(osName)
            if (lib == null) {
                loadError = "找不到桌面原生 3D 库（${DesktopNativePaths.libraryFileName(osName)}）；先运行 ./gradlew :desktop:buildDesktopNative"
                return loadError
            }
            val os = osName.lowercase()
            if (os.contains("win") || os.contains("mac") || os.contains("darwin")) {
                // ANGLE 预留：本次只在 Linux Mesa 验证；Windows/macOS 需提供 ANGLE 动态库。
                DesktopNativePaths.resolveAngleLibDir()?.let { angleDir ->
                    val names = if (os.contains("win")) {
                        listOf("libEGL.dll", "libGLESv2.dll")
                    } else {
                        listOf("libEGL.dylib", "libGLESv2.dylib")
                    }
                    for (name in names) {
                        val f = angleDir.resolve(name)
                        if (f.isFile) runCatching { System.load(f.absolutePath) }
                    }
                }
            }
            val result = runCatching {
                System.load(lib.absolutePath)
                loaded = true
                null
            }.getOrElse { t ->
                "桌面原生 3D 库加载失败: ${lib.absolutePath}: ${t.message}"
            }
            loadError = result
            return result
        }

        fun obtain(): DesktopNativeHost? {
            ensureLoaded()?.let { return null }
            return runCatching { DesktopNativeHost() }.getOrNull()
        }
    }

    external fun nativeDesktopCreate(width: Int, height: Int, assetDir: String, config: String): Long
    external fun nativeDesktopDestroy(handle: Long)
    external fun nativeDesktopSetSceneState(handle: Long, state: Int)
    external fun nativeDesktopSetControlDrive(handle: Long, x: Float, y: Float, yaw: Float)
    external fun nativeDesktopHomeSetView(handle: Long, yaw: Double, pitch: Double, zoom: Double, pan: Double, eventTimeNanos: Long)
    external fun nativeDesktopResetView(handle: Long)
    external fun nativeDesktopVsyncTick(handle: Long)
    external fun nativeDesktopFrameSeq(handle: Long): Long
    external fun nativeDesktopCopyFrame(handle: Long, dst: ByteArray): Int
    external fun nativeDesktopGetStatus(handle: Long): Int
    external fun nativeDesktopGetError(handle: Long): String
    external fun nativeDesktopGetWidth(handle: Long): Int
    external fun nativeDesktopGetHeight(handle: Long): Int

    override fun create(width: Int, height: Int, assetDir: String, config: String): Long =
        nativeDesktopCreate(width, height, assetDir, config)
    override fun destroy(handle: Long) = nativeDesktopDestroy(handle)
    override fun setSceneState(handle: Long, state: Int) = nativeDesktopSetSceneState(handle, state)
    override fun setControlDrive(handle: Long, x: Float, y: Float, yaw: Float) =
        nativeDesktopSetControlDrive(handle, x, y, yaw)
    override fun homeSetView(handle: Long, yaw: Double, pitch: Double, zoom: Double, pan: Double, eventTimeNanos: Long) =
        nativeDesktopHomeSetView(handle, yaw, pitch, zoom, pan, eventTimeNanos)
    override fun resetView(handle: Long) = nativeDesktopResetView(handle)
    override fun vsyncTick(handle: Long) = nativeDesktopVsyncTick(handle)
    override fun frameSeq(handle: Long): Long = nativeDesktopFrameSeq(handle)
    override fun copyFrame(handle: Long, dst: ByteArray): Int = nativeDesktopCopyFrame(handle, dst)
    override fun status(handle: Long): Int = nativeDesktopGetStatus(handle)
    override fun error(handle: Long): String = nativeDesktopGetError(handle)
    override fun width(handle: Long): Int = nativeDesktopGetWidth(handle)
    override fun height(handle: Long): Int = nativeDesktopGetHeight(handle)
}
