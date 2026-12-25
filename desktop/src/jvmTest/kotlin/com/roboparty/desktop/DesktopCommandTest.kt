// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.roboparty.desktop

import com.gamepad.controller.command.CommandReply
import com.gamepad.controller.data.virtual.VirtualTargets
import com.gamepad.controller.domain.model.AppRoute
import com.gamepad.controller.domain.model.BatteryAlertLevel
import com.gamepad.controller.domain.model.GlobalAlertKind
import com.gamepad.controller.domain.model.LeaseState
import com.gamepad.controller.domain.model.ProtectionState
import com.gamepad.controller.domain.model.RobotBodyState
import com.gamepad.controller.domain.model.StopStage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopCommandTest {

    private class WindowHarness(
        val profile: WindowProfile,
        val session: DesktopWindowSession,
        val controller: DesktopSessionController,
        val scope: CoroutineScope,
        val endpoint: DesktopCommandEndpoint,
        val threadName: AtomicReference<String>,
        private val cleanup: () -> Unit
    ) {
        fun destroy() {
            cleanup()
            scope.cancel()
        }
    }

    private fun createWindow(
        root: java.nio.file.Path,
        profile: WindowProfile,
        registry: DesktopCommandRegistry
    ): WindowHarness {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val session = DesktopWindowSession(profile, root.resolve(profile.id))
        val controller = DesktopSessionController(session, profile, scope)
        val core = createDesktopCommandCore(
            session = session,
            controller = controller,
            scope = scope,
            entry = "ctl --window ${profile.id} <command>"
        )
        val threadName = AtomicReference("unset")
        val executor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "desktop-ui-${profile.id}")
        }
        val endpoint = DesktopCommandEndpoint(
            windowId = profile.id,
            core = core,
            runOnUi = { block ->
                val future = executor.submit<CommandReply> {
                    threadName.set(Thread.currentThread().name)
                    block()
                }
                future.get(5, TimeUnit.SECONDS)
            }
        )
        registry.register(endpoint)
        return WindowHarness(
            profile = profile,
            session = session,
            controller = controller,
            scope = scope,
            endpoint = endpoint,
            threadName = threadName,
            cleanup = {
                registry.unregister(profile.id)
                executor.shutdownNow()
            }
        )
    }

    @Test
    fun `shared command core works on two desktop windows with independent routes and explicit errors`() {
        val root = Files.createTempDirectory("rp-desktop-command")
        val registry = DesktopCommandRegistry()
        val handheld = createWindow(root, windowProfiles.first { it.id == "handheld" }, registry)
        val tablet = createWindow(root, windowProfiles.first { it.id == "tablet" }, registry)
        try {
            // 默认活跃/第一个窗口；显式 window 隔离。
            val help = registry.dispatch(null, "help")
            assertEquals(CommandReply.OK, help.code)
            assertTrue(help.body.contains("ui route"))
            assertTrue(help.body.contains("virtual add"))
            assertTrue(help.body.contains("stop status"))
            assertTrue(help.body.contains("stage status"))
            assertEquals("desktop-ui-handheld", handheld.threadName.get())

            val inactiveStage = registry.dispatch("handheld", "stage status")
            assertEquals(CommandReply.OK, inactiveStage.code)
            assertEquals("active=0", inactiveStage.body)

            val info = registry.dispatch("handheld", "app info")
            assertEquals(CommandReply.OK, info.code)
            assertTrue(info.body.contains("package=com.roboparty.desktop"))
            assertTrue(info.body.contains("debug=true"))

            assertEquals(CommandReply.OK, registry.dispatch("handheld", "dev on").code)
            val added = registry.dispatch("handheld", "virtual add 掌机虚拟")
            assertEquals(CommandReply.OK, added.code)
            val robotId = added.body.substringAfter("id=").substringBefore(' ')
            assertEquals(
                CommandReply.OK,
                registry.dispatch("handheld", "virtual select $robotId").code
            )
            assertEquals(CommandReply.OK, registry.dispatch("handheld", "virtual prompt").code)
            assertTrue(registry.dispatch("handheld", "virtual status").body.contains("connected=0"))
            assertTrue(registry.dispatch("handheld", "status").body.contains("host=${VirtualTargets.host(robotId)}"))

            // 平板窗口独立 profile：看不到掌机虚拟机器人，路由也互不影响。
            assertEquals("robots=0", registry.dispatch("tablet", "virtual list").body)
            assertEquals(
                CommandReply.OK,
                registry.dispatch("tablet", "ui route settings --tab about").code
            )
            assertEquals(
                "route=settings settings_tab=about",
                registry.dispatch("tablet", "ui status").body
            )
            assertEquals("route=home settings_tab=none", registry.dispatch("handheld", "ui status").body)
            assertEquals(
                CommandReply.BAD_ARGS,
                registry.dispatch("tablet", "ui route home --tab about").code
            )
            assertEquals(
                CommandReply.BAD_ARGS,
                registry.dispatch("tablet", "ui route nope").code
            )

            // 连接虚拟机器人后做输入/控制/停止/诊断/安全/配对命令。
            val connected = registry.dispatch("handheld", "connect")
            assertEquals(CommandReply.OK, connected.code)
            assertTrue(connected.body.contains("connecting host=${VirtualTargets.host(robotId)}"))
            assertTrue(registry.dispatch("handheld", "status").body.contains("conn=CONNECTED"))
            assertTrue(registry.dispatch("handheld", "virtual status").body.contains("connected=1"))
            assertEquals(CommandReply.OK, registry.dispatch("handheld", "input key A --ms 10").code)
            assertEquals(CommandReply.OK, registry.dispatch("handheld", "input stick left --x 0.3 --ms 10").code)
            assertEquals(CommandReply.OK, registry.dispatch("handheld", "input reset").code)
            assertEquals(CommandReply.OK, registry.dispatch("handheld", "control release").code)
            assertEquals(CommandReply.OK, registry.dispatch("handheld", "control request").code)
            assertEquals(CommandReply.OK, registry.dispatch("handheld", "stop status").code)
            assertEquals(CommandReply.OK, registry.dispatch("handheld", "pair status").code)
            assertEquals(CommandReply.OK, registry.dispatch("handheld", "discover status").code)
            assertEquals(CommandReply.OK, registry.dispatch("handheld", "safety status").code)
            assertEquals(CommandReply.OK, registry.dispatch("handheld", "safety reset").code)
            assertEquals(CommandReply.OK, registry.dispatch("handheld", "haptics status").code)
            assertEquals(CommandReply.OK, registry.dispatch("handheld", "haptics set off").code)
            assertEquals(CommandReply.OK, registry.dispatch("handheld", "battery set 30").code)
            assertTrue(registry.dispatch("handheld", "battery status").body.contains("source=injected"))
            assertEquals(CommandReply.OK, registry.dispatch("handheld", "battery clear").code)
            assertEquals(CommandReply.OK, registry.dispatch("handheld", "confirm status").code)
            assertEquals(CommandReply.OK, registry.dispatch("handheld", "inference start --policy soft").code)
            assertTrue(registry.dispatch("handheld", "diag status").body.contains("connected=1"))
            assertEquals(CommandReply.OK, registry.dispatch("handheld", "voice status").code)
            assertEquals(CommandReply.OK, registry.dispatch("handheld", "auth status").code)
            assertEquals(CommandReply.OK, registry.dispatch("handheld", "config dump").code)

            // 平台不支持命令明确报错（不静默成功）。
            val wifi = registry.dispatch("handheld", "wifi status")
            assertEquals(CommandReply.FAILED, wifi.code)
            assertTrue(wifi.body.contains("不支持"))
            val volume = registry.dispatch("handheld", "volume status")
            assertEquals(CommandReply.NOT_READY, volume.code)
            assertTrue(volume.body.contains("不支持"))
            val screen = registry.dispatch("handheld", "screen timeout 60")
            assertEquals(CommandReply.NOT_READY, screen.code)
            assertTrue(screen.body.contains("不支持"))
            val ota = registry.dispatch("handheld", "ota check")
            assertEquals(CommandReply.NOT_READY, ota.code)
            assertTrue(ota.body.contains("不支持"))
            val loadtest = registry.dispatch("handheld", "loadtest start")
            assertEquals(CommandReply.FAILED, loadtest.code)
            assertTrue(loadtest.body.contains("不支持"))
            val about = registry.dispatch("handheld", "about")
            assertEquals(CommandReply.NOT_READY, about.code)

            // 未知窗口/参数错误/脱敏。
            val unknownWindow = registry.dispatch("phone", "status")
            assertEquals(CommandReply.UNKNOWN_CMD, unknownWindow.code)
            assertTrue(unknownWindow.body.contains("windows=handheld,tablet"))
            val badPassword = registry.dispatch(
                "handheld",
                "discover connect ${VirtualTargets.displayName("掌机虚拟")} --password secret123"
            )
            assertEquals(CommandReply.BAD_ARGS, badPassword.code)
            assertFalse(badPassword.resultData().contains("secret123"))

            // 清理：断开、清虚拟机器人、关开发者模式、UI 路由切回 home。
            assertEquals(CommandReply.OK, registry.dispatch("handheld", "disconnect").code)
            assertEquals(CommandReply.OK, registry.dispatch("handheld", "virtual clear").code)
            assertEquals(CommandReply.OK, registry.dispatch("handheld", "dev off").code)
            assertEquals("route=home settings_tab=none", registry.dispatch("handheld", "ui route home").body)
            assertEquals("robots=0", registry.dispatch("handheld", "virtual list").body)
        } finally {
            handheld.destroy()
            tablet.destroy()
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun `desktop control http serves windows and same replies and cli maps exit codes`() {
        val root = Files.createTempDirectory("rp-desktop-http")
        val registry = DesktopCommandRegistry()
        val handheld = createWindow(root, windowProfiles.first { it.id == "handheld" }, registry)
        val tablet = createWindow(root, windowProfiles.first { it.id == "tablet" }, registry)
        val server = DesktopControlServer(registry, 0)
        server.start()
        val portFile = root.resolve("control-port")
        writePortFile(portFile, server.port)
        try {
            val windowsBody = get("http://127.0.0.1:${server.port}/windows")
            assertTrue(windowsBody.contains("\"port\":${server.port}"))
            assertTrue(windowsBody.contains("\"windows\":[\"handheld\",\"tablet\"]"))

            // HTTP 指定窗口执行共享路由同语义命令。
            val httpReply = post(
                "http://127.0.0.1:${server.port}/command?window=tablet",
                "ui route discover"
            )
            assertEquals(200, httpReply.first)
            assertEquals("ok route=discover settings_tab=none", httpReply.second)
            assertEquals("route=discover settings_tab=none", registry.dispatch("tablet", "ui status").body)
            assertEquals("route=home settings_tab=none", registry.dispatch("handheld", "ui status").body)

            val err = post(
                "http://127.0.0.1:${server.port}/command?window=tablet",
                "volume status"
            )
            assertEquals(CommandReply.NOT_READY, err.third)
            assertTrue(err.second.startsWith("err code=${CommandReply.NOT_READY} "))

            val script = findCtlScript()
            assertTrue("desktop/scripts/ctl should be found from test working dir", script != null)
            if (script != null) {
                val ok = runCtl(
                    script,
                    listOf("--port-file", portFile.toString(), "--window", "tablet", "status")
                )
                assertEquals(0, ok.first)
                assertTrue(ok.second.startsWith("ok "))

                val notReady = runCtl(
                    script,
                    listOf("--port-file", portFile.toString(), "--window", "tablet", "volume", "status")
                )
                assertEquals(CommandReply.NOT_READY, notReady.first)
                assertTrue(notReady.second.startsWith("err code=${CommandReply.NOT_READY} "))

                val badArgs = runCtl(
                    script,
                    listOf("--port-file", portFile.toString(), "--window", "tablet", "ui", "route", "nope")
                )
                assertEquals(CommandReply.BAD_ARGS, badArgs.first)

                val unknown = runCtl(
                    script,
                    listOf("--port-file", portFile.toString(), "--window", "tablet", "nope")
                )
                assertEquals(CommandReply.UNKNOWN_CMD, unknown.first)

                assertEquals(
                    CommandReply.OK,
                    runCtl(
                        script,
                        listOf("--port-file", portFile.toString(), "--window", "tablet", "dev", "on")
                    ).first
                )
                val added = runCtl(
                    script,
                    listOf(
                        "--port-file", portFile.toString(), "--window", "tablet",
                        "virtual", "add", "cli-busy"
                    )
                )
                assertEquals(0, added.first)
                val id = added.second.substringAfter("id=").substringBefore(' ')
                assertEquals(
                    0,
                    runCtl(
                        script,
                        listOf(
                            "--port-file", portFile.toString(), "--window", "tablet",
                            "virtual", "select", id
                        )
                    ).first
                )
                assertEquals(
                    0,
                    runCtl(
                        script,
                        listOf("--port-file", portFile.toString(), "--window", "tablet", "connect")
                    ).first
                )
                val busy = runCtl(
                    script,
                    listOf("--port-file", portFile.toString(), "--window", "tablet", "connect")
                )
                assertEquals(CommandReply.BUSY, busy.first)
                assertTrue(busy.second.startsWith("err code=${CommandReply.BUSY} "))
                assertEquals(
                    0,
                    runCtl(
                        script,
                        listOf("--port-file", portFile.toString(), "--window", "tablet", "disconnect")
                    ).first
                )
                assertEquals(
                    0,
                    runCtl(
                        script,
                        listOf("--port-file", portFile.toString(), "--window", "tablet", "virtual", "clear")
                    ).first
                )
                assertEquals(
                    0,
                    runCtl(
                        script,
                        listOf("--port-file", portFile.toString(), "--window", "tablet", "dev", "off")
                    ).first
                )

                val windows = runCtl(script, listOf("--port-file", portFile.toString(), "windows"))
                assertEquals(0, windows.first)
                assertTrue(windows.second.contains("handheld"))

                val secrets = runCtl(
                    script,
                    listOf(
                        "--port-file", portFile.toString(), "--window", "tablet",
                        "discover", "connect", "x", "--password", "secret-cli-pass"
                    )
                )
                assertEquals(CommandReply.BAD_ARGS, secrets.first)
                assertFalse(secrets.second.contains("secret-cli-pass"))
            }
        } finally {
            server.stop()
            handheld.destroy()
            tablet.destroy()
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun `virtual simulator commands drive desktop UI and share HTTP CLI semantics`() {
        val root = Files.createTempDirectory("rp-desktop-sim")
        val registry = DesktopCommandRegistry()
        val handheld = createWindow(root, windowProfiles.first { it.id == "handheld" }, registry)
        val tablet = createWindow(root, windowProfiles.first { it.id == "tablet" }, registry)
        val server = DesktopControlServer(registry, 0)
        server.start()
        val portFile = root.resolve("control-port")
        writePortFile(portFile, server.port)
        try {
            // ---- 掌机窗口：CLI injection drives shared UI state ----
            assertEquals(CommandReply.OK, registry.dispatch("handheld", "dev on").code)
            val added = registry.dispatch("handheld", "virtual add 掌机模拟")
            assertEquals(CommandReply.OK, added.code)
            val robotId = added.body.substringAfter("id=").substringBefore(' ')
            assertEquals(CommandReply.OK, registry.dispatch("handheld", "virtual select $robotId").code)
            assertEquals(CommandReply.OK, registry.dispatch("handheld", "connect").code)
            val hc = handheld.controller
            waitUntil { hc.connected && hc.controlController.state.value.leaseState == LeaseState.HELD }
            assertEquals(CommandReply.OK, registry.dispatch("handheld", "confirm start").code)

            val battery = runCtl(
                portFile,
                listOf(
                    "--window", "handheld",
                    "virtual", "telemetry", "battery", "15", "--voltage", "47.5", "--temp", "33"
                )
            )
            assertEquals(0, battery.first)
            assertTrue(battery.second.contains("battery=1 soc=15.0 voltage=47.50"))
            waitUntil { hc.batterySocPercent == 15f }
            assertEquals(15, hc.homeUi.batteryPercent)
            assertEquals(BatteryAlertLevel.LOW, hc.globalStatus.battery?.level)
            assertEquals(GlobalAlertKind.BATTERY_LOW, hc.globalStatus.alert?.kind)

            assertEquals(
                0,
                runCtl(portFile, listOf("--window", "handheld", "virtual", "telemetry", "imu", "--yaw", "30")).first
            )
            assertEquals(
                0,
                runCtl(
                    portFile,
                    listOf(
                        "--window", "handheld",
                        "virtual", "telemetry", "motors", "4", "--error-code", "5", "--temp", "41"
                    )
                ).first
            )
            assertTrue(registry.dispatch("handheld", "diag status").body.contains("battery=1 imu=1 motors=4"))
            assertTrue(registry.dispatch("handheld", "diag battery").body.contains("soc=15.0"))
            assertTrue(registry.dispatch("handheld", "diag imu").body.contains("euler_yaw=30.000"))
            assertTrue(registry.dispatch("handheld", "diag motors").body.contains("error=5"))
            val batteryStatus = registry.dispatch("handheld", "battery status").body
            assertTrue(batteryStatus.contains("real_soc=15.0"))
            assertTrue(batteryStatus.contains("source=real"))

            assertEquals(
                0,
                runCtl(portFile, listOf("--window", "handheld", "virtual", "telemetry", "battery", "8")).first
            )
            waitUntil { hc.globalStatus.alert?.kind == GlobalAlertKind.BATTERY_CRITICAL }

            assertEquals(
                0,
                runCtl(portFile, listOf("--window", "handheld", "virtual", "skill", "catalog", "default")).first
            )
            val runSkill = runCtl(
                portFile,
                listOf(
                    "--window", "handheld",
                    "virtual", "skill", "run", "wave/motion/wave", "--progress", "0.5"
                )
            )
            assertEquals(0, runSkill.first)
            assertTrue(runSkill.second.contains("state=playing"))
            waitUntil { hc.controlController.state.value.skillState?.activeSkill == "wave/motion/wave" }
            assertEquals(0.5f, hc.controlController.state.value.skillState?.playbackProgress)
            assertEquals(
                0,
                runCtl(portFile, listOf("--window", "handheld", "virtual", "skill", "complete")).first
            )
            assertEquals(1f, hc.controlController.state.value.skillState?.playbackProgress)
            assertEquals(
                0,
                runCtl(portFile, listOf("--window", "handheld", "virtual", "skill", "abort")).first
            )
            waitUntil { hc.controlController.state.value.skillState?.activeSkill.isNullOrEmpty() }

            assertEquals(
                0,
                runCtl(
                    portFile,
                    listOf("--window", "handheld", "virtual", "state", "protection", "protect_failed")
                ).first
            )
            waitUntil { hc.controlController.state.value.protectionState == ProtectionState.PROTECT_FAILED }
            val protectedStop = registry.dispatch("handheld", "stop status").body
            assertTrue(protectedStop.contains("protection=protect_failed"))
            assertTrue(protectedStop.contains("protect_failed=1"))
            assertEquals(
                0,
                runCtl(portFile, listOf("--window", "handheld", "virtual", "state", "protection", "none")).first
            )
            waitUntil { hc.controlController.state.value.protectionState == ProtectionState.NONE }

            assertEquals(
                0,
                runCtl(portFile, listOf("--window", "handheld", "virtual", "state", "stale")).first
            )
            waitUntil { hc.bodyStatus.state == RobotBodyState.STALE }
            assertEquals(
                0,
                runCtl(portFile, listOf("--window", "handheld", "virtual", "state", "unknown")).first
            )
            waitUntil { hc.bodyStatus.state == RobotBodyState.UNKNOWN }
            assertEquals(
                0,
                runCtl(portFile, listOf("--window", "handheld", "virtual", "state", "normal")).first
            )
            waitUntil { hc.bodyStatus.state == RobotBodyState.INFERENCE }

            assertEquals(
                0,
                runCtl(portFile, listOf("--window", "handheld", "virtual", "inference", "stop")).first
            )
            assertTrue(registry.dispatch("handheld", "status").body.contains("inference=STOPPED"))
            assertEquals(
                0,
                runCtl(
                    portFile,
                    listOf("--window", "handheld", "virtual", "inference", "start", "--policy", "amp")
                ).first
            )
            assertTrue(registry.dispatch("handheld", "status").body.contains("inference=RUNNING/amp"))
            assertEquals(
                0,
                runCtl(
                    portFile,
                    listOf("--window", "handheld", "virtual", "inference", "policy", "soft")
                ).first
            )
            assertTrue(registry.dispatch("handheld", "status").body.contains("inference=RUNNING/soft"))

            assertEquals(
                0,
                runCtl(portFile, listOf("--window", "handheld", "virtual", "lease", "busy")).first
            )
            waitUntil { hc.controlController.state.value.leaseState == LeaseState.BUSY }
            assertEquals(CommandReply.OK, registry.dispatch("handheld", "control request").code)
            waitUntil { hc.controlController.state.value.leaseState == LeaseState.HELD }
            assertEquals(
                0,
                runCtl(portFile, listOf("--window", "handheld", "virtual", "lease", "lost")).first
            )
            waitUntil { hc.controlController.state.value.leaseState == LeaseState.LOST }
            assertEquals(CommandReply.OK, registry.dispatch("handheld", "control request").code)
            waitUntil { hc.controlController.state.value.leaseState == LeaseState.HELD }

            assertEquals(
                0,
                runCtl(
                    portFile,
                    listOf(
                        "--window", "handheld",
                        "virtual", "lease", "takeover", "--from", "平板", "--request-id", "t1"
                    )
                ).first
            )
            assertTrue(registry.dispatch("handheld", "status").body.contains("takeover_request=t1"))
            waitUntil { hc.controlController.state.value.takeoverRequest?.requestId == "t1" }
            assertEquals(CommandReply.OK, registry.dispatch("handheld", "takeover reject").code)
            assertTrue(registry.dispatch("handheld", "status").body.contains("takeover_request=none"))
            assertEquals(
                0,
                runCtl(
                    portFile,
                    listOf("--window", "handheld", "virtual", "lease", "takeover", "--request-id", "t2")
                ).first
            )
            assertEquals(CommandReply.OK, registry.dispatch("handheld", "takeover accept").code)
            val accepted = registry.dispatch("handheld", "status").body
            assertTrue(accepted.contains("takeover_status=accepted"))
            assertTrue(accepted.contains("lease_state=IDLE"))
            assertEquals(CommandReply.OK, registry.dispatch("handheld", "control request").code)
            waitUntil { hc.controlController.state.value.leaseState == LeaseState.HELD }

            assertEquals(
                0,
                runCtl(portFile, listOf("--window", "handheld", "virtual", "stop", "fail")).first
            )
            assertEquals(CommandReply.OK, registry.dispatch("handheld", "stop request").code)
            waitUntil { hc.controlController.stopFeedback.value.stage == StopStage.UNCONFIRMED }
            assertEquals(
                0,
                runCtl(portFile, listOf("--window", "handheld", "virtual", "stop", "normal")).first
            )
            assertEquals(CommandReply.OK, registry.dispatch("handheld", "stop request").code)
            waitUntil { hc.controlController.stopFeedback.value.stage == StopStage.CONFIRMED }
            assertEquals(CommandReply.OK, registry.dispatch("handheld", "stop clear").code)
            waitUntil { hc.controlController.stopFeedback.value.stage == StopStage.IDLE }

            assertEquals(
                0,
                runCtl(portFile, listOf("--window", "handheld", "virtual", "stop", "unreachable")).first
            )
            assertEquals(CommandReply.FAILED, registry.dispatch("handheld", "stop request").code)
            assertTrue(registry.dispatch("handheld", "stop status").body.contains("stop_unreachable=1"))
            assertEquals(
                0,
                runCtl(portFile, listOf("--window", "handheld", "virtual", "stop", "normal")).first
            )
            assertEquals(CommandReply.OK, registry.dispatch("handheld", "stop request").code)
            waitUntil { hc.controlController.stopFeedback.value.stage == StopStage.CONFIRMED }
            assertEquals(CommandReply.OK, registry.dispatch("handheld", "stop clear").code)
            waitUntil { hc.controlController.stopFeedback.value.stage == StopStage.IDLE }

            assertEquals(
                0,
                runCtl(portFile, listOf("--window", "handheld", "virtual", "link", "drop")).first
            )
            assertTrue(registry.dispatch("handheld", "status").body.contains("conn=DISCONNECTED"))
            waitUntil { !hc.connected && hc.controlController.state.value.stateUnknown }
            assertEquals(
                0,
                runCtl(portFile, listOf("--window", "handheld", "virtual", "link", "restore")).first
            )
            waitUntil { hc.connected && !hc.controlController.state.value.stateUnknown }
            assertTrue(registry.dispatch("handheld", "status").body.contains("conn=CONNECTED"))

            assertEquals(
                0,
                runCtl(portFile, listOf("--window", "handheld", "virtual", "reset")).first
            )
            val resetTelemetry = registry.dispatch("handheld", "diag status").body
            assertTrue(resetTelemetry.contains("battery=0 imu=0 motors=0"))
            assertTrue(registry.dispatch("handheld", "stop status").body.contains("protection=none"))

            // ---- 平板窗口：HTTP 与 CLI 触发同一套命令与结果 ----
            assertEquals(CommandReply.OK, registry.dispatch("tablet", "dev on").code)
            val tAdded = registry.dispatch("tablet", "virtual add 平板模拟")
            val tId = tAdded.body.substringAfter("id=").substringBefore(' ')
            assertEquals(CommandReply.OK, registry.dispatch("tablet", "virtual select $tId").code)
            assertEquals(CommandReply.OK, registry.dispatch("tablet", "connect").code)
            val tc = tablet.controller
            waitUntil { tc.connected && tc.controlController.state.value.leaseState == LeaseState.HELD }
            val httpBattery = post(
                "http://127.0.0.1:${server.port}/command?window=tablet",
                "virtual telemetry battery 42 --voltage 48.2"
            )
            assertEquals(200, httpBattery.first)
            assertEquals(0, httpBattery.third)
            assertTrue(httpBattery.second.contains("battery=1 soc=42.0 voltage=48.20"))
            val cliStatus = runCtl(
                portFile,
                listOf("--window", "tablet", "virtual", "telemetry", "status")
            )
            assertEquals(0, cliStatus.first)
            assertTrue(cliStatus.second.contains("battery=1 soc=42.0 voltage=48.20"))
            assertTrue(registry.dispatch("tablet", "diag battery").body.contains("soc=42.0"))
            waitUntil { tc.batterySocPercent == 42f }
            assertEquals(42, tc.homeUi.batteryPercent)
            assertEquals(BatteryAlertLevel.NORMAL, tc.globalStatus.battery?.level)

            val httpBad = post(
                "http://127.0.0.1:${server.port}/command?window=tablet",
                "virtual telemetry battery 999"
            )
            assertEquals(CommandReply.BAD_ARGS, httpBad.third)
            val cliBad = runCtl(
                portFile,
                listOf("--window", "tablet", "virtual", "telemetry", "battery", "999")
            )
            assertEquals(CommandReply.BAD_ARGS, cliBad.first)

            // 清理两个窗口。
            assertEquals(CommandReply.OK, registry.dispatch("handheld", "disconnect").code)
            assertEquals(CommandReply.OK, registry.dispatch("handheld", "virtual clear").code)
            assertEquals(CommandReply.OK, registry.dispatch("handheld", "dev off").code)
            assertEquals(CommandReply.OK, registry.dispatch("tablet", "disconnect").code)
            assertEquals(CommandReply.OK, registry.dispatch("tablet", "virtual clear").code)
            assertEquals(CommandReply.OK, registry.dispatch("tablet", "dev off").code)
            assertEquals("robots=0", registry.dispatch("handheld", "virtual list").body)
            assertEquals("robots=0", registry.dispatch("tablet", "virtual list").body)
        } finally {
            server.stop()
            handheld.destroy()
            tablet.destroy()
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun `ui nodes and click are isolated per desktop window and run on each window ui thread`() {
        val root = Files.createTempDirectory("rp-desktop-ui-actions")
        val registry = DesktopCommandRegistry()
        val handheld = createWindow(root, windowProfiles.first { it.id == "handheld" }, registry)
        val tablet = createWindow(root, windowProfiles.first { it.id == "tablet" }, registry)
        try {
            val handheldClicks = AtomicReference<String>("none")
            val tabletClicks = AtomicReference<String>("none")
            handheld.session.uiActionRegistry.register(
                id = "home.nav.settings",
                text = "掌机设置"
            ) { handheldClicks.set(Thread.currentThread().name) }
            tablet.session.uiActionRegistry.register(
                id = "home.nav.settings",
                text = "平板设置"
            ) { tabletClicks.set(Thread.currentThread().name) }
            tablet.session.uiActionRegistry.register(
                id = "tablet.only",
                enabled = false,
                text = "禁用项"
            ) {}
            handheld.session.uiActionRegistry.register(
                id = "broken.action"
            ) { error("window callback boom") }

            val hNodes = registry.dispatch("handheld", "ui nodes")
            assertEquals(CommandReply.OK, hNodes.code)
            assertTrue(hNodes.body.contains("nodes=2"))
            assertTrue(hNodes.body.contains("id=home.nav.settings enabled=1 text=掌机设置"))
            assertFalse(hNodes.body.contains("tablet.only"))

            val tNodes = registry.dispatch("tablet", "ui nodes")
            assertTrue(tNodes.body.contains("nodes=2"))
            assertTrue(tNodes.body.contains("id=home.nav.settings enabled=1 text=平板设置"))
            assertTrue(tNodes.body.contains("id=tablet.only enabled=0 text=禁用项"))
            val tabletOnly = registry.dispatch("tablet", "ui nodes tablet.only")
            assertTrue(tabletOnly.body.startsWith("nodes=1\n"))
            assertTrue(tabletOnly.body.contains("id=tablet.only enabled=0 text=禁用项"))
            assertEquals("nodes=0", registry.dispatch("tablet", "ui nodes missing.").body)

            val hClick = registry.dispatch("handheld", "ui click home.nav.settings")
            assertEquals(CommandReply.OK, hClick.code)
            assertEquals("clicked id=home.nav.settings", hClick.body)
            assertEquals("desktop-ui-handheld", handheldClicks.get())
            assertEquals("none", tabletClicks.get())

            val tClick = registry.dispatch("tablet", "ui click home.nav.settings")
            assertEquals(CommandReply.OK, tClick.code)
            assertEquals("desktop-ui-tablet", tabletClicks.get())

            val disabled = registry.dispatch("tablet", "ui click tablet.only")
            assertEquals(CommandReply.NOT_READY, disabled.code)
            assertTrue(disabled.body.contains("reason=node_disabled"))
            val notFound = registry.dispatch("tablet", "ui click broken.action")
            assertEquals(CommandReply.NOT_READY, notFound.code)
            assertTrue(notFound.body.contains("reason=node_not_found"))
            val failed = registry.dispatch("handheld", "ui click broken.action")
            assertEquals(CommandReply.FAILED, failed.code)
            assertTrue(failed.body.contains("reason=action_failed"))
            assertTrue(failed.body.contains("window callback boom"))

            // 路由仍按窗口独立。
            assertEquals(CommandReply.OK, registry.dispatch("tablet", "ui route settings --tab about").code)
            assertEquals("route=settings settings_tab=about", registry.dispatch("tablet", "ui status").body)
            assertEquals("route=home settings_tab=none", registry.dispatch("handheld", "ui status").body)
        } finally {
            handheld.destroy()
            tablet.destroy()
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun `control config supports fixed port port file and off switch`() {
        val dir = java.nio.file.Paths.get("/tmp/rp-control-test")
        assertEquals(
            DesktopControlConfig(port = 0, portFile = dir.resolve("control-port")),
            resolveControlConfig(emptyArray(), emptyMap(), dir)
        )
        assertEquals(
            DesktopControlConfig(port = 18765, portFile = dir.resolve("control-port")),
            resolveControlConfig(emptyArray(), mapOf("ROBOPARTY_DESKTOP_CONTROL_PORT" to "18765"), dir)
        )
        assertEquals(
            DesktopControlConfig(port = null, portFile = dir.resolve("control-port")),
            resolveControlConfig(emptyArray(), mapOf("ROBOPARTY_DESKTOP_CONTROL_PORT" to "off"), dir)
        )
        assertEquals(
            DesktopControlConfig(port = 19000, portFile = dir.resolve("custom-port")),
            resolveControlConfig(
                arrayOf("--control-port", "19000", "--control-port-file", dir.resolve("custom-port").toString()),
                emptyMap(),
                dir
            )
        )
    }

    private fun waitUntil(timeoutMs: Long = 4_000L, condition: () -> Boolean) {
        val start = System.currentTimeMillis()
        while (!condition()) {
            if (System.currentTimeMillis() - start > timeoutMs) {
                error("condition not met within ${timeoutMs}ms")
            }
            Thread.sleep(10L)
        }
    }

    private fun runCtl(portFile: java.nio.file.Path, args: List<String>): Pair<Int, String> {
        val script = findCtlScript() ?: error("desktop/scripts/ctl not found")
        return runCtl(script, listOf("--port-file", portFile.toString()) + args)
    }

    private fun get(url: String): String {
        val conn = (URL(url).openConnection() as HttpURLConnection)
        conn.requestMethod = "GET"
        conn.connectTimeout = 3000
        conn.readTimeout = 3000
        return conn.inputStream.bufferedReader().use { it.readText() }
    }

    private fun post(url: String, body: String): Triple<Int, String, Int> {
        val conn = (URL(url).openConnection() as HttpURLConnection)
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.connectTimeout = 3000
        conn.readTimeout = 5000
        conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        val status = conn.responseCode
        val text = conn.inputStream.bufferedReader().use { it.readText() }
        val code = conn.getHeaderField("X-Command-Code")?.toIntOrNull() ?: -1
        return Triple(status, text, code)
    }

    private fun findCtlScript(): File? {
        var dir: File? = File(System.getProperty("user.dir") ?: "").absoluteFile
        repeat(5) {
            val candidate = File(dir, "desktop/scripts/ctl")
            if (candidate.isFile) return candidate
            dir = dir?.parentFile
        }
        return null
    }

    private fun runCtl(script: File, args: List<String>): Pair<Int, String> {
        val process = ProcessBuilder(listOf("bash", script.absolutePath) + args)
            .redirectErrorStream(true)
            .start()
        val output = process.inputStream.bufferedReader().use { it.readText() }.trim()
        assertTrue(process.waitFor(10, TimeUnit.SECONDS))
        return process.exitValue() to output
    }
}
