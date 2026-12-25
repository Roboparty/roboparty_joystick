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
import com.gamepad.controller.data.virtual.VirtualRobotDebugState
import com.gamepad.controller.data.virtual.VirtualRobotManager
import com.gamepad.controller.data.virtual.VirtualRobotProfile
import com.gamepad.controller.data.virtual.VirtualTargets
import com.gamepad.controller.domain.model.OtaState
import com.gamepad.controller.domain.service.ControlChannel
import com.gamepad.controller.presentation.MainActivity
import com.gamepad.controller.presentation.loadtest.LoadTestController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Android adb 广播命令执行点：只组装 Android 平台后端，命令核心/命令表/15 组 handler
 * 全部委托给共享 [CommandCore]。
 *
 * 不需要界面的命令在共享核心里直接做完（配对、配置、状态、熄屏）；连接与输入注入
 * 交给正在运行的界面进程（[CommandBus]），没运行就明确回 NOT_READY。
 */
class CommandExecutor(
    private val context: Context,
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

    private val logger = object : CommandLogger {
        override fun info(tag: String, message: String) {
            Log.i(tag, message)
        }

        override fun error(tag: String, message: String, throwable: Throwable?) {
            if (throwable == null) Log.e(tag, message) else Log.e(tag, message, throwable)
        }
    }

    private val core = CommandCore(
        entry = entry,
        endpoints = object : CommandEndpoints {
            override val serverHost: String get() = endpoints.serverHost
            override val serverPort: Int get() = endpoints.serverPort
            override val otaHost: String get() = endpoints.otaHost
            override val otaPort: Int get() = endpoints.otaPort
            override fun setServerHost(value: String?) = endpoints.setServerHost(value)
            override fun setServerPort(value: Int?) = endpoints.setServerPort(value)
            override fun setOtaHost(value: String?) = endpoints.setOtaHost(value)
            override fun setOtaPort(value: Int?) = endpoints.setOtaPort(value)
            override fun clearAll() = endpoints.clearAll()
        },
        appInfo = CommandAppInfo(
            versionName = versionName(),
            debug = BuildConfig.DEBUG,
            pid = Process.myPid(),
            packageName = context.packageName
        ),
        settings = settings,
        channel = channel,
        bus = bus,
        pairing = object : PairingCommandBackend {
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
        pairingCoordinator = pairingCoordinator,
        developer = object : DeveloperCommandBackend {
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
                bus.session()?.refreshConfig()
            }
        },
        wifi = object : WifiCommandBackend {
            override fun connect(request: WifiConnectRequest): WifiConnectOutcome =
                wifiConnector.connect(request)

            override fun scan(timeoutSeconds: Int): WifiScanOutcome =
                wifiConnector.scan(timeoutSeconds)

            override fun status(): WifiStatusSnapshot = wifiConnector.status()

            override fun disconnect(): WifiDisconnectOutcome = wifiConnector.disconnect()
        },
        volume = object : VolumeCommandBackend {
            private val audioManager: AudioManager? by lazy {
                context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            }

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
        },
        screen = object : ScreenCommandBackend {
            override fun snapshot(): ScreenCommandSnapshot = ScreenCommandSnapshot(
                timeoutMs = systemScreenTimeout.currentMs(),
                alwaysOn = systemScreenTimeout.isAlwaysOn(),
                writable = systemScreenTimeout.canWrite()
            )

            override fun applyMs(ms: Long): Boolean {
                val ok = systemScreenTimeout.applyMs(ms)
                if (ok) bus.session()?.refreshConfig()
                return ok
            }

            override fun grantCommand(): String =
                SystemScreenTimeout.grantCommand(context.packageName)
        },
        auth = object : AuthCommandBackend {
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
        },
        ota = object : OtaCommandBackend {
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
        },
        loadTest = object : LoadTestCommandBackend {
            override fun start(rest: List<String>): CommandReply = loadTest.start(rest)
            override fun stop(): CommandReply = loadTest.stop()
            override fun configure(rest: List<String>): CommandReply = loadTest.configure(rest)
            override fun pause(): CommandReply = loadTest.pause()
            override fun resume(): CommandReply = loadTest.resume()
            override fun sample(): CommandReply = loadTest.sample()
            override fun status(): CommandReply = loadTest.status()
        },
        appScope = appScope,
        notRunningHint = "App 未在运行（广播拉不起控制循环）；先启动: " +
            "am start -n ${context.packageName}/${MainActivity::class.java.name}",
        clock = { System.currentTimeMillis() },
        logger = logger
    )

    fun dispatch(line: String): CommandReply =
        if (!CommandExposure.isExposed(BuildConfig.DEBUG)) {
            CommandExposure.rejection()
        } else {
            core.dispatch(line)
        }

    /** 蓝牙/WiFi 等会等待系统回调的命令放到 IO 线程，避免阻塞广播主线程。 */
    fun dispatchAsync(line: String, onResult: (CommandReply) -> Unit) {
        appScope.launch(Dispatchers.IO) {
            onResult(dispatch(line))
        }
    }

    private fun versionName(): String = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName
    }.getOrNull() ?: "?"

    private fun requireSession(): LiveSession = bus.session()
        ?: throw CommandNotReady(
            "App 未在运行（广播拉不起控制循环）；先启动: " +
                "am start -n ${context.packageName}/${MainActivity::class.java.name}"
        )
}
