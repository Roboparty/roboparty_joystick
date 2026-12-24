// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.virtual

/**
 * 虚拟机器人端点约定与展示文案。
 *
 * 虚拟机器人只存在于 App 进程内，用一个保留的 host 前缀作为端点标识；
 * 真实网络客户端遇到该前缀时走虚拟后端，不发起任何网络请求。
 */
object VirtualTargets {
    const val HOST_PREFIX = "virtual://"
    const val MODEL = "RP1.3"
    const val DISPLAY_PREFIX = "虚拟 · "
    const val DEFAULT_PORT = 9000

    const val FEATURE_PAIR_PIN = "pair-pin-v2"
    const val FEATURE_CONTROL_LOCK = "control-lock-v2"
    const val FEATURE_STOP_RECEIPT = "stop-receipt-v2"
    const val FEATURE_PAIR_COLOR = "pair-color-v1"

    val FEATURES: List<String> = listOf(
        FEATURE_PAIR_PIN,
        FEATURE_CONTROL_LOCK,
        FEATURE_STOP_RECEIPT,
        FEATURE_PAIR_COLOR
    )

    fun host(robotId: String): String = "$HOST_PREFIX$robotId"

    fun idFromHost(host: String?): String? {
        val raw = host?.trim().orEmpty()
        if (!raw.startsWith(HOST_PREFIX)) return null
        return raw.removePrefix(HOST_PREFIX).trim().takeIf { it.isNotEmpty() }
    }

    fun isVirtualHost(host: String?): Boolean = idFromHost(host) != null

    fun serial(robotId: String): String = "VR-$robotId"

    fun softwareSn(robotId: String): String = "VR-$robotId"

    fun machineId(robotId: String): String = "virtual-$robotId"

    fun deviceSpki(robotId: String): String = "virtual-device-$robotId"

    fun tlsSpki(robotId: String): String = "virtual-tls-$robotId"

    /** 所有展示设备名的地方统一自动带此前缀，不可被用户自定义名称覆盖。 */
    fun displayName(customName: String): String = "$DISPLAY_PREFIX${customName.trim()}"

    const val NAME_MAX_LENGTH = 20
}
