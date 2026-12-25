// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.pairing

import com.gamepad.controller.data.auth.KeyValueRobotBindingStorage
import com.gamepad.controller.data.auth.PairingClient
import com.gamepad.controller.data.auth.PairingEndpointAccess
import com.gamepad.controller.data.auth.PairingKeyAccess
import com.gamepad.controller.data.auth.PairingSessionCoordinator
import com.gamepad.controller.data.auth.PairingTransport
import com.gamepad.controller.data.auth.PairingUseCase
import com.gamepad.controller.data.auth.RobotBindingStore
import com.gamepad.controller.data.virtual.VirtualRobotManager
import com.gamepad.controller.data.virtual.VirtualRobotStorage
import com.gamepad.controller.data.virtual.VirtualTargets
import com.gamepad.controller.domain.model.PairingMethod
import com.gamepad.controller.domain.model.PairingPageMode
import com.gamepad.controller.domain.model.PairingTarget
import com.gamepad.controller.domain.model.VirtualPairingLampPolicy
import com.gamepad.controller.presentation.components.settings.ColorPairingStage
import com.gamepad.controller.presentation.components.settings.CodePairingStage
import com.gamepad.controller.platform.KeyValueStorage
import kotlinx.coroutines.runBlocking
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VirtualPairingPageControllerTest {

    private class MemoryStorage : VirtualRobotStorage {
        var value: String? = null
        override fun read(): String? = value
        override fun write(json: String) {
            value = json
        }
    }

    private class MemoryKeyValue : KeyValueStorage {
        private val values = mutableMapOf<String, Any?>()
        private val strings = mutableMapOf<String, String>()
        override fun getString(key: String, defaultValue: String?): String? = strings[key] ?: defaultValue
        override fun putString(key: String, value: String?) {
            if (value == null) strings.remove(key) else strings[key] = value
        }
        override fun getBoolean(key: String, defaultValue: Boolean): Boolean = values[key] as? Boolean ?: defaultValue
        override fun putBoolean(key: String, value: Boolean) { values[key] = value }
        override fun getInt(key: String, defaultValue: Int): Int = values[key] as? Int ?: defaultValue
        override fun putInt(key: String, value: Int) { values[key] = value }
        override fun getLong(key: String, defaultValue: Long): Long = values[key] as? Long ?: defaultValue
        override fun putLong(key: String, value: Long) { values[key] = value }
        override fun remove(key: String) { strings.remove(key); values.remove(key) }
        override fun contains(key: String): Boolean = key in strings || key in values
        override fun clear() { strings.clear(); values.clear() }
    }

    private class FakeKeys : PairingKeyAccess {
        private var appKeyId = ""
        override fun ensurePublicKeyBase64(): String = "pub"
        override fun appKeyId(): String = appKeyId
        override fun setAppKeyId(value: String) { appKeyId = value }
        override fun signBase64(message: String): String = "sig"
    }

    private class FakeEndpoints(var host: String = "", var port: Int = 9000) : PairingEndpointAccess {
        override val serverHost: String get() = host
        override val serverPort: Int get() = port
        override fun setServerHost(value: String?) { host = value.orEmpty() }
        override fun setServerPort(value: Int?) { if (value != null) port = value }
    }

    private class NoNetwork : PairingTransport {
        override fun post(host: String, port: Int, path: String, body: String): String =
            error("virtual pairing must not hit network: $path")
    }

    private data class Harness(
        val controller: PairingPageController,
        val robots: VirtualRobotManager,
        val bindings: RobotBindingStore,
        val endpoints: FakeEndpoints,
        val target: PairingTarget,
        val robotId: String,
        val events: MutableList<String>,
        val connected: MutableList<PairingUseCase.Outcome>
    )

    private fun harness(initialMethod: String = "color"): Harness = runBlocking {
        // useCase/controller constructor is synchronous; runBlocking only for convenience later.
        val robots = VirtualRobotManager(MemoryStorage(), { 10_000L }, Random(7))
        val added = robots.add("客厅")
        val profile = if (initialMethod == "code") {
            robots.startSession(VirtualTargets.host(added.id), "code")!!
            robots.get(added.id)!!
        } else {
            robots.get(added.id)!!
        }
        val host = VirtualTargets.host(added.id)
        val endpoints = FakeEndpoints(host, 9000)
        val bindings = RobotBindingStore(KeyValueRobotBindingStorage(MemoryKeyValue()))
        val useCase = PairingUseCase(
            keys = FakeKeys(),
            bindingStore = bindings,
            endpoints = endpoints,
            client = PairingClient(5000, NoNetwork()),
            deviceName = "Test",
            virtualRobots = robots
        )
        val events = mutableListOf<String>()
        val connected = mutableListOf<PairingUseCase.Outcome>()
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Unconfined)
        val controller = PairingPageController(
            backend = com.gamepad.controller.data.auth.UseCasePairingBackend(useCase),
            coordinator = PairingSessionCoordinator { 10_000L },
            scope = scope,
            clock = { 10_000L },
            onConnectRequested = { _, outcome ->
                connected += outcome
                events += "connect:${outcome.serial}"
            },
            onReturned = { _, _, message -> events += "return:$message" }
        )
        val target = PairingTarget(
            displayName = VirtualTargets.displayName(profile.name),
            host = host,
            port = 9000,
            virtual = true
        )
        Harness(controller, robots, bindings, endpoints, target, added.id, events, connected)
    }

    private fun awaitCondition(timeoutMs: Long = 2_000L, condition: () -> Boolean) {
        val start = System.currentTimeMillis()
        while (!condition()) {
            if (System.currentTimeMillis() - start > timeoutMs) error("condition timeout")
            Thread.sleep(10L)
        }
    }

    @Test
    fun `virtual color flow replays retries wrong colors and completes connect`() {
        val h = harness("color")
        val profile = h.robots.get(h.robotId)!!
        h.controller.startVirtualPairing(h.target, "color")
        awaitCondition {
            h.controller.page.value.mode == PairingPageMode.COLOR &&
                h.controller.page.value.color.stage == ColorPairingStage.SELECTING
        }
        val page = h.controller.page.value
        assertNotNull(VirtualPairingLampPolicy.build(page, profile, nowMs = 10_000L + 3_000L))

        // 输错颜色（首色故意与提示不同）：保留会话、清空已选并继续显示灯窗。
        val wrongFirst = if (profile.pairingColors.first() == "red") "yellow" else "red"
        (listOf(wrongFirst) + profile.pairingColors.drop(1)).forEach(h.controller::onColorClick)
        h.controller.onSubmit()
        awaitCondition { h.controller.page.value.color.errorCode == "PAIR_COLOR_INVALID" }
        assertEquals(PairingPageMode.COLOR, h.controller.page.value.mode)
        assertNotNull(h.controller.page.value.color.session)

        // 重新闪灯清空选择并重设开始时间。
        h.controller.onReflash()
        awaitCondition { h.controller.page.value.color.stage == ColorPairingStage.SELECTING && h.controller.page.value.color.error == null }
        assertTrue(h.controller.page.value.color.selectedColors.isEmpty())

        // 正确颜色 -> 成功 -> 完成并连接，绑定保存。
        profile.pairingColors.forEach(h.controller::onColorClick)
        h.controller.onSubmit()
        awaitCondition { h.controller.page.value.color.stage == ColorPairingStage.SUCCESS }
        assertNotNull(h.controller.page.value.color.outcome)
        assertNull(VirtualPairingLampPolicy.build(h.controller.page.value, h.robots.get(h.robotId), 10_000L))

        h.controller.onModalAction(PairingModalAction.COMPLETE_CONNECT)
        assertEquals(1, h.connected.size)
        assertEquals(VirtualTargets.serial(h.robotId), h.connected.first().serial)
        assertEquals(VirtualTargets.host(h.robotId), h.endpoints.host)
        assertTrue(h.bindings.loadAll().any { it.virtualId == h.robotId })
        assertEquals(PairingPageMode.IDLE, h.controller.page.value.mode)
    }

    @Test
    fun `virtual code flow switches method cancels cleanly and shows prompt code`() {
        val h = harness("code")
        h.controller.startVirtualPairing(h.target, "code")
        awaitCondition {
            h.controller.page.value.mode == PairingPageMode.CODE &&
                h.controller.page.value.code.stage == CodePairingStage.ENTERING
        }
        val codePrompt = h.robots.get(h.robotId)!!.pairingCode
        val lamp = VirtualPairingLampPolicy.build(
            h.controller.page.value,
            h.robots.get(h.robotId),
            nowMs = 10_000L
        )!!
        assertEquals(codePrompt, lamp.code)

        // 切到灯色方式：旧 code 会话取消、新 color 会话启动、灯窗更新为灯色。
        h.controller.onSwitchMethod(PairingMethod.COLOR)
        awaitCondition {
            h.controller.page.value.mode == PairingPageMode.COLOR &&
                h.controller.page.value.color.stage == ColorPairingStage.SELECTING
        }
        val colorLamp = VirtualPairingLampPolicy.build(
            h.controller.page.value,
            h.robots.get(h.robotId),
            nowMs = 10_000L + 3_000L
        )!!
        assertEquals("color", colorLamp.method)
        assertEquals(h.robots.get(h.robotId)!!.pairingColors, colorLamp.colors)

        // 取消返回列表：恢复页面空闲并回调返回。
        h.controller.returnToList()
        awaitCondition { h.controller.page.value.mode == PairingPageMode.IDLE }
        assertTrue(h.controller.page.value.target == null)
        assertEquals(1, h.events.count { it.startsWith("return:") })
        assertNull(h.bindings.load())
    }
}
