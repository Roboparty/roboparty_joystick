// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.di

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.gamepad.controller.GamepadControlApplication
import com.gamepad.controller.command.CommandBus
import com.gamepad.controller.command.CommandExecutor
import com.gamepad.controller.data.auth.PairingSessionCoordinator
import com.gamepad.controller.data.auth.PairingUseCase
import com.gamepad.controller.data.config.ConnectionConfig
import com.gamepad.controller.data.haptics.HapticsController
import com.gamepad.controller.data.network.GatewayLookup
import com.gamepad.controller.data.network.WifiConnector
import com.gamepad.controller.data.service.GamepadInputManager
import com.gamepad.controller.data.service.RoutedControlChannel
import com.gamepad.controller.data.service.VirtualControlChannel
import com.gamepad.controller.data.service.WssControlChannel
import com.gamepad.controller.data.settings.DeveloperModeStore
import com.gamepad.controller.data.settings.EndpointStore
import com.gamepad.controller.data.settings.HapticsSettingStore
import com.gamepad.controller.data.settings.SafetyAcknowledgementStore
import com.gamepad.controller.data.settings.SavedApPasswordStore
import com.gamepad.controller.data.settings.SettingsStore
import com.gamepad.controller.data.settings.SystemScreenTimeout
import com.gamepad.controller.data.virtual.VirtualRobotManager
import com.gamepad.controller.domain.service.ControlChannel
import com.gamepad.controller.domain.service.GamepadInputService
import com.gamepad.controller.platform.AndroidAppClock
import com.gamepad.controller.platform.AndroidAppInfo
import com.gamepad.controller.platform.AndroidAppLogger
import com.gamepad.controller.platform.AndroidPlatformStorage
import com.gamepad.controller.platform.AppClock
import com.gamepad.controller.platform.AppInfo
import com.gamepad.controller.platform.AppLogger
import com.gamepad.controller.platform.PlatformStorage
import com.gamepad.controller.presentation.RobotControlViewModel
import com.gamepad.controller.presentation.loadtest.LoadTestController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * Android 进程级显式组合根：集中创建并共享所有长生命周期依赖。
 *
 * Application、Activity、adb 广播入口都从这里取同一份实例，不再依赖 DI 框架。
 */
class AppGraph(context: Context) {

    private val appContext: Context = context.applicationContext

    val appScope: CoroutineScope by lazy {
        CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }

    val platformStorage: PlatformStorage by lazy { AndroidPlatformStorage(appContext) }
    val appClock: AppClock = AndroidAppClock()
    val appLogger: AppLogger = AndroidAppLogger()
    val appInfo: AppInfo = AndroidAppInfo()

    val connectionConfig: ConnectionConfig by lazy { ConnectionConfig.load(appContext) }
    val pairingSessionCoordinator: PairingSessionCoordinator by lazy {
        PairingSessionCoordinator()
    }

    val settingsStore: SettingsStore by lazy { SettingsStore(platformStorage) }
    val endpointStore: EndpointStore by lazy {
        EndpointStore(settings = settingsStore, config = connectionConfig)
    }
    val systemScreenTimeout: SystemScreenTimeout by lazy {
        SystemScreenTimeout(context = appContext, settingsStore = settingsStore)
    }
    val developerModeStore: DeveloperModeStore by lazy { DeveloperModeStore(platformStorage) }
    val hapticsSettingStore: HapticsSettingStore by lazy { HapticsSettingStore(appContext) }
    val savedApPasswordStore: SavedApPasswordStore by lazy { SavedApPasswordStore(appContext) }
    val safetyAcknowledgementStore: SafetyAcknowledgementStore by lazy {
        SafetyAcknowledgementStore(appContext)
    }
    val virtualRobotManager: VirtualRobotManager by lazy {
        VirtualRobotManager(platformStorage, appClock)
    }

    val gatewayLookup: GatewayLookup by lazy { GatewayLookup(appContext) }
    val wifiConnector: WifiConnector by lazy { WifiConnector(appContext) }
    val gamepadInputManager: GamepadInputManager by lazy { GamepadInputManager(appContext) }
    val gamepadInputService: GamepadInputService get() = gamepadInputManager
    val hapticsController: HapticsController by lazy { HapticsController(appContext) }

    val controlChannel: ControlChannel by lazy {
        RoutedControlChannel(
            realChannel = WssControlChannel(appContext, connectionConfig),
            virtualChannel = VirtualControlChannel(virtualRobotManager)
        )
    }

    val pairingUseCase: PairingUseCase by lazy {
        PairingUseCase(
            context = appContext,
            endpoints = endpointStore,
            config = connectionConfig,
            virtualRobots = virtualRobotManager
        )
    }

    val commandBus: CommandBus by lazy { CommandBus() }
    val loadTestController: LoadTestController by lazy {
        LoadTestController(context = appContext, appScope = appScope)
    }

    val commandExecutor: CommandExecutor by lazy {
        CommandExecutor(
            context = appContext,
            endpoints = endpointStore,
            settings = settingsStore,
            systemScreenTimeout = systemScreenTimeout,
            channel = controlChannel,
            bus = commandBus,
            pairing = pairingUseCase,
            pairingCoordinator = pairingSessionCoordinator,
            wifiConnector = wifiConnector,
            loadTest = loadTestController,
            appScope = appScope,
            virtualRobots = virtualRobotManager,
            developerModeStore = developerModeStore
        )
    }

    fun robotControlViewModelFactory(): ViewModelProvider.Factory =
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                if (!modelClass.isAssignableFrom(RobotControlViewModel::class.java)) {
                    throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
                }
                return RobotControlViewModel(
                    appContext = appContext,
                    controlChannel = controlChannel,
                    gamepadInputService = gamepadInputService,
                    config = connectionConfig,
                    systemScreenTimeout = systemScreenTimeout,
                    endpoints = endpointStore,
                    gatewayLookup = gatewayLookup,
                    commandBus = commandBus,
                    wifiConnector = wifiConnector,
                    savedApPasswords = savedApPasswordStore,
                    pairingUseCase = pairingUseCase,
                    pairingSessionCoordinator = pairingSessionCoordinator,
                    hapticsSettingStore = hapticsSettingStore,
                    hapticsController = hapticsController,
                    virtualRobots = virtualRobotManager,
                    developerModeStore = developerModeStore,
                    clock = appClock,
                    appInfo = appInfo
                ) as T
            }
        }
}

/** 从任意 Android 组件上下文取进程唯一的组合根。 */
val Context.appGraph: AppGraph
    get() = (applicationContext as GamepadControlApplication).appGraph
