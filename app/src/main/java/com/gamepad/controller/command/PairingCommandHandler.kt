// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.command

import com.gamepad.controller.data.auth.PairFailureCodes
import com.gamepad.controller.data.auth.PairedApp
import com.gamepad.controller.data.auth.PairTiming
import com.gamepad.controller.data.auth.PairingCode
import com.gamepad.controller.data.auth.PairingColors
import com.gamepad.controller.data.auth.PairingFailure
import com.gamepad.controller.data.auth.PairingOperationResult
import com.gamepad.controller.data.auth.PairingOwner
import com.gamepad.controller.data.auth.PairingSessionCoordinator
import com.gamepad.controller.data.auth.PairingSessionInfo
import com.gamepad.controller.data.auth.PairingUseCase
import com.gamepad.controller.data.auth.RobotBindingStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.util.Locale

/** 配对广播命令所需的后端能力；抽成接口便于纯 JVM 单测注入 fake。 */
internal interface PairingCommandBackend {
    fun appKeyId(): String
    fun bindings(): List<RobotBindingStore.Binding>
    fun activeBinding(): RobotBindingStore.Binding?
    fun findBinding(ref: String): RobotBindingStore.Binding?
    fun selectBinding(ref: String): RobotBindingStore.Binding?
    fun removeBinding(ref: String): Boolean

    suspend fun startCodePairing(): PairingUseCase.Session
    suspend fun submitCode(sessionId: String, code: String): PairingUseCase.Outcome

    suspend fun startColorPairing(): PairingUseCase.Session
    suspend fun submitColors(sessionId: String, colors: List<String>): PairingUseCase.Outcome
    suspend fun replayColor(sessionId: String): PairTiming
    suspend fun cancelPairing(sessionId: String)

    suspend fun listPairedDevices(target: RobotBindingStore.Binding?): List<PairedApp>
    suspend fun revokePairedDevice(appKeyId: String, target: RobotBindingStore.Binding?): PairedApp?
}

/**
 * 配对与配对设备管理广播命令的纯 Kotlin 执行层（不依赖 Android/Context）。
 *
 * 6 位码、灯色配对以及设备管理任务全部通过进程级 [PairingSessionCoordinator]
 * 互斥，并与界面弹窗共享活动会话、忙碌状态和最近结果。命令本身只做参数解析、
 * 占用协调层、启动异步任务并立即返回 accepted；结果通过 `pair status` 查询。
 */
class PairingCommandHandler internal constructor(
    private val backend: PairingCommandBackend,
    private val coordinator: PairingSessionCoordinator,
    private val scope: CoroutineScope,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val onSessionChanged: () -> Unit = {},
    private val log: (String) -> Unit = {}
) {

    private data class FailureContext(
        val method: String? = null,
        val sessionId: String? = null
    )

    fun specs(): List<CommandSpec> = listOf(
        CommandSpec(
            listOf("pair", "start"),
            "pair start",
            "发起 6 位码配对会话（异步，之后 pair status）",
            acceptsArgs = false
        ) { pairStart() },
        CommandSpec(
            listOf("pair", "submit"),
            "pair submit <6位码>",
            "提交 6 位配对码（异步，之后 pair status）"
        ) { pairSubmit(it) },
        CommandSpec(
            listOf("pair", "status"),
            "pair status",
            "最近一次配对/设备管理结果",
            acceptsArgs = false
        ) { pairStatus() },
        CommandSpec(
            listOf("pair", "robots"),
            "pair robots",
            "本机已配对机器人列表",
            acceptsArgs = false
        ) { pairRobots() },
        CommandSpec(
            listOf("pair", "select"),
            "pair select <serial|host>",
            "切换当前机器人"
        ) { pairSelect(it) },
        CommandSpec(
            listOf("pair", "unbind"),
            "pair unbind <serial|host>",
            "解除本机机器人绑定（保留 App 密钥）"
        ) { pairUnbind(it) },
        CommandSpec(
            listOf("pair", "devices"),
            "pair devices [--robot <serial|host>]",
            "读取机器人已配对设备列表（异步，之后 pair status）"
        ) { pairDevices(it) },
        CommandSpec(
            listOf("pair", "revoke"),
            "pair revoke <appKeyId> [--robot <serial|host>]",
            "吊销机器人上的已配对设备（异步，之后 pair status）"
        ) { pairRevoke(it) },
        CommandSpec(
            listOf("pair", "color", "start"),
            "pair color start",
            "发起灯色配对会话（异步，之后 pair status）",
            acceptsArgs = false
        ) { pairColorStart() },
        CommandSpec(
            listOf("pair", "color", "submit"),
            "pair color submit <颜色序列>",
            "提交 4 次颜色（red yellow blue green / r y b g / RYBG；异步，之后 pair status）"
        ) { pairColorSubmit(it) },
        CommandSpec(
            listOf("pair", "color", "replay"),
            "pair color replay",
            "请求重播当前灯色序列（异步，之后 pair status）",
            acceptsArgs = false
        ) { pairColorReplay() },
        CommandSpec(
            listOf("pair", "color", "cancel"),
            "pair color cancel",
            "取消灯色配对并恢复机器人默认灯色（异步，之后 pair status）",
            acceptsArgs = false
        ) { pairColorCancel() }
    )

    // ==================== 配对命令 ====================

    private fun busyReply(): CommandReply = CommandReply.busy("pair 正在进行中")

    private fun pairFailure(prefix: String, error: Throwable): String {
        val failure = error as? PairingFailure
        return buildString {
            append(prefix).append(": ").append(error.message)
            failure?.remainingSeconds?.let { append(" remaining=${it}s") }
            failure?.remainingAttempts?.let { append(" remaining_attempts=$it") }
        }
    }

    private fun isTerminal(error: Throwable): Boolean {
        val code = (error as? PairingFailure)?.code ?: return false
        return code in PairFailureCodes.TERMINAL
    }

    private fun PairingUseCase.Session.toInfo(
        owner: PairingOwner,
        startedAtMs: Long
    ): PairingSessionInfo = PairingSessionInfo(
        sessionId = sessionId,
        method = method,
        owner = owner,
        ttl = ttl,
        expiresAt = expiresAt,
        timing = timing,
        startedAtMs = startedAtMs
    )

    private fun pairedMessage(outcome: PairingUseCase.Outcome): String =
        "paired serial=${outcome.serial} softwareSn=${outcome.softwareSn} " +
            "replaced=${outcome.replaced} appKeyId=${outcome.appKeyId} " +
            "tlsPin=${if (outcome.tlsSpkiSha256.isBlank()) "missing" else "saved"} " +
            "host=${outcome.host}:${outcome.port}"

    private fun outcomeResult(
        outcome: PairingUseCase.Outcome,
        method: String,
        sessionId: String
    ): PairingOperationResult = PairingOperationResult(
        ok = true,
        source = PairingOwner.COMMAND,
        message = pairedMessage(outcome),
        method = method,
        sessionId = sessionId,
        serial = outcome.serial,
        softwareSn = outcome.softwareSn,
        replaced = outcome.replaced,
        appKeyId = outcome.appKeyId,
        tlsPin = outcome.tlsSpkiSha256,
        host = outcome.host,
        port = outcome.port,
        atMs = clock()
    )

    private fun launchPairingJob(
        job: String,
        allowActiveSession: Boolean = false,
        failurePrefix: String,
        cancelMessage: String = "pair cancelled",
        failureContext: () -> FailureContext = { FailureContext() },
        canceledResult: Boolean = false,
        onFailure: (Throwable) -> Unit = {},
        action: suspend () -> PairingOperationResult
    ): CommandReply {
        if (!coordinator.tryBegin(PairingOwner.COMMAND, job, allowActiveSession)) {
            return busyReply()
        }
        scope.launch {
            val started = clock()
            try {
                val result = action()
                coordinator.publishResult(
                    result.copy(
                        source = PairingOwner.COMMAND,
                        atMs = result.atMs.takeIf { it > 0L } ?: clock()
                    )
                )
            } catch (e: CancellationException) {
                val ctx = failureContext()
                coordinator.publishResult(
                    PairingOperationResult(
                        ok = false,
                        source = PairingOwner.COMMAND,
                        message = cancelMessage,
                        method = ctx.method,
                        sessionId = ctx.sessionId,
                        canceled = canceledResult,
                        atMs = clock()
                    )
                )
                throw e
            } catch (e: Throwable) {
                onFailure(e)
                val ctx = failureContext()
                val failure = e as? PairingFailure
                coordinator.publishResult(
                    PairingOperationResult(
                        ok = false,
                        source = PairingOwner.COMMAND,
                        message = pairFailure(failurePrefix, e),
                        method = ctx.method,
                        sessionId = ctx.sessionId,
                        canceled = canceledResult,
                        code = failure?.code,
                        remainingSeconds = failure?.remainingSeconds,
                        remainingAttempts = failure?.remainingAttempts,
                        atMs = clock()
                    )
                )
            } finally {
                coordinator.finish()
                log("$job took ${clock() - started} ms")
            }
        }
        return CommandReply.ok("accepted job=$job; poll: pair status")
    }

    private fun pairStart(): CommandReply = launchPairingJob(
        job = "pair-start",
        failurePrefix = "pair start failed"
    ) {
        val session = backend.startCodePairing()
        coordinator.bindSession(session.toInfo(PairingOwner.COMMAND, clock()))
        PairingOperationResult(
            ok = true,
            source = PairingOwner.COMMAND,
            message = "session=${session.sessionId} method=${session.method} ttl=${session.ttl}s",
            method = session.method,
            sessionId = session.sessionId,
            atMs = clock()
        )
    }

    private fun pairSubmit(rest: List<String>): CommandReply {
        val raw = rest.singleOrNull() ?: throw CommandBadArgs("用法: pair submit <6位码>")
        val code = PairingCode.normalize(raw)
            ?: throw CommandBadArgs("配对码必须是 6 位数字")
        if (coordinator.isBusy()) return busyReply()
        val active = coordinator.activeSession()
        if (active == null || active.owner != PairingOwner.COMMAND || active.method != "code") {
            throw CommandBadArgs("没有进行中的配对会话；先执行 pair start")
        }
        return launchPairingJob(
            job = "pair-submit",
            allowActiveSession = true,
            failurePrefix = "pair failed",
            failureContext = { FailureContext(active.method, active.sessionId) }
        ) {
            val outcome = backend.submitCode(active.sessionId, code)
            coordinator.clearSession(active.sessionId)
            outcomeResult(outcome, active.method, active.sessionId)
        }
    }

    private fun pairColorStart(): CommandReply = launchPairingJob(
        job = "pair-color-start",
        failurePrefix = "pair color start failed"
    ) {
        val session = backend.startColorPairing()
        coordinator.bindSession(session.toInfo(PairingOwner.COMMAND, clock()))
        PairingOperationResult(
            ok = true,
            source = PairingOwner.COMMAND,
            message = "session=${session.sessionId} method=${session.method} ttl=${session.ttl}s",
            method = session.method,
            sessionId = session.sessionId,
            atMs = clock()
        )
    }

    private fun parseColorSequence(rest: List<String>): List<String> {
        if (rest.isEmpty()) {
            throw CommandBadArgs(
                "用法: pair color submit <颜色序列>（如: red yellow blue green | r y b g | RYBG）"
            )
        }
        return PairingColors.parseSequence(rest)
            ?: throw CommandBadArgs(
                "颜色序列必须恰好 4 个: red/yellow/blue/green、r/y/b/g 或 4 字母缩写（如 RYBG）"
            )
    }

    private fun currentColorSession(
        requireCommandOwned: Boolean
    ): PairingSessionInfo {
        val active = coordinator.activeSession()
        val valid = active != null && active.method == "color" &&
            (!requireCommandOwned || active.owner == PairingOwner.COMMAND)
        if (!valid) {
            throw CommandBadArgs("没有进行中的灯色配对会话；先执行 pair color start")
        }
        return active!!
    }

    private fun pairColorSubmit(rest: List<String>): CommandReply {
        val colors = parseColorSequence(rest)
        if (coordinator.isBusy()) return busyReply()
        val active = currentColorSession(requireCommandOwned = true)
        return launchPairingJob(
            job = "pair-color-submit",
            allowActiveSession = true,
            failurePrefix = "pair color submit failed",
            failureContext = { FailureContext(active.method, active.sessionId) },
            onFailure = { error ->
                // 颜色错误可重试，保留会话；终止错误与界面一致清理本地会话。
                if (isTerminal(error)) coordinator.clearSession(active.sessionId)
            }
        ) {
            val outcome = backend.submitColors(active.sessionId, colors)
            coordinator.clearSession(active.sessionId)
            outcomeResult(outcome, active.method, active.sessionId)
        }
    }

    private fun pairColorReplay(): CommandReply {
        if (coordinator.isBusy()) return busyReply()
        val active = currentColorSession(requireCommandOwned = false)
        return launchPairingJob(
            job = "pair-color-replay",
            allowActiveSession = true,
            failurePrefix = "pair color replay failed",
            failureContext = { FailureContext(active.method, active.sessionId) },
            onFailure = { error ->
                if (isTerminal(error)) coordinator.clearSession(active.sessionId)
            }
        ) {
            val timing = backend.replayColor(active.sessionId)
            PairingOperationResult(
                ok = true,
                source = PairingOwner.COMMAND,
                message = "replayed session=${active.sessionId} method=${active.method} " +
                    "prepare=${timing.prepareS}s count=${timing.count}",
                method = active.method,
                sessionId = active.sessionId,
                atMs = clock()
            )
        }
    }

    private fun pairColorCancel(): CommandReply {
        if (coordinator.isBusy()) return busyReply()
        val active = currentColorSession(requireCommandOwned = false)
        return launchPairingJob(
            job = "pair-color-cancel",
            allowActiveSession = true,
            failurePrefix = "pair color cancel failed",
            cancelMessage = "pair-color-cancel cancelled",
            failureContext = { FailureContext(active.method, active.sessionId) },
            canceledResult = true
        ) {
            try {
                backend.cancelPairing(active.sessionId)
            } finally {
                coordinator.clearSession(active.sessionId)
            }
            PairingOperationResult(
                ok = true,
                source = PairingOwner.COMMAND,
                message = "canceled session=${active.sessionId} method=${active.method}",
                method = active.method,
                sessionId = active.sessionId,
                canceled = true,
                atMs = clock()
            )
        }
    }

    private fun pairStatus(): CommandReply {
        val snapshot = coordinator.snapshot()
        snapshot.busy?.let { busy ->
            val ageMs = (clock() - busy.startedAtMs).coerceAtLeast(0L)
            val age = ageMs / 1000.0
            return CommandReply.busy(String.format(Locale.ROOT, "running age=%.1fs", age))
        }
        val result = snapshot.lastResult ?: return CommandReply.ok("idle")
        val body = statusBody(result)
        return if (result.ok) CommandReply.ok(body) else CommandReply.failed(body)
    }

    private fun statusBody(result: PairingOperationResult): String {
        if (result.source == PairingOwner.COMMAND) return result.message
        return buildString {
            append(result.message)
            if (!result.canceled && !result.message.contains("paired serial=")) {
                result.serial?.let { serial ->
                    append(" paired serial=").append(serial)
                    append(" softwareSn=").append(result.softwareSn ?: "-")
                    result.replaced?.let { append(" replaced=").append(it) }
                    result.appKeyId?.let { append(" appKeyId=").append(it) }
                    append(" tlsPin=").append(if (result.tlsPin.isNullOrBlank()) "missing" else "saved")
                    result.host?.let { append(" host=").append(it).append(':').append(result.port ?: 0) }
                }
            }
            if (result.canceled) appendKeyIfAbsent("canceled", "1")
            appendKeyIfAbsent("method", result.method)
            appendKeyIfAbsent("session", result.sessionId)
            appendKeyIfAbsent("code", result.code)
            result.remainingSeconds?.let { append(" remaining=${it}s") }
            result.remainingAttempts?.let { append(" remaining_attempts=$it") }
        }
    }

    private fun StringBuilder.appendKeyIfAbsent(key: String, value: String?) {
        if (value == null) return
        if (!contains("$key=")) append(' ').append(key).append('=').append(value)
    }

    // ==================== 机器人/设备管理 ====================

    private fun runImmediate(job: String, action: () -> CommandReply): CommandReply {
        if (!coordinator.tryBegin(PairingOwner.COMMAND, job, allowActiveSession = true)) {
            return busyReply()
        }
        return try {
            action()
        } finally {
            coordinator.finish()
        }
    }

    private fun bindingSummary(binding: RobotBindingStore.Binding): String =
        "serial=${binding.serial.ifBlank { "-" }} " +
            "softwareSn=${binding.softwareSn.ifBlank { "-" }} " +
            "host=${binding.host} port=${binding.port} " +
            "tlsPin=${if (binding.tlsSpkiSha256.isBlank()) "missing" else "saved"}"

    private fun pairRobots(): CommandReply = runImmediate("pair-robots") {
        val bindings = backend.bindings()
        if (bindings.isEmpty()) {
            return@runImmediate CommandReply.ok("count=0 active=none")
        }
        val activeKey = RobotBindingStore.bindingKey(backend.activeBinding() ?: bindings.first())
        CommandReply.ok(buildString {
            append("count=").append(bindings.size).append(" active=").append(activeKey)
            bindings.forEach { binding ->
                append('\n')
                append("robot active=")
                    .append(if (RobotBindingStore.bindingKey(binding) == activeKey) "1" else "0")
                    .append(' ').append(bindingSummary(binding))
            }
        })
    }

    private fun pairSelect(rest: List<String>): CommandReply {
        val ref = rest.singleOrNull() ?: throw CommandBadArgs("用法: pair select <serial|host>")
        return runImmediate("pair-select") {
            val selected = backend.selectBinding(ref)
                ?: throw CommandBadArgs("未找到已绑定机器人: $ref")
            onSessionChanged()
            CommandReply.ok("selected ${bindingSummary(selected)}")
        }
    }

    private fun pairUnbind(rest: List<String>): CommandReply {
        val ref = rest.singleOrNull() ?: throw CommandBadArgs("用法: pair unbind <serial|host>")
        return runImmediate("pair-unbind") {
            if (!backend.removeBinding(ref)) throw CommandBadArgs("未找到已绑定机器人: $ref")
            onSessionChanged()
            val remaining = backend.bindings()
            CommandReply.ok("unbound=$ref remaining=${remaining.size} appKeyPreserved=1")
        }
    }

    private fun resolveRobotBinding(flag: String?): RobotBindingStore.Binding {
        val target = if (flag != null) {
            backend.findBinding(flag) ?: throw CommandBadArgs("未找到已绑定机器人: $flag")
        } else {
            backend.activeBinding()
                ?: throw CommandNotReady("当前没有已绑定机器人；先配对或 pair select")
        }
        return target
    }

    private fun pairDevices(rest: List<String>): CommandReply {
        val args = CmdArgs.parse(rest, setOf("robot"))
        if (args.positional.isNotEmpty()) {
            throw CommandBadArgs("多余参数: ${args.positional.joinToString(" ")}")
        }
        val target = resolveRobotBinding(args.flag("robot"))
        return launchPairingJob(
            job = "pair-devices",
            allowActiveSession = true,
            failurePrefix = "pair-devices failed",
            cancelMessage = "pair-devices cancelled"
        ) {
            val apps = backend.listPairedDevices(target)
            val ownKey = backend.appKeyId()
            PairingOperationResult(
                ok = true,
                source = PairingOwner.COMMAND,
                message = buildString {
                    append("robot=").append(target.serial.ifBlank { "${target.host}:${target.port}" })
                        .append(" host=").append(target.host).append(':').append(target.port)
                        .append(" count=").append(apps.size)
                    apps.forEach { app ->
                        append('\n')
                        append("device appKeyId=").append(app.appKeyId)
                            .append(" name=").append(app.deviceName.ifBlank { "-" })
                            .append(" state=").append(if (app.revoked) "revoked" else "active")
                            .append(" current=").append(if (app.appKeyId == ownKey) "1" else "0")
                    }
                },
                atMs = clock()
            )
        }
    }

    private fun pairRevoke(rest: List<String>): CommandReply {
        val args = CmdArgs.parse(rest, setOf("robot"))
        val appKeyId = args.positional.singleOrNull()
            ?: throw CommandBadArgs("用法: pair revoke <appKeyId> [--robot <serial|host>]")
        val target = resolveRobotBinding(args.flag("robot"))
        return launchPairingJob(
            job = "pair-revoke",
            allowActiveSession = true,
            failurePrefix = "pair-revoke failed",
            cancelMessage = "pair-revoke cancelled"
        ) {
            val revoked = backend.revokePairedDevice(appKeyId, target)
            PairingOperationResult(
                ok = true,
                source = PairingOwner.COMMAND,
                message = "revoked appKeyId=${revoked?.appKeyId ?: appKeyId} " +
                    "state=${if (revoked?.revoked == true) "revoked" else "unknown"} " +
                    "robot=${target.serial.ifBlank { "${target.host}:${target.port}" }} " +
                    "current=${if (appKeyId == backend.appKeyId()) 1 else 0}",
                atMs = clock()
            )
        }
    }
}
