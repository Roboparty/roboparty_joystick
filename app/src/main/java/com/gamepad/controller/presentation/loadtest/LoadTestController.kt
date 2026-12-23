// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.loadtest

import android.content.Context
import android.content.Intent
import android.util.Log
import com.gamepad.controller.command.CommandBadArgs
import com.gamepad.controller.command.CommandReply
import com.gamepad.controller.presentation.MainActivity
import com.gamepad.controller.presentation.stage.AndroidDeviceCapabilityProbe
import com.gamepad.controller.presentation.stage.DeviceCapabilities
import com.gamepad.controller.presentation.stage.QualityTier
import com.gamepad.controller.presentation.stage.StageLifecycle
import com.gamepad.controller.presentation.stage.StageQualityPolicy
import com.gamepad.controller.presentation.stage.StageStats
import com.gamepad.controller.presentation.stage.RobotStage
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

data class LoadTestUiState(
    val visible: Boolean = false,
    val config: LoadTestConfig = LoadTestConfig(),
    val capabilities: DeviceCapabilities? = null,
    val tier: QualityTier? = null,
    val sampling: Boolean = false,
    val revision: Int = 0,
    val status: String = "idle"
)

/**
 * 隐藏渲染负载测试控制器：默认关闭，广播命令启停/配置/采样。
 * 它在主线程之外维护 4Hz 指标快照、自动画质降档和多设备能力探测。
 */
@Singleton
class LoadTestController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val appScope: CoroutineScope
) {
    private val _state = kotlinx.coroutines.flow.MutableStateFlow(LoadTestUiState())
    val state: kotlinx.coroutines.flow.StateFlow<LoadTestUiState> = _state

    /** 4Hz 指标快照单独成流，避免每次刷新触发整页/壳层重组。 */
    private val _snapshot = kotlinx.coroutines.flow.MutableStateFlow(LoadTestSnapshot())
    val snapshot: kotlinx.coroutines.flow.StateFlow<LoadTestSnapshot> = _snapshot

    private val systemReader = LoadTestSystemReader(context)
    private val monitorLock = Any()

    @Volatile
    private var boundStage: RobotStage? = null

    @Volatile
    private var uiStatsProvider: (() -> UiFrameStats?)? = null

    private var monitorJob: Job? = null
    @Volatile
    private var runtimeDegradedTierKey: String? = null

    // monitor 内部状态
    private var prevRevision = -1
    private var prevStageFrames = 0L
    private var prevStageNs = 0L
    private var readySettleTicks = 0
    private var lowFpsTicks = 0
    private var startedRevision = -1
    private var lastLogNs = 0L

    fun bindStage(stage: RobotStage?) {
        boundStage = stage
    }

    fun bindUiProvider(provider: (() -> UiFrameStats?)?) {
        uiStatsProvider = provider
    }

    fun start(rest: List<String>): CommandReply {
        val caps = probeCapabilities()
        val cfg = try {
            LoadTestConfig.applyArgs(_state.value.config, rest)
        } catch (e: IllegalArgumentException) {
            throw CommandBadArgs(e.message ?: "bad loadtest args")
        }
        val tier = cfg.resolveTier(caps)
        runtimeDegradedTierKey = null
        synchronized(monitorLock) {
            prevRevision = -1
            startedRevision = -1
            readySettleTicks = 0
            lowFpsTicks = 0
        }
        val base = baseSnapshot(cfg, tier, caps, "starting")
        _snapshot.value = base
        val next = _state.value.copy(
            visible = true,
            config = cfg,
            capabilities = caps,
            tier = tier,
            sampling = true,
            revision = _state.value.revision + 1,
            status = "starting"
        )
        _state.value = next
        startMonitor()
        val launch = bringToFront()
        Log.i(TAG, "LOADTEST_START ${cfg.describe(tier)} caps=${caps.summary} launch=$launch")
        return CommandReply.ok("started visible=1 launch=$launch ${cfg.describe(tier)} caps=${caps.summary}")
    }

    fun configure(rest: List<String>): CommandReply {
        if (rest.isEmpty()) throw CommandBadArgs("用法: loadtest config key=value ...")
        val caps = _state.value.capabilities ?: probeCapabilities()
        val cfg = try {
            LoadTestConfig.applyArgs(_state.value.config, rest)
        } catch (e: IllegalArgumentException) {
            throw CommandBadArgs(e.message ?: "bad loadtest args")
        }
        val tier = cfg.resolveTier(caps)
        runtimeDegradedTierKey = null
        synchronized(monitorLock) {
            prevRevision = -1
            startedRevision = -1
            readySettleTicks = 0
            lowFpsTicks = 0
        }
        val visible = _state.value.visible
        val base = baseSnapshot(cfg, tier, caps, if (visible) "starting" else "idle")
        _snapshot.value = base
        _state.value = _state.value.copy(
            config = cfg,
            capabilities = caps,
            tier = tier,
            revision = if (visible) _state.value.revision + 1 else _state.value.revision,
            status = if (visible) "starting" else "idle"
        )
        Log.i(TAG, "LOADTEST_CONFIG ${cfg.describe(tier)}")
        return CommandReply.ok("configured ${cfg.describe(tier)}")
    }

    fun pause(): CommandReply {
        val cfg = _state.value.config.copy(paused = true)
        _snapshot.update { it.copy(paused = true) }
        _state.value = _state.value.copy(
            config = cfg,
            status = if (_state.value.visible) "paused" else _state.value.status
        )
        if (_state.value.visible) boundStage?.sendCommand("pause")
        Log.i(TAG, "LOADTEST_PAUSE")
        return CommandReply.ok("paused=1 3d=paused")
    }

    fun resume(): CommandReply {
        val cfg = _state.value.config.copy(paused = false)
        _snapshot.update { it.copy(paused = false) }
        _state.value = _state.value.copy(
            config = cfg,
            status = if (_state.value.visible) "running" else _state.value.status
        )
        if (_state.value.visible) boundStage?.sendCommand("resume")
        Log.i(TAG, "LOADTEST_RESUME")
        return CommandReply.ok("paused=0 3d=resumed")
    }

    fun stop(): CommandReply {
        if (!_state.value.visible) return CommandReply.ok("already stopped")
        boundStage?.sendCommand("stop")
        logSampleSnapshot()
        synchronized(monitorLock) {
            lowFpsTicks = 0
            readySettleTicks = 0
            prevRevision = -1
            startedRevision = -1
        }
        monitorJob?.cancel()
        monitorJob = null
        _state.value = _state.value.copy(
            visible = false,
            sampling = false,
            status = "idle",
            revision = _state.value.revision + 1
        )
        Log.i(TAG, "LOADTEST_STOP")
        return CommandReply.ok("stopped visible=0")
    }

    fun sample(): CommandReply {
        val st = _state.value
        if (!st.visible) return CommandReply.ok("visible=0 sampling=0")
        boundStage?.sendCommand("snapshot")
        val snap = _snapshot.value
        Log.i(TAG, "SAMPLE ${snap.sampleLine()}")
        logUiJank()
        return CommandReply.ok(snap.sampleLine())
    }

    fun status(): CommandReply {
        val st = _state.value
        val tier = st.tier
        val cfgText = if (tier != null) st.config.describe(tier) else st.config.label
        val caps = st.capabilities?.summary ?: "capabilities=unknown"
        return CommandReply.ok(
            "visible=${if (st.visible) 1 else 0} sampling=${if (st.sampling) 1 else 0} " +
                "status=${st.status} $cfgText\n$caps\n${_snapshot.value.sampleLine()}"
        )
    }

    private fun probeCapabilities(): DeviceCapabilities =
        runCatching { AndroidDeviceCapabilityProbe.probe(context) }.getOrElse { t ->
            Log.w(TAG, "capability probe failed: ${t.message}")
            DeviceCapabilities(fallbacks = listOf("probe_failed"))
        }

    private fun bringToFront(): String {
        return try {
            val intent = Intent(context, MainActivity::class.java).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            )
            context.startActivity(intent)
            "requested"
        } catch (t: Throwable) {
            Log.w(TAG, "bringToFront failed: ${t.message}")
            "failed:${t.javaClass.simpleName}"
        }
    }

    private fun baseSnapshot(
        config: LoadTestConfig,
        tier: QualityTier,
        caps: DeviceCapabilities?,
        status: String
    ): LoadTestSnapshot = LoadTestSnapshot(
        timestampMs = System.currentTimeMillis(),
        stageReady = false,
        paused = config.paused,
        bench = config.jointHz > 0 || config.controlEnabled,
        tierKey = tier.key,
        tierLabel = tier.label,
        scene = config.scene.key,
        targetFps = config.targetFps,
        qualityText = formatQualityText(
            scene = config.scene.key,
            targetFps = config.targetFps,
            hudEnabled = config.hud,
            paused = config.paused,
            tierKey = tier.key,
            tierLabel = tier.label,
            scale = tier.renderScale,
            msaa = tier.msaa,
            shadow = tier.shadow,
            background = tier.background,
            controlEnabled = config.controlEnabled,
            controlHz = config.controlHz,
            inputEnabled = config.inputEnabled,
            inputHz = config.inputHz,
            comm = config.commEnabled,
            jointHz = config.jointHz,
            renderNice = config.renderNice,
            cpuMask = config.renderCpuMask
        ),
        capabilities = caps,
        status = status
    )

    private fun startMonitor() {
        monitorJob?.cancel()
        monitorJob = appScope.launch {
            while (isActive) {
                val st = _state.value
                if (!st.visible) break
                runCatching { monitorTick() }.onFailure { t ->
                    Log.w(TAG, "monitor tick failed: ${t.message}")
                }
                delay(SAMPLE_INTERVAL_MS)
            }
        }
    }

    private fun monitorTick() {
        val st = _state.value
        if (!st.visible) return
        val stage = boundStage
        val stageStats: StageStats = runCatching { stage?.refreshStats() }.getOrNull()
            ?: stage?.stats?.value
            ?: StageStats()
        val system = systemReader.sample(stageStats.gpuPct)
        val ui = uiStatsProvider?.invoke() ?: UiFrameStats()
        val nowNs = System.nanoTime()
        val lifecycle = runCatching { stage?.lifecycle?.value }.getOrNull() ?: StageLifecycle.IDLE
        val stageRevision = runCatching { stage?.config?.value?.configRevision }.getOrNull() ?: -1
        val ready = lifecycle == StageLifecycle.READY && stageRevision == st.revision
        val paused = st.config.paused || stageStats.paused

        var fps3d = 0.0
        var frameMs = 0.0
        var displayMs = stageStats.displayIntervalMs
        synchronized(monitorLock) {
            if (st.revision != prevRevision) {
                prevRevision = st.revision
                prevStageFrames = stageStats.framesRendered
                prevStageNs = nowNs
                readySettleTicks = 0
                lowFpsTicks = 0
            } else if (prevStageNs > 0) {
                val dt = (nowNs - prevStageNs) / 1e9
                val df = stageStats.framesRendered - prevStageFrames
                if (dt > 0.05 && ready && !paused && df > 0) {
                    fps3d = df / dt
                    frameMs = 1000.0 / fps3d
                }
                prevStageFrames = stageStats.framesRendered
                prevStageNs = nowNs
            }
            if (paused) {
                fps3d = 0.0
                frameMs = 0.0
                displayMs = 0.0
            } else if (ready && stageStats.burstFps > 0.0) {
                // 原生 burst 平均直接反映渲染器实际输出帧率（与原生 STATS 一致）。
                fps3d = stageStats.burstFps
                frameMs = stageStats.burstAvgMs.takeIf { it > 0.0 } ?: (1000.0 / fps3d)
                displayMs = stageStats.displayIntervalMs
            }
        }

        val tier = st.tier ?: st.config.resolveTier(st.capabilities ?: DeviceCapabilities())
        val status = when {
            !ready -> if (lifecycle == StageLifecycle.FAILED) "failed" else "starting"
            paused -> "paused"
            else -> "running"
        }
        val snap = LoadTestSnapshot(
            timestampMs = System.currentTimeMillis(),
            stageReady = ready,
            paused = paused,
            bench = stageStats.bench || st.config.controlEnabled || st.config.jointHz > 0,
            threeDFps = fps3d,
            threeDFrameMs = frameMs,
            threeDDisplayMs = displayMs,
            twoDFps = ui.fps,
            twoDFrameMs = ui.avgMs,
            twoDP95Ms = ui.p95Ms,
            gpuPct = system.gpuPct,
            gpuEstimated = system.gpuEstimated,
            gpuClockMhz = system.gpuClockMhz,
            cpuPct = system.cpuPct,
            cpuIsAppFallback = system.cpuIsAppFallback,
            processCpuPct = system.processCpuPct,
            pssKb = system.pssKb,
            battery = system.battery,
            jointHz = if (stageStats.jointHz > 0) stageStats.jointHz else st.config.jointHz,
            jointRxHz = stageStats.jointRxHz,
            jointDecodeAvgUs = stageStats.jointDecodeAvgUs,
            jointApplyAvgUs = stageStats.jointApplyAvgUs,
            ctrlP99Ms = stageStats.ctrlIntervalMs,
            ctrlLateP99Ms = stageStats.ctrlLateMs,
            ctrlMissed1ms = 0,
            inputP99Ms = stageStats.inputIntervalMs,
            inputToPacketP99Ms = stageStats.inputToPacketMs,
            threads = system.threads,
            tierKey = tier.key,
            tierLabel = tier.label,
            scene = st.config.scene.key,
            targetFps = st.config.targetFps,
            qualityText = formatQualityText(
                scene = st.config.scene.key,
                targetFps = st.config.targetFps,
                hudEnabled = st.config.hud,
                paused = paused,
                tierKey = tier.key,
                tierLabel = tier.label,
                scale = tier.renderScale,
                msaa = tier.msaa,
                shadow = tier.shadow,
                background = tier.background,
                controlEnabled = st.config.controlEnabled,
                controlHz = st.config.controlHz,
                inputEnabled = st.config.inputEnabled,
                inputHz = st.config.inputHz,
                comm = st.config.commEnabled,
                jointHz = st.config.jointHz,
                renderNice = st.config.renderNice,
                cpuMask = st.config.renderCpuMask
            ),
            capabilities = st.capabilities,
            status = status
        )
        _snapshot.value = snap
        if (st.status != status) {
            _state.value = st.copy(status = status)
        }

        if (nowNs - lastLogNs >= LOG_INTERVAL_NS) {
            lastLogNs = nowNs
            Log.i(TAG, "HUDSTAT ${snap.sampleLine()}")
            val b = snap.battery
            Log.i(
                TAG,
                String.format(
                    Locale.US,
                    "POWER discharging=%b status=%d plugged=%b level=%d tempC=%.1f voltageV=%.3f currentMa=%.0f powerW=%.2f wording=%s state=%s source=%s",
                    b.discharging, b.statusCode, b.plugged, b.socPercent, b.temperatureC,
                    b.voltageV, b.currentMa, b.powerW, b.powerWording, b.stateWording, b.source
                )
            )
        }

        // 首帧 READY（且新配置已真正 attach）后下发采样 start + 初始 pause/resume。
        // sendCommand 在 renderer 尚在 detach/attach 竞争窗口时可能返回 false，失败则下个 tick 重试。
        if (ready && startedRevision != st.revision) {
            if (paused) boundStage?.sendCommand("pause") else boundStage?.sendCommand("resume")
            val started = boundStage?.sendCommand("start") == true
            if (started) {
                startedRevision = st.revision
                Log.i(TAG, "LOADTEST_READY revision=${st.revision} scene=${st.config.scene.key} tier=${tier.key}")
            }
        }

        // 运行时帧时间自动降档：连续低帧窗口后按 分辨率->MSAA->阴影->背景 顺序降档
        if (ready && !paused && st.config.autoDegrade) {
            var downgradeTo: QualityTier? = null
            var currentTier: QualityTier? = null
            synchronized(monitorLock) {
                readySettleTicks++
                if (readySettleTicks > READY_SETTLE_TICKS && fps3d > 0.0) {
                    if (StageQualityPolicy.isBelowBudget(fps3d, st.config.targetFps)) {
                        lowFpsTicks++
                        if (StageQualityPolicy.shouldDowngrade(lowFpsTicks)) {
                            val next = StageQualityPolicy.nextLower(tier)
                            if (next != null) {
                                currentTier = tier
                                downgradeTo = next
                                lowFpsTicks = 0
                                readySettleTicks = 0
                                prevRevision = -1
                            } else {
                                lowFpsTicks = 0
                            }
                        }
                    } else {
                        lowFpsTicks = 0
                    }
                }
            }
            val from = currentTier
            val to = downgradeTo
            if (from != null && to != null) {
                runtimeDegradedTierKey = to.key
                synchronized(monitorLock) { startedRevision = -1 }
                _state.update {
                    it.copy(
                        tier = to,
                        revision = it.revision + 1,
                        status = "starting"
                    )
                }
                _snapshot.update { current ->
                    current.copy(
                        tierKey = to.key,
                        tierLabel = to.label,
                        status = "starting",
                        qualityText = formatQualityText(
                            scene = st.config.scene.key,
                            targetFps = st.config.targetFps,
                            hudEnabled = st.config.hud,
                            paused = st.config.paused,
                            tierKey = to.key,
                            tierLabel = to.label,
                            scale = to.renderScale,
                            msaa = to.msaa,
                            shadow = to.shadow,
                            background = to.background,
                            controlEnabled = st.config.controlEnabled,
                            controlHz = st.config.controlHz,
                            inputEnabled = st.config.inputEnabled,
                            inputHz = st.config.inputHz,
                            comm = st.config.commEnabled,
                            jointHz = st.config.jointHz,
                            renderNice = st.config.renderNice,
                            cpuMask = st.config.renderCpuMask
                        )
                    )
                }
                Log.i(
                    TAG,
                    String.format(
                        Locale.US,
                        "QUALITY_DOWNGRADE from=%s to=%s observedFps=%.2f target=%d",
                        from.key, to.key, fps3d, st.config.targetFps
                    )
                )
            }
        } else {
            synchronized(monitorLock) {
                readySettleTicks = 0
                lowFpsTicks = 0
            }
        }
    }

    private fun logSampleSnapshot() {
        val snap = _snapshot.value
        Log.i(TAG, "SAMPLE ${snap.sampleLine()}")
        logUiJank()
    }

    private fun logUiJank() {
        val ui = uiStatsProvider?.invoke() ?: return
        Log.i(
            TAG,
            String.format(
                Locale.US,
                "UIJANK {\"n\":%d,\"fps\":%.2f,\"avgMs\":%.3f,\"p95\":%.3f,\"p99\":%.3f,\"max\":%.3f,\"over33\":%d}",
                ui.n, ui.fps, ui.avgMs, ui.p95Ms, ui.p99Ms, ui.maxMs, ui.over33
            )
        )
    }

    private companion object {
        const val TAG = "LoadTest"
        const val SAMPLE_INTERVAL_MS = 500L
        const val LOG_INTERVAL_NS = 2_000_000_000L
        const val READY_SETTLE_TICKS = 3
    }
}
