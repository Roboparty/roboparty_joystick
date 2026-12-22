// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/** 未配对时从 /public/about 读取的受限公开信息（不可信，仅展示）。 */
@Serializable
data class PublicAbout(
    @SerialName("server") val server: String = "",
    @SerialName("serverVersion") val serverVersion: String = "",
    @SerialName("protocolVersion") val protocolVersion: Int? = null,
    @SerialName("features") val features: List<String> = emptyList(),
    @SerialName("model") val model: String = ""
)

@Serializable
data class AboutIdentity(
    @SerialName("serial") val serial: String = "",
    @SerialName("serialSource") val serialSource: String = "",
    @SerialName("softwareSn") val softwareSn: String = "",
    @SerialName("machineId") val machineId: String = "",
    @SerialName("model") val model: String = "",
    @SerialName("hostname") val hostname: String = "",
    @SerialName("identitySource") val identitySource: String = ""
)

@Serializable
data class AboutKeys(
    @SerialName("spkiSha256") val spkiSha256: String? = null,
    @SerialName("devicePublicKey") val devicePublicKey: String? = null,
    @SerialName("tlsSpkiSha256") val tlsSpkiSha256: String? = null
)

@Serializable
data class AboutHardware(
    @SerialName("ready") val ready: Boolean = false,
    @SerialName("required") val required: List<String> = emptyList(),
    @SerialName("status") val status: Map<String, Boolean> = emptyMap()
)

@Serializable
data class AboutDebPackage(
    @SerialName("name") val name: String = "",
    @SerialName("version") val version: String = ""
)

/** 配对并连接后从 /api/about 读取的完整信息。 */
@Serializable
data class FullAbout(
    @SerialName("server") val server: String = "",
    @SerialName("serverVersion") val serverVersion: String = "",
    @SerialName("protocolVersion") val protocolVersion: Int? = null,
    @SerialName("features") val features: List<String> = emptyList(),
    @SerialName("identity") val identity: AboutIdentity = AboutIdentity(),
    @SerialName("keys") val keys: AboutKeys = AboutKeys(),
    @SerialName("firmwareVersion") val firmwareVersion: String? = null,
    @SerialName("debPackages") val debPackages: List<AboutDebPackage> = emptyList(),
    @SerialName("debPackagesStatus") val debPackagesStatus: String = "unavailable",
    @SerialName("hardware") val hardware: AboutHardware = AboutHardware(),
    @SerialName("product") val product: JsonObject? = null
)
