// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.command

import android.content.Context
import android.os.Process
import android.util.Log
import java.util.Locale
import com.gamepad.controller.BuildConfig
import com.gamepad.controller.data.auth.PairingCode
import com.gamepad.controller.data.auth.PairingFailure
import com.gamepad.controller.data.auth.PairingUseCase
import com.gamepad.controller.data.auth.RobotBindingStore
import com.gamepad.controller.data.settings.EndpointStore
import com.gamepad.controller.data.settings.SettingsStore
import com.gamepad.controller.domain.service.ControlChannel
import com.gamepad.controller.presentation.MainActivity
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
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
    private val channel: ControlChannel,
    private val bus: CommandBus,
    private val pairing: PairingUseCase,
    private val appScope: CoroutineScope
) {

    private val bindingStore = RobotBindingStore(context)

    private val entry =
        "am broadcast -n ${context.packageName}/${CommandReceiver::class.java.name} -e cmd \"<command>\""

    private val router = CommandRouter(entry, specs())

    private val pairLock = Any()
    private var pairRunning = false
    private var pairStartedAt = 0L
    private var pairResult: CommandReply = CommandReply.ok("idle")
    private var pendingSession: PairingUseCase.Session? = null

    fun dispatch(line: String): CommandReply = router.dispatch(Argv.split(line))

    // ==================== 命令表 ====================

    private fun specs(): List<CommandSpec> = listOf(
        CommandSpec(listOf("app", "info"), "app info", "版本、进程、配对概况", acceptsArgs = false) { appInfo() },
        CommandSpec(listOf("status"), "status", "连接 / 租约 / 配对 / 熄屏", acceptsArgs = false) { status() },
        CommandSpec(listOf("about"), "about [refresh]", "机器人关于信息（about refresh 触发刷新）") { about(it) },
        CommandSpec(listOf("config", "dump"), "config dump", "当前生效地址及来源", acceptsArgs = false) { configDump() },
        CommandSpec(listOf("config", "set"), "config set <key> <value>", "写地址（server.host 等）") { configSet(it) },
        CommandSpec(listOf("config", "unset"), "config unset <key|all>", "删除地址覆盖") { configUnset(it) },
        CommandSpec(listOf("pair", "start"), "pair start", "发起 6 位码配对会话（异步，之后 pair status）", acceptsArgs = false) { pairStart() },
        CommandSpec(listOf("pair", "submit"), "pair submit <6位码>", "提交 6 位配对码（异步，之后 pair status）") { pairSubmit(it) },
        CommandSpec(listOf("pair", "status"), "pair status", "最近一次配对结果", acceptsArgs = false) { pairStatus() },
        CommandSpec(listOf("connect"), "connect [--host H] [--port P]", "连接机器人（需 App 在运行）") { connect(it) },
        CommandSpec(listOf("disconnect"), "disconnect", "断开机器人", acceptsArgs = false) { disconnect() },
        CommandSpec(listOf("inference", "start"), "inference start [--policy P]", "人工重启推理（等同界面按钮）") { inferenceStart(it) },
        CommandSpec(listOf("input"), "input key|stick|trigger|reset", "注入虚拟输入（需已连接）") { input(it) },
        CommandSpec(listOf("screen", "timeout"), "screen timeout <sec|off>", "熄屏超时，off = 常亮") { screenTimeout(it) },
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
        val screenOff = settings.screenOffTimeoutMs
        val robotStatus = channel.status.value
        val inference = robotStatus?.inference
        val notice = channel.notices.value.firstOrNull()
        return CommandReply.ok(
            "host=${endpoints.serverHost} port=${endpoints.serverPort} " +
                "conn=${channel.connectionStatus.value.name} " +
                "token=${if (channel.isTokenValid.value) 1 else 0} " +
                "lease=${if (channel.hasLease) 1 else 0} " +
                "lease_state=${channel.leaseState.value.name} " +
                "route=${robotStatus?.route?.name?.removePrefix("ROUTE_STATE_") ?: "unknown"} " +
                "inference=${inference?.state?.name?.removePrefix("STATE_") ?: "unknown"}" +
                (if (inference != null && inference.policy.isNotEmpty()) "/${inference.policy}" else "") +
                " notice=${notice?.code ?: "none"} notices=${channel.notices.value.size} " +
                "paired=${binding?.serial ?: "no"} " +
                "screen_off=${if (screenOff <= 0) "off" else "${screenOff / 1000}s"} " +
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
            append('\n').append("screen.off_ms=").append(settings.screenOffTimeoutMs)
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

    private fun screenTimeout(rest: List<String>): CommandReply {
        val arg = rest.singleOrNull() ?: throw CommandBadArgs("用法: screen timeout <sec|off>")
        val ms = if (arg == "off") 0L else {
            val sec = arg.toLongOrNull() ?: throw CommandBadArgs("需要秒数或 off: $arg")
            if (sec !in 0..86_400) throw CommandBadArgs("秒数范围是 0..86400")
            sec * 1000L
        }
        settings.screenOffTimeoutMs = ms
        notifySession()
        return CommandReply.ok(if (ms == 0L) "screen_off=off" else "screen_off=${ms / 1000}s")
    }

    private fun help(rest: List<String>): CommandReply = router.help(rest)

    /** 界面在跑时把它的 UiState 拉到持久化值，免得设置面板继续显示旧地址。 */
    private fun notifySession() {
        bus.session()?.refreshConfig()
    }

    // ==================== 配对 ====================

    private fun pairFailure(prefix: String, error: Throwable): String {
        val failure = error as? PairingFailure
        return buildString {
            append(prefix).append(": ").append(error.message)
            failure?.remainingSeconds?.let { append(" remaining=${it}s") }
            failure?.remainingAttempts?.let { append(" remaining_attempts=$it") }
        }
    }

    private fun pairStart(): CommandReply {
        synchronized(pairLock) {
            if (pairRunning) return CommandReply.busy("pair 正在进行中")
            pairRunning = true
            pairStartedAt = System.currentTimeMillis()
            pairResult = CommandReply.ok("running")
        }
        appScope.launch {
            val started = System.currentTimeMillis()
            try {
                val session = pairing.startCodePairing()
                synchronized(pairLock) { pendingSession = session }
                finishPair(
                    CommandReply.ok(
                        "session=${session.sessionId} method=${session.method} ttl=${session.ttl}s"
                    )
                )
                Log.i(TAG, "pair start took ${System.currentTimeMillis() - started} ms")
            } catch (e: CancellationException) {
                finishPair(CommandReply.failed("pair cancelled"))
                throw e
            } catch (e: Throwable) {
                finishPair(CommandReply.failed(pairFailure("pair start failed", e)))
            }
        }
        return CommandReply.ok("accepted job=pair-start; poll: pair status")
    }

    private fun pairSubmit(rest: List<String>): CommandReply {
        val raw = rest.singleOrNull() ?: throw CommandBadArgs("用法: pair submit <6位码>")
        val code = PairingCode.normalize(raw)
            ?: throw CommandBadArgs("配对码必须是 6 位数字")
        val session = synchronized(pairLock) {
            if (pairRunning) return CommandReply.busy("pair 正在进行中")
            val active = pendingSession
                ?: throw CommandBadArgs("没有进行中的配对会话；先执行 pair start")
            pairRunning = true
            pairStartedAt = System.currentTimeMillis()
            pairResult = CommandReply.ok("running")
            active
        }
        val started = System.currentTimeMillis()
        appScope.launch {
            try {
                val outcome = pairing.submitCode(session.sessionId, code)
                synchronized(pairLock) { pendingSession = null }
                finishPair(
                    CommandReply.ok(
                        "paired serial=${outcome.serial} softwareSn=${outcome.softwareSn} " +
                            "replaced=${outcome.replaced} appKeyId=${outcome.appKeyId} " +
                            "tlsPin=${if (outcome.tlsSpkiSha256.isBlank()) "missing" else "saved"} " +
                            "host=${outcome.host}:${outcome.port}"
                    )
                )
                Log.i(TAG, "pair submit took ${System.currentTimeMillis() - started} ms")
            } catch (e: CancellationException) {
                finishPair(CommandReply.failed("pair cancelled"))
                throw e
            } catch (e: Throwable) {
                finishPair(CommandReply.failed(pairFailure("pair failed", e)))
            }
        }
        return CommandReply.ok("accepted job=pair-submit; poll: pair status")
    }

    private fun finishPair(reply: CommandReply) {
        synchronized(pairLock) {
            pairRunning = false
            pairResult = reply
        }
    }

    private fun pairStatus(): CommandReply = synchronized(pairLock) {
        if (pairRunning) {
            val age = (System.currentTimeMillis() - pairStartedAt) / 1000.0
            CommandReply.busy(String.format(Locale.ROOT, "running age=%.1fs", age))
        } else {
            pairResult
        }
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

    private fun inferenceStart(rest: List<String>): CommandReply {
        val args = CmdArgs.parse(rest, setOf("policy"))
        if (args.positional.isNotEmpty()) {
            throw CommandBadArgs("多余参数: ${args.positional.joinToString(" ")}")
        }
        return requireSession().inferenceStart(args.flag("policy") ?: "default")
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
