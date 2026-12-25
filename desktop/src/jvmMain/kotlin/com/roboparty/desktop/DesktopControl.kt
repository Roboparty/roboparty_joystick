// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.roboparty.desktop

import com.gamepad.controller.command.AuthCommandBackend
import com.gamepad.controller.command.AuthCommandSnapshot
import com.gamepad.controller.command.CommandAppInfo
import com.gamepad.controller.command.CommandBus
import com.gamepad.controller.command.CommandCore
import com.gamepad.controller.command.CommandEndpoints
import com.gamepad.controller.command.CommandLogger
import com.gamepad.controller.command.CommandNotReady
import com.gamepad.controller.command.CommandReply
import com.gamepad.controller.command.DeveloperCommandBackend
import com.gamepad.controller.command.LoadTestCommandBackend
import com.gamepad.controller.command.OtaCommandBackend
import com.gamepad.controller.command.PairingCommandBackend
import com.gamepad.controller.command.ScreenCommandBackend
import com.gamepad.controller.command.ScreenCommandSnapshot
import com.gamepad.controller.command.StageCommandBackend
import com.gamepad.controller.command.VolumeCommandBackend
import com.gamepad.controller.command.VolumeSnapshot
import com.gamepad.controller.command.VirtualRobotRow
import com.gamepad.controller.command.WifiCommandBackend
import com.gamepad.controller.data.auth.PairedApp
import com.gamepad.controller.data.auth.PairTiming
import com.gamepad.controller.data.auth.PairingUseCase
import com.gamepad.controller.data.auth.RobotBindingStore
import com.gamepad.controller.data.network.WifiConnectOutcome
import com.gamepad.controller.data.network.WifiConnectRequest
import com.gamepad.controller.data.network.WifiDisconnectOutcome
import com.gamepad.controller.data.network.WifiFailureReason
import com.gamepad.controller.data.network.WifiScanOutcome
import com.gamepad.controller.data.network.WifiStatusSnapshot
import com.gamepad.controller.data.settings.SettingsStore
import com.gamepad.controller.data.virtual.VirtualRobotDebugState
import com.gamepad.controller.data.virtual.VirtualRobotProfile
import com.gamepad.controller.data.virtual.VirtualTargets
import com.gamepad.controller.domain.model.OtaState
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CoroutineScope
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.concurrent.Executors

/** 桌面控制口配置：port=null 表示关闭；默认监听 127.0.0.1 的临时端口并写入端口文件供 CLI 发现。 */
data class DesktopControlConfig(
    val port: Int?,
    val portFile: Path?
)

fun resolveControlConfig(
    args: Array<String>,
    env: Map<String, String> = System.getenv(),
    userDataDir: Path = resolveUserDataDir(env)
): DesktopControlConfig {
    fun parsePort(raw: String?): Int? {
        val text = raw?.trim()?.lowercase().orEmpty()
        if (text.isEmpty()) return 0
        if (text in setOf("off", "disabled", "disable", "false", "none")) return null
        val port = text.toIntOrNull()
            ?: throw IllegalArgumentException("控制口端口需要整数或 off: $raw")
        if (port !in 0..65535) throw IllegalArgumentException("控制口端口范围是 0..65535: $raw")
        return port
    }

    var portRaw: String? = env["ROBOPARTY_DESKTOP_CONTROL_PORT"]
    var portFileRaw: String? = env["ROBOPARTY_DESKTOP_CONTROL_PORT_FILE"]
    var index = 0
    while (index < args.size) {
        val arg = args[index]
        when {
            arg == "--control-port" && index + 1 < args.size -> {
                portRaw = args[index + 1]
                index += 2
                continue
            }
            arg.startsWith("--control-port=") -> portRaw = arg.removePrefix("--control-port=")
            arg == "--control-port-file" && index + 1 < args.size -> {
                portFileRaw = args[index + 1]
                index += 2
                continue
            }
            arg.startsWith("--control-port-file=") ->
                portFileRaw = arg.removePrefix("--control-port-file=")
        }
        index++
    }
    val port = parsePort(portRaw)
    val portFile = portFileRaw?.takeIf { it.isNotBlank() }?.let { Path.of(it) }
        ?: userDataDir.resolve("control-port")
    return DesktopControlConfig(port, portFile)
}

fun writePortFile(path: Path, port: Int) {
    path.parent?.let { Files.createDirectories(it) }
    val tmp = path.resolveSibling(path.fileName.toString() + ".tmp")
    Files.writeString(tmp, "$port\n", StandardCharsets.UTF_8)
    try {
        Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    } catch (_: Exception) {
        Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING)
    }
}

fun removePortFileIfOwned(path: Path?, port: Int) {
    if (path == null) return
    runCatching {
        if (Files.isRegularFile(path) && Files.readString(path).trim() == port.toString()) {
            Files.deleteIfExists(path)
        }
    }
}

/** 单窗口命令端点：把命令切到窗口所属 UI/主调度线程后再执行共享 CommandCore。 */
class DesktopCommandEndpoint(
    val windowId: String,
    private val core: CommandCore,
    private val runOnUi: (() -> CommandReply) -> CommandReply = { it() }
) {
    fun dispatch(line: String): CommandReply = runOnUi { core.dispatch(line) }
}

/** 所有桌面窗口的命令注册表；默认路由到最近聚焦窗口，也支持显式指定窗口 id。 */
class DesktopCommandRegistry {
    private val endpoints = LinkedHashMap<String, DesktopCommandEndpoint>()
    private var active: String? = null

    @Synchronized
    fun register(endpoint: DesktopCommandEndpoint) {
        endpoints[endpoint.windowId.lowercase()] = endpoint
        if (active == null || active !in endpoints) {
            active = endpoints.keys.firstOrNull()
        }
    }

    @Synchronized
    fun unregister(windowId: String) {
        val key = windowId.lowercase()
        endpoints.remove(key)
        if (active == key) active = endpoints.keys.firstOrNull()
    }

    @Synchronized
    fun setActive(windowId: String) {
        val key = windowId.lowercase()
        if (key in endpoints) active = key
    }

    @Synchronized
    fun activeWindow(): String? = active ?: endpoints.keys.firstOrNull()

    @Synchronized
    fun windowIds(): List<String> = endpoints.keys.toList()

    fun dispatch(window: String?, line: String): CommandReply {
        val requested = window?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        val endpoint = synchronized(this) {
            if (requested == null) {
                val id = active ?: endpoints.keys.firstOrNull()
                id?.let { endpoints[it] }
            } else {
                endpoints[requested]
            }
        }
        if (endpoint == null) {
            val ids = windowIds()
            return if (requested == null) {
                CommandReply.notReady("没有可用的桌面窗口；先启动桌面预览")
            } else {
                CommandReply.unknown(
                    "unknown window: $requested; windows=${ids.joinToString(",").ifEmpty { "none" }}"
                )
            }
        }
        return endpoint.dispatch(line)
    }
}

/** 本机回环 HTTP 控制口：只绑定 127.0.0.1。 */
class DesktopControlServer(
    private val registry: DesktopCommandRegistry,
    requestedPort: Int = 0
) {
    private val pool = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "desktop-control-http").apply { isDaemon = true }
    }
    private val server: HttpServer = HttpServer.create(
        InetSocketAddress("127.0.0.1", requestedPort),
        0
    ).apply { executor = pool }

    val port: Int get() = server.address.port

    fun start() {
        server.createContext("/health") { exchange ->
            if (exchange.requestMethod != "GET") {
                respond(exchange, 405, "err code=1 method not allowed", null)
            } else {
                respond(exchange, 200, "ok 127.0.0.1:$port", null)
            }
        }
        server.createContext("/windows") { exchange ->
            if (exchange.requestMethod != "GET") {
                respond(exchange, 405, "err code=1 method not allowed", null)
            } else {
                val ids = registry.windowIds()
                val active = registry.activeWindow()
                val json = buildString {
                    append('{')
                    append("\"port\":").append(port).append(',')
                    append("\"active\":").append(if (active == null) "null" else "\"$active\"")
                    append(',')
                    append("\"windows\":[").append(
                        ids.joinToString(",") { "\"$it\"" }
                    ).append("]}")
                }
                respond(exchange, 200, json, null)
            }
        }
        server.createContext("/command") { exchange -> handleCommand(exchange) }
        server.start()
    }

    private fun handleCommand(exchange: HttpExchange) {
        if (exchange.requestMethod != "POST") {
            respond(exchange, 405, "err code=1 method not allowed", CommandReply.badArgs("method not allowed"))
            return
        }
        val query = parseQuery(exchange.requestURI.rawQuery)
        val window = query["window"]
        val line = exchange.requestBody.use { it.readBytes().toString(StandardCharsets.UTF_8) }.trim()
        val reply = try {
            registry.dispatch(window, line)
        } catch (t: Throwable) {
            CommandReply.failed("desktop control error: ${t.message ?: t.javaClass.simpleName}")
        }
        respond(exchange, 200, reply.resultData(), reply)
    }

    private fun respond(
        exchange: HttpExchange,
        status: Int,
        body: String,
        reply: CommandReply?
    ) {
        val bytes = body.toByteArray(StandardCharsets.UTF_8)
        exchange.responseHeaders.add("Content-Type", "text/plain; charset=utf-8")
        reply?.let { exchange.responseHeaders.add("X-Command-Code", it.code.toString()) }
        exchange.sendResponseHeaders(status, bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }

    private fun parseQuery(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        return raw.split('&').mapNotNull { part ->
            val eq = part.indexOf('=')
            if (eq < 0) null else {
                val key = URLDecoder.decode(part.substring(0, eq), StandardCharsets.UTF_8)
                val value = URLDecoder.decode(part.substring(eq + 1), StandardCharsets.UTF_8)
                key to value
            }
        }.toMap()
    }

    fun stop() {
        server.stop(0)
        pool.shutdownNow()
    }
}

/** 桌面命令核心装配：复用共享 CommandCore + 桌面平台后端（共享存储/虚拟机器人/配对/控制）。 */
fun createDesktopCommandCore(
    session: DesktopWindowSession,
    controller: DesktopSessionController,
    scope: CoroutineScope,
    entry: String
): CommandCore {
    val live = DesktopLiveSession(controller, scope, session.uiActionRegistry)
    val bus = CommandBus().also { it.register(live) }
    val pairingUseCase = session.pairingUseCase
    val commandLogger = object : CommandLogger {
        override fun info(tag: String, message: String) {
            session.logger.info(tag, message)
        }

        override fun error(tag: String, message: String, throwable: Throwable?) {
            session.logger.error(tag, message, throwable)
        }
    }
    return CommandCore(
        entry = entry,
        endpoints = DesktopCommandEndpoints(session.settings),
        appInfo = CommandAppInfo(
            versionName = session.appInfo.versionName,
            debug = true,
            pid = ProcessHandle.current().pid().toInt(),
            packageName = "com.roboparty.desktop"
        ),
        settings = session.settings,
        channel = session.virtualChannel,
        bus = bus,
        pairing = object : PairingCommandBackend {
            override fun appKeyId(): String = session.pairingKeyAccess.appKeyId()
            override fun bindings(): List<RobotBindingStore.Binding> = pairingUseCase.bindings()
            override fun activeBinding(): RobotBindingStore.Binding? = pairingUseCase.activeBinding()
            override fun findBinding(ref: String): RobotBindingStore.Binding? = pairingUseCase.findBinding(ref)
            override fun selectBinding(ref: String): RobotBindingStore.Binding? = pairingUseCase.selectBinding(ref)
            override fun removeBinding(ref: String): Boolean = pairingUseCase.removeBinding(ref)
            override suspend fun startCodePairing(): PairingUseCase.Session = pairingUseCase.startCodePairing()
            override suspend fun submitCode(
                sessionId: String,
                code: String
            ): PairingUseCase.Outcome = pairingUseCase.submitCode(sessionId, code)
            override suspend fun startColorPairing(): PairingUseCase.Session = pairingUseCase.startColorPairing()
            override suspend fun submitColors(
                sessionId: String,
                colors: List<String>
            ): PairingUseCase.Outcome = pairingUseCase.submitColors(sessionId, colors)
            override suspend fun replayColor(sessionId: String): PairTiming = pairingUseCase.replayColor(sessionId)
            override suspend fun cancelPairing(sessionId: String) = pairingUseCase.cancelPairing(sessionId)
            override suspend fun listPairedDevices(
                target: RobotBindingStore.Binding?
            ): List<PairedApp> = pairingUseCase.listPairedDevices(target)
            override suspend fun revokePairedDevice(
                appKeyId: String,
                target: RobotBindingStore.Binding?
            ): PairedApp? = pairingUseCase.revokePairedDevice(appKeyId, target)
        },
        pairingCoordinator = session.pairingCoordinator,
        developer = object : DeveloperCommandBackend {
            private fun toRow(profile: VirtualRobotProfile): VirtualRobotRow {
                val host = VirtualTargets.host(profile.id)
                val paired = session.bindingStore.loadAll().any {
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
                val serverHost = session.settings.serverHost.orEmpty()
                if (!VirtualTargets.isVirtualHost(serverHost)) return
                if (forgottenHost != null && serverHost != forgottenHost) return
                val real = session.bindingStore.loadAll().firstOrNull { it.virtualId.isBlank() }
                if (real != null) {
                    pairingUseCase.selectBinding(RobotBindingStore.bindingKey(real))
                } else {
                    session.settings.serverHost = null
                    session.settings.serverPort = null
                }
            }

            override fun devEnabled(): Boolean = session.developerController.enabled

            override fun showVirtualDebug(): Boolean = session.developerController.showVirtualDebug

            override fun setDevEnabled(enabled: Boolean) {
                controller.setDeveloperModeEnabled(enabled)
            }

            override fun setShowVirtualDebug(enabled: Boolean) {
                controller.setShowVirtualDebug(enabled)
            }

            override fun rows(): List<VirtualRobotRow> = session.virtualRobots.all().map(::toRow)

            override fun add(name: String): VirtualRobotRow = toRow(session.virtualRobots.add(name))

            override fun rename(id: String, name: String): VirtualRobotRow? {
                val profile = session.virtualRobots.rename(id, name) ?: return null
                val displayName = VirtualTargets.displayName(profile.name)
                session.bindingStore.loadAll()
                    .filter { it.virtualId == profile.id || it.host == VirtualTargets.host(profile.id) }
                    .forEach {
                        session.bindingStore.updateAbout(
                            ref = RobotBindingStore.bindingKey(it),
                            hostname = displayName,
                            model = profile.model
                        )
                    }
                return toRow(profile)
            }

            override fun remove(id: String): Boolean {
                session.virtualRobots.get(id) ?: return false
                val host = VirtualTargets.host(id)
                if (session.settings.serverHost == host) {
                    controller.commandDisconnect()
                }
                session.bindingStore.loadAll()
                    .filter { it.virtualId == id || it.host == host }
                    .forEach { session.bindingStore.remove(RobotBindingStore.bindingKey(it)) }
                val removed = session.virtualRobots.remove(id)
                if (session.settings.serverHost == host) switchOffVirtualEndpoints(host)
                return removed
            }

            override fun clear(): Int {
                val removed = session.virtualRobots.all()
                if (removed.isEmpty()) return 0
                val hosts = removed.map { VirtualTargets.host(it.id) }.toSet()
                if (session.settings.serverHost in hosts) controller.commandDisconnect()
                session.bindingStore.removeVirtualBindings()
                session.virtualRobots.clear()
                if (session.settings.serverHost in hosts) switchOffVirtualEndpoints()
                return removed.size
            }

            override fun select(id: String): Boolean? {
                session.virtualRobots.get(id) ?: return null
                if (session.virtualChannel.isConnected.value) {
                    throw CommandNotReady("已连接机器人；先 disconnect 再 virtual select <id>")
                }
                val host = VirtualTargets.host(id)
                val port = VirtualTargets.DEFAULT_PORT
                val binding = session.bindingStore.loadAll().firstOrNull {
                    it.virtualId == id || it.host == host
                }
                if (binding != null) {
                    session.bindingStore.select(RobotBindingStore.bindingKey(binding))
                }
                session.settings.serverHost = host
                session.settings.serverPort = port
                return binding != null
            }

            override fun refreshPrompt(id: String): VirtualRobotRow? =
                session.virtualRobots.refreshPrompt(id)?.let(::toRow)

            override fun currentRobot(): VirtualRobotRow? {
                val id = VirtualTargets.idFromHost(session.settings.serverHost) ?: return null
                return session.virtualRobots.get(id)?.let(::toRow)
            }

            override fun debug(robotId: String): VirtualRobotDebugState? {
                if (session.virtualRobots.get(robotId) == null) return null
                return session.virtualRobots.debug(robotId)
            }

            override fun onChanged() {
                controller.resetForConfigRefresh()
            }
        },
        wifi = object : WifiCommandBackend {
            private val message = "desktop 不支持真实 Wi-Fi；请使用虚拟机器人（discover）"
            override fun connect(request: WifiConnectRequest): WifiConnectOutcome =
                WifiConnectOutcome.Failed(WifiFailureReason.INTERNAL, message)
            override fun scan(timeoutSeconds: Int): WifiScanOutcome =
                WifiScanOutcome.Failed(WifiFailureReason.INTERNAL, message)
            override fun status(): WifiStatusSnapshot = throw IllegalStateException(message)
            override fun disconnect(): WifiDisconnectOutcome =
                WifiDisconnectOutcome.Failed(WifiFailureReason.INTERNAL, message)
        },
        volume = object : VolumeCommandBackend {
            private val message = "desktop 不支持系统音量控制"
            override fun snapshot(): VolumeSnapshot = throw CommandNotReady(message)
            override fun setVolume(level: Int) = throw CommandNotReady(message)
        },
        screen = object : ScreenCommandBackend {
            override fun snapshot(): ScreenCommandSnapshot = ScreenCommandSnapshot(
                timeoutMs = 0L,
                alwaysOn = true,
                writable = false
            )
            override fun applyMs(ms: Long): Boolean {
                throw CommandNotReady("desktop 不支持系统熄屏设置；桌面预览无系统屏保控制")
            }
            override fun grantCommand(): String = "desktop 不支持 WRITE_SETTINGS"
        },
        auth = object : AuthCommandBackend {
            override fun snapshot(): AuthCommandSnapshot = AuthCommandSnapshot(
                appKeyId = session.pairingKeyAccess.appKeyId(),
                bindingCount = pairingUseCase.bindings().size,
                activeBinding = pairingUseCase.activeBinding()?.let {
                    it.serial.ifBlank { it.host }
                }
            )

            override fun clearKey() {
                session.pairingKeyAccess.clearKey()
            }
        },
        ota = object : OtaCommandBackend {
            override fun snapshot(): OtaState = throw CommandNotReady("desktop 不支持 OTA 更新")
            override fun startCheck() = throw CommandNotReady("desktop 不支持 OTA 更新")
            override fun startDownload() = throw CommandNotReady("desktop 不支持 OTA 更新")
            override fun startInstall() = throw CommandNotReady("desktop 不支持 OTA 更新")
        },
        loadTest = object : LoadTestCommandBackend {
            private fun unsupported(): CommandReply =
                CommandReply.failed("desktop 不支持 loadtest 负载测试（仅 Android debug 入口）")
            override fun start(rest: List<String>): CommandReply = unsupported()
            override fun stop(): CommandReply = unsupported()
            override fun configure(rest: List<String>): CommandReply = unsupported()
            override fun pause(): CommandReply = unsupported()
            override fun resume(): CommandReply = unsupported()
            override fun sample(): CommandReply = unsupported()
            override fun status(): CommandReply = unsupported()
        },
        appScope = scope,
        notRunningHint = "桌面窗口未就绪；先打开桌面预览窗口",
        clock = { session.clock.nowMs() },
        logger = commandLogger,
        stageBackend = object : StageCommandBackend {
            override fun snapshot() = session.stageTracker.snapshot()
        },
        inputDebugBackend = DesktopInputDebugBackend(controller)
    )
}

/** 桌面地址默认值与 Android ConnectionConfig 默认值保持一致（仅显示/配置用途）。 */
private class DesktopCommandEndpoints(
    private val settings: SettingsStore
) : CommandEndpoints {
    override val serverHost: String get() = settings.serverHost ?: DEFAULT_HOST
    override val serverPort: Int get() = settings.serverPort ?: DEFAULT_CONTROL_PORT
    override val otaHost: String get() = settings.otaHost ?: DEFAULT_HOST
    override val otaPort: Int get() = settings.otaPort ?: DEFAULT_OTA_PORT

    override fun setServerHost(value: String?) {
        settings.serverHost = value
        if (value != null && !settings.otaHostExplicit) settings.otaHost = value
    }

    override fun setServerPort(value: Int?) {
        settings.serverPort = value
    }

    override fun setOtaHost(value: String?) {
        settings.otaHost = value
        settings.otaHostExplicit = value != null
    }

    override fun setOtaPort(value: Int?) {
        settings.otaPort = value
    }

    override fun clearAll() {
        settings.serverHost = null
        settings.serverPort = null
        settings.otaHost = null
        settings.otaPort = null
        settings.otaHostExplicit = false
    }

    private companion object {
        const val DEFAULT_HOST = "10.43.21.32"
        const val DEFAULT_CONTROL_PORT = 9000
        const val DEFAULT_OTA_PORT = 9001
    }
}
