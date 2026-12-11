// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import java.net.Inet4Address
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 当前 WiFi 网络的网关地址。
 *
 * 掌机连在机器人自己开的热点上时，网关就是机器人；机器人换热点/换子网后这个
 * 地址会跟着 DHCP 变，App 不需要写死 IP。优先看 WiFi：机器人热点没有外网时，
 * 系统默认网络可能是蜂窝或 VPN。
 */
@Singleton
class GatewayLookup @Inject constructor(
    @ApplicationContext private val context: Context
) {
    fun currentGatewayHost(): String? = try {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val network = manager?.let { wifiNetwork(it) }
        network
            ?.let { manager.getLinkProperties(it) }
            ?.routes
            ?.firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address }
            ?.gateway
            ?.hostAddress
    } catch (e: Exception) {
        Log.w(TAG, "gateway lookup failed: ${e.message}")
        null
    }

    private fun wifiNetwork(manager: ConnectivityManager): Network? {
        val active = manager.activeNetwork
        if (active != null && manager.isWifi(active)) return active
        return manager.allNetworks.firstOrNull { manager.isWifi(it) }
    }

    private fun ConnectivityManager.isWifi(network: Network): Boolean =
        getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true

    private companion object {
        const val TAG = "GatewayLookup"
    }
}
