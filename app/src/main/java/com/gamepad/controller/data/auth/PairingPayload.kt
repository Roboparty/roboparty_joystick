// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.auth

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import java.util.Base64

/**
 * 配对成功后机器人返回的设备签名身份负载。
 *
 * 负载携带 TLS SPKI pin、设备公钥/指纹、serial、softwareSn、machineId 等；
 * App 用负载中的设备公钥校验 `signature`（对 `signedPayload` 原始字节的
 * Ed25519 签名）后自动保存 pin 与绑定。
 */
@Serializable
data class PairingIdentity(
    val version: Int = 0,
    val tlsEnabled: Boolean = false,
    @SerialName("tlsSpkiSha256") val tlsSpkiSha256: String = "",
    @SerialName("deviceSpkiSha256") val deviceSpkiSha256: String = "",
    @SerialName("devicePublicKey") val devicePublicKey: String = "",
    @SerialName("softwareSn") val softwareSn: String = "",
    val serial: String = "",
    val machineId: String = "",
    val appKeyId: String = "",
    val signedPayload: String = "",
    val signature: String = ""
)

object PairingIdentityVerifier {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val ED25519_SPKI_PREFIX = byteArrayOf(
        0x30, 0x2a, 0x30, 0x05, 0x06, 0x03, 0x2b, 0x65, 0x70, 0x03, 0x21, 0x00
    )

    /**
     * 校验签名并返回以签名负载为准的身份字段。
     *
     * 外层直接字段必须与 signedPayload 内一致，避免只改外层展示字段绕过签名。
     */
    fun verify(identity: PairingIdentity): PairingIdentity {
        require(identity.version == 1) { "不支持的配对负载版本: ${identity.version}" }
        require(identity.devicePublicKey.isNotBlank()) { "配对负载缺少设备公钥" }
        require(identity.signedPayload.isNotBlank() && identity.signature.isNotBlank()) {
            "配对负载缺少设备签名"
        }
        val payloadBytes = decodeBase64Url(identity.signedPayload)
        val signature = Base64.getDecoder().decode(identity.signature)
        val spki = Base64.getDecoder().decode(identity.devicePublicKey)
        require(
            spki.size == 44 && spki.copyOfRange(0, 12).contentEquals(ED25519_SPKI_PREFIX)
        ) { "机器人设备公钥无效" }
        val rawPublicKey = spki.copyOfRange(12, 44)
        if (!Ed25519Verify.verify(rawPublicKey, payloadBytes, signature)) {
            throw IllegalArgumentException("配对负载设备签名校验失败")
        }
        val signed = try {
            json.decodeFromString<PairingIdentity>(payloadBytes.decodeToString())
        } catch (e: Exception) {
            throw IllegalArgumentException("配对负载内容无法解析", e)
        }
        require(signed.version == 1) { "不支持的配对负载版本: ${signed.version}" }
        require(signed.tlsEnabled) { "机器人未启用 TLS，拒绝保存配对" }
        require(signed.tlsSpkiSha256.isNotBlank()) { "配对负载缺少 TLS SPKI pin" }
        require(
            signed.devicePublicKey == identity.devicePublicKey &&
                signed.deviceSpkiSha256 == identity.deviceSpkiSha256 &&
                signed.tlsSpkiSha256 == identity.tlsSpkiSha256 &&
                signed.serial == identity.serial &&
                signed.machineId == identity.machineId &&
                signed.softwareSn == identity.softwareSn &&
                signed.appKeyId == identity.appKeyId
        ) { "配对负载字段与签名内容不一致" }
        return signed
    }

    private fun decodeBase64Url(raw: String): ByteArray {
        val padded = raw + "=".repeat((4 - raw.length % 4) % 4)
        return Base64.getUrlDecoder().decode(padded)
    }
}

/** 6 位数字配对码的规范化/校验（纯逻辑，便于单测）。 */
object PairingCode {
    fun normalize(raw: String): String? {
        val trimmed = raw.trim()
        return trimmed.takeIf { value ->
            value.length == 6 && value.all { it in '0'..'9' }
        }
    }
}
