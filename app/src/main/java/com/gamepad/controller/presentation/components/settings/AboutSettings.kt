// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.components.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gamepad.controller.data.model.FullAbout
import com.gamepad.controller.data.model.PublicAbout
import com.gamepad.controller.data.model.enums.ConnectionStatus
import com.gamepad.controller.domain.model.AboutState
import com.gamepad.controller.presentation.components.settings.navigation.settingsNavItem
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * 关于设备：App 版本、当前连接/方式、当前机器人真实信息。
 *
 * 已连接且认证成功时展示 /api/about 的完整信息；否则展示 /public/about
 * 的受限信息，标题仍为“机器人信息”，只提示配对后可查看完整信息。
 */
@Composable
fun AboutSettings(
    aboutState: AboutState,
    connectionStatus: ConnectionStatus,
    serverHost: String,
    serverPort: Int,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenSafety: (() -> Unit)? = null
) {
    LaunchedEffect(Unit) { onRefresh() }

    Column(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "关于",
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = Color(0xFF1A1A2E)
            )
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .settingsNavItem(
                        id = "about-refresh",
                        shape = RoundedCornerShape(8.dp),
                        enabled = !aboutState.isLoading,
                        onConfirm = onRefresh
                    )
                    .clickable(enabled = !aboutState.isLoading, onClick = onRefresh)
                    .padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (aboutState.isLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 2.dp,
                        color = Color(0xFF2D7FF9)
                    )
                } else {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = "刷新",
                        modifier = Modifier.size(16.dp),
                        tint = Color(0xFF2D7FF9)
                    )
                }
                Text(
                    text = if (aboutState.isLoading) "读取中" else "刷新",
                    fontSize = 14.sp,
                    color = Color(0xFF2D7FF9)
                )
            }
        }

        AboutSection(title = "本机与连接") {
            AboutRow("App 版本", aboutState.appVersion.ifBlank { "未知" })
            AboutDivider()
            AboutRow("连接状态", connectionStatus.displayName)
            AboutDivider()
            AboutRow(
                "连接方式",
                aboutState.connectionMode.ifBlank {
                    if (connectionStatus.isConnected) "未知" else "未连接"
                }
            )
            AboutDivider()
            AboutRow(
                "机器人地址",
                if (serverHost.isBlank()) "未知" else "$serverHost:$serverPort"
            )
            if (onOpenSafety != null) {
                AboutDivider()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenSafety)
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "查看安全须知",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color(0xFF2D7FF9)
                    )
                    Text(
                        text = "吊绳 · 软件停止边界 · 现场防护",
                        fontSize = 12.sp,
                        color = Color(0xFF666666)
                    )
                }
            }
        }

        aboutState.error?.let {
            Text(
                text = "获取失败：$it",
                fontSize = 13.sp,
                color = Color(0xFFC0392B)
            )
        }
        aboutState.warning?.let {
            Text(
                text = it,
                fontSize = 13.sp,
                color = Color(0xFFB26A00)
            )
        }

        val full = aboutState.fullAbout
        val publicInfo = aboutState.publicAbout
        when {
            full != null -> FullAboutSections(full)
            publicInfo != null -> PublicAboutSection(publicInfo)
            aboutState.isLoading -> Text(
                text = "正在读取机器人信息…",
                fontSize = 14.sp,
                color = Color(0xFF666666)
            )
            aboutState.error != null -> Text(
                text = "暂无机器人信息，可点击刷新重试",
                fontSize = 14.sp,
                color = Color(0xFF666666)
            )
            else -> Text(
                text = "暂无机器人信息",
                fontSize = 14.sp,
                color = Color(0xFF666666)
            )
        }
    }
}

@Composable
private fun FullAboutSections(full: FullAbout) {
    val productText = full.product?.displayText() ?: "未知"
    val hardwareModules = full.hardware.status.entries.joinToString("  ") {
        "${it.key}: ${if (it.value) "正常" else "不可用"}"
    }.ifBlank { "未知" }

    AboutSection(title = "机器人信息（已配对，已验证）", titleColor = Color(0xFF1B8A3A)) {
        AboutRow("名称", full.identity.hostname.ifBlank { "未知" })
        AboutDivider()
        AboutRow("型号", full.identity.model.ifBlank { "未知" })
        AboutDivider()
        AboutRow("唯一标识（软件 SN）", full.identity.softwareSn.ifBlank { "未知" })
        AboutDivider()
        AboutRow("序列号", full.identity.serial.ifBlank { "未知" })
        AboutDivider()
        AboutRow("机器 ID", full.identity.machineId.ifBlank { "未知" })
        AboutDivider()
        AboutRow("服务版本", full.serverVersion.ifBlank { "未知" })
        AboutDivider()
        AboutRow("协议版本", full.protocolVersion?.toString() ?: "未知")
        AboutDivider()
        AboutRow("能力", full.features.joinToString(", ").ifBlank { "未知" })
        AboutDivider()
        AboutRow("固件版本", full.firmwareVersion?.ifBlank { null } ?: "未知")
        AboutDivider()
        AboutRow("硬件状态", if (full.hardware.ready) "就绪" else "未就绪")
        AboutDivider()
        AboutRow("硬件模块", hardwareModules)
        AboutDivider()
        AboutRow("硬件配置", productText)
        AboutDivider()
        AboutRow("设备公钥指纹", full.keys.spkiSha256?.take(16)?.plus("…") ?: "未知")
    }

    AboutSection(title = "Roboparty 软件包（${full.debPackages.size}）") {
        if (full.debPackagesStatus == "ok" && full.debPackages.isNotEmpty()) {
            full.debPackages.forEachIndexed { index, pkg ->
                if (index > 0) AboutDivider()
                AboutRow(pkg.name, pkg.version.ifBlank { "未知" })
            }
        } else {
            Text(
                text = if (full.debPackagesStatus == "unavailable") {
                    "不可用（机器人侧未能读取 dpkg 包列表）"
                } else {
                    "未发现 Roboparty deb 包"
                },
                fontSize = 13.sp,
                color = Color(0xFF666666),
                modifier = Modifier.padding(vertical = 8.dp)
            )
        }
    }
}

@Composable
private fun PublicAboutSection(publicInfo: PublicAbout) {
    AboutSection(title = "机器人信息") {
        AboutRow("服务", publicInfo.server.ifBlank { "未知" })
        AboutDivider()
        AboutRow("服务版本", publicInfo.serverVersion.ifBlank { "未知" })
        AboutDivider()
        AboutRow("协议版本", publicInfo.protocolVersion?.toString() ?: "未知")
        AboutDivider()
        AboutRow("型号", publicInfo.model.ifBlank { "未知" })
        AboutDivider()
        AboutRow("能力", publicInfo.features.joinToString(", ").ifBlank { "未知" })
        Text(
            text = "配对后可查看完整信息",
            fontSize = 12.sp,
            color = Color(0xFFB26A00),
            modifier = Modifier.padding(top = 6.dp, bottom = 4.dp)
        )
    }
}

@Composable
private fun AboutSection(
    title: String,
    titleColor: Color = Color(0xFF1A1A2E),
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFFF8F9FA))
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Text(
            text = title,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = titleColor,
            modifier = Modifier.padding(vertical = 6.dp)
        )
        content()
    }
}

@Composable
private fun AboutDivider() {
    HorizontalDivider(color = Color(0xFFEEEEEE))
}

@Composable
private fun AboutRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 40.dp)
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            fontSize = 14.sp,
            color = Color(0xFF1A1A2E),
            modifier = Modifier.weight(1f)
        )
        Text(
            text = value,
            fontSize = 13.sp,
            color = Color(0xFF666666),
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1.2f)
        )
    }
}

private fun JsonObject.displayText(): String =
    entries.joinToString(" · ") { (key, value) ->
        val text = (value as? JsonPrimitive)?.contentOrNull ?: value.toString()
        "$key=$text"
    }.ifBlank { "未知" }
