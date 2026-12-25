// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation

import com.gamepad.controller.data.auth.PairingClient
import com.gamepad.controller.data.auth.PairingEndpointAccess
import com.gamepad.controller.data.auth.PairingKeyAccess
import com.gamepad.controller.data.auth.PairingSessionCoordinator
import com.gamepad.controller.data.auth.PairingTransport
import com.gamepad.controller.data.auth.PairingUseCase
import com.gamepad.controller.data.auth.PairedApp
import com.gamepad.controller.data.auth.RobotBindingStore
import com.gamepad.controller.data.auth.KeyValueRobotBindingStorage
import com.gamepad.controller.data.model.AboutIdentity
import com.gamepad.controller.data.model.DeviceIdentity
import com.gamepad.controller.data.model.FullAbout
import com.gamepad.controller.data.model.enums.ConnectionStatus
import com.gamepad.controller.data.network.WifiConnectOutcome
import com.gamepad.controller.data.network.WifiFailureReason
import com.gamepad.controller.data.network.WifiNetworkInfo
import com.gamepad.controller.data.service.VirtualControlChannel
import com.gamepad.controller.data.settings.DeveloperModeStore
import com.gamepad.controller.data.settings.HapticsSettingStorage
import com.gamepad.controller.data.settings.HapticsSettingStore
import com.gamepad.controller.data.settings.SafetyAcknowledgementStorage
import com.gamepad.controller.data.settings.SafetyAcknowledgementStore
import com.gamepad.controller.data.virtual.VirtualRobotManager
import com.gamepad.controller.data.virtual.VirtualRobotProfile
import com.gamepad.controller.data.virtual.VirtualTargets
import com.gamepad.controller.domain.model.AppRoute
import com.gamepad.controller.domain.model.AppShellModelFactory
import com.gamepad.controller.domain.model.AppDerivedInput
import com.gamepad.controller.domain.model.ConfirmPageMode
import com.gamepad.controller.domain.model.DeviceSummaryFactory
import com.gamepad.controller.domain.model.DeveloperModeController
import com.gamepad.controller.domain.model.DiscoveryEvent
import com.gamepad.controller.domain.model.DiscoveryScanPhase
import com.gamepad.controller.domain.model.DiscoveryScreen
import com.gamepad.controller.domain.model.HapticsEvent
import com.gamepad.controller.domain.model.MyDevicesDialogKind
import com.gamepad.controller.domain.model.MyDevicesPrimaryAction
import com.gamepad.controller.domain.model.PairingPageMode
import com.gamepad.controller.domain.model.PairingTarget
import com.gamepad.controller.domain.model.RobotBodyState
import com.gamepad.controller.domain.model.RobotBodyStatusUi
import com.gamepad.controller.domain.model.RobotControlState
import com.gamepad.controller.domain.model.SAFETY_NOTICE_VERSION
import com.gamepad.controller.domain.model.SpeedSyncState
import com.gamepad.controller.domain.model.TerminalType
import com.gamepad.controller.platform.AppClock
import com.gamepad.controller.platform.KeyValueStorage
import com.gamepad.controller.platform.PlatformStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import java.util.concurrent.CountDownLatch
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNotEquals
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class AppSessionControllerTest {

    private class TestClock(var now: Long = 1_000_000L) : AppClock {
        override fun uptimeMs(): Long = now
        override fun nowMs(): Long = now
    }

    private class MemoryKeyValueStorage : KeyValueStorage {
        private val map = linkedMapOf<String, Any>()
        val stringReads = mutableMapOf<String, Int>()
        override fun getString(key: String, defaultValue: String?): String? {
            stringReads[key] = (stringReads[key] ?: 0) + 1
            return map[key] as? String ?: defaultValue
        }
        override fun putString(key: String, value: String?) {
            if (value == null) map.remove(key) else map[key] = value
        }
        override fun getBoolean(key: String, defaultValue: Boolean): Boolean =
            map[key] as? Boolean ?: defaultValue
        override fun putBoolean(key: String, value: Boolean) { map[key] = value }
        override fun getInt(key: String, defaultValue: Int): Int = map[key] as? Int ?: defaultValue
        override fun putInt(key: String, value: Int) { map[key] = value }
        override fun getLong(key: String, defaultValue: Long): Long =
            map[key] as? Long ?: defaultValue
        override fun putLong(key: String, value: Long) { map[key] = value }
        override fun remove(key: String) { map.remove(key) }
        override fun contains(key: String): Boolean = map.containsKey(key)
        override fun clear() { map.clear() }
    }

    private class MemoryPlatformStorage : PlatformStorage {
        private val stores = mutableMapOf<String, MemoryKeyValueStorage>()
        override fun open(name: String): KeyValueStorage = stores.getOrPut(name) { MemoryKeyValueStorage() }
        fun reads(name: String, key: String): Int = stores[name]?.stringReads?.get(key) ?: 0
    }

    private class MemoryAckStorage : SafetyAcknowledgementStorage {
        private val keys = linkedSetOf<String>()
        override fun readAll(): Set<String> = keys.toSet()
        override fun put(key: String) { keys += key }
        override fun clear() { keys.clear() }
    }

    private class MemoryHapticsStorage(var value: Boolean? = null) : HapticsSettingStorage {
        override fun read(): Boolean? = value
        override fun write(enabled: Boolean) { value = enabled }
    }

    private class FakeKeyAccess : PairingKeyAccess {
        private var appKey = "test-app-key"
        override fun ensurePublicKeyBase64(): String = "public-key"
        override fun appKeyId(): String = appKey
        override fun setAppKeyId(value: String) { appKey = value }
        override fun signBase64(message: String): String = "sign:$message"
    }

    private class FakeTransport : PairingTransport {
        override fun post(host: String, port: Int, path: String, body: String): String {
            error("测试不应发起真实网络请求: $path")
        }
    }

    private data class ToastRecord(val message: String, val warning: Boolean)

    private class FakePlatform(
        storage: PlatformStorage,
        private val clock: TestClock
    ) : AppSessionPlatform {
        var terminal = TerminalType.HANDHELD
        var connectedHost: String? = null
        var serverHostValue = "10.0.0.1"
        var serverPortValue = 9000
        var body = RobotBodyStatusUi(
            RobotBodyState.DISABLED,
            "失能",
            "机器人已失能，电机未使能"
        )
        var battery: Float? = null
        var apSupportedValue = true
        var busy = false
        var scanOutcome: SessionScanOutcome = SessionScanOutcome.Scanned(emptyList(), emptySet())
        var connectOutcome: WifiConnectOutcome = WifiConnectOutcome.Connected("")
        var scanCount = 0
        val linkEstablished = mutableListOf<String>()
        val savedPasswords = mutableMapOf<String, String>()
        val toasts = mutableListOf<ToastRecord>()
        val haptics = mutableListOf<HapticsEvent>()
        val virtualReturns = mutableListOf<Pair<Boolean, String>>()
        val pairingConnected = mutableListOf<PairingTarget>()
        val pairedVirtualCompleted = mutableListOf<String>()
        val bindingCompleted = mutableListOf<String>()
        val renamedProfiles = mutableListOf<VirtualRobotProfile>()
        val endpointSwitchesOffVirtual = mutableListOf<Unit>()
        var pairingErrors = 0
        var apps: List<PairedApp> = listOf(
            PairedApp(appKeyId = "other-app", deviceName = "平板", scopes = listOf("read"))
        )
        val revokedApps = mutableSetOf<String>()
        var validationBinding: RobotBindingStore.Binding? = null
        var validationIdentity: DeviceIdentity? = null
        var validationProtocol: Int? = null
        var validationFeatures: Set<String> = emptySet()
        var strictConnect = false
        var identityValue: DeviceIdentity? = null
        var fullAboutValue: FullAbout? = null
        var publicAboutValue: com.gamepad.controller.data.model.PublicAbout? = null
        var robotNameValue: String? = null
        var identityForHost: (String) -> DeviceIdentity? = { null }
        var fullAboutForHost: (String) -> FullAbout? = { null }
        var robotNameForHost: (String) -> String? = { null }
        var requestResultOverride: ConnectionStartResult? = null
        var enterControlRejectWarning = false
        var openConfirmFallback = false
        val endpointChanges = mutableListOf<Pair<String?, Int?>>()
        val storage = storage

        override fun terminalType(): TerminalType = terminal
        override fun appVersion(): String = "1.3.0"
        override fun connectionStatus(): ConnectionStatus =
            if (connectedHost != null) ConnectionStatus.CONNECTED else ConnectionStatus.DISCONNECTED
        override fun isConnected(): Boolean = connectedHost != null
        override fun serverHost(): String = serverHostValue
        override fun serverPort(): Int = serverPortValue
        override fun connectionError(): String? = null
        override fun displayHost(): String = connectedHost ?: serverHostValue
        override fun displayPort(): Int = serverPortValue
        override fun activeConnectionHost(): String? = connectedHost
        override fun bodyStatus(): RobotBodyStatusUi = body
        override fun batterySocPercent(): Float? = battery
        override fun robotName(): String? = robotNameValue
        override fun identity(): DeviceIdentity? = identityValue
        override fun fullAbout(): FullAbout? = fullAboutValue
        override fun publicAbout(): com.gamepad.controller.data.model.PublicAbout? = publicAboutValue
        override fun hasGamepad(): Boolean = terminal != TerminalType.TABLET
        override fun isConnectBusy(): Boolean = busy || connectedHost != null
        override fun apSupported(): Boolean = apSupportedValue
        override fun offlineBindingsShowRobotInfo(): Boolean = false

        override fun applyEndpointConfig(host: String?, port: Int?, clearError: Boolean) {
            serverHostValue = host?.takeIf { it.isNotBlank() } ?: "10.0.0.1"
            serverPortValue = port ?: 9000
        }

        override fun requestConnection(host: String, port: Int): ConnectionStartResult {
            requestResultOverride?.let { return it }
            if (!VirtualTargets.isVirtualHost(host)) return ConnectionStartResult.FAILED
            connectedHost = host
            serverHostValue = host
            serverPortValue = port
            identityValue = identityForHost(host)
            fullAboutValue = fullAboutForHost(host)
            robotNameValue = robotNameForHost(host)
            return ConnectionStartResult.CONNECTED
        }

        override fun disconnectTransport() {
            if (connectedHost == null) return
            connectedHost = null
            serverHostValue = "10.0.0.1"
        }

        override fun onEndpointChanged(host: String?, port: Int?) {
            endpointChanges += host to port
            identityValue = null
            fullAboutValue = null
            publicAboutValue = null
            robotNameValue = null
        }

        override fun enterControlRejectedToastWarning(): Boolean = enterControlRejectWarning
        override fun openConfirmFallbackNavigatesToConfirm(): Boolean = openConfirmFallback

        override fun onEndpointsSwitchedOffVirtual() { endpointSwitchesOffVirtual += Unit }
        override fun validationIdentity(): DeviceIdentity? = validationIdentity
        override fun validationProtocolVersion(): Int? = validationProtocol
        override fun validationFeatures(): Set<String> = validationFeatures
        override fun validationBinding(): RobotBindingStore.Binding? = validationBinding
        override fun validateStrictOnConnect(): Boolean = strictConnect
        override fun confirmRetryAllowed(): Boolean = true
        override fun confirmRetryDelayMs(): Long = 0L
        override fun onHaptic(event: HapticsEvent) { haptics += event }
        override fun onMyDevicesDecisionHaptic(event: HapticsEvent) { haptics += event }
        override fun onToast(message: String, warning: Boolean) {
            toasts += ToastRecord(message, warning)
            if (warning) haptics += HapticsEvent.FAIL_OR_BLOCK
        }

        override suspend fun scanNetworks(): SessionScanOutcome {
            scanCount += 1
            return scanOutcome
        }

        override suspend fun connectAccessPoint(
            ssid: String,
            password: String?
        ): WifiConnectOutcome = connectOutcome

        override fun savedApPassword(ssid: String): String? = savedPasswords[ssid]
        override fun rememberApPassword(ssid: String, password: String) {
            savedPasswords[ssid] = password
        }
        override fun forgetApPassword(ssid: String) { savedPasswords.remove(ssid) }
        override fun onLinkEstablished(ssid: String) { linkEstablished += ssid }
        override fun onPairingError() { pairingErrors += 1 }
        override fun onVirtualPairingReturned(wasActive: Boolean, message: String) {
            virtualReturns += wasActive to message
        }
        override fun onVirtualRobotRenamed(profile: VirtualRobotProfile) { renamedProfiles += profile }
        override fun onPairingConnected(target: PairingTarget, outcome: PairingUseCase.Outcome) {
            pairingConnected += target
        }
        override fun onPairedVirtualConnectCompleted(name: String) { pairedVirtualCompleted += name }
        override fun onBindingConnectCompleted(name: String) { bindingCompleted += name }

        override suspend fun listTrustedApps(
            binding: RobotBindingStore.Binding
        ): List<PairedApp> = apps

        override suspend fun revokeTrustedApp(
            appKeyId: String,
            binding: RobotBindingStore.Binding
        ) {
            revokedApps += appKeyId
        }

        override fun trustAppKeyId(): String = "test-app-key"
        override fun applyTrustOverlay(targetKey: String, apps: List<PairedApp>): List<PairedApp> =
            apps.map { app -> if (app.appKeyId in revokedApps) app.copy(revoked = true) else app }

        override fun recordTrustRevoked(targetKey: String, appKeyId: String) {
            revokedApps += appKeyId
        }
    }

    private class Harness {
        val clock = TestClock()
        val storage = MemoryPlatformStorage()
        val platform = FakePlatform(storage, clock)
        val bindingStore = RobotBindingStore(
            KeyValueRobotBindingStorage(storage.open(RobotBindingStore.PREFS_NAME))
        )
        val acks = SafetyAcknowledgementStore(MemoryAckStorage())
        val hapticsStore = HapticsSettingStore(MemoryHapticsStorage())
        val developerController = DeveloperModeController(
            DeveloperModeStore(storage),
            clock
        )
        val virtualRobots = VirtualRobotManager(storage, clock)
        val endpoints = object : PairingEndpointAccess {
            override val serverHost: String get() = platform.serverHost()
            override val serverPort: Int get() = platform.serverPort()
            override fun setServerHost(value: String?) {
                platform.serverHostValue = value ?: ""
            }
            override fun setServerPort(value: Int?) {
                platform.serverPortValue = value ?: 9000
            }
        }
        val pairingUseCase = PairingUseCase(
            keys = FakeKeyAccess(),
            bindingStore = bindingStore,
            endpoints = endpoints,
            client = PairingClient(1_000, FakeTransport()),
            deviceName = "测试掌机",
            identityProbe = { _, _, _ -> false },
            virtualRobots = virtualRobots
        )
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val controller = AppSessionController(
            scope = scope,
            clock = clock,
            controlChannel = VirtualControlChannel(virtualRobots),
            bindingStore = bindingStore,
            safetyAcknowledgements = acks,
            hapticsSettingStore = hapticsStore,
            developerController = developerController,
            virtualRobots = virtualRobots,
            pairingUseCase = pairingUseCase,
            pairingSessionCoordinator = PairingSessionCoordinator { clock.nowMs() },
            platform = platform
        )

        fun unlockDeveloper() {
            repeat(10) {
                clock.now += 100L
                controller.onAboutVersionTap()
            }
        }

        fun pairVirtual(robot: VirtualRobotProfile) {
            val current = virtualRobots.get(robot.id) ?: robot
            val host = VirtualTargets.host(current.id)
            platform.applyEndpointConfig(host, VirtualTargets.DEFAULT_PORT)
            val session = runBlocking { pairingUseCase.startColorPairing() }
            runBlocking {
                pairingUseCase.submitColors(session.sessionId, current.pairingColors)
            }
            controller.refreshBindings()
        }

        fun dispose() {
            scope.cancel()
        }
    }

    private fun waitUntil(timeoutMs: Long = 2_000L, condition: () -> Boolean) {
        val start = System.currentTimeMillis()
        while (!condition()) {
            if (System.currentTimeMillis() - start > timeoutMs) {
                error("condition not met within ${timeoutMs}ms")
            }
            Thread.sleep(5L)
        }
    }

    @Test
    fun `paired virtual robot connect confirm safety then control remembers robot and version`() {
        val h = Harness()
        try {
            h.unlockDeveloper()
            assertTrue(h.controller.addVirtualRobot("客厅"))
            val robot = h.virtualRobots.all().single()
            h.pairVirtual(robot)

            assertTrue(h.controller.connectPairedVirtual(robot.id))
            assertEquals(AppRoute.CONFIRM, h.controller.sessionState.value.route)
            assertEquals(ConfirmPageMode.FIRST_CONFIRM, h.controller.confirmState.value.mode)
            assertTrue(h.controller.connected)
            assertEquals(
                listOf(VirtualTargets.displayName("客厅")),
                h.platform.pairedVirtualCompleted
            )

            h.controller.onConfirmPrimary()
            assertEquals(AppRoute.CONTROL, h.controller.sessionState.value.route)
            assertTrue(h.controller.safetyNotice.value.visible)
            assertFalse(h.controller.safetyNotice.value.canConfirm)
            listOf(0, 1, 2).forEach(h.controller::onSafetyToggle)
            assertTrue(h.controller.safetyNotice.value.canConfirm)
            h.controller.onSafetyConfirm()
            assertFalse(h.controller.safetyNotice.value.visible)
            val robotId = h.controller.currentRobotIdForSafety()
            assertTrue(h.safetyAcknowledged(h.acks, robotId))
            assertFalse(h.acks.hasAcknowledged(robotId, "v9.9"))

            h.controller.onConfirmDisconnect()
            assertEquals(AppRoute.HOME, h.controller.sessionState.value.route)
            assertFalse(h.controller.connected)
            assertEquals(ConfirmPageMode.FIRST_CONFIRM, h.controller.confirmState.value.mode)

            assertTrue(h.controller.connectPairedVirtual(robot.id))
            assertEquals(AppRoute.CONFIRM, h.controller.sessionState.value.route)
            h.controller.onConfirmPrimary()
            assertEquals(AppRoute.CONTROL, h.controller.sessionState.value.route)
            assertFalse(h.controller.safetyNotice.value.visible)
        } finally {
            h.dispose()
        }
    }

    @Test
    fun `safety cancel and device disconnect follow shared policies`() {
        val h = Harness()
        try {
            h.unlockDeveloper()
            assertTrue(h.controller.addVirtualRobot("机器人A"))
            val robot = h.virtualRobots.all().single()
            h.pairVirtual(robot)
            assertTrue(h.controller.connectPairedVirtual(robot.id))
            h.controller.onConfirmPrimary()
            assertTrue(h.controller.safetyNotice.value.visible)

            // 非失能态不允许取消安全须知。
            h.platform.body = RobotBodyStatusUi(
                RobotBodyState.ENABLED,
                "使能",
                "机器人已使能"
            )
            h.controller.onSafetyCancel()
            assertTrue(h.controller.safetyNotice.value.visible)
            assertTrue(h.platform.toasts.last().warning)
            assertTrue(h.platform.haptics.contains(HapticsEvent.FAIL_OR_BLOCK))

            // 失能态允许取消并回到确认页；随后确认页回到首页。
            h.platform.body = RobotBodyStatusUi(
                RobotBodyState.DISABLED,
                "失能",
                "机器人已失能，电机未使能"
            )
            h.controller.onSafetyCancel()
            assertFalse(h.controller.safetyNotice.value.visible)
            assertEquals(AppRoute.CONFIRM, h.controller.sessionState.value.route)
            assertEquals(ConfirmPageMode.FIRST_CONFIRM, h.controller.confirmState.value.mode)
            h.controller.onConfirmDisconnect()
            assertEquals(AppRoute.HOME, h.controller.sessionState.value.route)
            assertFalse(h.controller.connected)
        } finally {
            h.dispose()
        }
    }

    @Test
    fun `validation gate failure routes to confirm error state`() {
        val h = Harness()
        try {
            h.unlockDeveloper()
            assertTrue(h.controller.addVirtualRobot("校验"))
            val robot = h.virtualRobots.all().single()
            h.pairVirtual(robot)
            h.platform.strictConnect = true
            h.platform.validationBinding = null
            h.platform.validationIdentity = null
            h.platform.validationFeatures = emptySet()
            assertTrue(h.controller.connectPairedVirtual(robot.id))
            assertEquals(AppRoute.CONFIRM, h.controller.sessionState.value.route)
            assertEquals(ConfirmPageMode.VALIDATION_ERROR, h.controller.confirmState.value.mode)
            assertFalse(h.controller.confirmState.value.canStartControl)
            assertTrue(h.controller.currentRobotIdForSafety().isNotBlank())
        } finally {
            h.dispose()
        }
    }

    @Test
    fun `recoverable speed validation failure retries through shared controller`() {
        val h = Harness()
        try {
            h.unlockDeveloper()
            assertTrue(h.controller.addVirtualRobot("速度"))
            val robot = h.virtualRobots.all().single()
            h.pairVirtual(robot)
            val host = VirtualTargets.host(robot.id)
            val binding = h.bindingStore.loadAll().single()
            val identity = h.virtualRobots.identity(host)
            assertNotNull(identity)
            h.platform.strictConnect = true
            h.platform.validationBinding = binding
            h.platform.validationIdentity = identity
            h.platform.validationProtocol = identity.protocolVersion
            h.platform.validationFeatures = identity.features.toSet()
            assertTrue(h.controller.connectPairedVirtual(robot.id))
            assertEquals(ConfirmPageMode.FIRST_CONFIRM, h.controller.confirmState.value.mode)
            assertTrue(h.controller.confirmState.value.canStartControl)

            val failure = h.controller.runConnectionValidation(
                connected = true,
                request = ConfirmValidationRequest(speedFault = true),
                navigate = true,
                forConnection = false,
                haptic = false
            )
            assertNotNull(failure)
            assertTrue(failure.recoverable)
            assertEquals(ConfirmPageMode.VALIDATION_ERROR, h.controller.confirmState.value.mode)
            assertFalse(h.controller.confirmState.value.canStartControl)

            h.controller.onConfirmRetry()
            waitUntil {
                h.controller.confirmState.value.mode == ConfirmPageMode.FIRST_CONFIRM &&
                    h.controller.confirmState.value.canStartControl
            }
            assertTrue(h.controller.confirmState.value.validated)
        } finally {
            h.dispose()
        }
    }

    @Test
    fun `my devices switch dialog refresh and revoke trust use shared orchestration`() {
        val h = Harness()
        try {
            h.unlockDeveloper()
            assertTrue(h.controller.addVirtualRobot("客厅"))
            val robot = h.virtualRobots.all().single()
            h.pairVirtual(robot)
            assertTrue(h.controller.connectPairedVirtual(robot.id))

            // 当前设备搜索不存在 → 警告 toast。
            h.controller.onMyDevicesConnectBinding("missing")
            assertTrue(h.platform.toasts.last().warning)
            assertTrue(h.platform.toasts.last().message.contains("未找到"))

            h.controller.refreshBindings()
            assertEquals(1, h.controller.bindings.value.size)
            assertNotNull(h.controller.deriveModels().myDevicesState.current)

            // 非失能态请求断开被拦截为提示弹窗，不直接执行断开。
            h.platform.body = RobotBodyStatusUi(RobotBodyState.ENABLED, "使能", "已使能")
            h.controller.onMyDevicesRequestDisconnect()
            assertEquals(
                MyDevicesDialogKind.DISCONNECT_BLOCK_NOT_DISABLED,
                h.controller.myDevicesDialog.value?.kind
            )
            h.controller.dismissMyDevicesDialog()
            assertTrue(h.controller.myDevicesDialog.value == null)

            // 信任列表刷新与吊销模拟。
            h.controller.refreshTrustDevices(null)
            waitUntil { h.controller.myDevicesTrust.value.loaded }
            assertEquals("other-app", h.controller.myDevicesTrust.value.items.single().appKeyId)
            val targetKey = h.controller.myDevicesTrust.value.targetKey
            h.controller.revokeTrustedDevice("other-app", targetKey)
            waitUntil { h.controller.myDevicesTrust.value.items.singleOrNull()?.revoked == true }
            assertTrue("other-app" in h.platform.revokedApps)
            assertTrue(h.platform.toasts.any { it.message.contains("已删除/吊销设备 other-app") })
        } finally {
            h.dispose()
        }
    }

    @Test
    fun `developer mode and virtual robot lifecycle update endpoints bindings and discovery`() {
        val h = Harness()
        try {
            h.unlockDeveloper()
            assertTrue(h.controller.developerEnabled)
            assertTrue(h.controller.addVirtualRobot("虚拟一"))
            val robot = h.virtualRobots.all().single()
            assertTrue(h.controller.deriveModels().developerUiState.robots.single().name == "虚拟一")

            assertTrue(h.controller.renameVirtualRobot(robot.id, "新名字"))
            assertEquals("新名字", h.virtualRobots.get(robot.id)?.name)
            assertEquals(1, h.platform.renamedProfiles.size)
            h.controller.refreshVirtualPrompt(robot.id)
            assertTrue(h.platform.toasts.any { it.message.contains("已刷新虚拟") })

            h.pairVirtual(robot)
            h.controller.refreshBindings()
            assertTrue(h.controller.deriveModels().candidates.single().paired)
            assertTrue(h.controller.isVirtualPaired(h.virtualRobots.get(robot.id)!!))

            // 开启/关闭开发者模式同步发现候选与虚拟连接。
            h.controller.setDeveloperModeEnabled(false)
            assertFalse(h.controller.developerEnabled)
            assertTrue(h.controller.deriveModels().candidates.isEmpty())
            assertTrue(h.controller.discoveryState.value.devices.none { it.isVirtual })

            h.controller.setShowVirtualDebug(true)
            assertTrue(h.controller.showVirtualDebug.value)

            h.controller.setDeveloperModeEnabled(true)
            assertTrue(h.controller.developerEnabled)
            assertTrue(h.controller.connectPairedVirtual(robot.id))
            h.controller.setDeveloperModeEnabled(false)
            assertFalse(h.controller.connected)
            assertTrue(h.platform.endpointSwitchesOffVirtual.isNotEmpty())
            assertFalse(h.controller.deriveModels().candidates.any())

            h.controller.setDeveloperModeEnabled(true)
            h.controller.removeVirtualRobot(robot.id)
            assertTrue(h.virtualRobots.all().isEmpty())
            assertTrue(h.controller.bindings.value.isEmpty())
        } finally {
            h.dispose()
        }
    }

    @Test
    fun `discovery reducer drives scan ap password and virtual connect effects`() {
        val h = Harness()
        try {
            h.unlockDeveloper()
            assertTrue(h.controller.addVirtualRobot("附近"))
            val robot = h.virtualRobots.all().single()
            h.platform.scanOutcome = SessionScanOutcome.Scanned(
                networks = listOf(
                    WifiNetworkInfo(
                        ssid = "RP-Hotspot",
                        bssid = "aa:bb",
                        rssi = -50,
                        level = 3,
                        security = "WPA2",
                        frequency = 2412
                    )
                ),
                savedSsids = emptySet()
            )
            h.controller.navigateRoute(AppRoute.DISCOVER)
            h.controller.prepareDiscovery()
            h.controller.startDiscoveryScan()
            waitUntil {
                h.controller.discoveryState.value.scanPhase == DiscoveryScanPhase.DONE
            }
            val state = h.controller.discoveryState.value
            assertTrue(state.devices.any { it.virtualId == robot.id })
            val real = state.devices.first { !it.isVirtual }
            assertEquals("RP-Hotspot", real.ssid)
            assertFalse(real.remembered)

            // 真实机器人 AP 密码提交 → 平台 connect/密码记忆 → Proceed 钩子。
            val ssid = real.ssid
            h.controller.onDiscoverCardClick(ssid)
            h.controller.onDiscoverConnect(ssid)
            h.controller.onApPasswordChanged("secret")
            h.controller.onApPasswordSubmit()
            waitUntil { h.platform.linkEstablished.contains(ssid) }
            assertEquals("secret", h.platform.savedPasswords[ssid])
            assertEquals(DiscoveryScreen.LIST, h.controller.discoveryState.value.screen)

            // 虚拟机器人已配对：发现流程直接连接并进入确认页。
            h.pairVirtual(robot)
            h.controller.syncCandidates()
            val virtual = h.controller.discoveryState.value.devices.first { it.virtualId == robot.id }
            h.controller.applyDiscovery(
                DiscoveryEvent.ConnectClick(
                    ssid = virtual.key,
                    savedPassword = null,
                    robotConnected = false
                )
            )
            assertEquals(AppRoute.CONFIRM, h.controller.sessionState.value.route)
            assertTrue(h.controller.connected)
            assertEquals(listOf(VirtualTargets.displayName("附近")), h.platform.pairedVirtualCompleted)
        } finally {
            h.dispose()
        }
    }

    @Test
    fun `unpaired virtual discovery launches pairing page and cancel restores endpoints`() {
        val h = Harness()
        try {
            h.unlockDeveloper()
            assertTrue(h.controller.addVirtualRobot("待配对"))
            val robot = h.virtualRobots.all().single()
            h.controller.navigateRoute(AppRoute.SETTINGS)
            h.controller.dispatchSession(
                com.gamepad.controller.domain.model.AppSessionEvent.SettingsTabChanged("developer")
            )
            h.controller.startVirtualPairing(robot.id)
            assertEquals(PairingPageMode.COLOR, h.controller.pairingPage.value.mode)
            assertEquals(VirtualTargets.host(robot.id), h.platform.serverHost())

            h.controller.onPairingReturnToList()
            waitUntil { h.controller.pairingPage.value.mode == PairingPageMode.IDLE }
            assertEquals("10.0.0.1", h.platform.serverHost())
            assertEquals(AppRoute.SETTINGS, h.controller.sessionState.value.route)
            assertEquals("developer", h.controller.sessionState.value.settingsTab)
            assertTrue(h.platform.virtualReturns.any { it.first })
        } finally {
            h.dispose()
        }
    }

    @Test
    fun `shared model factory derives home devices global status speed and developer models`() {
        val binding = RobotBindingStore.Binding(
            serial = "SN-1",
            spkiSha256 = "dev-spki",
            tlsSpkiSha256 = "tls-spki",
            host = "virtual://1",
            port = 9000,
            hostname = "客厅",
            model = "RP1.3"
        )
        val confirmed = com.gamepad.controller.domain.model.ConfirmFlowState(
            connected = true,
            validated = true,
            inSession = true,
            confirmedInCurrentConnection = true,
            mode = ConfirmPageMode.CURRENT_DEVICE
        )
        val controlState = com.gamepad.controller.domain.model.RobotControlState(
            connectionStatus = ConnectionStatus.CONNECTED,
            leaseState = com.gamepad.controller.domain.model.LeaseState.HELD
        )
        val body = RobotBodyStatusUi(
            RobotBodyState.DISABLED,
            "失能",
            "机器人已失能，电机未使能"
        )
        val models = AppShellModelFactory.derive(
            AppDerivedInput(
                connectionStatus = ConnectionStatus.CONNECTED,
                connected = true,
                connectionError = null,
                displayHost = "virtual://1",
                displayPort = 9000,
                robotName = "客厅",
                firmwareVersion = "1.2.3",
                connectionMode = "虚拟连接",
                batterySocPercent = 15f,
                bodyStatus = body,
                appVersion = "1.3.0",
                terminalType = TerminalType.TABLET,
                hasGamepad = false,
                detailMode = false,
                route = AppRoute.HOME,
                confirmState = confirmed,
                controlState = controlState,
                stopFeedback = com.gamepad.controller.domain.model.StopFeedbackState(),
                deviceConnectionMode = "虚拟连接",
                deviceAppVersion = "1.3.0",
                deviceBinding = binding,
                currentBinding = binding,
                visibleBindings = listOf(binding),
                developerEnabled = true,
                showVirtualDebug = true,
                profiles = listOf(
                    VirtualRobotProfile(
                        id = "1",
                        name = "客厅",
                        createdAtMs = 1L
                    )
                ),
                connectedHost = "virtual://1",
                isPaired = { true }
            )
        )
        assertEquals("客厅", models.deviceSummary.name)
        assertEquals("虚拟连接", models.deviceSummary.linkLabel)
        assertEquals("15%", models.deviceSummary.batteryLabel)
        assertTrue(models.homeUi.connected)
        assertEquals("返回控制", models.homeUi.cta.label)
        assertEquals(15, models.homeUi.batteryPercent)
        assertTrue(models.globalStatus.battery != null)
        assertEquals(1, models.myDevicesState.bindings.size)
        assertNotNull(models.myDevicesState.current)
        assertEquals(
            com.gamepad.controller.domain.model.MyDevicesPrimaryAction.RETURN_CONTROL,
            models.myDevicesPrimary.action
        )
        assertFalse(models.speedAvailability.validationError)
        assertTrue(models.developerUiState.robots.single().paired)
        assertEquals("客厅", models.candidates.single().name)
        assertTrue(models.showRobotInfoEntry)
        assertTrue(models.deviceDetailModel.rows.any { it.label == "连接方式" && it.value == "虚拟连接" })
        assertEquals(body, models.bodyStatus)

        val invalid = AppShellModelFactory.derive(
            AppDerivedInput(
                connectionStatus = ConnectionStatus.CONNECTED,
                connected = true,
                connectionError = null,
                displayHost = "virtual://1",
                displayPort = 9000,
                robotName = "客厅",
                firmwareVersion = null,
                connectionMode = "虚拟连接",
                batterySocPercent = null,
                bodyStatus = body,
                appVersion = "1.3.0",
                terminalType = TerminalType.HANDHELD,
                hasGamepad = true,
                detailMode = false,
                route = AppRoute.CONFIRM,
                confirmState = com.gamepad.controller.domain.model.ConfirmFlowState(
                    mode = ConfirmPageMode.VALIDATION_ERROR,
                    connected = true
                ),
                controlState = RobotControlState(connectionStatus = ConnectionStatus.CONNECTED),
                stopFeedback = com.gamepad.controller.domain.model.StopFeedbackState()
            )
        )
        assertEquals("查看异常", invalid.homeUi.cta.label)
        assertEquals(
            com.gamepad.controller.domain.model.HomeCtaAction.OPEN_CONFIRM,
            invalid.homeUi.cta.action
        )
        assertTrue(invalid.speedAvailability.validationError)
        assertEquals(DeviceSummaryFactory.UNREPORTED, invalid.deviceSummary.name)
    }

    @Test
    fun `two session controllers keep state profiles routes and safety isolated`() {
        val a = Harness()
        val b = Harness()
        try {
            a.unlockDeveloper()
            assertTrue(a.controller.addVirtualRobot("掌机"))
            assertTrue(a.controller.addVirtualRobot("平板?"))
            assertTrue(a.controller.developerEnabled)
            assertFalse(b.controller.developerEnabled)
            assertTrue(b.virtualRobots.all().isEmpty())

            a.controller.navigateRoute(AppRoute.SETTINGS)
            assertEquals(AppRoute.SETTINGS, a.controller.sessionState.value.route)
            assertEquals(AppRoute.HOME, b.controller.sessionState.value.route)

            a.controller.onAboutVersionTap()
            b.unlockDeveloper()
            assertTrue(b.controller.addVirtualRobot("平板"))
            assertEquals(listOf("掌机", "平板?"), a.virtualRobots.all().map { it.name })
            assertEquals(listOf("平板"), b.virtualRobots.all().map { it.name })
            assertTrue(a.controller.deriveModels().candidates.isNotEmpty())
            assertTrue(b.controller.deriveModels().candidates.isNotEmpty())
            assertTrue(a.controller.isVirtualPaired(a.virtualRobots.all().first()).not())
            assertFalse(b.controller.isVirtualPaired(b.virtualRobots.all().first()))
            val aModels = a.controller.deriveModels()
            val bModels = b.controller.deriveModels()
            assertEquals(listOf("掌机", "平板?"), aModels.candidates.map { it.name })
            assertEquals(listOf("平板"), bModels.candidates.map { it.name })
            a.platform.battery = 66f
            assertEquals(66f, a.controller.deriveModels().batterySocPercent)
            assertNull(b.controller.deriveModels().batterySocPercent)
        } finally {
            a.dispose()
            b.dispose()
        }
    }

    @Test
    fun `switching endpoint clears stale about and safety notice keys by new robot`() {
        val h = Harness()
        try {
            h.unlockDeveloper()
            assertTrue(h.controller.addVirtualRobot("机器人A"))
            assertTrue(h.controller.addVirtualRobot("机器人B"))
            val robotA = h.virtualRobots.all().first { it.name == "机器人A" }
            val robotB = h.virtualRobots.all().first { it.name == "机器人B" }
            h.pairVirtual(robotA)
            h.pairVirtual(robotB)
            val hostA = VirtualTargets.host(robotA.id)
            val hostB = VirtualTargets.host(robotB.id)
            val identityA = DeviceIdentity(serial = "SN-A", hostname = "客厅A", model = "RP-A")
            val identityB = DeviceIdentity(serial = "SN-B", hostname = "客厅B", model = "RP-B")
            val aboutA = FullAbout(
                identity = AboutIdentity(serial = "SN-A", hostname = "客厅A", model = "RP-A", softwareSn = "SW-A"),
                firmwareVersion = "1.0-A"
            )
            val aboutB = FullAbout(
                identity = AboutIdentity(serial = "SN-B", hostname = "客厅B", model = "RP-B", softwareSn = "SW-B"),
                firmwareVersion = "1.0-B"
            )
            h.platform.identityForHost = { host -> if (host == hostA) identityA else if (host == hostB) identityB else null }
            h.platform.fullAboutForHost = { host -> if (host == hostA) aboutA else if (host == hostB) aboutB else null }
            h.platform.robotNameForHost = { host -> if (host == hostA) "客厅A" else if (host == hostB) "客厅B" else null }

            assertTrue(h.controller.connectPairedVirtual(robotA.id))
            assertEquals("SN-A", h.controller.deriveModels().deviceSummary.serial)
            assertEquals("客厅A", h.controller.currentRobotNameForSafety())
            assertEquals("SN-A", h.controller.currentRobotIdForSafety())
            h.controller.onConfirmPrimary()
            assertTrue(h.controller.safetyNotice.value.visible)
            assertEquals("SN-A", h.controller.safetyNotice.value.robotId)
            listOf(0, 1, 2).forEach(h.controller::onSafetyToggle)
            h.controller.onSafetyConfirm()
            assertTrue(h.acks.hasAcknowledged("SN-A", SAFETY_NOTICE_VERSION))

            // 断开后旧 about/identity 可能仍残留；切到 B 即使连接尚未建立也必须先清掉。
            h.controller.disconnectCurrent()
            assertEquals("SN-A", h.platform.identityValue?.serial)
            h.platform.requestResultOverride = ConnectionStartResult.FAILED
            assertEquals(
                ConnectionStartResult.FAILED,
                h.controller.connectTo(hostB, VirtualTargets.DEFAULT_PORT)
            )
            assertEquals(hostB to VirtualTargets.DEFAULT_PORT, h.platform.endpointChanges.last())
            assertNull(h.platform.identityValue)
            assertNull(h.platform.fullAboutValue)
            assertNotEquals("SN-A", h.controller.deriveModels().deviceSummary.serial)
            assertNotEquals("SN-A", h.controller.currentRobotIdForSafety())
            h.platform.requestResultOverride = null

            assertTrue(h.controller.connectPairedVirtual(robotB.id))
            assertEquals("SN-B", h.controller.deriveModels().deviceSummary.serial)
            assertEquals("客厅B", h.controller.currentRobotNameForSafety())
            assertEquals("SN-B", h.controller.currentRobotIdForSafety())
            h.controller.onConfirmPrimary()
            assertTrue(h.controller.safetyNotice.value.visible)
            assertEquals("SN-B", h.controller.safetyNotice.value.robotId)
            assertFalse(h.acks.hasAcknowledged("SN-B", SAFETY_NOTICE_VERSION))
            listOf(0, 1, 2).forEach(h.controller::onSafetyToggle)
            h.controller.onSafetyConfirm()
            assertTrue(h.acks.hasAcknowledged("SN-B", SAFETY_NOTICE_VERSION))
            assertTrue(h.acks.hasAcknowledged("SN-A", SAFETY_NOTICE_VERSION))
        } finally {
            h.dispose()
        }
    }

    @Test
    fun `platform capabilities keep enter control toast warning and open confirm fallback semantics`() {
        val h = Harness()
        try {
            // 默认（Android base 语义）：OPEN_CONFIRM 未连接时 no-op，拒绝进入控制为普通 toast。
            h.controller.onMyDevicesPrimaryAction(MyDevicesPrimaryAction.OPEN_CONFIRM)
            assertEquals(AppRoute.HOME, h.controller.sessionState.value.route)
            assertFalse(h.controller.enterControlSession(cinematic = false))
            assertFalse(h.platform.toasts.last().warning)
            assertFalse(h.platform.haptics.contains(HapticsEvent.FAIL_OR_BLOCK))

            // 桌面 base 语义：OPEN_CONFIRM 回退到确认页，拒绝进入控制为 warning toast。
            h.platform.openConfirmFallback = true
            h.platform.enterControlRejectWarning = true
            h.controller.onMyDevicesPrimaryAction(MyDevicesPrimaryAction.OPEN_CONFIRM)
            assertEquals(AppRoute.CONFIRM, h.controller.sessionState.value.route)
            h.controller.navigateRoute(AppRoute.HOME)
            assertFalse(h.controller.enterControlSession(cinematic = false))
            assertTrue(h.platform.toasts.last().warning)
            assertTrue(h.platform.haptics.contains(HapticsEvent.FAIL_OR_BLOCK))
        } finally {
            h.dispose()
        }
    }

    @Test
    fun `derived models cache avoids repeated binding reads and invalidates on input changes`() {
        val h = Harness()
        try {
            h.unlockDeveloper()
            assertTrue(h.controller.addVirtualRobot("缓存"))
            val robot = h.virtualRobots.all().single()
            h.pairVirtual(robot)
            h.controller.refreshBindings()

            val readsBefore = h.storage.reads(RobotBindingStore.PREFS_NAME, "bindings_v2")
            val first = h.controller.deriveModels()
            repeat(50) {
                h.controller.deriveModels()
                assertTrue(h.controller.isVirtualPaired(robot))
            }
            assertEquals(readsBefore, h.storage.reads(RobotBindingStore.PREFS_NAME, "bindings_v2"))
            assertSame(first, h.controller.deriveModels())

            h.platform.battery = 42f
            val updated = h.controller.deriveModels()
            assertNotSame(first, updated)
            assertEquals(42f, updated.batterySocPercent)

            h.controller.navigateRoute(AppRoute.SETTINGS)
            val routed = h.controller.deriveModels()
            assertNotSame(updated, routed)
            assertEquals(AppRoute.SETTINGS, h.controller.sessionState.value.route)

            h.controller.removeVirtualRobot(robot.id)
            assertTrue(h.controller.bindings.value.isEmpty())
            assertTrue(h.controller.deriveModels().candidates.isEmpty())
        } finally {
            h.dispose()
        }
    }

    @Test
    fun `state revision bump is atomic under concurrent updates`() {
        val h = Harness()
        try {
            val initial = h.controller.stateRevision.value
            val threads = 8
            val perThread = 250
            val start = CountDownLatch(1)
            val workers = (0 until threads).map {
                Thread {
                    start.await()
                    repeat(perThread) { h.controller.navigateRoute(AppRoute.HOME) }
                }.also { it.start() }
            }
            start.countDown()
            workers.forEach { it.join() }
            assertEquals(initial + threads * perThread, h.controller.stateRevision.value)
        } finally {
            h.dispose()
        }
    }

    private fun Harness.safetyAcknowledged(
        store: SafetyAcknowledgementStore,
        robotId: String
    ): Boolean = store.hasAcknowledged(robotId, SAFETY_NOTICE_VERSION)
}
