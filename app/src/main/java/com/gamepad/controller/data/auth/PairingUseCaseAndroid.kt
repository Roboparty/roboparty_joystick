// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.auth

import android.content.Context
import android.os.Build
import com.gamepad.controller.data.config.ConnectionConfig
import com.gamepad.controller.data.settings.EndpointStore
import com.gamepad.controller.data.virtual.VirtualRobotManager
import kotlinx.coroutines.CancellationException

private class AppKeyAccess(private val store: AppKeyStore) : PairingKeyAccess {
    override fun ensurePublicKeyBase64(): String = store.ensurePublicKeyBase64()
    override fun appKeyId(): String = store.appKeyId()
    override fun setAppKeyId(value: String) = store.setAppKeyId(value)
    override fun signBase64(message: String): String = store.signBase64(message)
}

private class EndpointAccess(private val endpoints: EndpointStore) : PairingEndpointAccess {
    override val serverHost: String get() = endpoints.serverHost
    override val serverPort: Int get() = endpoints.serverPort
    override fun setServerHost(value: String?) = endpoints.setServerHost(value)
    override fun setServerPort(value: Int?) = endpoints.setServerPort(value)
}

/**
 * Android 侧 [PairingUseCase] 工厂：密钥走 Android Keystore、地址走 [EndpointStore]、
 * 设备名取 [Build.MODEL]；核心配对流程与桌面前预览共用共享实现。
 */
fun PairingUseCase(
    context: Context,
    endpoints: EndpointStore,
    config: ConnectionConfig,
    virtualRobots: VirtualRobotManager
): PairingUseCase {
    val timeoutMs = config.auth.timeoutMs.toInt()
    return PairingUseCase(
        keys = AppKeyAccess(AppKeyStore(context)),
        bindingStore = RobotBindingStore(context),
        endpoints = EndpointAccess(endpoints),
        client = PairingClient(timeoutMs),
        deviceName = Build.MODEL,
        identityProbe = { host, port, pin ->
            try {
                IdentityClient(timeoutMs).fetch(host, port, pin)
                true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                false
            }
        },
        virtualRobots = virtualRobots,
        aboutClient = RobotAboutClient(timeoutMs, virtualRobots),
        trustClient = RobotTrustClient(timeoutMs)
    )
}
