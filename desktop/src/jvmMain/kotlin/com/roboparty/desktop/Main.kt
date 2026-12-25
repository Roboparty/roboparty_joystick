// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.roboparty.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.gamepad.controller.data.settings.DeveloperModeStore
import com.gamepad.controller.domain.model.DeveloperModeController
import com.gamepad.controller.domain.model.DeveloperUiState
import com.gamepad.controller.domain.model.TerminalType
import com.gamepad.controller.presentation.components.AboutDeveloperSettingsPage
import com.gamepad.controller.presentation.components.rp.RpToast
import com.gamepad.controller.presentation.theme.GamepadControllerTheme
import com.gamepad.controller.presentation.theme.RpColors
import com.gamepad.controller.presentation.theme.RpLayout
import kotlinx.coroutines.delay
import java.io.File

/** 桌面窗口对应的设备档位；标题只用「掌机」「平板」，不写型号。 */
data class WindowProfile(
    val id: String,
    val title: String,
    val terminal: TerminalType,
    val widthPx: Int,
    val heightPx: Int,
    val densityDpi: Int,
    val configWidthDp: Int,
    val configHeightDp: Int,
    val hasGamepad: Boolean
) {
    val densityScale: Float get() = densityDpi / 160f
    val widthDp: Float get() = widthPx / densityScale
    val heightDp: Float get() = heightPx / densityScale
}

val windowProfiles = listOf(
    WindowProfile(
        id = "handheld",
        title = "掌机",
        terminal = TerminalType.HANDHELD,
        widthPx = 1920,
        heightPx = 1080,
        densityDpi = 380,
        configWidthDp = 808,
        configHeightDp = 383,
        hasGamepad = true
    ),
    WindowProfile(
        id = "tablet",
        title = "平板",
        terminal = TerminalType.TABLET,
        widthPx = 2560,
        heightPx = 1600,
        densityDpi = 320,
        configWidthDp = 1280,
        configHeightDp = 746,
        hasGamepad = false
    )
)

/** 逻辑屏幕矩形（dp 坐标，用于多显示器时把两个窗口分开摆放）。 */
data class DesktopScreen(val x: Int, val y: Int, val width: Int, val height: Int)

/**
 * 读取 AWT 屏幕布局（AWT 用户空间坐标，与 Compose WindowPosition 的 dp 一致）。
 */
fun detectDesktopScreens(): List<DesktopScreen> = runCatching {
    val ge = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment()
    ge.screenDevices.map { device ->
        val bounds = device.defaultConfiguration.bounds
        DesktopScreen(
            x = bounds.x,
            y = bounds.y,
            width = bounds.width.coerceAtLeast(1),
            height = bounds.height.coerceAtLeast(1)
        )
    }
}.getOrDefault(emptyList())

/**
 * 计算两个窗口初始位置：双显示器时各占一台（左掌机、右平板）；
 * 单显示器能并排就并排，否则错开。多屏时不出现重叠，保证两个窗口都完整可见。
 */
fun computeWindowPositions(
    screens: List<DesktopScreen>,
    handheldWidthDp: Float,
    handheldHeightDp: Float,
    tabletWidthDp: Float,
    tabletHeightDp: Float
): Map<String, Pair<Int, Int>> {
    val margin = 20
    if (screens.isEmpty()) {
        return mapOf("handheld" to (margin to margin), "tablet" to (900 to margin))
    }
    if (screens.size >= 2) {
        val ordered = screens.sortedWith(compareBy({ it.x }, { it.y }))
        val left = ordered.first()
        val right = ordered.last()
        fun place(screen: DesktopScreen, width: Float, height: Float): Pair<Int, Int> {
            val x = screen.x + ((screen.width - width) / 2f).coerceAtLeast(margin.toFloat()).toInt()
            val y = screen.y + ((screen.height - height) / 2f).coerceAtLeast(margin.toFloat()).toInt()
            return x to y
        }
        return mapOf(
            "handheld" to place(left, handheldWidthDp, handheldHeightDp),
            "tablet" to place(right, tabletWidthDp, tabletHeightDp)
        )
    }
    val screen = screens.first()
    val totalWidth = handheldWidthDp + tabletWidthDp + margin * 3f
    if (screen.width >= totalWidth) {
        return mapOf(
            "handheld" to (screen.x + margin to screen.y + margin),
            "tablet" to (screen.x + margin + handheldWidthDp.toInt() + margin to screen.y + margin)
        )
    }
    val cascade = minOf(120, (screen.width - tabletWidthDp).coerceAtLeast(0f).toInt().coerceAtLeast(margin))
    return mapOf(
        "handheld" to (screen.x + margin to screen.y + margin),
        "tablet" to (screen.x + cascade to screen.y + cascade)
    )
}

/** 独立窗口会话：每个窗口各自持有 profile 存储与共享开发者模式控制器。 */
class DesktopWindowSession(val profile: WindowProfile) {
    private val storage = FilePlatformStorage(profileDir(profile.id))
    val clock = DesktopClock()
    val logger = DesktopLogger()
    val appInfo = DesktopAppInfo()
    val developerStore = DeveloperModeStore(storage)
    val developerController = DeveloperModeController(developerStore, clock)
}

private fun appendReloadLog(message: String) {
    runCatching {
        val path = System.getenv("ROBOPARTY_RELOAD_LOG")
            ?.takeIf { it.isNotBlank() }
            ?: "/tmp/opencode/preview-reload.log"
        val file = File(path)
        file.parentFile?.mkdirs()
        file.appendText("${System.currentTimeMillis()} $message\n")
    }
}

fun main() {
    if (System.getProperty("os.name").orEmpty().lowercase().contains("linux")) {
        // 本地 Linux：Skiko OpenGL 与 Mesa EGL 离屏渲染上下文冲突，UI 先走软件渲染。
        System.setProperty("skiko.renderApi", System.getProperty("skiko.renderApi", "SOFTWARE"))
    }
    val sessions = windowProfiles.map { DesktopWindowSession(it) }
    val screens = detectDesktopScreens()
    val handheldProfile = windowProfiles.first { it.id == "handheld" }
    val tabletProfile = windowProfiles.first { it.id == "tablet" }
    val positions = computeWindowPositions(
        screens = screens,
        handheldWidthDp = handheldProfile.widthDp,
        handheldHeightDp = handheldProfile.heightDp + 24f,
        tabletWidthDp = tabletProfile.widthDp,
        tabletHeightDp = tabletProfile.heightDp + 24f
    )
    sessions.forEach { session ->
        val pos = positions[session.profile.id]
        session.logger.info(
            "DesktopWindow",
            "profile=${session.profile.id} screens=$screens pos=${pos?.first},${pos?.second}"
        )
    }
    application {
        val openWindows = remember {
            mutableStateOf(sessions.map { it.profile.id }.toSet())
        }
        if (openWindows.value.isEmpty()) {
            exitApplication()
        }
        sessions.filter { it.profile.id in openWindows.value }.forEach { session ->
            val profile = session.profile
            Window(
                onCloseRequest = {
                    openWindows.value = openWindows.value - profile.id
                    if (openWindows.value.isEmpty()) exitApplication()
                },
                title = profile.title,
                state = rememberWindowState(
                    size = DpSize(
                        width = profile.widthDp.dp,
                        height = profile.heightDp.dp + 24.dp
                    ),
                    position = WindowPosition(
                        (positions[profile.id]?.first ?: 40).dp,
                        (positions[profile.id]?.second ?: 40).dp
                    )
                )
            ) {
                GamepadControllerTheme {
                    DesktopWindow(session)
                }
            }
        }
    }
}

@Composable
private fun DesktopWindow(session: DesktopWindowSession) {
    val profile = session.profile
    val metrics = remember(profile) {
        RpLayout.resolve(
            widthDp = profile.configWidthDp.toFloat(),
            heightDp = profile.configHeightDp.toFloat(),
            terminal = profile.terminal,
            hasGamepad = profile.hasGamepad
        )
    }
    val enabled by session.developerController.enabledFlow.collectAsState()
    val showVirtualDebug by session.developerController.showVirtualDebugFlow.collectAsState()
    var toast by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    LaunchedEffect(toast) {
        val current = toast ?: return@LaunchedEffect
        delay(2200L)
        if (toast == current) toast = null
    }
    LaunchedEffect(Unit) {
        if (profile.id == "handheld") {
            appendReloadLog("event=start profile=${profile.id}")
        }
    }
    Box(modifier = Modifier.fillMaxSize().background(RpColors.Canvas)) {
        AboutDeveloperSettingsPage(
            appVersion = session.appInfo.versionName,
            terminal = profile.terminal,
            metrics = metrics,
            developerModeEnabled = enabled,
            developerUiState = DeveloperUiState(
                enabled = enabled,
                showVirtualDebug = showVirtualDebug
            ),
            onAboutVersionTap = {
                val feedback = session.developerController.onAboutVersionTap()
                feedback.toast?.let { toast = it to feedback.warning }
            },
            onAboutVersionLeft = { session.developerController.onAboutVersionLeft() },
            onSetDeveloperMode = { session.developerController.setEnabled(it) },
            onSetShowVirtualDebug = { session.developerController.setShowVirtualDebug(it) },
            onReloadProbe = { key ->
                if (profile.id == "handheld") {
                    appendReloadLog("event=reload key=$key")
                }
            },
            modifier = Modifier.fillMaxSize()
        )
        toast?.let { (message, warning) ->
            RpToast(
                text = message,
                metrics = metrics,
                warning = warning,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = (metrics.contentPaddingDp * 0.6f).dp)
            )
        }
    }
}
