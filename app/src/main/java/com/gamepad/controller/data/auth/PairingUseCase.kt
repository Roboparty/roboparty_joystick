// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.auth

import android.content.Context
import android.os.Build
import com.gamepad.controller.data.config.ConnectionConfig
import com.gamepad.controller.data.settings.EndpointStore
import dagger.hilt.android.qualifiers.ApplicationContext
import org.json.JSONException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 用配对 URI 完成一次配对。
 *
 * 界面和 `pair` 命令都走这里：公钥在 Android Keystore 里，配对请求必须由
 * 本进程发出，脚本无法代劳。目标地址取 [EndpointStore]，与界面配置共用一份。
 */
@Singleton
class PairingUseCase @Inject constructor(
    @ApplicationContext private val context: Context,
    private val endpoints: EndpointStore,
    private val config: ConnectionConfig
) {

    data class Outcome(
        val serial: String,
        val appKeyId: String,
        val replaced: Int,
        val host: String,
        val port: Int
    )

    private val appKeyStore = AppKeyStore(context)
    private val bindingStore = RobotBindingStore(context)
    private val client = PairingClient(config.auth.timeoutMs.toInt())

    suspend fun pair(uri: String): Outcome {
        val payload = parsePayload(uri)
        val targetHost = endpoints.serverHost
        val targetPort = endpoints.serverPort

        val result = client.register(
            targetHost,
            targetPort,
            payload.code,
            appKeyStore.ensurePublicKeyBase64(),
            Build.MODEL,
            payload.tlsSpkiSha256
        )
        if (!result.ok || result.appKeyId.isBlank()) {
            throw IllegalStateException("机器人拒绝配对")
        }
        appKeyStore.setAppKeyId(result.appKeyId)
        bindingStore.savePairing(
            serial = payload.serial,
            machineId = payload.machineId,
            deviceSpkiSha256 = payload.deviceSpkiSha256,
            tlsSpkiSha256 = payload.tlsSpkiSha256,
            host = targetHost
        )
        return Outcome(
            serial = payload.serial,
            appKeyId = result.appKeyId,
            replaced = result.replaced.size,
            host = targetHost,
            port = targetPort
        )
    }

    /** org.json 的报错信息和 base64 的乱码对现场没用，统一换成能看懂的一句。 */
    private fun parsePayload(uri: String): PairingPayload = try {
        PairingPayloadParser.parse(uri)
    } catch (e: JSONException) {
        throw IllegalArgumentException("配对 URI 内容已损坏", e)
    }
}
