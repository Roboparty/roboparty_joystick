// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.roboparty.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.gamepad.controller.data.auth.KeyValueRobotBindingStorage
import com.gamepad.controller.data.auth.PairingClient
import com.gamepad.controller.data.auth.PairingSessionCoordinator
import com.gamepad.controller.data.auth.PairingUseCase
import com.gamepad.controller.data.auth.RobotBindingStore
import com.gamepad.controller.data.auth.UseCasePairingBackend
import com.gamepad.controller.data.settings.DeveloperModeStore
import com.gamepad.controller.data.settings.SettingsStore
import com.gamepad.controller.data.virtual.VirtualRobotDebugState
import com.gamepad.controller.data.virtual.VirtualRobotManager
import com.gamepad.controller.data.virtual.VirtualRobotProfile
import com.gamepad.controller.data.virtual.VirtualTargets
import com.gamepad.controller.domain.model.DeviceDiscoveryReducer
import com.gamepad.controller.domain.model.DeveloperModeController
import com.gamepad.controller.domain.model.DiscoveryEffect
import com.gamepad.controller.domain.model.DiscoveryEvent
import com.gamepad.controller.domain.model.DiscoveryScanPhase
import com.gamepad.controller.domain.model.DiscoveryUiState
import com.gamepad.controller.domain.model.PairingTarget
import com.gamepad.controller.domain.model.TerminalType
import com.gamepad.controller.domain.model.VirtualPairingLampPolicy
import com.gamepad.controller.domain.model.VirtualRobotPresentation
import com.gamepad.controller.platform.AppLogger
import com.gamepad.controller.presentation.components.AboutDeveloperSettingsPage
import com.gamepad.controller.presentation.components.DeviceDiscoveryPage
import com.gamepad.controller.presentation.components.PairingFlowPage
import com.gamepad.controller.presentation.components.VirtualPairingLampContent
import com.gamepad.controller.presentation.components.rp.RpToast
import com.gamepad.controller.presentation.pairing.PairingPageController
import com.gamepad.controller.presentation.theme.GamepadControllerTheme
import com.gamepad.controller.presentation.theme.RpColors
import com.gamepad.controller.presentation.theme.RpLayout
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.awt.Toolkit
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

/** 逻辑屏幕/工作区矩形（AWT 用户空间逻辑坐标，与 Compose WindowPosition 的 dp 一致）。 */
data class DesktopScreen(val x: Int, val y: Int, val width: Int, val height: Int)

/**
 * 读取 AWT 显示器布局并转换为逻辑工作区（扣除任务栏等 screenInsets）。
 */
fun detectDesktopScreens(): List<DesktopScreen> = runCatching {
    val ge = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment()
    val toolkit = Toolkit.getDefaultToolkit()
    ge.screenDevices.map { device ->
        val config = device.defaultConfiguration
        val area = DesktopGeometry.workAreaOf(config, toolkit)
        DesktopScreen(area.x, area.y, area.width, area.height)
    }
}.getOrDefault(emptyList())

/**
 * 计算两个窗口初始位置：多显示器时左屏掌机、右屏平板；单屏能并排就并排，否则级联错开。
 * 每个位置都约束在对应显示器工作区内，避让任务栏/屏幕边界。
 */
fun computeWindowPositions(
    screens: List<DesktopScreen>,
    handheldWidthDp: Float,
    handheldHeightDp: Float,
    tabletWidthDp: Float,
    tabletHeightDp: Float
): Map<String, Pair<Int, Int>> = DesktopGeometry.computePositions(
    screens = screens.map { DesktopRect(it.x, it.y, it.width, it.height) },
    handheldWidthDp = handheldWidthDp,
    handheldHeightDp = handheldHeightDp,
    tabletWidthDp = tabletWidthDp,
    tabletHeightDp = tabletHeightDp
)

enum class DesktopPage { SETTINGS, DISCOVERY }

/**
 * 桌面调试/自动化切页入口（不属于 App UI）：通过启动参数或环境变量指定初始页，
 * 完整共享路由接入前用于本机验证；正式桌面命令行控制口由后续票实现。
 */
fun resolveInitialPage(
    profileId: String,
    args: Array<String>,
    env: Map<String, String> = System.getenv()
): DesktopPage {
    fun parse(raw: String?): DesktopPage? = when (raw?.trim()?.lowercase()) {
        "discovery", "discover", "nearby", "nearby-robots" -> DesktopPage.DISCOVERY
        "settings", "about", "developer" -> DesktopPage.SETTINGS
        else -> null
    }
    var globalPage: DesktopPage? = null
    var profilePage: DesktopPage? = null
    val profileFlag = "--${profileId.lowercase()}-page"
    var index = 0
    while (index < args.size) {
        val arg = args[index]
        when {
            arg == "--page" && index + 1 < args.size -> {
                globalPage = parse(args[index + 1]) ?: globalPage
                index += 2
                continue
            }
            arg.startsWith("--page=") -> {
                globalPage = parse(arg.removePrefix("--page=")) ?: globalPage
            }
            arg == profileFlag && index + 1 < args.size -> {
                profilePage = parse(args[index + 1]) ?: profilePage
                index += 2
                continue
            }
            arg.startsWith("$profileFlag=") -> {
                profilePage = parse(arg.removePrefix("$profileFlag=")) ?: profilePage
            }
        }
        index++
    }
    profilePage?.let { return it }
    parse(env["ROBOPARTY_DESKTOP_${profileId.uppercase()}_PAGE"])?.let { return it }
    globalPage?.let { return it }
    return parse(env["ROBOPARTY_DESKTOP_PAGE"]) ?: DesktopPage.SETTINGS
}

/** 独立窗口会话：每个窗口各自持有 profile 存储、开发者模式、虚拟机器人档案与配对绑定。 */
class DesktopWindowSession(
    val profile: WindowProfile,
    dataDir: java.nio.file.Path = profileDir(profile.id)
) {
    val storage = FilePlatformStorage(dataDir)
    val clock = DesktopClock()
    val logger = DesktopLogger()
    val appInfo = DesktopAppInfo()
    val settings = SettingsStore(storage)
    val developerStore = DeveloperModeStore(storage)
    val developerController = DeveloperModeController(developerStore, clock)
    val virtualRobots = VirtualRobotManager(storage, clock)
    val bindingStore = RobotBindingStore(
        KeyValueRobotBindingStorage(storage.open(RobotBindingStore.PREFS_NAME))
    )
    val pairingCoordinator = PairingSessionCoordinator { clock.nowMs() }
    val pairingUseCase = PairingUseCase(
        keys = DesktopPairingKeyAccess(storage.open("app_pairing")),
        bindingStore = bindingStore,
        endpoints = DesktopPairingEndpointAccess(settings),
        client = PairingClient(5000, DesktopVirtualOnlyPairingTransport()),
        deviceName = profile.title,
        identityProbe = { _, _, _ -> false },
        virtualRobots = virtualRobots
    )

    fun isVirtualPaired(profile: VirtualRobotProfile): Boolean {
        val host = VirtualTargets.host(profile.id)
        return bindingStore.loadAll().any { it.virtualId == profile.id || it.host == host }
    }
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

fun main(args: Array<String>) {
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
        handheldHeightDp = handheldProfile.heightDp,
        tabletWidthDp = tabletProfile.widthDp,
        tabletHeightDp = tabletProfile.heightDp
    )
    sessions.forEach { session ->
        val pos = positions[session.profile.id]
        session.logger.info(
            "DesktopWindow",
            "profile=${session.profile.id} screens=$screens pos=${pos?.first},${pos?.second}"
        )
    }
    val initialPages = windowProfiles.associate { profile ->
        profile.id to resolveInitialPage(profile.id, args)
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
                        height = profile.heightDp.dp
                    ),
                    position = WindowPosition(
                        (positions[profile.id]?.first ?: 40).dp,
                        (positions[profile.id]?.second ?: 40).dp
                    )
                ),
                resizable = false
            ) {
                GamepadControllerTheme {
                    DesktopWindow(
                        session = session,
                        awtWindow = window,
                        initialPage = initialPages[profile.id] ?: DesktopPage.SETTINGS,
                        initialPosition = positions[profile.id] ?: (40 to 40)
                    )
                }
            }
        }
    }
}

@Composable
private fun rememberViewportScale(
    awtWindow: java.awt.Window,
    profile: WindowProfile,
    initialPosition: Pair<Int, Int>,
    logger: AppLogger
): Float {
    var scale by remember(awtWindow, profile.id) {
        val initial = awtWindow.graphicsConfiguration?.defaultTransform?.scaleX
            ?.toFloat()?.takeIf { it > 0f } ?: 1f
        mutableStateOf(initial)
    }
    DisposableEffect(awtWindow, profile.id) {
        val binder = DesktopViewportBinder(awtWindow, profile, initialPosition, logger) { newScale ->
            scale = newScale
        }
        binder.attach()
        onDispose { binder.detach() }
    }
    return scale
}

/** 亮灯窗口位置：优先贴在发起配对的窗口右侧，放不下时放左侧，并夹在当前显示器工作区内。 */
private fun lampWindowPosition(
    awtWindow: java.awt.Window,
    widthDp: Int,
    heightDp: Int
): Pair<Int, Int> {
    val displays = detectDesktopDisplays()
    val centerX = awtWindow.x + awtWindow.width / 2
    val centerY = awtWindow.y + awtWindow.height / 2
    val display = displays.firstOrNull {
        centerX in it.workArea.x..it.workArea.right && centerY in it.workArea.y..it.workArea.bottom
    } ?: displays.firstOrNull()
    val work = display?.workArea
    val gap = 16
    var x = awtWindow.x + awtWindow.width + gap
    if (work != null) {
        if (x + widthDp > work.right) x = awtWindow.x - widthDp - gap
        x = x.coerceIn(work.x, maxOf(work.x, work.right - widthDp))
    }
    var y = awtWindow.y + 40
    if (work != null) {
        y = y.coerceIn(work.y, maxOf(work.y, work.bottom - heightDp))
    }
    return x to y
}

@Composable
private fun DesktopWindow(
    session: DesktopWindowSession,
    awtWindow: java.awt.Window,
    initialPage: DesktopPage,
    initialPosition: Pair<Int, Int>
) {
    val profile = session.profile
    val metrics = remember(profile) {
        RpLayout.resolve(
            widthDp = profile.configWidthDp.toFloat(),
            heightDp = profile.configHeightDp.toFloat(),
            terminal = profile.terminal,
            hasGamepad = profile.hasGamepad
        )
    }
    val viewportScale = rememberViewportScale(awtWindow, profile, initialPosition, session.logger)
    val enabled by session.developerController.enabledFlow.collectAsState()
    val showVirtualDebug by session.developerController.showVirtualDebugFlow.collectAsState()
    val profiles by session.virtualRobots.profiles.collectAsState()
    val debugStates by session.virtualRobots.debugStates.collectAsState()
    var toast by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var pane by remember { mutableStateOf(initialPage) }
    var discoveryState by remember { mutableStateOf(DiscoveryUiState()) }
    var discoveryScanJob by remember { mutableStateOf<Job?>(null) }
    var bindingRevision by remember { mutableStateOf(0) }
    var connectedHost by remember { mutableStateOf<String?>(null) }
    var pairingReturnHost by remember { mutableStateOf<String?>(null) }
    var pairingReturnPort by remember { mutableStateOf<Int?>(null) }
    val scope = rememberCoroutineScope()

    fun showToast(message: String, warning: Boolean = false) {
        toast = message to warning
    }

    fun clearConnection() {
        val host = connectedHost ?: return
        VirtualTargets.idFromHost(host)?.let { id ->
            session.virtualRobots.updateDebug(id) { it.copy(connected = false) }
        }
        connectedHost = null
    }

    fun restoreEndpointsAfterVirtualPairing() {
        session.settings.serverHost = pairingReturnHost
        session.settings.serverPort = pairingReturnPort
        pairingReturnHost = null
        pairingReturnPort = null
    }

    val pairingPageController = remember(session) {
        PairingPageController(
            backend = UseCasePairingBackend(session.pairingUseCase),
            coordinator = session.pairingCoordinator,
            scope = scope,
            clock = { session.clock.nowMs() },
            onConnectRequested = { target, outcome ->
                val binding = session.bindingStore.find(outcome.serial)
                    ?: session.bindingStore.find(target.host)
                if (binding != null) {
                    session.pairingUseCase.activateBinding(binding, target.host, target.port)
                }
                VirtualTargets.idFromHost(target.host)?.let { id ->
                    session.virtualRobots.updateDebug(id) {
                        it.copy(connected = true, bodyState = "READY")
                    }
                }
                connectedHost = target.host
                bindingRevision += 1
                pairingReturnHost = null
                pairingReturnPort = null
                pane = DesktopPage.DISCOVERY
                showToast("已连接 ${target.displayName}（配对成功）")
            },
            onReturned = { _, _, message ->
                restoreEndpointsAfterVirtualPairing()
                bindingRevision += 1
                if (message.isNotBlank()) showToast(message)
            }
        )
    }
    val pairingPage by pairingPageController.page.collectAsState()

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

    val candidates = VirtualRobotPresentation.candidates(
        developerModeEnabled = enabled,
        profiles = profiles,
        isPaired = { profileToCheck ->
            bindingRevision // 绑定变化时触发候选列表刷新
            session.isVirtualPaired(profileToCheck)
        }
    )
    LaunchedEffect(candidates) {
        discoveryState = DeviceDiscoveryReducer.reduce(
            discoveryState,
            DiscoveryEvent.VirtualCandidatesChanged(candidates)
        ).state
    }

    fun startVirtualPairing(robot: VirtualRobotProfile) {
        if (pairingPage.isFlowVisible) return
        clearConnection()
        pairingReturnHost = session.settings.serverHost
        pairingReturnPort = session.settings.serverPort
        val host = VirtualTargets.host(robot.id)
        session.settings.serverHost = host
        session.settings.serverPort = VirtualTargets.DEFAULT_PORT
        val target = PairingTarget(
            displayName = VirtualTargets.displayName(robot.name),
            host = host,
            port = VirtualTargets.DEFAULT_PORT,
            virtual = true
        )
        pairingPageController.startVirtualPairing(target, robot.pairingMethod)
    }

    fun connectPairedVirtual(robotId: String): Boolean {
        val robot = session.virtualRobots.get(robotId) ?: run {
            showToast("虚拟机器人不存在", warning = true)
            return false
        }
        val host = VirtualTargets.host(robotId)
        val binding = session.bindingStore.loadAll().firstOrNull {
            it.virtualId == robotId || it.host == host
        } ?: return false
        val selected = session.pairingUseCase.activateBinding(
            binding,
            host,
            VirtualTargets.DEFAULT_PORT
        ) ?: binding
        session.bindingStore.select(RobotBindingStore.bindingKey(selected))
        clearConnection()
        connectedHost = host
        session.virtualRobots.updateDebug(robotId) {
            it.copy(connected = true, bodyState = "READY")
        }
        bindingRevision += 1
        pane = DesktopPage.DISCOVERY
        showToast("已连接 ${VirtualTargets.displayName(robot.name)}（历史已配对直连）")
        return true
    }

    fun applyDiscovery(event: DiscoveryEvent) {
        val transition = DeviceDiscoveryReducer.reduce(discoveryState, event)
        discoveryState = transition.state
        transition.effects.forEach { effect ->
            when (effect) {
                is DiscoveryEffect.LaunchVirtualPairing ->
                    session.virtualRobots.get(effect.robotId)?.let(::startVirtualPairing)
                is DiscoveryEffect.LaunchVirtualConnect -> {
                    if (!connectPairedVirtual(effect.robotId)) {
                        session.virtualRobots.get(effect.robotId)?.let(::startVirtualPairing)
                    }
                }
                else -> Unit
            }
        }
    }

    fun requestScan() {
        discoveryScanJob?.cancel()
        discoveryScanJob = null
        applyDiscovery(DiscoveryEvent.StartScan)
        if (discoveryState.scanPhase != DiscoveryScanPhase.SCANNING) return
        discoveryScanJob = scope.launch {
            delay(800L)
            applyDiscovery(DiscoveryEvent.ScanFinished(emptyList()))
        }
    }

    LaunchedEffect(pane) {
        if (pane == DesktopPage.DISCOVERY && discoveryState.scanPhase == DiscoveryScanPhase.IDLE) {
            requestScan()
        }
    }

    val developerState = VirtualRobotPresentation.developerState(
        developerModeEnabled = enabled,
        showVirtualDebug = showVirtualDebug,
        profiles = profiles,
        isPaired = { profileToCheck ->
            bindingRevision
            session.isVirtualPaired(profileToCheck)
        },
        connectedHost = connectedHost,
        debugState = { id -> debugStates[id] ?: VirtualRobotDebugState(robotId = id) }
    )

    val lampProfile = pairingPage.target?.host
        ?.let(VirtualTargets::idFromHost)
        ?.let { id -> profiles.firstOrNull { it.id == id } }
    val lampState = VirtualPairingLampPolicy.build(
        page = pairingPage,
        profile = lampProfile,
        nowMs = session.clock.nowMs()
    )

    fun addVirtualRobot(name: String): Boolean = try {
        val added = session.virtualRobots.add(name.trim())
        showToast("已添加 ${VirtualTargets.displayName(added.name)}")
        true
    } catch (e: IllegalArgumentException) {
        showToast(e.message ?: "名称无效", warning = true)
        false
    }

    fun renameVirtualRobot(id: String, name: String): Boolean = try {
        val renamed = session.virtualRobots.rename(id, name)
        if (renamed == null) {
            showToast("虚拟机器人不存在", warning = true)
            false
        } else {
            showToast("已改名 ${VirtualTargets.displayName(renamed.name)}")
            true
        }
    } catch (e: IllegalArgumentException) {
        showToast(e.message ?: "名称无效", warning = true)
        false
    }

    fun removeVirtualRobot(id: String) {
        val profileToRemove = session.virtualRobots.get(id) ?: return
        val host = VirtualTargets.host(id)
        session.bindingStore.loadAll()
            .filter { it.virtualId == id || it.host == host }
            .forEach { session.bindingStore.remove(RobotBindingStore.bindingKey(it)) }
        if (connectedHost == host) clearConnection()
        if (session.settings.serverHost == host) {
            val real = session.bindingStore.loadAll().firstOrNull { it.virtualId.isBlank() }
            session.settings.serverHost = real?.host
            session.settings.serverPort = real?.port
        }
        session.virtualRobots.remove(id)
        bindingRevision += 1
        showToast("已删除 ${VirtualTargets.displayName(profileToRemove.name)}")
    }

    fun clearVirtualRobots() {
        val removed = session.virtualRobots.all()
        if (removed.isEmpty()) return
        val hosts = removed.map { VirtualTargets.host(it.id) }.toSet()
        session.bindingStore.removeVirtualBindings()
        if (connectedHost?.let { it in hosts } == true) clearConnection()
        if (VirtualTargets.isVirtualHost(session.settings.serverHost)) {
            val real = session.bindingStore.loadAll().firstOrNull { it.virtualId.isBlank() }
            session.settings.serverHost = real?.host
            session.settings.serverPort = real?.port
        }
        session.virtualRobots.clear()
        bindingRevision += 1
        showToast("已清除全部虚拟机器人")
    }

    fun refreshVirtualPrompt(id: String) {
        val refreshed = session.virtualRobots.refreshPrompt(id) ?: run {
            showToast("虚拟机器人不存在", warning = true)
            return
        }
        showToast(
            if (refreshed.pairingMethod == "code") "已刷新虚拟配对码"
            else "已刷新虚拟灯色序列"
        )
    }

    if (lampState != null) {
        val lampWidth = 420
        val lampHeight = 500
        val lampPos = remember(awtWindow) {
            lampWindowPosition(awtWindow, lampWidth, lampHeight)
        }
        Window(
            onCloseRequest = { pairingPageController.returnToList() },
            title = "亮灯窗口 · ${profile.title}",
            state = rememberWindowState(
                size = DpSize(lampWidth.dp, lampHeight.dp),
                position = WindowPosition(lampPos.first.dp, lampPos.second.dp)
            ),
            resizable = false
        ) {
            GamepadControllerTheme {
                VirtualPairingLampContent(
                    baseState = lampState,
                    clock = { session.clock.nowMs() }
                )
            }
        }
    }

    CompositionLocalProvider(
        LocalDensity provides Density(viewportScale, LocalDensity.current.fontScale)
    ) {
        Box(modifier = Modifier.fillMaxSize().background(RpColors.Canvas)) {
            if (pairingPage.isFlowVisible) {
                PairingFlowPage(
                    page = pairingPage,
                    controller = pairingPageController,
                    metrics = metrics,
                    background = {
                        Box(modifier = Modifier.fillMaxSize().background(RpColors.Canvas))
                    },
                    modifier = Modifier.fillMaxSize()
                )
            } else when (pane) {
                DesktopPage.SETTINGS -> AboutDeveloperSettingsPage(
                    appVersion = session.appInfo.versionName,
                    terminal = profile.terminal,
                    metrics = metrics,
                    developerModeEnabled = enabled,
                    developerUiState = developerState,
                    onAboutVersionTap = {
                        val feedback = session.developerController.onAboutVersionTap()
                        feedback.toast?.let { showToast(it, feedback.warning) }
                    },
                    onAboutVersionLeft = { session.developerController.onAboutVersionLeft() },
                    onSetDeveloperMode = { newEnabled ->
                        session.developerController.setEnabled(newEnabled)
                        if (!newEnabled) {
                            if (connectedHost != null && VirtualTargets.isVirtualHost(connectedHost)) {
                                clearConnection()
                            }
                            if (VirtualTargets.isVirtualHost(session.settings.serverHost)) {
                                val real = session.bindingStore.loadAll()
                                    .firstOrNull { it.virtualId.isBlank() }
                                session.settings.serverHost = real?.host
                                session.settings.serverPort = real?.port
                            }
                            bindingRevision += 1
                        }
                    },
                    onSetShowVirtualDebug = { session.developerController.setShowVirtualDebug(it) },
                    onAddVirtualRobot = ::addVirtualRobot,
                    onRenameVirtualRobot = ::renameVirtualRobot,
                    onRemoveVirtualRobot = ::removeVirtualRobot,
                    onClearVirtualRobots = ::clearVirtualRobots,
                    onRefreshVirtualPrompt = ::refreshVirtualPrompt,
                    onStartVirtualPairing = { id ->
                        session.virtualRobots.get(id)?.let(::startVirtualPairing)
                    },
                    onReloadProbe = { key ->
                        if (profile.id == "handheld") {
                            appendReloadLog("event=reload key=$key")
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
                DesktopPage.DISCOVERY -> DeviceDiscoveryPage(
                    state = discoveryState,
                    metrics = metrics,
                    background = {
                        Box(modifier = Modifier.fillMaxSize().background(RpColors.Canvas))
                    },
                    onBack = { pane = DesktopPage.SETTINGS },
                    onRescan = ::requestScan,
                    onCardClick = { key -> applyDiscovery(DiscoveryEvent.CardClick(key)) },
                    onLinkSelect = { link -> applyDiscovery(DiscoveryEvent.SelectLink(link)) },
                    onConnect = { key ->
                        applyDiscovery(
                            DiscoveryEvent.ConnectClick(
                                ssid = key,
                                savedPassword = null,
                                robotConnected = false
                            )
                        )
                    },
                    onRetry = {
                        applyDiscovery(
                            DiscoveryEvent.RetryConnect(
                                savedPassword = null,
                                robotConnected = false
                            )
                        )
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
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
}
