// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.command

import android.content.Context
import android.media.AudioManager
import android.os.Process
import android.util.Log
import com.gamepad.controller.BuildConfig
import com.gamepad.controller.data.auth.AppKeyStore
import com.gamepad.controller.data.auth.PairedApp
import com.gamepad.controller.data.auth.PairTiming
import com.gamepad.controller.data.auth.PairingSessionCoordinator
import com.gamepad.controller.data.auth.PairingUseCase
import com.gamepad.controller.data.auth.RobotBindingStore
import com.gamepad.controller.data.network.WifiConnectOutcome
import com.gamepad.controller.data.network.WifiConnectRequest
import com.gamepad.controller.data.network.WifiConnector
import com.gamepad.controller.data.network.WifiDisconnectOutcome
import com.gamepad.controller.data.network.WifiScanOutcome
import com.gamepad.controller.data.network.WifiStatusSnapshot
import com.gamepad.controller.data.settings.DeveloperModeStore
import com.gamepad.controller.data.settings.EndpointStore
import com.gamepad.controller.data.settings.SettingsStore
import com.gamepad.controller.data.settings.SystemScreenTimeout
import com.gamepad.controller.data.virtual.VirtualRobotManager
import com.gamepad.controller.data.virtual.VirtualRobotProfile
import com.gamepad.controller.data.virtual.VirtualTargets
import com.gamepad.controller.data.virtual.VirtualRobotDebugState
import com.gamepad.controller.domain.model.DiscoveryUiState
import com.gamepad.controller.domain.model.OtaState
import com.gamepad.controller.domain.service.ControlChannel
import com.gamepad.controller.presentation.MainActivity
import com.gamepad.controller.presentation.loadtest.LoadTestController
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 广播命令的执行点。
 *
 * 不需要界面的命令在这里直接做完（配对、配置、状态、熄屏）；连接与输入注入
 * 交给正在运行的界面进程（[CommandBus]），没运行就明确回 NOT_READY。
 */
@Singleton
class CommandExecutor @Inject constructor(
    @ApplicationContext private val context: Context,
    private val endpoints: EndpointStore,
    private val settings: SettingsStore,
    private val systemScreenTimeout: SystemScreenTimeout,
    private val channel: ControlChannel,
    private val bus: CommandBus,
    private val pairing: PairingUseCase,
    private val pairingCoordinator: PairingSessionCoordinator,
    private val wifiConnector: WifiConnector,
    private val loadTest: LoadTestController,
    private val appScope: CoroutineScope,
    private val virtualRobots: VirtualRobotManager,
    private val developerModeStore: DeveloperModeStore
) {

    private val bindingStore = RobotBindingStore(context)
    private val appKeyStore = AppKeyStore(context)

    private val entry =
        "am broadcast -n ${context.packageName}/${CommandReceiver::class.java.name} -e cmd \"<command>\""

    private val pairingCommands = PairingCommandHandler(
        backend = object : PairingCommandBackend {
            override fun appKeyId(): String = appKeyStore.appKeyId()
            override fun bindings(): List<RobotBindingStore.Binding> = pairing.bindings()
            override fun activeBinding(): RobotBindingStore.Binding? = pairing.activeBinding()
            override fun findBinding(ref: String): RobotBindingStore.Binding? = pairing.findBinding(ref)
            override fun selectBinding(ref: String): RobotBindingStore.Binding? = pairing.selectBinding(ref)
            override fun removeBinding(ref: String): Boolean = pairing.removeBinding(ref)

            override suspend fun startCodePairing(): PairingUseCase.Session =
                pairing.startCodePairing()

            override suspend fun submitCode(
                sessionId: String,
                code: String
            ): PairingUseCase.Outcome = pairing.submitCode(sessionId, code)

            override suspend fun startColorPairing(): PairingUseCase.Session =
                pairing.startColorPairing()

            override suspend fun submitColors(
                sessionId: String,
                colors: List<String>
            ): PairingUseCase.Outcome = pairing.submitColors(sessionId, colors)

            override suspend fun replayColor(sessionId: String): PairTiming =
                pairing.replayColor(sessionId)

            override suspend fun cancelPairing(sessionId: String) =
                pairing.cancelPairing(sessionId)

            override suspend fun listPairedDevices(
                target: RobotBindingStore.Binding?
            ): List<PairedApp> = pairing.listPairedDevices(target)

            override suspend fun revokePairedDevice(
                appKeyId: String,
                target: RobotBindingStore.Binding?
            ): PairedApp? = pairing.revokePairedDevice(appKeyId, target)
        },
        coordinator = pairingCoordinator,
        scope = appScope,
        clock = { System.currentTimeMillis() },
        onSessionChanged = { notifySession() },
        log = { message -> Log.i(TAG, message) }
    )

    private val wifiCommands = WifiCommandHandler(
        backend = object : WifiCommandBackend {
            override fun connect(request: WifiConnectRequest): WifiConnectOutcome =
                wifiConnector.connect(request)

            override fun scan(timeoutSeconds: Int): WifiScanOutcome =
                wifiConnector.scan(timeoutSeconds)

            override fun status(): WifiStatusSnapshot = wifiConnector.status()

            override fun disconnect(): WifiDisconnectOutcome = wifiConnector.disconnect()
        }
    )

    private val developerCommands = DeveloperCommandHandler(
        backend = object : DeveloperCommandBackend {
            private fun toRow(profile: VirtualRobotProfile): VirtualRobotRow {
                val host = VirtualTargets.host(profile.id)
                val paired = bindingStore.loadAll().any {
                    it.virtualId == profile.id || it.host == host
                }
                return VirtualRobotRow(
                    id = profile.id,
                    name = profile.name,
                    model = profile.model,
                    paired = paired,
                    method = profile.pairingMethod,
                    code = profile.pairingCode,
                    colors = profile.pairingColors
                )
            }

            private fun switchOffVirtualEndpoints(forgottenHost: String? = null) {
                if (!VirtualTargets.isVirtualHost(endpoints.serverHost)) return
                if (forgottenHost != null && endpoints.serverHost != forgottenHost) return
                val real = bindingStore.loadAll().firstOrNull { it.virtualId.isBlank() }
                if (real != null) {
                    pairing.selectBinding(RobotBindingStore.bindingKey(real))
                } else {
                    endpoints.setServerHost(null)
                    endpoints.setServerPort(null)
                }
            }

            override fun devEnabled(): Boolean = developerModeStore.enabled

            override fun showVirtualDebug(): Boolean = developerModeStore.showVirtualDebug

            override fun setDevEnabled(enabled: Boolean) {
                developerModeStore.enabled = enabled
                if (!enabled && bus.session() == null && VirtualTargets.isVirtualHost(endpoints.serverHost)) {
                    switchOffVirtualEndpoints()
                }
            }

            override fun setShowVirtualDebug(enabled: Boolean) {
                developerModeStore.showVirtualDebug = enabled
            }

            override fun rows(): List<VirtualRobotRow> = virtualRobots.all().map(::toRow)

            override fun add(name: String): VirtualRobotRow = toRow(virtualRobots.add(name))

            override fun rename(id: String, name: String): VirtualRobotRow? {
                val profile = virtualRobots.rename(id, name) ?: return null
                val displayName = VirtualTargets.displayName(profile.name)
                bindingStore.loadAll()
                    .filter { it.virtualId == profile.id || it.host == VirtualTargets.host(profile.id) }
                    .forEach {
                        bindingStore.updateAbout(
                            ref = RobotBindingStore.bindingKey(it),
                            hostname = displayName,
                            model = profile.model
                        )
                    }
                return toRow(profile)
            }

            override fun remove(id: String): Boolean {
                virtualRobots.get(id) ?: return false
                val host = VirtualTargets.host(id)
                if (endpoints.serverHost == host) {
                    bus.session()?.disconnect()
                }
                bindingStore.loadAll()
                    .filter { it.virtualId == id || it.host == host }
                    .forEach { bindingStore.remove(RobotBindingStore.bindingKey(it)) }
                val removed = virtualRobots.remove(id)
                if (endpoints.serverHost == host) switchOffVirtualEndpoints(host)
                return removed
            }

            override fun clear(): Int {
                val removed = virtualRobots.all()
                if (removed.isEmpty()) return 0
                val hosts = removed.map { VirtualTargets.host(it.id) }.toSet()
                if (endpoints.serverHost in hosts) {
                    bus.session()?.disconnect()
                }
                bindingStore.removeVirtualBindings()
                virtualRobots.clear()
                if (endpoints.serverHost in hosts) switchOffVirtualEndpoints()
                return removed.size
            }

            override fun select(id: String): Boolean? {
                virtualRobots.get(id) ?: return null
                if (channel.isConnected.value) {
                    throw CommandNotReady("已连接机器人；先 disconnect 再 virtual select <id>")
                }
                val host = VirtualTargets.host(id)
                val port = VirtualTargets.DEFAULT_PORT
                val binding = bindingStore.loadAll().firstOrNull {
                    it.virtualId == id || it.host == host
                }
                if (binding != null) {
                    bindingStore.select(RobotBindingStore.bindingKey(binding))
                }
                endpoints.setServerHost(host)
                endpoints.setServerPort(port)
                return binding != null
            }

            override fun refreshPrompt(id: String): VirtualRobotRow? =
                virtualRobots.refreshPrompt(id)?.let(::toRow)

            override fun currentRobot(): VirtualRobotRow? {
                val id = VirtualTargets.idFromHost(endpoints.serverHost) ?: return null
                return virtualRobots.get(id)?.let(::toRow)
            }

            override fun debug(robotId: String): VirtualRobotDebugState? {
                if (virtualRobots.get(robotId) == null) return null
                return virtualRobots.debug(robotId)
            }

            override fun onChanged() {
                notifySession()
            }
        }
    )

    private val discoveryCommands = DiscoveryCommandHandler(
        backend = object : DiscoveryCommandBackend {
            override fun state(): DiscoveryUiState? = bus.session()?.discoverState()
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

    private val otaCommands = OtaCommandHandler(
        backend = object : OtaCommandBackend {
            override fun snapshot(): OtaState? = bus.session()?.otaSnapshot()

            override fun startCheck() {
                requireSession().otaCheck()
            }

            override fun startDownload() {
                requireSession().otaDownload()
            }

            override fun startInstall() {
                requireSession().otaInstall()
            }
        }
    )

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

    private val audioManager: AudioManager? by lazy {
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    }

    private val volumeCommands = VolumeCommandHandler(
        backend = object : VolumeCommandBackend {
            private fun requireAudio(): AudioManager =
                audioManager ?: throw CommandNotReady("系统音频服务不可用")

            override fun snapshot(): VolumeSnapshot {
                val audio = requireAudio()
                return VolumeSnapshot(
                    current = audio.getStreamVolume(AudioManager.STREAM_MUSIC),
                    max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                )
            }

            override fun setVolume(level: Int) {
                val audio = requireAudio()
                val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                audio.setStreamVolume(
                    AudioManager.STREAM_MUSIC,
                    level.coerceIn(0, max),
                    0
                )
            }
        }
    )

    private val screenCommands = ScreenCommandHandler(
        backend = object : ScreenCommandBackend {
            override fun snapshot(): ScreenCommandSnapshot = ScreenCommandSnapshot(
                timeoutMs = systemScreenTimeout.currentMs(),
                alwaysOn = systemScreenTimeout.isAlwaysOn(),
                writable = systemScreenTimeout.canWrite()
            )

            override fun applyMs(ms: Long): Boolean {
                val ok = systemScreenTimeout.applyMs(ms)
                if (ok) notifySession()
                return ok
            }

            override fun grantCommand(): String =
                SystemScreenTimeout.grantCommand(context.packageName)
        }
    )

    private val authCommands = AuthCommandHandler(
        backend = object : AuthCommandBackend {
            override fun snapshot(): AuthCommandSnapshot = AuthCommandSnapshot(
                appKeyId = appKeyStore.appKeyId(),
                bindingCount = pairing.bindings().size,
                activeBinding = pairing.activeBinding()?.let {
                    it.serial.ifBlank { it.host }
                }
            )

            override fun clearKey() {
                appKeyStore.clear()
            }
        }
    )

    private val router = CommandRouter(entry, specs())

    fun dispatch(line: String): CommandReply =
        if (!CommandExposure.isExposed(BuildConfig.DEBUG)) {
            CommandExposure.rejection()
        } else {
            router.dispatch(Argv.split(line))
        }

    /** 蓝牙/WiFi 等会等待系统回调的命令放到 IO 线程，避免阻塞广播主线程。 */
    fun dispatchAsync(line: String, onResult: (CommandReply) -> Unit) {
        appScope.launch(Dispatchers.IO) {
            onResult(dispatch(line))
        }
    }

    // ==================== 命令表 ====================

    private fun specs(): List<CommandSpec> =
        developerCommands.specs() + pairingCommands.specs() + wifiCommands.specs() + discoveryCommands.specs() +
            confirmCommands.specs() + hapticsCommands.specs() + batteryCommands.specs() +
            safetyCommands.specs() + stopCommands.specs() + diagnosticCommands.specs() +
            otaCommands.specs() + voiceCommands.specs() + volumeCommands.specs() +
            screenCommands.specs() + authCommands.specs() + listOf(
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

    private fun versionName(): String = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName
    }.getOrNull() ?: "?"

    private fun appInfo(): CommandReply {
        val binding = bindingStore.load()
        return CommandReply.ok(
            "version=${versionName()} debug=${BuildConfig.DEBUG} pid=${Process.myPid()} " +
                "package=${context.packageName} paired=${binding?.serial ?: "no"}"
        )
    }

    private fun status(): CommandReply {
        val binding = bindingStore.load()
        val screenOff = systemScreenTimeout.currentMs()
        val screenOffText = when {
            systemScreenTimeout.isAlwaysOn() || screenOff == 0L -> "off"
            screenOff < 0L -> "system=${screenOff}ms"
            else -> "${screenOff / 1000}s"
        }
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
                "version=${versionName()}"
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
            append('\n').append("screen.off_ms=").append(systemScreenTimeout.currentMs())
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
    private fun notifySession() {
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
        ?: throw CommandNotReady(
            "App 未在运行（广播拉不起控制循环）；先启动: " +
                "am start -n ${context.packageName}/${MainActivity::class.java.name}"
        )

    private companion object {
        const val TAG = "CommandExecutor"
    }
}
