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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.gamepad.controller.data.auth.PairFailureCodes
import com.gamepad.controller.data.auth.PairingCode
import com.gamepad.controller.data.auth.PairingColors
import com.gamepad.controller.data.auth.PairingFailure
import com.gamepad.controller.data.auth.PairingUseCase
import com.gamepad.controller.data.auth.RobotBindingStore
import com.gamepad.controller.di.SettingsEntryPoint
import com.gamepad.controller.presentation.components.settings.navigation.LocalSettingsNavController
import com.gamepad.controller.presentation.components.settings.navigation.SettingsNavDialog
import com.gamepad.controller.presentation.components.settings.navigation.settingsNavItem
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

private fun formatSeconds(value: Double): String =
    if (value == value.toLong().toDouble()) value.toLong().toString()
    else String.format(Locale.ROOT, "%.1f", value)

/**
 * 授权密钥与机器人配对设置。
 *
 * 密钥由 Android Keystore 加密保存；未设置时认证失败（fail-closed）。
 * 支持 6 位配对码与灯色序列（红/黄/蓝/绿按顺序 4 次）两种方式；无灯板机型
 * 自动回退 6 位码。成功后自动保存 TLS pin 与绑定。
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
    var colorSupported by remember { mutableStateOf(false) }
    var capabilityChecked by remember { mutableStateOf(false) }
    var session by remember { mutableStateOf<PairingUseCase.Session?>(null) }
    var codeInput by remember { mutableStateOf("") }
    var selectedColors by remember { mutableStateOf(emptyList<String>()) }
    var pairStatus by remember { mutableStateOf("") }
    var pairBusy by remember { mutableStateOf(false) }
    var showClearBindingDialog by remember { mutableStateOf(false) }
    val codeFocusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val navController = LocalSettingsNavController.current
    val normalizedCode = PairingCode.normalize(codeInput)
    val canSubmitPairing = if (session?.method == "color") {
        selectedColors.size == PairingColors.ROUNDS && !pairBusy
    } else {
        session != null && normalizedCode != null && !pairBusy
    }

    LaunchedEffect(Unit) {
        val supported = pairingUseCase.supportsColorPairing()
        colorSupported = supported
        capabilityChecked = true
        if (!supported) selectedMethod = "code"
    }

    // 本地超时反馈；同时通知服务端清理（服务端自身也有 TTL 定时清理灯板）。
    val timedSession = session
    LaunchedEffect(timedSession?.sessionId) {
        val active = timedSession ?: return@LaunchedEffect
        delay(active.ttl.coerceAtLeast(1) * 1000L)
        if (session?.sessionId == active.sessionId) {
            session = null
            codeInput = ""
            selectedColors = emptyList()
            pairStatus = if (active.method == "color") {
                "配对超时，机器人灯板已恢复默认灯色，请重新发起配对"
            } else {
                "配对超时，请重新发起配对"
            }
            runCatching { pairingUseCase.cancelPairing(active.sessionId) }
        }
    }

    fun handlePairFailure(activeMethod: String, error: Exception) {
        val code = (error as? PairingFailure)?.code.orEmpty()
        if (activeMethod == "color" && code == "PAIR_COLOR_INVALID") {
            selectedColors = emptyList()
            pairStatus = "配对失败: ${error.message}"
            return
        }
        if (code in PairFailureCodes.TERMINAL) {
            session = null
            codeInput = ""
            selectedColors = emptyList()
            pairStatus = if (activeMethod == "color") {
                "配对失败: ${error.message}；灯板已恢复默认灯色"
            } else {
                "配对失败: ${error.message}"
            }
        } else {
            pairStatus = "配对失败: ${error.message}"
        }
    }

    val selectCodeMethod: () -> Unit = {
        if (session == null && !pairBusy) selectedMethod = "code"
    }
    val selectColorMethod: () -> Unit = {
        if (colorSupported && session == null && !pairBusy) {
            selectedMethod = "color"
            codeInput = ""
            selectedColors = emptyList()
        }
    }
    val startPairingOnClick: () -> Unit = {
        if (!pairBusy) {
            val method = selectedMethod
            scope.launch {
                pairBusy = true
                pairStatus = "正在发起配对..."
                codeInput = ""
                selectedColors = emptyList()
                try {
                    val created = if (method == "color") {
                        pairingUseCase.startColorPairing()
                    } else {
                        pairingUseCase.startCodePairing()
                    }
                    session = created
                    pairStatus = if (method == "color") {
                        val timing = created.timing
                        "机器人灯板已接管：先全灭约 ${formatSeconds(timing.prepareS)} 秒，" +
                            "随后依次显示 ${timing.count} 次颜色（每次约 ${formatSeconds(timing.onS)} 秒，" +
                            "间隔灭约 ${formatSeconds(timing.gapS)} 秒）；不自动循环，请观察后按顺序点选"
                    } else {
                        "配对会话已创建（${created.ttl} 秒内有效），请在机器人日志中查看 6 位配对码并输入"
                    }
                } catch (e: Exception) {
                    val code = (e as? PairingFailure)?.code.orEmpty()
                    session = null
                    if (code == "PAIR_METHOD_UNSUPPORTED" || code == "PAIR_COLOR_UNAVAILABLE") {
                        colorSupported = false
                        selectedMethod = "code"
                        pairStatus = "机器人灯板不可用，已回退 6 位配对码方式: ${e.message}"
                    } else {
                        pairStatus = "发起配对失败: ${e.message}"
                    }
                } finally {
                    pairBusy = false
                }
            }
        }
    }
    val submitPairingOnClick: () -> Unit = {
        val active = session
        if (active != null && canSubmitPairing) {
            scope.launch {
                pairBusy = true
                try {
                    val outcome = if (active.method == "color") {
                        pairStatus = "正在提交颜色序列..."
                        pairingUseCase.submitColors(active.sessionId, selectedColors)
                    } else {
                        val code = normalizedCode
                        if (code == null) return@launch
                        pairStatus = "正在提交配对码..."
                        pairingUseCase.submitCode(active.sessionId, code)
                    }
                    appKeyId = outcome.appKeyId
                    binding = bindingStore.load()
                    session = null
                    codeInput = ""
                    selectedColors = emptyList()
                    pairStatus = if (outcome.replaced > 0) {
                        "配对成功；已解除 ${outcome.replaced} 台旧设备绑定"
                    } else {
                        "配对成功"
                    }
                } catch (e: Exception) {
                    handlePairFailure(active.method, e)
                } finally {
                    pairBusy = false
                }
            }
        }
    }
    val addColorOnClick: (String) -> Unit = { color ->
        if (!pairBusy && session?.method == "color" && selectedColors.size < PairingColors.ROUNDS) {
            PairingColors.append(selectedColors, color)?.let { selectedColors = it }
        }
    }
    val undoColorOnClick: () -> Unit = {
        if (!pairBusy && selectedColors.isNotEmpty()) {
            selectedColors = PairingColors.undo(selectedColors)
        }
    }
    val replayColorOnClick: () -> Unit = {
        val active = session
        if (active != null && active.method == "color" && !pairBusy) {
            scope.launch {
                pairBusy = true
                pairStatus = "正在请求重播灯色序列..."
                try {
                    val timing = pairingUseCase.replayColor(active.sessionId)
                    selectedColors = emptyList()
                    pairStatus = "已请求重播：灯板将在约 ${formatSeconds(timing.prepareS)} 秒后再次显示 " +
                        "${timing.count} 次颜色，请重新按顺序点选"
                } catch (e: Exception) {
                    handlePairFailure("color", e)
                } finally {
                    pairBusy = false
                }
            }
        }
    }
    val cancelPairingOnClick: () -> Unit = {
        val active = session
        if (active != null && !pairBusy) {
            scope.launch {
                pairBusy = true
                pairStatus = "正在取消配对..."
                val message = try {
                    pairingUseCase.cancelPairing(active.sessionId)
                    if (active.method == "color") {
                        "已取消配对，机器人灯板将恢复默认灯色"
                    } else {
                        "已取消配对"
                    }
                } catch (e: Exception) {
                    "已取消配对（机器人清理请求失败: ${e.message}）"
                } finally {
                    session = null
                    codeInput = ""
                    selectedColors = emptyList()
                    pairBusy = false
                }
                pairStatus = message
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
            text = "在掌机发起配对请求：可用 6 位配对码（机器人日志打印），或在 RP1 灯板上按顺序观察 4 次颜色后点选；无需扫描 URI/二维码或手动输入 TLS pin。",
            fontSize = 13.sp,
            color = Color(0xFF999999)
        )
        Text(
            text = when {
                !capabilityChecked -> "正在检测机器人配对能力..."
                colorSupported -> "机器人支持灯色序列配对，可选择 6 位码或灯色序列。"
                else -> "机器人未检测到灯板能力，已回退 6 位配对码方式。"
            },
            fontSize = 12.sp,
            color = Color(0xFF999999)
        )
        OutlinedButton(
            onClick = selectCodeMethod,
            enabled = !pairBusy && session == null,
            modifier = Modifier
                .fillMaxWidth()
                .settingsNavItem(
                    id = "auth-pair-method-code",
                    shape = RoundedCornerShape(20.dp),
                    enabled = !pairBusy && session == null,
                    onConfirm = selectCodeMethod
                )
        ) {
            Text(if (selectedMethod == "code") "✓ 6 位配对码" else "6 位配对码")
        }
        OutlinedButton(
            onClick = selectColorMethod,
            enabled = colorSupported && !pairBusy && session == null,
            modifier = Modifier
                .fillMaxWidth()
                .settingsNavItem(
                    id = "auth-pair-method-color",
                    shape = RoundedCornerShape(20.dp),
                    enabled = colorSupported && !pairBusy && session == null,
                    onConfirm = selectColorMethod
                )
        ) {
            Text(if (selectedMethod == "color") "✓ 灯色序列（红/黄/蓝/绿）" else "灯色序列（红/黄/蓝/绿）")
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

        if (session?.method == "color") {
            Text(
                text = "按顺序点选 4 次颜色（${selectedColors.size}/${PairingColors.ROUNDS}）；相邻两次允许同色，靠中间灭灯区分",
                fontSize = 12.sp,
                color = Color(0xFF666666)
            )
            Text(
                text = PairingColors.summary(selectedColors),
                fontSize = 13.sp,
                color = Color(0xFF1A1A2E)
            )
            for (rowColors in listOf(
                listOf(PairingColors.RED, PairingColors.YELLOW),
                listOf(PairingColors.BLUE, PairingColors.GREEN)
            )) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    for (color in rowColors) {
                        val colorLabel = PairingColors.label(color)
                        val onClick: () -> Unit = { addColorOnClick(color) }
                        OutlinedButton(
                            onClick = onClick,
                            enabled = selectedColors.size < PairingColors.ROUNDS && !pairBusy,
                            modifier = Modifier
                                .weight(1f)
                                .settingsNavItem(
                                    id = "auth-pair-color-$color",
                                    shape = RoundedCornerShape(20.dp),
                                    enabled = selectedColors.size < PairingColors.ROUNDS && !pairBusy,
                                    onConfirm = onClick
                                )
                        ) {
                            Text(colorLabel)
                        }
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = undoColorOnClick,
                    enabled = selectedColors.isNotEmpty() && !pairBusy,
                    modifier = Modifier
                        .weight(1f)
                        .settingsNavItem(
                            id = "auth-pair-color-undo",
                            shape = RoundedCornerShape(20.dp),
                            enabled = selectedColors.isNotEmpty() && !pairBusy,
                            onConfirm = undoColorOnClick
                        )
                ) {
                    Text("撤销上一次")
                }
                OutlinedButton(
                    onClick = replayColorOnClick,
                    enabled = !pairBusy,
                    modifier = Modifier
                        .weight(1f)
                        .settingsNavItem(
                            id = "auth-pair-replay",
                            shape = RoundedCornerShape(20.dp),
                            enabled = !pairBusy,
                            onConfirm = replayColorOnClick
                        )
                ) {
                    Text("重播灯色序列")
                }
            }
        } else if (selectedMethod == "code" || session != null) {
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
        }
        OutlinedButton(
            onClick = submitPairingOnClick,
            enabled = canSubmitPairing,
            modifier = Modifier
                .fillMaxWidth()
                .settingsNavItem(
                    id = "auth-pair-submit",
                    shape = RoundedCornerShape(20.dp),
                    enabled = canSubmitPairing,
                    onConfirm = submitPairingOnClick
                )
        ) {
            Text(if (session?.method == "color") "提交颜色序列" else "提交配对码")
        }
        if (session != null) {
            OutlinedButton(
                onClick = cancelPairingOnClick,
                enabled = !pairBusy,
                modifier = Modifier
                    .fillMaxWidth()
                    .settingsNavItem(
                        id = "auth-pair-cancel",
                        shape = RoundedCornerShape(20.dp),
                        enabled = !pairBusy,
                        onConfirm = cancelPairingOnClick
                    )
            ) {
                Text("取消配对")
            }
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
                text = { Text("下次连接需要重新发起 6 位码或灯色配对。") },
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
