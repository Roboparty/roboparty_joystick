// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.command

import com.gamepad.controller.data.auth.PairingSessionCoordinator
import com.gamepad.controller.data.service.RoutedControlChannel
import com.gamepad.controller.data.service.VirtualControlChannel
import com.gamepad.controller.data.settings.SettingsStore
import com.gamepad.controller.domain.service.ControlChannel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * 共享命令核心：解析、路由、15 组 handler 与命令表都在这里组装。
 *
 * Android 的 adb 广播入口与桌面 HTTP/CLI 都通过同一份 [CommandCore] 执行命令；
 * 平台差异只通过构造参数中的后端接口注入（配对/虚拟/网络/音量/熄屏/授权/负载测试）。
 * 命令在调用线程执行，Android 在广播/主线程、桌面在 UI 主调度线程调用 [dispatch]。
 */
class CommandCore(
    private val entry: String,
    private val endpoints: CommandEndpoints,
    private val appInfo: CommandAppInfo,
    private val settings: SettingsStore,
    private val channel: ControlChannel,
    private val bus: CommandBus,
    private val pairing: PairingCommandBackend,
    private val pairingCoordinator: PairingSessionCoordinator,
    private val developer: DeveloperCommandBackend,
    private val wifi: WifiCommandBackend,
    private val volume: VolumeCommandBackend,
    private val screen: ScreenCommandBackend,
    private val auth: AuthCommandBackend,
    private val ota: OtaCommandBackend,
    private val loadTest: LoadTestCommandBackend,
    private val appScope: CoroutineScope,
    private val notRunningHint: String,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val logger: CommandLogger = CommandLogger.NONE,
    private val stageBackend: StageCommandBackend? = null,
    private val inputDebugBackend: InputDebugCommandBackend? = null
) {

    private val pairingCommands = PairingCommandHandler(
        backend = pairing,
        coordinator = pairingCoordinator,
        scope = appScope,
        clock = clock,
        onSessionChanged = { notifySession() },
        log = { message -> logger.info("CommandExecutor", message) }
    )

    private val developerCommands = DeveloperCommandHandler(developer)
    private val virtualChannel: VirtualControlChannel? = when (val current = channel) {
        is RoutedControlChannel -> current.virtualChannel
        is VirtualControlChannel -> current
        else -> null
    }
    private val virtualSimCommands = VirtualSimCommandHandler(developer, virtualChannel)
    private val wifiCommands = WifiCommandHandler(wifi)

    private val discoveryCommands = DiscoveryCommandHandler(
        backend = object : DiscoveryCommandBackend {
            override fun state() = bus.session()?.discoverState()
            override fun scan(): CommandReply = requireSession().discoverScan()
            override fun select(ssid: String): CommandReply = requireSession().discoverSelect(ssid)
            override fun connect(
                ssid: String,
                password: String?,
                remember: Boolean?
            ): CommandReply = requireSession().discoverConnect(ssid, password, remember)
            override fun password(password: String, remember: Boolean?): CommandReply =
                requireSession().discoverPassword(password, remember)
            override fun cancelPassword(): CommandReply =
                requireSession().discoverCancelPassword()
        }
    )

    private val confirmCommands = ConfirmCommandHandler(
        backend = object : ConfirmCommandBackend {
            override fun snapshot(): ConfirmCommandSnapshot? = bus.session()?.confirmSnapshot()
            override fun startControl(): CommandReply = requireSession().confirmStart()
            override fun retryValidation(): CommandReply = requireSession().confirmRetry()
            override fun openCurrentDevice(): CommandReply = requireSession().confirmOpenCurrent()
            override fun endControlSession(): CommandReply = requireSession().confirmEnd()
            override fun checkConnectionGate(
                minProtocolVersion: Int?,
                additionalRequiredFeature: String?,
                speedFault: Boolean
            ): CommandReply = requireSession().confirmCheck(
                minProtocolVersion,
                additionalRequiredFeature,
                speedFault
            )
        }
    )

    private val hapticsCommands = HapticsCommandHandler(
        backend = object : HapticsCommandBackend {
            override fun snapshot(): Boolean? = bus.session()?.hapticsSnapshot()
            override fun setEnabled(enabled: Boolean) {
                val session = bus.session()
                    ?: throw CommandNotReady("App 未运行；haptics 状态与设置页共享，先启动 App")
                session.setHapticsEnabled(enabled)
            }
        }
    )

    private val batteryCommands = BatteryCommandHandler(
        backend = object : BatteryCommandBackend {
            override fun snapshot(): BatteryCommandSnapshot? = bus.session()?.batterySnapshot()

            override fun setInjected(percent: Float) {
                val session = bus.session()
                    ?: throw CommandNotReady("App 未运行；battery 状态与界面共享，先启动 App")
                session.setDebugBatterySoc(percent)
            }

            override fun clearInjected() {
                val session = bus.session()
                    ?: throw CommandNotReady("App 未运行；battery 状态与界面共享，先启动 App")
                session.clearDebugBatterySoc()
            }
        }
    )

    private val safetyCommands = SafetyCommandHandler(
        backend = object : SafetyCommandBackend {
            override fun snapshot(): SafetyCommandSnapshot? = bus.session()?.safetySnapshot()
            override fun resetAcknowledgements(): CommandReply = requireSession().safetyReset()
        }
    )

    private val stopCommands = StopCommandHandler(
        backend = object : StopCommandBackend {
            override fun snapshot(): StopCommandSnapshot? = bus.session()?.stopSnapshot()
            override fun requestStop(): CommandReply = requireSession().stopRequest()
            override fun resync(): CommandReply = requireSession().stopResync()
            override fun clearStop(): CommandReply = requireSession().stopClear()
            override fun endControl(): CommandReply = requireSession().stopEnd()
            override fun confirmHoist(): CommandReply = requireSession().stopEndConfirm()
            override fun abHold(holdMs: Long): CommandReply = requireSession().stopAbHold(holdMs)
        }
    )

    private val diagnosticCommands = DiagnosticCommandHandler(
        backend = object : DiagnosticCommandBackend {
            override fun snapshot(): DiagnosticCommandSnapshot? =
                bus.session()?.diagnosticSnapshot()
        }
    )

    private val otaCommands = OtaCommandHandler(ota)

    private val voiceCommands = VoiceCommandHandler(
        backend = object : VoiceCommandBackend {
            override fun snapshot(): VoiceSettingsSnapshot = VoiceSettingsSnapshot(
                disabled = settings.voiceDisabled,
                language = settings.voiceLanguage,
                timbre = settings.voiceTimbre,
                listenSeconds = settings.voiceListenSeconds
            )

            override fun setDisabled(disabled: Boolean) {
                settings.voiceDisabled = disabled
            }

            override fun setLanguage(language: String) {
                settings.voiceLanguage = language
            }

            override fun setTimbre(timbre: String) {
                settings.voiceTimbre = timbre
            }

            override fun setListenSeconds(seconds: Int) {
                settings.voiceListenSeconds = seconds
            }
        }
    )

    private val volumeCommands = VolumeCommandHandler(volume)
    private val screenCommands = ScreenCommandHandler(screen)
    private val authCommands = AuthCommandHandler(auth)

    private val navigationCommands = NavigationCommandHandler(
        backend = object : NavigationCommandBackend {
            override fun snapshot(): UiNavigationSnapshot? = bus.session()?.uiSnapshot()
            override fun navigate(
                route: com.gamepad.controller.domain.model.AppRoute,
                settingsTab: String?
            ): UiNavigationSnapshot? = bus.session()?.navigateUi(route, settingsTab)
        }
    )

    private val uiCommands = UiCommandHandler(
        backend = object : UiActionCommandBackend {
            override fun nodes(prefix: String?) =
                requireSession().uiNodes(prefix)
                    ?: throw CommandNotReady("当前界面会话未注册 UI 动作节点")

            override fun click(id: String) = requireSession().uiClick(id)

            override fun input(id: String, text: String) = requireSession().uiInput(id, text)
        }
    )

    private val stageCommands = stageBackend?.let { StageCommandHandler(it) }
    private val inputDebugCommands = inputDebugBackend?.let { InputDebugCommandHandler(it) }

    private val router = CommandRouter(entry, specs(), logger)

    fun dispatch(line: String): CommandReply = router.dispatch(Argv.split(line))

    fun dispatchAsync(line: String, onResult: (CommandReply) -> Unit) {
        appScope.launch(Dispatchers.IO) {
            onResult(dispatch(line))
        }
    }

    // ==================== 命令表 ====================

    private fun specs(): List<CommandSpec> =
        developerCommands.specs() + virtualSimCommands.specs() + pairingCommands.specs() + wifiCommands.specs() +
            discoveryCommands.specs() + confirmCommands.specs() + hapticsCommands.specs() +
            batteryCommands.specs() + safetyCommands.specs() + stopCommands.specs() +
            diagnosticCommands.specs() + otaCommands.specs() + voiceCommands.specs() +
            volumeCommands.specs() + screenCommands.specs() + authCommands.specs() +
            navigationCommands.specs() + uiCommands.specs() +
            (stageCommands?.specs() ?: emptyList()) +
            (inputDebugCommands?.specs() ?: emptyList()) + listOf(
            CommandSpec(listOf("app", "info"), "app info", "版本、进程、配对概况", acceptsArgs = false) { appInfo() },
            CommandSpec(listOf("status"), "status", "连接 / 租约 / 配对 / 熄屏", acceptsArgs = false) { status() },
            CommandSpec(listOf("about"), "about [refresh]", "机器人关于信息（about refresh 触发刷新）") { about(it) },
            CommandSpec(listOf("config", "dump"), "config dump", "当前生效地址及来源", acceptsArgs = false) { configDump() },
            CommandSpec(listOf("config", "set"), "config set <key> <value>", "写地址（server.host 等）") { configSet(it) },
            CommandSpec(listOf("config", "unset"), "config unset <key|all>", "删除地址覆盖") { configUnset(it) },
            CommandSpec(listOf("connect"), "connect [--host H] [--port P]", "连接机器人（需 App 在运行）") { connect(it) },
            CommandSpec(listOf("disconnect"), "disconnect", "断开机器人", acceptsArgs = false) { disconnect() },
            CommandSpec(listOf("control", "release"), "control release", "手动取消操控并释放控制权", acceptsArgs = false) { controlRelease() },
            CommandSpec(listOf("control", "request"), "control request", "手动请求/重试获取控制权", acceptsArgs = false) { controlRequest() },
            CommandSpec(listOf("takeover", "accept"), "takeover accept [requestId]", "确认下一台掌机的接管请求") { takeover(true, it) },
            CommandSpec(listOf("takeover", "reject"), "takeover reject [requestId]", "拒绝下一台掌机的接管请求") { takeover(false, it) },
            CommandSpec(listOf("inference", "start"), "inference start [--policy P]", "人工重启推理（等同界面按钮）") { inferenceStart(it) },
            CommandSpec(listOf("input"), "input key|stick|trigger|reset", "注入虚拟输入（需已连接）") { input(it) },
            CommandSpec(listOf("loadtest", "start"), "loadtest start [key=value ...]", "调起隐藏渲染负载测试页并开始采样") { loadTest.start(it) },
            CommandSpec(listOf("loadtest", "stop"), "loadtest stop", "停止并隐藏负载测试", acceptsArgs = false) { loadTest.stop() },
            CommandSpec(listOf("loadtest", "config"), "loadtest config key=value ...", "配置场景/画质/帧率/HUD/模拟负载/线程") { loadTest.configure(it) },
            CommandSpec(listOf("loadtest", "pause"), "loadtest pause", "暂停 3D 渲染（保留 2D 与模拟负载）", acceptsArgs = false) { loadTest.pause() },
            CommandSpec(listOf("loadtest", "resume"), "loadtest resume", "恢复 3D 渲染", acceptsArgs = false) { loadTest.resume() },
            CommandSpec(listOf("loadtest", "sample"), "loadtest sample", "输出当前 HUD/负载指标并触发原生窗口采样", acceptsArgs = false) { loadTest.sample() },
            CommandSpec(listOf("loadtest", "status"), "loadtest status", "当前负载测试配置与状态", acceptsArgs = false) { loadTest.status() },
            CommandSpec(listOf("help"), "help [path]", "命令列表或某组用法") { help(it) }
        )

    // ==================== 本机命令 ====================

    private fun appInfo(): CommandReply {
        val binding = pairing.activeBinding()
        return CommandReply.ok(
            "version=${appInfo.versionName} debug=${appInfo.debug} pid=${appInfo.pid} " +
                "package=${appInfo.packageName} paired=${binding?.serial ?: "no"}"
        )
    }

    private fun status(): CommandReply {
        val binding = pairing.activeBinding()
        val screenOffText = ScreenStatusFormatter.offLabel(screen.snapshot())
        val robotStatus = channel.status.value
        val inference = robotStatus?.inference
        val notice = channel.notices.value.firstOrNull()
        return CommandReply.ok(
            "host=${endpoints.serverHost} port=${endpoints.serverPort} " +
                "conn=${channel.connectionStatus.value.name} " +
                "token=${if (channel.isTokenValid.value) 1 else 0} " +
                "lease=${if (channel.hasLease) 1 else 0} " +
                "lease_state=${channel.leaseState.value.name} " +
                "takeover_request=${channel.takeoverRequest.value?.requestId ?: "none"} " +
                "takeover_status=${channel.takeoverOutcome.value?.status?.wire ?: "none"} " +
                "route=${robotStatus?.route?.name?.removePrefix("ROUTE_STATE_") ?: "unknown"} " +
                "inference=${inference?.state?.name?.removePrefix("STATE_") ?: "unknown"}" +
                (if (inference != null && inference.policy.isNotEmpty()) "/${inference.policy}" else "") +
                " notice=${notice?.code ?: "none"} notices=${channel.notices.value.size} " +
                "paired=${binding?.serial ?: "no"} " +
                "screen_off=$screenOffText " +
                "version=${appInfo.versionName}"
        )
    }

    private fun about(rest: List<String>): CommandReply {
        val session = bus.session() ?: throw CommandNotReady("App 未运行；先打开界面")
        if (rest.isEmpty()) return session.aboutSummary()
        if (rest.size == 1 && rest[0] == "refresh") {
            session.refreshAbout()
            return CommandReply.ok("refreshing; poll: about")
        }
        throw CommandBadArgs("用法: about [refresh]")
    }

    private fun configDump(): CommandReply {
        val body = buildString {
            append("server.host=").append(endpoints.serverHost)
                .append(" source=").append(sourceOf(settings.serverHost))
            append('\n').append("server.port=").append(endpoints.serverPort)
                .append(" source=").append(sourceOf(settings.serverPort))
            append('\n').append("ota.host=").append(endpoints.otaHost)
                .append(" source=").append(sourceOf(settings.otaHost))
            append('\n').append("ota.port=").append(endpoints.otaPort)
                .append(" source=").append(sourceOf(settings.otaPort))
            append('\n').append("screen.off_ms=").append(screen.snapshot().timeoutMs)
        }
        return CommandReply.ok(body)
    }

    private fun <T> sourceOf(override: T?): String = if (override == null) "asset" else "stored"

    private fun configSet(rest: List<String>): CommandReply {
        if (rest.size != 2) throw CommandBadArgs("用法: config set <key> <value>")
        val (key, value) = rest
        if (value.startsWith("--")) throw CommandBadArgs("值不能以 -- 开头: $value")
        when (key) {
            "server.host" -> endpoints.setServerHost(requireHost(value))
            "server.port" -> endpoints.setServerPort(parsePort(value))
            "ota.host" -> endpoints.setOtaHost(requireHost(value))
            "ota.port" -> endpoints.setOtaPort(parsePort(value))
            else -> throw CommandBadArgs("未知 key: $key（server.host|server.port|ota.host|ota.port）")
        }
        notifySession()
        return CommandReply.ok("$key=$value stored；下次 connect 生效（配对/OTA 立即读新值）")
    }

    private fun configUnset(rest: List<String>): CommandReply {
        val key = rest.singleOrNull() ?: throw CommandBadArgs("用法: config unset <key|all>")
        when (key) {
            "server.host" -> endpoints.setServerHost(null)
            "server.port" -> endpoints.setServerPort(null)
            "ota.host" -> endpoints.setOtaHost(null)
            "ota.port" -> endpoints.setOtaPort(null)
            "all" -> endpoints.clearAll()
            else -> throw CommandBadArgs("未知 key: $key（server.host|server.port|ota.host|ota.port|all）")
        }
        notifySession()
        return CommandReply.ok("$key unset")
    }

    private fun requireHost(raw: String): String {
        val host = raw.trim()
        if (host.isEmpty()) throw CommandBadArgs("host 不能为空")
        return host
    }

    private fun parsePort(raw: String): Int {
        val port = raw.toIntOrNull() ?: throw CommandBadArgs("端口需要整数: $raw")
        if (port !in 1..65535) throw CommandBadArgs("端口范围是 1..65535: $port")
        return port
    }

    private fun help(rest: List<String>): CommandReply = router.help(rest)

    /** 界面在跑时把它的 UiState 拉到持久化值，免得设置面板继续显示旧地址。 */
    fun notifySession() {
        bus.session()?.refreshConfig()
    }

    // ==================== 需要界面进程的命令 ====================

    private fun connect(rest: List<String>): CommandReply {
        val args = CmdArgs.parse(rest, setOf("host", "port"))
        if (args.positional.isNotEmpty()) {
            throw CommandBadArgs("多余参数: ${args.positional.joinToString(" ")}")
        }
        val host = args.flag("host")?.let { requireHost(it) }
        val port = args.flag("port")?.let { parsePort(it) }
        return requireSession().connect(host, port)
    }

    private fun disconnect(): CommandReply = requireSession().disconnect()

    private fun controlRelease(): CommandReply {
        channel.releaseControl()
        return CommandReply.ok("control release requested; poll: status")
    }

    private fun controlRequest(): CommandReply {
        channel.requestControl()
        return CommandReply.ok("control request sent; poll: status")
    }

    private fun takeover(accept: Boolean, rest: List<String>): CommandReply {
        val requestId = rest.singleOrNull()?.trim()?.takeIf { it.isNotEmpty() }
            ?: channel.takeoverRequest.value?.requestId
            ?: throw CommandNotReady("当前没有待确认的接管请求")
        if (!channel.respondTakeover(requestId, accept)) {
            throw CommandNotReady("接管请求无效或已过期: $requestId")
        }
        val action = if (accept) "accepted" else "rejected"
        return CommandReply.ok("takeover $action request_id=$requestId")
    }

    private fun inferenceStart(rest: List<String>): CommandReply {
        val args = CmdArgs.parse(rest, setOf("policy"))
        if (args.positional.isNotEmpty()) {
            throw CommandBadArgs("多余参数: ${args.positional.joinToString(" ")}")
        }
        return requireSession().inferenceStart(args.flag("policy") ?: "")
    }

    private fun input(rest: List<String>): CommandReply {
        val parsed = InjectedInputParser.parse(rest)
        return requireSession().inject(parsed)
    }

    private fun requireSession(): LiveSession = bus.session()
        ?: throw CommandNotReady(notRunningHint)
}
