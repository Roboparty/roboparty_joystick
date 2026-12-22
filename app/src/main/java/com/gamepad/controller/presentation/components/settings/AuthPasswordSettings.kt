// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.components.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gamepad.controller.data.auth.AppKeyStore
import com.gamepad.controller.data.auth.PairedApp
import com.gamepad.controller.data.auth.PairingUseCase
import com.gamepad.controller.data.auth.RobotBindingStore
import com.gamepad.controller.data.auth.UseCasePairingBackend
import com.gamepad.controller.di.SettingsEntryPoint
import com.gamepad.controller.presentation.components.settings.navigation.SettingsNavDialog
import com.gamepad.controller.presentation.components.settings.navigation.settingsNavItem
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.launch

/**
 * 授权密钥与机器人管理设置。
 *
 * 密钥由 Android Keystore 加密保存；未设置时认证失败（fail-closed）。
 * 顶部「灯色配对」入口打开独立灯色配对弹窗；本页保留本机已配对机器人、
 * 当前机器人已配对设备和 App 密钥等管理能力。
 */
@Composable
fun AuthPasswordSettings(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val appKeyStore = remember { AppKeyStore(context) }
    val entryPoint = remember {
        EntryPointAccessors.fromApplication(context.applicationContext, SettingsEntryPoint::class.java)
    }
    val pairingUseCase = remember { entryPoint.pairingUseCase() }
    val pairingCoordinator = remember { entryPoint.pairingSessionCoordinator() }
    val scope = rememberCoroutineScope()

    var bindings by remember { mutableStateOf(pairingUseCase.bindings()) }
    var activeBinding by remember { mutableStateOf(pairingUseCase.activeBinding()) }
    var appKeyId by remember { mutableStateOf(appKeyStore.appKeyId()) }
    var pairStatus by remember { mutableStateOf("") }
    var devices by remember { mutableStateOf<List<PairedApp>>(emptyList()) }
    var devicesStatus by remember { mutableStateOf("") }
    var devicesBusy by remember { mutableStateOf(false) }
    var showPairingDialog by remember { mutableStateOf(false) }
    var pendingRemoveBinding by remember { mutableStateOf<RobotBindingStore.Binding?>(null) }
    var pendingRevokeApp by remember { mutableStateOf<PairedApp?>(null) }

    fun refreshDevices() {
        val target = pairingUseCase.activeBinding()
        if (target == null) {
            devices = emptyList()
            devicesStatus = "尚未绑定机器人"
            return
        }
        scope.launch {
            devicesBusy = true
            devicesStatus = "正在读取当前机器人已配对设备..."
            try {
                val loaded = pairingUseCase.listPairedDevices(target)
                devices = loaded
                devicesStatus = "已配对设备：有效 ${loaded.count { !it.revoked }} 台，" +
                    "已吊销 ${loaded.count { it.revoked }} 台"
            } catch (e: Exception) {
                devicesStatus = "读取已配对设备失败: ${e.message}"
            } finally {
                devicesBusy = false
            }
        }
    }

    val activeKey = activeBinding?.let { RobotBindingStore.bindingKey(it) }.orEmpty()
    LaunchedEffect(activeKey, appKeyId) {
        refreshDevices()
    }

    val openPairingDialog: () -> Unit = { showPairingDialog = true }
    val clearKeyOnClick: () -> Unit = {
        appKeyStore.clear()
        appKeyId = ""
        pairStatus = "已清除本机 App 密钥（所有机器人绑定将失效，服务端记录需在板端 revoke）"
    }
    val selectRobotOnClick: (RobotBindingStore.Binding) -> Unit = { target ->
        val selected = pairingUseCase.selectBinding(RobotBindingStore.bindingKey(target))
        if (selected != null) {
            bindings = pairingUseCase.bindings()
            activeBinding = pairingUseCase.activeBinding()
            pairStatus = "已切换当前机器人: " +
                "${selected.serial.ifBlank { selected.host }}（${selected.host}:${selected.port}）"
        }
    }
    val removeBindingOnConfirm: () -> Unit = {
        val target = pendingRemoveBinding
        if (target != null) {
            pairingUseCase.removeBinding(RobotBindingStore.bindingKey(target))
            bindings = pairingUseCase.bindings()
            activeBinding = pairingUseCase.activeBinding()
            pendingRemoveBinding = null
            devices = emptyList()
            devicesStatus = if (activeBinding == null) "尚未绑定机器人" else ""
            pairStatus = "已解除本机绑定 ${target.serial.ifBlank { target.host }}" +
                "（未清除 App 密钥，其他机器人绑定不受影响）"
        }
    }
    val refreshDevicesOnClick: () -> Unit = { refreshDevices() }
    val revokeDeviceOnConfirm: () -> Unit = {
        val targetApp = pendingRevokeApp
        val robot = pairingUseCase.activeBinding()
        if (targetApp != null && robot != null) {
            pendingRevokeApp = null
            val keyId = targetApp.appKeyId
            scope.launch {
                devicesBusy = true
                devicesStatus = "正在删除设备 $keyId..."
                try {
                    pairingUseCase.revokePairedDevice(keyId, robot)
                    pairStatus = if (keyId == appKeyId) {
                        "已删除/吊销当前设备密钥 $keyId；后续认证将被拒绝"
                    } else {
                        "已删除/吊销设备 $keyId"
                    }
                    val loaded = pairingUseCase.listPairedDevices(robot)
                    devices = loaded
                    devicesStatus = "已配对设备：有效 ${loaded.count { !it.revoked }} 台，" +
                        "已吊销 ${loaded.count { it.revoked }} 台"
                } catch (e: Exception) {
                    devicesStatus = "删除设备失败: ${e.message}"
                } finally {
                    devicesBusy = false
                }
            }
        }
    }

    Column(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = "授权与绑定",
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            color = Color(0xFF1A1A2E)
        )
        Text(
            text = "App 使用本机 Keystore 中的 EC 密钥完成挑战-响应认证；配对成功后自动保存机器人 TLS pin 与设备绑定。",
            fontSize = 13.sp,
            color = Color(0xFF999999)
        )

        OutlinedButton(
            onClick = openPairingDialog,
            modifier = Modifier
                .fillMaxWidth()
                .settingsNavItem(
                    id = "auth-pair-color-entry",
                    shape = RoundedCornerShape(20.dp),
                    onConfirm = openPairingDialog
                )
        ) {
            Text("灯色配对")
        }
        Text(
            text = "观察机器人胸口灯板，按顺序点选 4 次红/黄/蓝/绿完成配对。",
            fontSize = 12.sp,
            color = Color(0xFF999999)
        )

        if (pairStatus.isNotEmpty()) {
            Text(pairStatus, fontSize = 12.sp, color = Color(0xFF666666))
        }
        if (appKeyId.isNotEmpty()) {
            Text("appKeyId: $appKeyId", fontSize = 12.sp, color = Color(0xFF666666))
            OutlinedButton(
                onClick = clearKeyOnClick,
                modifier = Modifier
                    .fillMaxWidth()
                    .settingsNavItem(
                        id = "auth-clear-key",
                        shape = RoundedCornerShape(20.dp),
                        onConfirm = clearKeyOnClick
                    )
            ) {
                Text("清除 App 配对密钥")
            }
        }

        Text(
            text = "已配对机器人（本机）",
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            color = Color(0xFF1A1A2E)
        )
        if (bindings.isEmpty()) {
            Text(
                text = "未绑定（请先发起配对）",
                fontSize = 13.sp,
                color = Color(0xFF666666)
            )
        } else {
            Text(
                text = "共 ${bindings.size} 台；当前: " +
                    (activeBinding?.serial?.ifBlank { null } ?: activeBinding?.host ?: "-"),
                fontSize = 12.sp,
                color = Color(0xFF666666)
            )
        }
        bindings.forEach { item ->
            val itemKey = RobotBindingStore.bindingKey(item)
            val isActive = activeKey == itemKey
            val navKey = itemKey.replace(':', '_').replace('/', '_')
            Text(
                text = (if (isActive) "✓ 当前机器人" else "○ 已配对机器人") +
                    "\nSN: ${item.serial.ifBlank { "未提供" }}" +
                    "  软件 SN: ${item.softwareSn.ifBlank { "未提供" }}" +
                    "\n主机: ${item.host}:${item.port}" +
                    "\nTLS pin: ${if (item.tlsSpkiSha256.isBlank()) "缺失" else "已设置（自动保存）"}",
                fontSize = 13.sp,
                color = Color(0xFF666666)
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { selectRobotOnClick(item) },
                    enabled = !isActive && !devicesBusy,
                    modifier = Modifier
                        .weight(1f)
                        .settingsNavItem(
                            id = "auth-robot-select-$navKey",
                            shape = RoundedCornerShape(20.dp),
                            enabled = !isActive && !devicesBusy,
                            onConfirm = { selectRobotOnClick(item) }
                        )
                ) {
                    Text(if (isActive) "当前机器人" else "切换到此机器人")
                }
                OutlinedButton(
                    onClick = { pendingRemoveBinding = item },
                    enabled = !devicesBusy,
                    modifier = Modifier
                        .weight(1f)
                        .settingsNavItem(
                            id = "auth-robot-remove-$navKey",
                            shape = RoundedCornerShape(20.dp),
                            enabled = !devicesBusy,
                            onConfirm = { pendingRemoveBinding = item }
                        )
                ) {
                    Text("解除绑定")
                }
            }
        }

        Text(
            text = "当前机器人已配对设备",
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            color = Color(0xFF1A1A2E)
        )
        if (activeBinding == null) {
            Text(
                text = "尚未绑定机器人，无法查看设备列表",
                fontSize = 13.sp,
                color = Color(0xFF666666)
            )
        } else {
            OutlinedButton(
                onClick = refreshDevicesOnClick,
                enabled = !devicesBusy,
                modifier = Modifier
                    .fillMaxWidth()
                    .settingsNavItem(
                        id = "auth-devices-refresh",
                        shape = RoundedCornerShape(20.dp),
                        enabled = !devicesBusy,
                        onConfirm = refreshDevicesOnClick
                    )
            ) {
                Text(if (devicesBusy) "正在读取已配对设备..." else "刷新已配对设备")
            }
            if (devicesStatus.isNotEmpty()) {
                Text(devicesStatus, fontSize = 12.sp, color = Color(0xFF666666))
            }
            devices.forEach { app ->
                val isCurrent = app.appKeyId == appKeyId
                val label = buildString {
                    append(app.deviceName.ifBlank { "未命名设备" })
                    if (isCurrent) append("（本机）")
                    append("\nappKeyId: ").append(app.appKeyId)
                    append("  状态: ").append(if (app.revoked) "已吊销" else "有效")
                }
                Text(label, fontSize = 13.sp, color = Color(0xFF666666))
                if (!app.revoked) {
                    OutlinedButton(
                        onClick = { pendingRevokeApp = app },
                        enabled = !devicesBusy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .settingsNavItem(
                                id = "auth-device-delete-${app.appKeyId}",
                                shape = RoundedCornerShape(20.dp),
                                enabled = !devicesBusy,
                                onConfirm = { pendingRevokeApp = app }
                            )
                    ) {
                        Text("删除/吊销此设备")
                    }
                }
            }
        }

        Text(
            text = "解除本机绑定只删除本机记录，不会清除 App 密钥或其他机器人绑定；" +
                "删除设备会吊销机器人上的信任记录，被吊销设备后续认证会被拒绝。",
            fontSize = 12.sp,
            color = Color(0xFFBBBBBB),
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
    }

    if (showPairingDialog) {
        val flow = remember {
            ColorPairingFlow(
                backend = UseCasePairingBackend(pairingUseCase),
                coordinator = pairingCoordinator
            )
        }
        ColorPairingDialog(flow = flow) { result ->
            showPairingDialog = false
            if (result.message.isNotBlank()) {
                pairStatus = result.message
            }
            if (result.refresh) {
                appKeyId = appKeyStore.appKeyId()
                bindings = pairingUseCase.bindings()
                activeBinding = pairingUseCase.activeBinding()
                refreshDevices()
            }
        }
    }

    pendingRemoveBinding?.let { target ->
        SettingsNavDialog(
            onConfirm = removeBindingOnConfirm,
            onDismiss = { pendingRemoveBinding = null }
        ) {
            AlertDialog(
                onDismissRequest = { pendingRemoveBinding = null },
                title = { Text("解除本机机器人绑定？") },
                text = {
                    Text(
                        "仅删除本机这台机器人的绑定记录（${target.serial.ifBlank { target.host }}），" +
                            "不会清除 App 密钥，也不影响其他已配对机器人；机器人侧信任记录仍保留。"
                    )
                },
                confirmButton = {
                    TextButton(onClick = removeBindingOnConfirm) { Text("解除绑定") }
                },
                dismissButton = {
                    TextButton(onClick = { pendingRemoveBinding = null }) { Text("取消") }
                }
            )
        }
    }

    pendingRevokeApp?.let { targetApp ->
        val self = targetApp.appKeyId == appKeyId
        SettingsNavDialog(
            onConfirm = revokeDeviceOnConfirm,
            onDismiss = { pendingRevokeApp = null }
        ) {
            AlertDialog(
                onDismissRequest = { pendingRevokeApp = null },
                title = { Text("删除已配对设备？") },
                text = {
                    Text(
                        "将吊销 ${targetApp.deviceName.ifBlank { "未命名设备" }} " +
                            "(${targetApp.appKeyId}) 在机器人上的信任记录；被吊销后该设备后续认证会被拒绝。" +
                            if (self) "\n注意：这是当前掌机设备，吊销后本机后续认证也会被拒绝。" else ""
                    )
                },
                confirmButton = {
                    TextButton(onClick = revokeDeviceOnConfirm) { Text("删除/吊销") }
                },
                dismissButton = {
                    TextButton(onClick = { pendingRevokeApp = null }) { Text("取消") }
                }
            )
        }
    }
}
