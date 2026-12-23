// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.loadtest

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.Process
import android.os.SystemClock
import android.view.WindowManager
import com.gamepad.controller.presentation.stage.DeviceCapabilities
import com.gamepad.controller.presentation.stage.NativeGlSceneHost
import java.io.File

data class SystemMetricsSnapshot(
    val gpuPct: Int = -1,
    val gpuEstimated: Boolean = false,
    val gpuClockMhz: Int = -1,
    val cpuPct: Int = -1,
    val cpuIsAppFallback: Boolean = false,
    val processCpuPct: Double = -1.0,
    val pssKb: Int = -1,
    val battery: BatteryMetrics = BatteryMetrics(),
    val threads: List<ThreadUsage> = emptyList(),
    val fallbacks: List<String> = emptyList()
)

/** 平台能力探测：GPU/GLES/分辨率/长边/刷新率/API/内存，失败项记录到 fallbacks。 */
object AndroidDeviceCapabilityProbe {
    fun probe(
        context: Context,
        gpuInfoProvider: () -> String = { NativeGlSceneHost().probeGpuInfo() }
    ): DeviceCapabilities {
        val fallbacks = mutableListOf<String>()
        val dm = context.resources.displayMetrics
        val width = dm.widthPixels
        val height = dm.heightPixels

        val refreshHz = runCatching {
            val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
            @Suppress("DEPRECATION")
            val hz = (wm?.defaultDisplay?.refreshRate ?: 60f).toDouble()
            if (hz in 30.0..240.0) hz else 60.0
        }.getOrElse {
            fallbacks += "refresh"
            60.0
        }

        val apiLevel = Build.VERSION.SDK_INT

        val totalMemMb = runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            val info = ActivityManager.MemoryInfo()
            am?.getMemoryInfo(info)
            if (info.totalMem > 0) info.totalMem / (1024L * 1024L) else -1L
        }.getOrElse { -1L }
        if (totalMemMb <= 0L) fallbacks += "memory"

        var glEsVersion = runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            am?.deviceConfigurationInfo?.glEsVersion ?: ""
        }.getOrDefault("")
        if (glEsVersion.isBlank()) fallbacks += "gles"

        var vendor = ""
        var renderer = ""
        val gpuRaw = runCatching { gpuInfoProvider() }.getOrDefault("")
        if (gpuRaw.isNotBlank()) {
            gpuRaw.split(';').forEach { part ->
                val k = part.substringBefore('=')
                val v = part.substringAfter('=', "")
                when (k) {
                    "vendor" -> vendor = v
                    "renderer" -> renderer = v
                    "version" -> if (glEsVersion.isBlank()) {
                        Regex("""(\d+\.\d+)""").find(v)?.groupValues?.getOrNull(1)?.let { glEsVersion = it }
                    }
                }
            }
        }
        if (renderer.isBlank()) fallbacks += "gpu"

        return DeviceCapabilities(
            gpuVendor = vendor,
            gpuRenderer = renderer,
            glEsVersion = glEsVersion,
            widthPx = width,
            heightPx = height,
            refreshHz = refreshHz,
            apiLevel = apiLevel,
            totalMemoryMb = totalMemMb.coerceAtLeast(0L),
            fallbacks = fallbacks
        )
    }
}

/**
 * 进程/整机/电池/线程采样。无权限或节点缺失时按 native-3d 报告回退：
 * - /proc/stat 不可读 -> APP CPU（本进程 CPU/墙钟）
 * - kgsl 不可读 -> native GL timer query 的 GPU* 估算
 * - sysfs 电池不可读 -> BatteryManager + ACTION_BATTERY_CHANGED sticky intent
 */
class LoadTestSystemReader(private val context: Context) {
    private var prevCpuStat: CpuStatSnapshot? = null
    private var lastDeviceCpuPct = -1
    private var prevProcTicks: Long? = null
    private var prevAppCpuMs = 0L
    private var prevWallNs = 0L
    private var prevThreads: Map<Int, ThreadStat> = emptyMap()
    private var prevThreadNs = 0L
    private var lastThreads: List<ThreadUsage> = emptyList()
    private var lastAppCpuPct = -1
    private var lastPssKb = -1
    private var sampleCount = 0

    @Synchronized
    fun sample(stageGpuPct: Int): SystemMetricsSnapshot {
        val fallbacks = mutableListOf<String>()
        sampleCount++
        val heavySample = sampleCount == 1 || sampleCount % 4 == 0
        val nowNs = System.nanoTime()
        val elapsedSec = if (prevWallNs > 0) (nowNs - prevWallNs) / 1e9 else 0.0

        // ---- device CPU /proc/stat, fallback app CPU ----
        val cpuStatText = readText("/proc/stat")
        val cpuStat = cpuStatText?.let { parseProcStat(it) }
        if (cpuStat == null) fallbacks += "proc_stat"
        val deviceCpu = computeCpuPercent(prevCpuStat, cpuStat)
        if (cpuStat != null) prevCpuStat = cpuStat
        var cpuPct = lastDeviceCpuPct
        if (deviceCpu != null) {
            cpuPct = deviceCpu.toInt().coerceIn(0, 100)
            lastDeviceCpuPct = cpuPct
        } else if (cpuStat == null) {
            cpuPct = -1
        }

        // ---- process CPU: /proc/self/stat ticks, fallback getElapsedCpuTime ----
        val selfStat = readText("/proc/self/stat")?.let { parseProcPidStat(it) }
        val procTicks = selfStat?.totalTicks
        var processCpu = computeProcessCpuPercent(prevProcTicks, procTicks, elapsedSec)
        if (procTicks != null) prevProcTicks = procTicks

        // app CPU fallback also used if /proc/stat unreadable
        val appCpuMs = Process.getElapsedCpuTime()
        val appCpu = if (prevWallNs > 0) {
            computeAppCpuPercent(appCpuMs - prevAppCpuMs, (nowNs - prevWallNs) / 1e6)
        } else null
        if (appCpu != null) lastAppCpuPct = appCpu.toInt().coerceIn(0, 999)
        if (processCpu == null && appCpu != null) processCpu = appCpu

        var cpuIsAppFallback = false
        if (cpuStat == null) {
            cpuIsAppFallback = true
            cpuPct = if (appCpu != null) appCpu.toInt().coerceIn(0, 999) else if (lastAppCpuPct >= 0) lastAppCpuPct else -1
        }
        prevWallNs = nowNs
        prevAppCpuMs = appCpuMs

        // ---- GPU: kgsl sysfs else native GL timer query ----
        val gpuSysBusy = readText("/sys/class/kgsl/kgsl-3d0/gpu_busy_percentage")?.let { parseFirstInt(it) } ?: -1
        val gpuClkKhz = readText("/sys/class/kgsl/kgsl-3d0/gpuclk")?.let { parseFirstInt(it) } ?: -1
        var gpuPct = gpuSysBusy
        var gpuEstimated = false
        if (gpuPct < 0) {
            fallbacks += "kgsl"
            if (stageGpuPct >= 0) {
                gpuPct = stageGpuPct
                gpuEstimated = true
            }
        }
        val gpuClockMhz = if (gpuClkKhz > 0) gpuClkKhz / 1_000_000 else -1

        // ---- threads /proc/self/task（2s 一次，降低监控自身 CPU） ----
        if (heavySample) {
            val nowThreadNs = nowNs
            val threadTexts = readThreadStats()
            if (threadTexts.isEmpty()) {
                fallbacks += "threads"
            } else {
                val stats = parseThreadStats(threadTexts)
                if (prevThreads.isNotEmpty() && prevThreadNs > 0) {
                    val sec = (nowThreadNs - prevThreadNs) / 1e9
                    val usage = computeThreadUsage(prevThreads, stats, sec, maxEntries = 5)
                    if (usage.isNotEmpty()) lastThreads = usage
                }
                prevThreads = stats
                prevThreadNs = nowThreadNs
            }
        }

        // ---- PSS（2s 一次） ----
        val pssKb = if (heavySample) {
            readPssKb().also { lastPssKb = it }
        } else {
            lastPssKb
        }
        if (pssKb <= 0 && heavySample) fallbacks += "pss"

        // ---- battery ----
        val battery = readBattery()

        return SystemMetricsSnapshot(
            gpuPct = gpuPct,
            gpuEstimated = gpuEstimated,
            gpuClockMhz = gpuClockMhz,
            cpuPct = cpuPct,
            cpuIsAppFallback = cpuIsAppFallback,
            processCpuPct = processCpu ?: -1.0,
            pssKb = pssKb,
            battery = battery,
            threads = lastThreads,
            fallbacks = fallbacks
        )
    }

    private fun readText(path: String): String? = try {
        val f = File(path)
        if (f.canRead()) f.readText() else null
    } catch (t: Throwable) {
        null
    }

    private fun readThreadStats(): Map<Int, String> {
        val out = LinkedHashMap<Int, String>()
        try {
            val dir = File("/proc/self/task")
            val files = dir.listFiles() ?: return out
            for (f in files) {
                val tid = f.name.toIntOrNull() ?: continue
                val stat = File(f, "stat")
                if (stat.canRead()) out[tid] = stat.readText()
            }
        } catch (t: Throwable) {
            // fall through with empty map
        }
        return out
    }

    private fun readPssKb(): Int {
        readText("/proc/self/smaps_rollup")?.let { text ->
            parseSmapsRollupPssKb(text)?.let { return it }
        }
        try {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            if (am != null) {
                val infos = am.getProcessMemoryInfo(intArrayOf(Process.myPid()))
                if (infos != null && infos.isNotEmpty() && infos[0].totalPss > 0) {
                    return infos[0].totalPss
                }
            }
        } catch (t: Throwable) {
            // fall through
        }
        readText("/proc/self/status")?.let { text ->
            parseVmRssKb(text)?.let { return it }
        }
        return -1
    }

    private fun readBattery(): BatteryMetrics {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        var level = -1
        var status = -1
        var plugged = 0
        var tempTenths = 0
        var voltageUv = 0L
        var source = "batteryManager"
        try {
            val intent: Intent? = context.registerReceiver(
                null,
                IntentFilter(Intent.ACTION_BATTERY_CHANGED)
            )
            if (intent != null) {
                val rawLevel = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
                if (rawLevel >= 0) level = rawLevel * 100 / scale
                status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
                tempTenths = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0)
                val mv = intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0)
                if (mv > 0) voltageUv = mv.toLong() * 1000L
            } else {
                source = "sysfs"
            }
        } catch (t: Throwable) {
            source = "sysfs"
        }
        if (level < 0) {
            readText("/sys/class/power_supply/battery/capacity")?.let { parseFirstInt(it) }?.let { level = it }
            if (level >= 0) source = "sysfs"
        }
        if (tempTenths == 0) {
            readText("/sys/class/power_supply/battery/temp")?.let { parseFirstInt(it) }?.let { tempTenths = it }
        }
        if (voltageUv <= 0L) {
            readText("/sys/class/power_supply/battery/voltage_now")?.let { it.trim().toLongOrNull() }?.let { voltageUv = it }
        }
        var currentRaw: Long? = null
        try {
            if (bm != null) {
                val cur = bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
                if (cur != 0L && cur != Long.MIN_VALUE) currentRaw = cur
            }
        } catch (t: Throwable) {
            // fallback below
        }
        if (currentRaw == null) {
            readText("/sys/class/power_supply/battery/current_now")?.let { it.trim().toLongOrNull() }?.let { currentRaw = it }
        }
        return computeBatteryMetrics(
            levelPercent = level,
            temperatureTenthsC = tempTenths,
            voltageUv = voltageUv,
            currentRaw = currentRaw,
            statusCode = status,
            plugged = plugged,
            source = source
        )
    }
}
