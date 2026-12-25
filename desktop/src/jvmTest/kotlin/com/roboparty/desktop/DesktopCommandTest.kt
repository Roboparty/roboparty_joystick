// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.roboparty.desktop

import com.gamepad.controller.command.CommandReply
import com.gamepad.controller.data.virtual.VirtualTargets
import com.gamepad.controller.domain.model.AppRoute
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
            assertEquals("desktop-ui-handheld", handheld.threadName.get())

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
