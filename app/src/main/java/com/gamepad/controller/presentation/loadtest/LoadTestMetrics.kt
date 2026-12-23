// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.loadtest

import com.gamepad.controller.presentation.stage.DeviceCapabilities
import java.util.Locale

// ==================== 纯解析/计算（JVM 可测） ====================

data class CpuStatSnapshot(val totalTicks: Long, val idleTicks: Long, val cpuCount: Int)

/** 解析 /proc/stat 首行（总 CPU）及 cpuN 行数量。 */
fun parseProcStat(text: String): CpuStatSnapshot? {
    val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
    val first = lines.firstOrNull { it.startsWith("cpu ") } ?: return null
    val fields = first.split(Regex("\\s+")).drop(1).mapNotNull { it.toLongOrNull() }
    if (fields.size < 4) return null
    val total = fields.take(8).sum()
    val idle = fields[3] + (fields.getOrNull(4) ?: 0L)
    val cpuCount = lines.count { Regex("^cpu\\d+\\s").containsMatchIn(it) }
    return CpuStatSnapshot(totalTicks = total, idleTicks = idle, cpuCount = cpuCount)
}

data class ProcTicks(val comm: String, val totalTicks: Long)

/** 解析 /proc/<pid>/stat 或 /proc/self/task/<tid>/stat 的 utime+stime。 */
fun parseProcPidStat(text: String): ProcTicks? {
    val line = text.trim()
    if (line.isEmpty()) return null
    val lp = line.indexOf('(')
    val rp = line.lastIndexOf(')')
    if (lp < 0 || rp <= lp) return null
    val comm = line.substring(lp + 1, rp)
    val fields = line.substring(rp + 1).trim().split(Regex("\\s+"))
    if (fields.size < 13) return null
    // fields[0] = state (field 3), utime = field 14 -> index 11, stime = field 15 -> index 12
    val utime = fields[11].toLongOrNull() ?: return null
    val stime = fields[12].toLongOrNull() ?: return null
    return ProcTicks(comm = comm, totalTicks = utime + stime)
}

fun parseSmapsRollupPssKb(text: String): Int? =
    Regex("""Pss:\s+(\d+)\s+kB""").find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()

fun parseVmRssKb(text: String): Int? =
    Regex("""VmRSS:\s+(\d+)\s+kB""").find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()

fun parseFirstInt(text: String): Int? =
    Regex("""-?\d+""").find(text)?.value?.toIntOrNull()

data class BatteryMetrics(
    val socPercent: Int = -1,
    val temperatureC: Double = -1.0,
    val voltageV: Double = -1.0,
    val currentMa: Double = -1.0,
    val powerW: Double = -1.0,
    val discharging: Boolean = false,
    val plugged: Boolean = false,
    val charging: Boolean = false,
    val statusCode: Int = -1,
    val source: String = ""
) {
    /** 插电时只是电池净功率，不能当整机功耗；放电时近似整机功耗。 */
    val powerWording: String get() = if (discharging) "整机" else "电池净"

    val stateWording: String
        get() = when {
            discharging -> "放电"
            charging -> "充电"
            plugged -> "插电"
            else -> "状态未知"
        }
}

const val BATTERY_STATUS_CHARGING = 2
const val BATTERY_STATUS_DISCHARGING = 3
const val BATTERY_STATUS_NOT_CHARGING = 4
const val BATTERY_STATUS_FULL = 5

/** 根据 BatteryManager/电量计读数计算电压、电流、功率与插电/放电措辞。 */
fun computeBatteryMetrics(
    levelPercent: Int = -1,
    temperatureTenthsC: Int = 0,
    voltageUv: Long = 0L,
    currentRaw: Long? = null,
    statusCode: Int = -1,
    plugged: Int = -1,
    source: String = ""
): BatteryMetrics {
    val discharging = plugged == 0 || statusCode == BATTERY_STATUS_DISCHARGING ||
        statusCode == BATTERY_STATUS_NOT_CHARGING
    val charging = !discharging && statusCode == BATTERY_STATUS_CHARGING
    val voltageV = if (voltageUv > 0) voltageUv / 1_000_000.0 else -1.0
    val currentMa = when {
        currentRaw == null || currentRaw == 0L || currentRaw == Long.MIN_VALUE ||
            currentRaw == Int.MIN_VALUE.toLong() -> -1.0
        kotlin.math.abs(currentRaw) >= 10_000L -> currentRaw / 1000.0 // µA -> mA
        else -> currentRaw.toDouble() // some kernels report mA
    }
    val powerW = if (voltageV > 0 && currentMa != -1.0 && !currentMa.isNaN()) {
        kotlin.math.abs(currentMa) / 1000.0 * voltageV
    } else -1.0
    val tempC = if (temperatureTenthsC != 0) temperatureTenthsC / 10.0 else -1.0
    return BatteryMetrics(
        socPercent = levelPercent,
        temperatureC = tempC,
        voltageV = voltageV,
        currentMa = currentMa,
        powerW = powerW,
        discharging = discharging,
        plugged = plugged > 0,
        charging = charging,
        statusCode = statusCode,
        source = source
    )
}

data class ThreadStat(val tid: Int, val name: String, val totalTicks: Long)
data class ThreadUsage(val name: String, val cpuPercent: Double)

fun parseThreadStats(files: Map<Int, String>): Map<Int, ThreadStat> {
    val out = LinkedHashMap<Int, ThreadStat>()
    for ((tid, text) in files) {
        val parsed = parseProcPidStat(text) ?: continue
        out[tid] = ThreadStat(tid, parsed.comm, parsed.totalTicks)
    }
    return out
}

fun computeThreadUsage(
    before: Map<Int, ThreadStat>,
    after: Map<Int, ThreadStat>,
    elapsedSeconds: Double,
    maxEntries: Int = 6
): List<ThreadUsage> {
    if (elapsedSeconds <= 0.0) return emptyList()
    val rows = mutableListOf<ThreadUsage>()
    for ((tid, b) in before) {
        val a = after[tid] ?: continue
        val deltaTicks = a.totalTicks - b.totalTicks
        if (deltaTicks <= 0) continue
        // Linux USER_HZ is 100 on Android.
        val pct = deltaTicks / 100.0 / elapsedSeconds * 100.0
        rows += ThreadUsage(name = a.name.ifBlank { b.name }, cpuPercent = pct)
    }
    return rows.sortedByDescending { it.cpuPercent }.take(maxEntries)
}

fun computeCpuPercent(before: CpuStatSnapshot?, after: CpuStatSnapshot?): Double? {
    if (before == null || after == null) return null
    val dt = after.totalTicks - before.totalTicks
    val di = after.idleTicks - before.idleTicks
    if (dt <= 0) return null
    return ((dt - di).toDouble() / dt * 100.0).coerceIn(0.0, 100.0)
}

fun computeProcessCpuPercent(
    beforeTicks: Long?,
    afterTicks: Long?,
    elapsedSeconds: Double
): Double? {
    if (beforeTicks == null || afterTicks == null || elapsedSeconds <= 0.0) return null
    val dt = afterTicks - beforeTicks
    if (dt < 0) return null
    return (dt / 100.0 / elapsedSeconds * 100.0).coerceIn(0.0, 999.0)
}

fun computeAppCpuPercent(deltaCpuMs: Long, elapsedMs: Double): Double? {
    if (elapsedMs <= 0.0 || deltaCpuMs < 0) return null
    return (deltaCpuMs / elapsedMs * 100.0).coerceIn(0.0, 999.0)
}

// ==================== HUD / 采样的纯状态 ====================

data class UiFrameStats(
    val n: Int = 0,
    val fps: Double = 0.0,
    val avgMs: Double = 0.0,
    val p95Ms: Double = 0.0,
    val p99Ms: Double = 0.0,
    val maxMs: Double = 0.0,
    val over33: Int = 0
)

fun computeUiFrameStats(intervalsNs: List<Long>): UiFrameStats {
    if (intervalsNs.isEmpty()) return UiFrameStats()
    val ms = intervalsNs.map { it / 1e6 }.sorted()
    val avg = ms.average()
    val fps = if (avg > 0) 1000.0 / avg else 0.0
    fun pct(p: Double): Double = ms[((ms.size - 1) * p).toInt().coerceIn(0, ms.size - 1)]
    return UiFrameStats(
        n = ms.size,
        fps = fps,
        avgMs = avg,
        p95Ms = pct(0.95),
        p99Ms = pct(0.99),
        maxMs = ms.last(),
        over33 = ms.count { it > 33.333 }
    )
}

data class LoadTestSnapshot(
    val timestampMs: Long = 0L,
    val stageReady: Boolean = false,
    val paused: Boolean = false,
    val bench: Boolean = false,
    val threeDFps: Double = 0.0,
    val threeDFrameMs: Double = 0.0,
    val threeDDisplayMs: Double = 0.0,
    val twoDFps: Double = 0.0,
    val twoDFrameMs: Double = 0.0,
    val twoDP95Ms: Double = 0.0,
    val gpuPct: Int = -1,
    val gpuEstimated: Boolean = false,
    val gpuClockMhz: Int = -1,
    val cpuPct: Int = -1,
    val cpuIsAppFallback: Boolean = false,
    val processCpuPct: Double = -1.0,
    val pssKb: Int = -1,
    val battery: BatteryMetrics = BatteryMetrics(),
    val jointHz: Int = 0,
    val jointRxHz: Double = 0.0,
    val jointDecodeAvgUs: Double = 0.0,
    val jointApplyAvgUs: Double = 0.0,
    val ctrlP99Ms: Double = 0.0,
    val ctrlLateP99Ms: Double = 0.0,
    val ctrlMissed1ms: Int = 0,
    val inputP99Ms: Double = 0.0,
    val inputToPacketP99Ms: Double = 0.0,
    val threads: List<ThreadUsage> = emptyList(),
    val tierKey: String = "",
    val tierLabel: String = "",
    val scene: String = "",
    val targetFps: Int = 60,
    val qualityText: String = "",
    val capabilities: DeviceCapabilities? = null,
    val status: String = ""
) {
    fun sampleLine(): String = buildString {
        append("scene=").append(scene)
        append(" tier=").append(tierKey)
        append(" fps_target=").append(targetFps)
        append(" hz=").append(String.format(Locale.US, "%.1f", jointRxHz))
        append(" 3d_fps=").append(String.format(Locale.US, "%.2f", threeDFps))
        append(" 3d_ms=").append(String.format(Locale.US, "%.2f", threeDFrameMs))
        append(" 3d_display_ms=").append(String.format(Locale.US, "%.2f", threeDDisplayMs))
        append(" 2d_fps=").append(String.format(Locale.US, "%.2f", twoDFps))
        append(" 2d_ms=").append(String.format(Locale.US, "%.2f", twoDFrameMs))
        append(" 2d_p95_ms=").append(String.format(Locale.US, "%.2f", twoDP95Ms))
        append(" gpu=").append(gpuPct).append(if (gpuEstimated) "*" else "")
        append(" gpu_mhz=").append(gpuClockMhz)
        append(" cpu=").append(cpuPct).append(if (cpuIsAppFallback) "app" else "")
        append(" proc_cpu=").append(String.format(Locale.US, "%.1f", processCpuPct))
        append(" pss_kb=").append(pssKb)
        append(" batt_soc=").append(battery.socPercent)
        append(" batt_temp_c=").append(String.format(Locale.US, "%.1f", battery.temperatureC))
        append(" batt_v=").append(String.format(Locale.US, "%.3f", battery.voltageV))
        append(" batt_ma=").append(String.format(Locale.US, "%.0f", battery.currentMa))
        append(" batt_w=").append(String.format(Locale.US, "%.2f", battery.powerW))
        append(" batt_word=").append(battery.powerWording)
        append(" batt_state=").append(battery.stateWording)
        append(" joint_hz=").append(jointHz)
        append(" joint_rx_hz=").append(String.format(Locale.US, "%.1f", jointRxHz))
        append(" joint_decode_us=").append(String.format(Locale.US, "%.2f", jointDecodeAvgUs))
        append(" joint_apply_us=").append(String.format(Locale.US, "%.2f", jointApplyAvgUs))
        append(" ctrl_interval_ms=").append(String.format(Locale.US, "%.2f", ctrlP99Ms))
        append(" ctrl_late_ms=").append(String.format(Locale.US, "%.2f", ctrlLateP99Ms))
        append(" input_interval_ms=").append(String.format(Locale.US, "%.2f", inputP99Ms))
        append(" input_to_pkt_ms=").append(String.format(Locale.US, "%.2f", inputToPacketP99Ms))
        append(" paused=").append(if (paused) 1 else 0)
        append(" ready=").append(if (stageReady) 1 else 0)
        if (threads.isNotEmpty()) {
            append(" threads=").append(threads.joinToString(",") { "${it.name}:${String.format(Locale.US, "%.1f", it.cpuPercent)}" })
        }
    }
}

fun formatFpsInterval(fps: Double, intervalMs: Double): String =
    if (fps <= 0.0 || intervalMs <= 0.0) "--fps --ms"
    else String.format(Locale.US, "%.1ffps %.1fms", fps, intervalMs)

fun formatCpuGpu(snapshot: LoadTestSnapshot): List<String> {
    val cpuLabel = if (snapshot.cpuIsAppFallback) "APP" else "CPU"
    val gpuLabel = if (snapshot.gpuEstimated) "GPU*" else "GPU"
    val cpuText = if (snapshot.cpuPct >= 0) "${snapshot.cpuPct}%" else "--"
    val gpuText = if (snapshot.gpuPct >= 0) {
        val mhz = if (snapshot.gpuClockMhz > 0) " @${snapshot.gpuClockMhz}MHz" else ""
        "${snapshot.gpuPct}%$mhz"
    } else "--"
    val procText = if (snapshot.processCpuPct >= 0) String.format(Locale.US, "%.1f%%", snapshot.processCpuPct) else "--"
    return listOf(
        "$cpuLabel $cpuText · 进程 $procText",
        "$gpuLabel $gpuText"
    )
}

fun formatPss(snapshot: LoadTestSnapshot): String =
    if (snapshot.pssKb > 0) String.format(Locale.US, "PSS %.1fMB", snapshot.pssKb / 1024.0) else "PSS --"

fun formatBatteryLines(battery: BatteryMetrics): List<String> {
    val soc = if (battery.socPercent >= 0) "${battery.socPercent}%" else "--"
    val temp = if (battery.temperatureC >= 0) String.format(Locale.US, "%.1f°C", battery.temperatureC) else "--"
    val volt = if (battery.voltageV > 0) String.format(Locale.US, "%.2fV", battery.voltageV) else "--"
    val cur = if (battery.currentMa != -1.0 && !battery.currentMa.isNaN()) {
        String.format(Locale.US, "%.0fmA", battery.currentMa)
    } else "--"
    val first = "电池 $soc · $temp · $volt · $cur"
    val powerText = if (battery.powerW >= 0) {
        String.format(Locale.US, "%s %.2fW", battery.powerWording, battery.powerW)
    } else {
        "${battery.powerWording} --W"
    }
    val second = "$powerText（${battery.stateWording}）"
    return listOf(first, second)
}

fun formatJointLine(snapshot: LoadTestSnapshot): String = when {
    snapshot.jointHz <= 0 && snapshot.jointRxHz <= 0.0 -> "关节流 关闭"
    snapshot.jointDecodeAvgUs <= 0.0 && snapshot.jointApplyAvgUs <= 0.0 ->
        "关节流 ${snapshot.jointHz}Hz · 解码 -- · 应用 --"
    else -> {
        val rx = if (snapshot.jointRxHz > 0.0) String.format(Locale.US, " %.1fHz", snapshot.jointRxHz) else ""
        String.format(
            Locale.US,
            "关节流 %dHz%s · 解码 %.1fµs · 应用 %.1fµs",
            snapshot.jointHz, rx, snapshot.jointDecodeAvgUs, snapshot.jointApplyAvgUs
        )
    }
}

fun formatControlLines(snapshot: LoadTestSnapshot): List<String> {
    if (!snapshot.bench) return listOf("控制 -- · 输入 --")
    return listOf(
        String.format(Locale.US, "控制 %.2fms · 迟到 %.2fms · 漏1ms %d", snapshot.ctrlP99Ms, snapshot.ctrlLateP99Ms, snapshot.ctrlMissed1ms),
        String.format(Locale.US, "输入 %.2fms · 输入→控制 %.2fms", snapshot.inputP99Ms, snapshot.inputToPacketP99Ms)
    )
}

fun formatThreadsLine(snapshot: LoadTestSnapshot): String =
    if (snapshot.threads.isEmpty()) "线程 --"
    else "线程 " + snapshot.threads.take(4).joinToString(" · ") {
        String.format(Locale.US, "%s %.1f%%", it.name, it.cpuPercent)
    }

fun formatQualityText(
    scene: String,
    targetFps: Int,
    hudEnabled: Boolean,
    paused: Boolean,
    tierKey: String,
    tierLabel: String,
    scale: Float,
    msaa: Int,
    shadow: String,
    background: String,
    controlEnabled: Boolean,
    controlHz: Int,
    inputEnabled: Boolean,
    inputHz: Int,
    comm: Boolean,
    jointHz: Int,
    renderNice: Int,
    cpuMask: Long
): String = buildString {
    append("场景 ").append(scene.uppercase(Locale.US))
    append(" · 目标 ").append(targetFps).append("fps")
    append(" · 3D ").append(if (paused) "暂停" else "运行")
    append(" · HUD ").append(if (hudEnabled) "开" else "关")
    append("\n画质 ").append(tierKey).append("（").append(tierLabel).append("）")
    append(String.format(Locale.US, " %.2fx MSAA%d %s/%s", scale, msaa, shadow, background))
    append("\n模拟 控制 ").append(if (controlEnabled) "${controlHz}Hz" else "关")
    append(" · 输入 ").append(if (inputEnabled) "${inputHz}Hz" else "关")
    append(" · 回环 ").append(if (comm) "开" else "关")
    append(" · 关节 ").append(if (jointHz > 0) "${jointHz}Hz" else "关")
    append(" · nice +").append(renderNice)
    append(" · mask 0x").append(java.lang.Long.toHexString(cpuMask))
}
