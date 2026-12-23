// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.loadtest

import com.gamepad.controller.presentation.stage.DeviceCapabilities
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LoadTestMetricsTest {

    @Test
    fun parsesProcStatAndPidStatRobustly() {
        val stat = """
            cpu  100 20 30 400 50 6 7 8 0 0
            cpu0 50 10 15 200 25 3 4 4 0 0
            cpu1 50 10 15 200 25 3 3 4 0 0
            intr 1234
        """.trimIndent()
        val parsed = parseProcStat(stat)
        assertNotNull(parsed)
        assertEquals(621L, parsed!!.totalTicks)
        assertEquals(450L, parsed.idleTicks)
        assertEquals(2, parsed.cpuCount)

        val pid = "1234 (render3d) S 1 2 3 4 5 6 7 8 9 10 111 222 0 0"
        val ticks = parseProcPidStat(pid)
        assertNotNull(ticks)
        assertEquals("render3d", ticks!!.comm)
        assertEquals(333L, ticks.totalTicks)

        val weird = "55 (my (app) thread) R 0 0 0 0 0 0 0 0 0 0 10 5 0"
        assertEquals(15L, parseProcPidStat(weird)!!.totalTicks)
        assertEquals(null, parseProcPidStat("garbage"))
    }

    @Test
    fun parsesPssAndVmViaFallback() {
        assertEquals(108652, parseSmapsRollupPssKb("Rss: 200 kB\nPss: 108652 kB\nPss_Anon: 1 kB"))
        assertEquals(120000, parseVmRssKb("Name: app\nVmRSS: 120000 kB\n"))
        assertEquals(null, parseFirstInt("not-a-number"))
        assertEquals(745000000, parseFirstInt("745000000\n"))
        assertEquals(-55, parseFirstInt("-55"))
    }

    @Test
    fun cpuAndThreadDeltasScaleCorrectly() {
        val a = CpuStatSnapshot(totalTicks = 1000, idleTicks = 800, cpuCount = 8)
        val b = CpuStatSnapshot(totalTicks = 2000, idleTicks = 1500, cpuCount = 8)
        assertEquals(30.0, computeCpuPercent(a, b)!!, 0.001)
        assertEquals(null, computeCpuPercent(a, a))
        assertEquals(null, computeCpuPercent(null, b))

        // 10 ticks = 0.1s CPU over 1s = 10% of one core
        assertEquals(10.0, computeProcessCpuPercent(100L, 110L, 1.0)!!, 0.001)
        assertEquals(null, computeProcessCpuPercent(110L, 100L, 1.0))
        assertEquals(50.0, computeAppCpuPercent(500L, 1000.0)!!, 0.001)

        val before = mapOf(
            1 to ThreadStat(1, "render3d", 100L),
            2 to ThreadStat(2, "main", 200L),
            3 to ThreadStat(3, "idle", 0L)
        )
        val after = mapOf(
            1 to ThreadStat(1, "render3d", 130L),
            2 to ThreadStat(2, "main", 205L),
            3 to ThreadStat(3, "idle", 0L)
        )
        val usage = computeThreadUsage(before, after, 1.0)
        assertEquals(2, usage.size)
        assertEquals("render3d", usage[0].name)
        assertEquals(30.0, usage[0].cpuPercent, 0.001)
        assertEquals("main", usage[1].name)
        assertEquals(5.0, usage[1].cpuPercent, 0.001)
    }

    @Test
    fun batteryPowerDistinguishesChargingAndDischarging() {
        val discharging = computeBatteryMetrics(
            levelPercent = 72,
            temperatureTenthsC = 350,
            voltageUv = 4_000_000L,
            currentRaw = -650_000L,
            statusCode = BATTERY_STATUS_DISCHARGING,
            plugged = 0,
            source = "batteryManager"
        )
        assertEquals(72, discharging.socPercent)
        assertEquals(35.0, discharging.temperatureC, 0.001)
        assertEquals(4.0, discharging.voltageV, 0.001)
        assertEquals(-650.0, discharging.currentMa, 0.001)
        assertEquals(2.6, discharging.powerW, 0.001)
        assertTrue(discharging.discharging)
        assertEquals("整机", discharging.powerWording)
        assertEquals("放电", discharging.stateWording)

        val charging = computeBatteryMetrics(
            levelPercent = 80,
            temperatureTenthsC = 320,
            voltageUv = 4_100_000L,
            currentRaw = 300_000L, // µA
            statusCode = BATTERY_STATUS_CHARGING,
            plugged = 2
        )
        assertFalse(charging.discharging)
        assertTrue(charging.charging)
        assertEquals(300.0, charging.currentMa, 0.001)
        assertEquals(1.23, charging.powerW, 0.001)
        assertEquals("电池净", charging.powerWording)
        assertEquals("充电", charging.stateWording)

        // Some kernels report mA instead of µA for current_now.
        val maKernel = computeBatteryMetrics(
            levelPercent = 70,
            temperatureTenthsC = 300,
            voltageUv = 3_900_000L,
            currentRaw = -700L,
            statusCode = BATTERY_STATUS_DISCHARGING,
            plugged = 0
        )
        assertEquals(-700.0, maKernel.currentMa, 0.001)
        assertEquals(2.73, maKernel.powerW, 0.001)

        val unknown = computeBatteryMetrics()
        assertEquals(-1, unknown.socPercent)
        assertTrue(unknown.powerW < 0)
        assertEquals("电池净", unknown.powerWording)
        assertEquals("状态未知", unknown.stateWording)
    }

    @Test
    fun uiFrameStatsReportFpsAndPercentiles() {
        val intervals = listOf(
            16_666_667L, 16_666_667L, 16_666_667L, 16_666_667L, 50_000_000L
        )
        val stats = computeUiFrameStats(intervals)
        assertEquals(5, stats.n)
        assertTrue(stats.fps in 20.0..60.0)
        assertEquals(1, stats.over33)
        assertEquals(50.0, stats.maxMs, 0.001)
        assertTrue(stats.p99Ms >= 16.0)
        assertEquals(UiFrameStats(), computeUiFrameStats(emptyList()))
    }

    @Test
    fun hudFormatsFallbacksAndWording() {
        assertEquals("--fps --ms", formatFpsInterval(0.0, 0.0))
        assertEquals("59.8fps 16.7ms", formatFpsInterval(59.8, 16.7))

        val missing = LoadTestSnapshot()
        val cpuGpu = formatCpuGpu(missing)
        assertTrue(cpuGpu[0].startsWith("CPU --"))
        assertTrue(cpuGpu[0].contains("进程 --"))
        assertTrue(cpuGpu[1].startsWith("GPU --"))
        assertEquals("PSS --", formatPss(missing))

        val appCpu = missing.copy(
            cpuPct = 44,
            cpuIsAppFallback = true,
            processCpuPct = 44.0,
            gpuPct = 74,
            gpuEstimated = true,
            gpuClockMhz = 745,
            pssKb = 108_652
        )
        val lines = formatCpuGpu(appCpu)
        assertTrue(lines[0].startsWith("APP 44%"))
        assertTrue(lines[1].startsWith("GPU* 74%"))
        assertTrue(lines[1].contains("@745MHz"))
        assertEquals("PSS 106.1MB", formatPss(appCpu))

        val battery = computeBatteryMetrics(
            levelPercent = 72, temperatureTenthsC = 350, voltageUv = 4_000_000L,
            currentRaw = -650_000L, statusCode = BATTERY_STATUS_DISCHARGING, plugged = 0
        )
        val batteryLines = formatBatteryLines(battery)
        assertTrue(batteryLines[0].contains("72%"))
        assertTrue(batteryLines[0].contains("35.0°C"))
        assertTrue(batteryLines[0].contains("4.00V"))
        assertTrue(batteryLines[0].contains("-650mA"))
        assertTrue(batteryLines[1].contains("整机"))
        assertTrue(batteryLines[1].contains("2.60W"))
        assertTrue(batteryLines[1].contains("放电"))

        val charged = computeBatteryMetrics(
            levelPercent = 72, temperatureTenthsC = 350, voltageUv = 4_000_000L,
            currentRaw = 375_000L, statusCode = BATTERY_STATUS_CHARGING, plugged = 2
        )
        val chargedLines = formatBatteryLines(charged)
        assertTrue(chargedLines[1].contains("电池净"))
        assertTrue(chargedLines[1].contains("充电"))

        val unknownBattery = formatBatteryLines(BatteryMetrics())
        assertTrue(unknownBattery[0].contains("--"))
        assertTrue(unknownBattery[1].contains("--W"))

        val jointOff = formatJointLine(LoadTestSnapshot(jointHz = 0))
        assertEquals("关节流 关闭", jointOff)
        val jointOn = formatJointLine(
            LoadTestSnapshot(jointHz = 50, jointDecodeAvgUs = 5.2, jointApplyAvgUs = 17.0)
        )
        assertTrue(jointOn.contains("50Hz"))
        assertTrue(jointOn.contains("5.2µs"))
        assertTrue(jointOn.contains("17.0µs"))

        val threads = formatThreadsLine(
            LoadTestSnapshot(threads = listOf(ThreadUsage("render3d", 18.0), ThreadUsage("main", 7.0)))
        )
        assertTrue(threads.contains("render3d 18.0%"))
        assertEquals("线程 --", formatThreadsLine(missing))
    }

    @Test
    fun snapshotSampleLineAndQualityTextCoverHudFields() {
        val snap = LoadTestSnapshot(
            scene = "t14",
            targetFps = 60,
            tierKey = "balanced",
            tierLabel = "均衡",
            threeDFps = 59.8,
            threeDFrameMs = 16.7,
            threeDDisplayMs = 16.7,
            twoDFps = 59.5,
            twoDFrameMs = 16.8,
            twoDP95Ms = 17.0,
            gpuPct = 80,
            cpuPct = 30,
            processCpuPct = 57.0,
            pssKb = 108652,
            battery = computeBatteryMetrics(72, 350, 4_000_000L, -650_000L, BATTERY_STATUS_DISCHARGING, 0),
            jointHz = 50,
            jointRxHz = 50.0,
            jointDecodeAvgUs = 5.2,
            jointApplyAvgUs = 17.0,
            ctrlP99Ms = 20.0,
            ctrlLateP99Ms = 0.9,
            inputP99Ms = 6.0,
            inputToPacketP99Ms = 5.5,
            threads = listOf(ThreadUsage("render3d", 18.0)),
            capabilities = DeviceCapabilities(
                gpuVendor = "Qualcomm",
                gpuRenderer = "Adreno (TM) 610",
                glEsVersion = "3.2",
                widthPx = 1920,
                heightPx = 1080,
                refreshHz = 60.0,
                apiLevel = 34,
                totalMemoryMb = 4096L
            ),
            bench = true
        )
        val line = snap.sampleLine()
        assertTrue(line.contains("scene=t14"))
        assertTrue(line.contains("3d_fps=59.80"))
        assertTrue(line.contains("2d_fps=59.50"))
        assertTrue(line.contains("batt_word=整机"))
        assertTrue(line.contains("batt_state=放电"))
        assertTrue(line.contains("joint_decode_us=5.20"))
        assertTrue(line.contains("joint_apply_us=17.00"))
        assertTrue(line.contains("threads=render3d:18.0"))

        val quality = formatQualityText(
            "t14", 60, true, false, "balanced", "均衡", 0.75f, 2, "blob", "simple",
            true, 50, true, 200, true, 50, 5, 0xF0L
        )
        assertTrue(quality.contains("场景 T14"))
        assertTrue(quality.contains("目标 60fps"))
        assertTrue(quality.contains("0.75x MSAA2 blob/simple"))
        assertTrue(quality.contains("控制 50Hz"))
        assertTrue(quality.contains("输入 200Hz"))
        assertTrue(quality.contains("关节 50Hz"))
        assertTrue(quality.contains("nice +5"))
        assertTrue(quality.contains("mask 0xf0"))
    }
}
