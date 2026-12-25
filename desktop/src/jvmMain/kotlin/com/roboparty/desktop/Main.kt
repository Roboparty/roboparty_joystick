// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.roboparty.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.zIndex
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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
import com.gamepad.controller.command.CommandReply
import com.gamepad.controller.data.auth.KeyValueRobotBindingStorage
import com.gamepad.controller.data.auth.PairingClient
import com.gamepad.controller.data.auth.PairingSessionCoordinator
import com.gamepad.controller.data.auth.PairingUseCase
import com.gamepad.controller.data.auth.RobotBindingStore
import com.gamepad.controller.data.auth.UseCasePairingBackend
import com.gamepad.controller.data.settings.DeveloperModeStore
import com.gamepad.controller.data.settings.HapticsSettingStore
import com.gamepad.controller.data.settings.SafetyAcknowledgementStore
import com.gamepad.controller.data.settings.SettingsStore
import com.gamepad.controller.data.virtual.VirtualRobotDebugState
import com.gamepad.controller.data.virtual.VirtualRobotManager
import com.gamepad.controller.data.service.VirtualControlChannel
import com.gamepad.controller.data.virtual.VirtualRobotProfile
import com.gamepad.controller.data.virtual.VirtualTargets
import com.gamepad.controller.domain.model.DeviceDiscoveryReducer
import com.gamepad.controller.domain.model.AppRoute
import com.gamepad.controller.domain.model.DeveloperModeController
import com.gamepad.controller.domain.model.DiscoveryEffect
import com.gamepad.controller.domain.model.DiscoveryEvent
import com.gamepad.controller.domain.model.DiscoveryScanPhase
import com.gamepad.controller.domain.model.DiscoveryUiState
import com.gamepad.controller.domain.model.PairingTarget
import com.gamepad.controller.domain.model.RawInputOrigin
import com.gamepad.controller.domain.model.TerminalType
import com.gamepad.controller.domain.model.VirtualPairingLampPolicy
import com.gamepad.controller.domain.model.VirtualRobotPresentation
import com.gamepad.controller.platform.AppLogger
import com.gamepad.controller.presentation.pairing.PairingPageController
import com.gamepad.controller.presentation.theme.GamepadControllerTheme
import com.gamepad.controller.presentation.theme.RpColors
import com.gamepad.controller.presentation.theme.RpLayout
import com.gamepad.controller.presentation.components.AppShell
import com.gamepad.controller.presentation.components.AppShellState
import com.gamepad.controller.presentation.components.ControlWorkspaceRoute
import com.gamepad.controller.presentation.components.DeviceDiscoveryPage
import com.gamepad.controller.presentation.components.LocalMyDevicesNavController
import com.gamepad.controller.presentation.components.MyDevicesNavController
import com.gamepad.controller.presentation.components.NoticeBanner
import com.gamepad.controller.presentation.components.PairingFlowPage
import com.gamepad.controller.presentation.components.settings.navigation.NavDirection
import com.gamepad.controller.presentation.components.settings.navigation.NavGestureEvent
import com.gamepad.controller.presentation.components.settings.navigation.SettingsNavGesture
import com.gamepad.controller.presentation.components.TakeoverOutcomeBanner
import com.gamepad.controller.presentation.components.TakeoverRequestBanner
import com.gamepad.controller.presentation.components.VirtualPairingLampContent
import com.gamepad.controller.presentation.platform.LocalAppClock
import com.gamepad.controller.presentation.platform.LocalRobotFrontPainter
import com.gamepad.controller.presentation.theme.RpLayoutMetrics
import com.gamepad.controller.presentation.ui.LocalTextInputFocus
import com.gamepad.controller.presentation.ui.LocalUiActionRegistry
import com.gamepad.controller.presentation.ui.TextInputFocusTracker
import com.gamepad.controller.presentation.ui.UiActionRegistry
import com.gamepad.controller.presentation.stage.ControlRobotStage
import com.gamepad.controller.presentation.stage.DesktopNativePaths
import com.gamepad.controller.presentation.stage.DesktopStageTracker
import com.gamepad.controller.presentation.stage.HomeRobotStage
import com.gamepad.controller.presentation.stage.LocalDesktopStageTracker
import com.gamepad.controller.presentation.stage.StageDrive
import com.gamepad.controller.presentation.stage.toStageSceneState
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
    val virtualChannel = VirtualControlChannel(virtualRobots)
    val bindingStore = RobotBindingStore(
        KeyValueRobotBindingStorage(storage.open(RobotBindingStore.PREFS_NAME))
    )
    val pairingCoordinator = PairingSessionCoordinator { clock.nowMs() }
    val pairingKeyAccess = DesktopPairingKeyAccess(storage.open("app_pairing"))
    val pairingUseCase = PairingUseCase(
        keys = pairingKeyAccess,
        bindingStore = bindingStore,
        endpoints = DesktopPairingEndpointAccess(settings),
        client = PairingClient(5000, DesktopVirtualOnlyPairingTransport()),
        deviceName = profile.title,
        identityProbe = { _, _, _ -> false },
        virtualRobots = virtualRobots
    )
    val safetyAcknowledgements = SafetyAcknowledgementStore(
        FileSafetyAcknowledgementStorage(storage.open("safety_acknowledgements"))
    )
    val hapticsSettingStore = HapticsSettingStore(
        FileHapticsSettingStorage(storage.open("haptics_settings"))
    )
    val trustStore = DesktopVirtualTrustStorage(storage.open("virtual_trust"))
    /** 本窗口独立的 UI 语义动作注册表（不绘制、不占布局）。 */
    val uiActionRegistry = UiActionRegistry()
    /** 本窗口独立的 3D 舞台追踪器（切页释放/恢复与只读诊断）。 */
    val stageTracker = DesktopStageTracker()

    fun isVirtualPaired(profile: VirtualRobotProfile): Boolean {
        val host = VirtualTargets.host(profile.id)
        return bindingStore.loadAll().any { it.virtualId == profile.id || it.host == host }
    }
}

enum class DesktopPage { HOME, SETTINGS, DISCOVERY }

/**
 * 桌面调试/自动化启动参数：仅用于指定初始页，不在 App 内增加任何切页按钮；
 * 正式桌面控制口（命令行/HTTP 切页）由后续票实现，所有页面入口仍来自共享 UI 真实点击。
 */
fun resolveInitialPage(
    profileId: String,
    args: Array<String>,
    env: Map<String, String> = System.getenv()
): DesktopPage {
    fun parse(raw: String?): DesktopPage? = when (raw?.trim()?.lowercase()) {
        "home" -> DesktopPage.HOME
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
    return parse(env["ROBOPARTY_DESKTOP_PAGE"]) ?: DesktopPage.HOME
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
    val controlRegistry = DesktopCommandRegistry()
    val controlConfig = runCatching { resolveControlConfig(args) }.getOrElse { error ->
        System.err.println("桌面控制口配置无效: ${error.message}（已关闭控制口）")
        DesktopControlConfig(port = null, portFile = null)
    }
    val controlServer: DesktopControlServer? = controlConfig.port?.let { requested ->
        val started = runCatching { DesktopControlServer(controlRegistry, requested).also { it.start() } }
            .getOrElse { error ->
                if (requested != 0) {
                    System.err.println(
                        "桌面控制口端口 $requested 绑定失败: ${error.message}；改用临时端口"
                    )
                    runCatching {
                        DesktopControlServer(controlRegistry, 0).also { it.start() }
                    }.getOrNull()
                } else {
                    System.err.println("桌面控制口启动失败: ${error.message}")
                    null
                }
            }
        if (started != null) {
            writePortFile(controlConfig.portFile!!, started.port)
            Runtime.getRuntime().addShutdownHook(
                Thread {
                    runCatching { removePortFileIfOwned(controlConfig.portFile, started.port) }
                    runCatching { started.stop() }
                }
            )
            println("DESKTOP_CONTROL_READY port=${started.port} bind=127.0.0.1 windows=${windowProfiles.joinToString(",") { it.id }}")
        }
        started
    }
    val gamepadLogger = sessions.first().logger
    val gamepadHub = DesktopGamepadHub(
        source = runCatching { JamepadDesktopGamepadSource(gamepadLogger) }.getOrElse { error ->
            gamepadLogger.warn(
                "DesktopGamepad",
                "Jamepad source init failed; gamepad disabled, keyboard still works: " +
                    "${error.javaClass.simpleName}: ${error.message}"
            )
            EmptyDesktopGamepadSource()
        },
        logger = gamepadLogger
    )
    gamepadHub.start()
    Runtime.getRuntime().addShutdownHook(Thread { runCatching { gamepadHub.close() } })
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
            key(session.profile.id) {
            val profile = session.profile
            val textInputFocus = remember(session) { TextInputFocusTracker() }
            val inputService = remember(session) {
                DesktopWindowInput(
                    windowId = profile.id,
                    builtInGamepad = profile.terminal == TerminalType.HANDHELD,
                    hub = gamepadHub,
                    logger = session.logger,
                    clock = session.clock,
                    textInputFocus = textInputFocus
                )
            }
            val haptics = remember(session, inputService) {
                DesktopHapticsController(
                    logger = session.logger,
                    terminal = profile.terminal,
                    vibrator = DesktopHapticsVibrator(gamepadHub, session.logger)
                )
            }
            DisposableEffect(inputService) {
                inputService.startListening()
                onDispose { inputService.stopListening() }
            }
            DisposableEffect(haptics) {
                onDispose { haptics.close() }
            }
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
                resizable = false,
                onPreviewKeyEvent = { event ->
                    when (event.type) {
                        KeyEventType.KeyDown -> inputService.handleKeyEvent(event.key, true).consumed
                        KeyEventType.KeyUp -> inputService.handleKeyEvent(event.key, false).consumed
                        else -> false
                    }
                }
            ) {
                GamepadControllerTheme {
                    DesktopWindow(
                        session = session,
                        awtWindow = window,
                        initialPage = initialPages[profile.id] ?: DesktopPage.HOME,
                        initialPosition = positions[profile.id] ?: (40 to 40),
                        commandRegistry = controlRegistry,
                        inputService = inputService,
                        hapticsController = haptics,
                        textInputFocus = textInputFocus
                    )
                }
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
private fun DesktopDiscoveryContent(
    controller: DesktopSessionController,
    metrics: RpLayoutMetrics,
    assetDir: String
) {
    val navController = remember { MyDevicesNavController() }
    val navGesture = remember { SettingsNavGesture() }
    val clock = controller.session.clock
    val pairingVisible = controller.pairingPage.isFlowVisible
    val screen = controller.discoveryState.screen
    val currentPairingVisible by rememberUpdatedState(pairingVisible)
    val currentHasGamepad by rememberUpdatedState(metrics.hasGamepad)

    fun handleNav(events: List<NavGestureEvent>) {
        events.forEach { event ->
            when (event) {
                is NavGestureEvent.Direction -> {
                    if (!currentPairingVisible) {
                        if (event.direction == NavDirection.LEFT &&
                            !navController.move(event.direction)
                        ) {
                            controller.onDiscoveryBack()
                        } else {
                            navController.move(event.direction)
                        }
                    }
                }
                NavGestureEvent.Confirm -> {
                    if (!currentPairingVisible) navController.confirmFocused()
                }
                NavGestureEvent.Back -> controller.onDiscoveryBack()
                NavGestureEvent.PreviousTab, NavGestureEvent.NextTab -> Unit
                NavGestureEvent.Estop -> controller.onEstop()
            }
        }
    }

    LaunchedEffect(controller) {
        controller.settingsInputEvents.collect { input ->
            if (input.isCancelEvent) {
                navGesture.reset()
                return@collect
            }
            if (!currentHasGamepad && input.origin != RawInputOrigin.KEYBOARD) return@collect
            val now = clock.uptimeMs()
            val button = input.button
            val events = when {
                input.isButtonEvent && button != null ->
                    navGesture.onButton(button, input.isActionDown, now)
                input.isAxisEvent -> navGesture.onAxes(input.axes, now)
                else -> emptyList()
            }
            handleNav(events)
        }
    }
    LaunchedEffect(controller) {
        while (true) {
            delay(25L)
            handleNav(navGesture.tick(clock.uptimeMs()))
        }
    }
    LaunchedEffect(screen, pairingVisible) {
        navController.clearFocus()
        navGesture.reset()
    }

    val background: @Composable () -> Unit = {
        HomeRobotStage(
            assetDir = assetDir,
            detailMode = false,
            metrics = metrics,
            modifier = Modifier.fillMaxSize()
        )
    }
    CompositionLocalProvider(LocalMyDevicesNavController provides navController) {
        if (controller.pairingPage.isFlowVisible) {
            PairingFlowPage(
                page = controller.pairingPage,
                controller = controller.pairingPageController,
                metrics = metrics,
                background = background,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            DeviceDiscoveryPage(
                state = controller.discoveryState,
                metrics = metrics,
                background = background,
                onBack = controller::onDiscoveryBack,
                onRescan = controller::requestScan,
                onCardClick = { key -> controller.applyDiscovery(DiscoveryEvent.CardClick(key)) },
                onLinkSelect = { link -> controller.applyDiscovery(DiscoveryEvent.SelectLink(link)) },
                onConnect = { key ->
                    controller.applyDiscovery(
                        DiscoveryEvent.ConnectClick(
                            ssid = key,
                            savedPassword = null,
                            robotConnected = false
                        )
                    )
                },
                onRetry = {
                    controller.applyDiscovery(
                        DiscoveryEvent.RetryConnect(
                            savedPassword = null,
                            robotConnected = false
                        )
                    )
                },
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@Composable
private fun DesktopWindow(
    session: DesktopWindowSession,
    awtWindow: java.awt.Window,
    initialPage: DesktopPage,
    initialPosition: Pair<Int, Int>,
    commandRegistry: DesktopCommandRegistry,
    inputService: DesktopWindowInput,
    hapticsController: DesktopHapticsController,
    textInputFocus: TextInputFocusTracker
) {
    val profile = session.profile
    val hasGamepad by inputService.hasGamepad.collectAsState()
    val metrics = remember(profile, hasGamepad) {
        RpLayout.resolve(
            widthDp = profile.configWidthDp.toFloat(),
            heightDp = profile.configHeightDp.toFloat(),
            terminal = profile.terminal,
            hasGamepad = hasGamepad
        )
    }
    val viewportScale = rememberViewportScale(awtWindow, profile, initialPosition, session.logger)
    val assetDir = remember {
        val resolved = DesktopNativePaths.resolveAssetsDir()
        if (resolved == null) {
            session.logger.warn("DesktopStage", "找不到 3D 资源目录 app/src/main/assets；3D 舞台将回退占位")
        }
        resolved ?: ""
    }
    val scope = rememberCoroutineScope()
    val controller = remember(session, inputService, hapticsController) {
        DesktopSessionController(
            session = session,
            profile = profile,
            scope = scope,
            desktopInput = inputService,
            hapticsController = hapticsController
        )
    }
    DisposableEffect(controller, inputService) {
        inputService.setInputCallback { input -> controller.onRawInput(input) }
        onDispose { inputService.setInputCallback(null) }
    }
    DisposableEffect(controller) {
        val core = createDesktopCommandCore(
            session = session,
            controller = controller,
            scope = scope,
            entry = "ctl [--window ${profile.id}] <command>  |  POST /command?window=${profile.id}"
        )
        val endpoint = DesktopCommandEndpoint(
            windowId = profile.id,
            core = core,
            runOnUi = { block -> runOnSwingEdt(block) }
        )
        commandRegistry.register(endpoint)
        val focusListener = object : java.awt.event.WindowAdapter() {
            override fun windowGainedFocus(e: java.awt.event.WindowEvent?) {
                commandRegistry.setActive(profile.id)
                inputService.setWindowFocused(true)
            }

            override fun windowLostFocus(e: java.awt.event.WindowEvent?) {
                inputService.setWindowFocused(false)
            }
        }
        awtWindow.addWindowFocusListener(focusListener)
        if (awtWindow.isFocused) {
            commandRegistry.setActive(profile.id)
            inputService.setWindowFocused(true)
        } else {
            javax.swing.SwingUtilities.invokeLater {
                if (awtWindow.isDisplayable && awtWindow.isFocused) {
                    commandRegistry.setActive(profile.id)
                    inputService.setWindowFocused(true)
                }
            }
        }
        onDispose {
            awtWindow.removeWindowFocusListener(focusListener)
            commandRegistry.unregister(profile.id)
            inputService.setWindowFocused(false)
        }
    }
    LaunchedEffect(initialPage) {
        controller.applyInitialPage(initialPage)
    }
    LaunchedEffect(controller.bindingRevision, controller.developerEnabled, controller.profiles) {
        controller.syncCandidates()
    }
    LaunchedEffect(
        controller.sessionState.route,
        controller.pairingPage.isFlowVisible,
        controller.discoveryState.scanPhase
    ) {
        controller.ensureDiscoveryScan()
    }
    LaunchedEffect(Unit) {
        if (profile.id == "handheld") {
            appendReloadLog("event=start profile=${profile.id}")
        }
    }

    val lampProfile = controller.pairingPage.target?.host
        ?.let(VirtualTargets::idFromHost)
        ?.let { id -> controller.profiles.firstOrNull { it.id == id } }
    val lampState = VirtualPairingLampPolicy.build(
        page = controller.pairingPage,
        profile = lampProfile,
        nowMs = session.clock.nowMs()
    )

    if (lampState != null) {
        val lampWidth = 420
        val lampHeight = 500
        val lampPos = remember(awtWindow) {
            lampWindowPosition(awtWindow, lampWidth, lampHeight)
        }
        Window(
            onCloseRequest = { controller.pairingPageController.returnToList() },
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
        LocalDensity provides Density(viewportScale, LocalDensity.current.fontScale),
        LocalAppClock provides session.clock,
        LocalRobotFrontPainter provides null,
        LocalUiActionRegistry provides session.uiActionRegistry,
        LocalTextInputFocus provides textInputFocus,
        LocalDesktopStageTracker provides session.stageTracker
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
        AppShell(
            terminal = profile.terminal,
            metrics = metrics,
            state = AppShellState(
                session = controller.sessionState,
                home = controller.homeUi,
                globalStatus = controller.globalStatus,
                deviceSummary = controller.deviceSummary,
                deviceDetailModel = controller.deviceDetailModel,
                myDevicesState = controller.myDevicesState,
                myDevicesPrimary = controller.myDevicesPrimary,
                myDevicesTrust = controller.myDevicesTrust,
                myDevicesDialog = controller.myDevicesDialog,
                safetyNotice = controller.safetyNotice,
                confirmState = controller.confirmState,
                bodyStatus = controller.bodyStatus,
                appVersion = session.appInfo.versionName,
                showRobotInfoEntry = controller.showRobotInfoEntry,
                speedAvailability = controller.speedAvailability,
                hapticsEnabled = controller.hapticsOn,
                developerUiState = controller.developerUiState,
                controlIntroToken = controller.controlIntroToken,
                controlSafetyMaskVisible = false,
                pairingFlowVisible = controller.pairingPage.isFlowVisible,
                toastMessage = controller.toastMessage,
                toastWarning = controller.toastWarning,
                navWidthDp = profile.configWidthDp * metrics.navWidthFraction,
                controlHandlesSafety = true
            ),
            actions = controller,
            stageContent = { detailMode, stageMetrics, centerRequest, rightStickX, rightStickY, onViewChanged, modifier ->
                HomeRobotStage(
                    assetDir = assetDir,
                    detailMode = detailMode,
                    metrics = stageMetrics,
                    centerRequest = centerRequest,
                    onViewChanged = onViewChanged,
                    rightStickX = rightStickX,
                    rightStickY = rightStickY,
                    modifier = modifier
                )
            },
            discoveryContent = {
                DesktopDiscoveryContent(controller = controller, metrics = metrics, assetDir = assetDir)
            },
            controlContent = {
                ControlWorkspaceRoute(
                    controller = controller.controlController,
                    home = controller.homeUi,
                    metrics = metrics,
                    safetyNotice = controller.safetyNotice,
                    onSafetyToggle = controller::onSafetyToggle,
                    onSafetyConfirm = controller::onSafetyConfirm,
                    onSafetyCancel = controller::onSafetyCancel,
                    inSession = controller.confirmState.inSession,
                    validationError = controller.confirmState.failure != null ||
                        controller.confirmState.mode == com.gamepad.controller.domain.model.ConfirmPageMode.VALIDATION_ERROR,
                    batteryPercent = controller.batterySocPercent,
                    stageContent = { wsUi, driveX, driveY, driveYaw, stageModifier ->
                        ControlRobotStage(
                            assetDir = assetDir,
                            sceneState = remember(wsUi) { wsUi.toStageSceneState() },
                            metrics = metrics,
                            modifier = stageModifier,
                            drive = { StageDrive(x = driveX, y = driveY, yaw = driveYaw) }
                        )
                    },
                    modifier = Modifier.fillMaxSize()
                )
            },
            pairingContent = {
                PairingFlowPage(
                    page = controller.pairingPage,
                    controller = controller.pairingPageController,
                    metrics = metrics,
                    background = {
                        HomeRobotStage(
                            assetDir = assetDir,
                            detailMode = false,
                            metrics = metrics,
                            modifier = Modifier.fillMaxSize()
                        )
                    },
                    modifier = Modifier.fillMaxSize()
                )
            },
            overlayContent = {
                val takeoverRequest = controller.controlState.takeoverRequest
                val takeoverOutcome = controller.controlState.takeoverOutcome
                val activeNotice = controller.controlState.activeNotice
                if (takeoverRequest != null || takeoverOutcome != null || activeNotice != null) {
                    val onControl = controller.sessionState.route == AppRoute.CONTROL
                    val controlOpHeightDp = (profile.configHeightDp *
                        if (profile.terminal == TerminalType.HANDHELD) 0.17f else 0.13f)
                        .coerceIn(66f, 112f)
                    Column(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        horizontalAlignment = if (onControl) Alignment.Start else Alignment.CenterHorizontally,
                        modifier = Modifier
                            .align(if (onControl) Alignment.TopStart else Alignment.TopCenter)
                            .padding(
                                start = if (onControl) (metrics.contentPaddingDp * 1.4f).dp else 0.dp,
                                top = if (onControl) (controlOpHeightDp + 8f).dp else 10.dp
                            )
                            .widthIn(max = if (onControl) 300.dp else 520.dp)
                            .zIndex(6f)
                    ) {
                        when {
                            takeoverRequest != null -> TakeoverRequestBanner(
                                request = takeoverRequest,
                                onReject = {
                                    controller.controlController.respondTakeover(
                                        takeoverRequest.requestId,
                                        accept = false
                                    )
                                },
                                onAccept = {
                                    controller.controlController.respondTakeover(
                                        takeoverRequest.requestId,
                                        accept = true
                                    )
                                }
                            )
                            takeoverOutcome != null -> TakeoverOutcomeBanner(
                                outcome = takeoverOutcome,
                                onRetry = { controller.requestControl() }
                            )
                            activeNotice != null -> NoticeBanner(
                                notice = activeNotice,
                                onDismiss = { id -> controller.controlController.dismissNotice(id) }
                            )
                        }
                    }
                }
            },
            modifier = Modifier.fillMaxSize()
        )
        }
    }
}

/** 命令在桌面 UI/主调度线程（Swing EDT）执行，保证与界面共享状态无并发访问。 */
private fun runOnSwingEdt(block: () -> CommandReply): CommandReply {
    if (javax.swing.SwingUtilities.isEventDispatchThread()) return block()
    var reply: CommandReply? = null
    var failure: Throwable? = null
    javax.swing.SwingUtilities.invokeAndWait {
        try {
            reply = block()
        } catch (t: Throwable) {
            failure = t
        }
    }
    failure?.let { throw it }
    return reply ?: CommandReply.failed("desktop ui dispatch failed")
}
