// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.components.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gamepad.controller.data.auth.AppKeyStore
import com.gamepad.controller.data.auth.PairingCode
import com.gamepad.controller.data.auth.PairingUseCase
import com.gamepad.controller.data.auth.RobotBindingStore
import com.gamepad.controller.di.SettingsEntryPoint
import com.gamepad.controller.presentation.components.settings.navigation.LocalSettingsNavController
import com.gamepad.controller.presentation.components.settings.navigation.SettingsNavDialog
import com.gamepad.controller.presentation.components.settings.navigation.settingsNavItem
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.launch

/**
 * 授权密钥与机器人配对设置。
 *
 * 密钥由 Android Keystore 加密保存；未设置时认证失败（fail-closed）。
 * 配对由掌机发起，机器人日志打印 6 位配对码；成功后自动保存 TLS pin 与绑定。
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun AuthPasswordSettings(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val bindingStore = remember { RobotBindingStore(context) }
    val appKeyStore = remember { AppKeyStore(context) }
    val pairingUseCase = remember {
        EntryPointAccessors.fromApplication(context.applicationContext, SettingsEntryPoint::class.java)
            .pairingUseCase()
    }
    val scope = rememberCoroutineScope()

    var binding by remember { mutableStateOf(bindingStore.load()) }
    var appKeyId by remember { mutableStateOf(appKeyStore.appKeyId()) }
    var selectedMethod by remember { mutableStateOf("code") }
    var session by remember { mutableStateOf<PairingUseCase.Session?>(null) }
    var codeInput by remember { mutableStateOf("") }
    var pairStatus by remember { mutableStateOf("") }
    var pairBusy by remember { mutableStateOf(false) }
    var showClearBindingDialog by remember { mutableStateOf(false) }
    val codeFocusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val navController = LocalSettingsNavController.current
    val normalizedCode = PairingCode.normalize(codeInput)
    val canSubmitCode = session != null && normalizedCode != null && !pairBusy

    val selectCodeMethod: () -> Unit = { selectedMethod = "code" }
    val startPairingOnClick: () -> Unit = {
        if (!pairBusy) {
            scope.launch {
                pairBusy = true
                pairStatus = "正在发起配对..."
                codeInput = ""
                try {
                    val created = pairingUseCase.startCodePairing()
                    session = created
                    pairStatus = "配对会话已创建（${created.ttl} 秒内有效），请在机器人日志中查看 6 位配对码并输入"
                } catch (e: Exception) {
                    session = null
                    pairStatus = "发起配对失败: ${e.message}"
                } finally {
                    pairBusy = false
                }
            }
        }
    }
    val submitCodeOnClick: () -> Unit = {
        val active = session
        val code = normalizedCode
        if (active != null && code != null && !pairBusy) {
            scope.launch {
                pairBusy = true
                pairStatus = "正在提交配对码..."
                try {
                    val outcome = pairingUseCase.submitCode(active.sessionId, code)
                    appKeyId = outcome.appKeyId
                    binding = bindingStore.load()
                    session = null
                    codeInput = ""
                    pairStatus = if (outcome.replaced > 0) {
                        "配对成功；已解除 ${outcome.replaced} 台旧设备绑定"
                    } else {
                        "配对成功"
                    }
                } catch (e: Exception) {
                    pairStatus = "配对失败: ${e.message}"
                } finally {
                    pairBusy = false
                }
            }
        }
    }
    val clearKeyOnClick: () -> Unit = {
        appKeyStore.clear()
        appKeyId = ""
        pairStatus = "已清除本机 App 密钥（服务端记录需在板端 revoke）"
    }
    val clearBinding: () -> Unit = {
        bindingStore.clear()
        binding = null
        showClearBindingDialog = false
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

        Text(
            text = "App 配对",
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            color = Color(0xFF1A1A2E)
        )
        Text(
            text = "在掌机发起配对请求并选择 6 位配对码方式；机器人日志会打印 6 位配对码，输入后完成配对，无需扫描 URI/二维码或手动输入 TLS pin。",
            fontSize = 13.sp,
            color = Color(0xFF999999)
        )
        OutlinedButton(
            onClick = selectCodeMethod,
            enabled = !pairBusy,
            modifier = Modifier
                .fillMaxWidth()
                .settingsNavItem(
                    id = "auth-pair-method-code",
                    shape = RoundedCornerShape(20.dp),
                    enabled = !pairBusy,
                    onConfirm = selectCodeMethod
                )
        ) {
            Text(if (selectedMethod == "code") "✓ 6 位配对码" else "6 位配对码")
        }
        OutlinedButton(
            onClick = startPairingOnClick,
            enabled = !pairBusy,
            modifier = Modifier
                .fillMaxWidth()
                .settingsNavItem(
                    id = "auth-pair-start",
                    shape = RoundedCornerShape(20.dp),
                    enabled = !pairBusy,
                    onConfirm = startPairingOnClick
                )
        ) {
            Text(if (session == null) "发起配对请求" else "重新发起配对")
        }
        if (session != null) {
            Text(
                text = "请查看机器人日志中的 6 位配对码（仅打印配对码，不输出 URI/二维码）",
                fontSize = 12.sp,
                color = Color(0xFF666666)
            )
        }
        OutlinedTextField(
            value = codeInput,
            onValueChange = { value ->
                codeInput = value.filter { it.isDigit() }.take(6)
            },
            label = { Text("6 位配对码") },
            singleLine = true,
            enabled = session != null && !pairBusy,
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                keyboardType = KeyboardType.Number
            ),
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(codeFocusRequester)
                .onFocusChanged { state ->
                    if (!state.isFocused) navController?.clearEditing("auth-pair-code")
                }
                .settingsNavItem(
                    id = "auth-pair-code",
                    shape = RoundedCornerShape(8.dp),
                    enabled = session != null && !pairBusy,
                    onEditStart = {
                        codeFocusRequester.requestFocus()
                        keyboard?.show()
                    },
                    onEditEnd = {
                        focusManager.clearFocus()
                        keyboard?.hide()
                    }
                )
        )
        OutlinedButton(
            onClick = submitCodeOnClick,
            enabled = canSubmitCode,
            modifier = Modifier
                .fillMaxWidth()
                .settingsNavItem(
                    id = "auth-pair-submit",
                    shape = RoundedCornerShape(20.dp),
                    enabled = canSubmitCode,
                    onConfirm = submitCodeOnClick
                )
        ) {
            Text("提交配对码")
        }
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
            text = "机器人绑定",
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            color = Color(0xFF1A1A2E)
        )
        val bindingText = binding?.let {
            "SN: ${it.serial}\n软件 SN: ${it.softwareSn.ifBlank { "未提供" }}\n主机: ${it.host}\n" +
                "TLS pin: ${if (it.tlsSpkiSha256.isBlank()) "缺失" else "已设置（自动保存）"}"
        } ?: "未绑定（请先发起配对）"
        Text(
            text = bindingText,
            fontSize = 13.sp,
            color = Color(0xFF666666)
        )
        if (binding != null) {
            OutlinedButton(
                onClick = { showClearBindingDialog = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .settingsNavItem(
                        id = "auth-clear-binding",
                        shape = RoundedCornerShape(20.dp),
                        onConfirm = { showClearBindingDialog = true }
                    )
            ) {
                Text("清除机器人绑定（换板/重新配对）")
            }
        }

        Text(
            text = "换控制板或 SN 变化后，需要清除绑定并重新配对。",
            fontSize = 12.sp,
            color = Color(0xFFBBBBBB),
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
    }

    if (showClearBindingDialog) {
        SettingsNavDialog(
            onConfirm = clearBinding,
            onDismiss = { showClearBindingDialog = false }
        ) {
            AlertDialog(
                onDismissRequest = { showClearBindingDialog = false },
                title = { Text("清除机器人绑定？") },
                text = { Text("下次连接需要重新发起 6 位码配对。") },
                confirmButton = {
                    TextButton(onClick = clearBinding) { Text("清除") }
                },
                dismissButton = {
                    TextButton(onClick = { showClearBindingDialog = false }) { Text("取消") }
                }
            )
        }
    }
}
