// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState

/**
 * 共享 UI 语义动作注册表（仅命令行可见，不绘制、不占布局）。
 *
 * 每个应用会话/桌面窗口持有独立实例；Compose 控件通过 [UiTestAction] 注册稳定 ID、
 * enabled/text/选中态元数据与真实动作回调。重复 ID 采用「后注册覆盖前者」：
 * 同一 ID 在界面上只应有一个可见实例，覆盖不会导致界面崩溃；旧条目的注销句柄
 * 失效，不会误删新条目。注册表本身不做跨线程同步，调用方保证在 UI 主线程
 * 注册/注销/读取/执行（桌面 Swing EDT、Android 主线程）。
 */
data class UiActionNode(
    val id: String,
    val enabled: Boolean,
    val text: String,
    val selected: Boolean? = null,
    val kind: String = "action"
)

/** 注册返回的句柄；只有最新且 token 匹配的句柄才能更新/注销该 ID。 */
data class UiActionHandle(val id: String, val token: Long)

sealed interface UiActionResult {
    data class Ok(val id: String) : UiActionResult
    data class NotFound(val id: String, val suggestions: List<String>) : UiActionResult
    data class Disabled(val id: String, val text: String) : UiActionResult
    data class NotInput(val id: String) : UiActionResult
    data class Failed(val id: String, val message: String) : UiActionResult
}

class UiActionRegistry {

    private class Entry(
        val id: String,
        val token: Long,
        var enabled: Boolean,
        var text: String,
        var selected: Boolean?,
        val kind: String,
        var onAction: () -> Unit,
        var onInput: ((String) -> Unit)?
    ) {
        fun node() = UiActionNode(
            id = id,
            enabled = enabled,
            text = text,
            selected = selected,
            kind = kind
        )
    }

    private val entries = LinkedHashMap<String, Entry>()
    private var nextToken = 1L

    fun register(
        id: String,
        enabled: Boolean = true,
        text: String = "",
        selected: Boolean? = null,
        kind: String = "action",
        onInput: ((String) -> Unit)? = null,
        onAction: () -> Unit = {}
    ): UiActionHandle {
        require(id.isNotBlank()) { "UI 动作 ID 不能为空" }
        val token = nextToken++
        entries[id] = Entry(
            id = id,
            token = token,
            enabled = enabled,
            text = text,
            selected = selected,
            kind = kind,
            onAction = onAction,
            onInput = onInput
        )
        return UiActionHandle(id, token)
    }

    fun unregister(handle: UiActionHandle) {
        val current = entries[handle.id] ?: return
        if (current.token == handle.token) entries.remove(handle.id)
    }

    fun update(
        handle: UiActionHandle,
        enabled: Boolean,
        text: String,
        selected: Boolean? = null,
        onAction: (() -> Unit)? = null,
        onInput: ((String) -> Unit)? = null
    ) {
        val current = entries[handle.id] ?: return
        if (current.token != handle.token) return
        current.enabled = enabled
        current.text = text
        current.selected = selected
        if (onAction != null) current.onAction = onAction
        if (onInput != null) current.onInput = onInput
    }

    fun clear() {
        entries.clear()
    }

    fun nodes(prefix: String? = null): List<UiActionNode> {
        val trimmed = prefix?.trim().orEmpty()
        return entries.values
            .asSequence()
            .filter { trimmed.isEmpty() || it.id.startsWith(trimmed) }
            .map { it.node() }
            .sortedBy { it.id }
            .toList()
    }

    fun find(id: String): UiActionNode? = entries[id]?.node()

    fun click(id: String): UiActionResult {
        val entry = entries[id]
            ?: return UiActionResult.NotFound(id, suggestionsFor(id))
        if (!entry.enabled) return UiActionResult.Disabled(id, entry.text)
        return try {
            entry.onAction()
            UiActionResult.Ok(id)
        } catch (t: Throwable) {
            UiActionResult.Failed(id, t.message?.takeIf { it.isNotBlank() } ?: "exception")
        }
    }

    fun input(id: String, text: String): UiActionResult {
        val entry = entries[id]
            ?: return UiActionResult.NotFound(id, suggestionsFor(id))
        if (!entry.enabled) return UiActionResult.Disabled(id, entry.text)
        val onInput = entry.onInput ?: return UiActionResult.NotInput(id)
        return try {
            onInput(text)
            UiActionResult.Ok(id)
        } catch (t: Throwable) {
            UiActionResult.Failed(id, t.message?.takeIf { it.isNotBlank() } ?: "exception")
        }
    }

    /** 返回与目标最接近的少量 ID 作为错误提示，最多 3 个。 */
    private fun suggestionsFor(id: String): List<String> {
        if (entries.isEmpty()) return emptyList()
        return entries.keys
            .asSequence()
            .filter { it != id }
            .map { candidate ->
                val distance = editDistance(id.lowercase(), candidate.lowercase())
                val sharedPrefix = id.commonPrefixWith(candidate).length
                Triple(candidate, distance, sharedPrefix)
            }
            .sortedWith(
                compareBy<Triple<String, Int, Int>> { it.second }
                    .thenByDescending { it.third }
                    .thenBy { it.first }
            )
            .take(3)
            .map { it.first }
            .toList()
    }

    private fun editDistance(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var previous = IntArray(b.length + 1) { it }
        var current = IntArray(b.length + 1)
        for (i in 1..a.length) {
            current[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                current[j] = minOf(
                    current[j - 1] + 1,
                    previous[j] + 1,
                    previous[j - 1] + cost
                )
            }
            val temp = previous
            previous = current
            current = temp
        }
        return previous[b.length]
    }
}

/** 当前会话/窗口的 UI 动作注册表；未提供时不注册（不影响布局与视觉）。 */
val LocalUiActionRegistry = compositionLocalOf<UiActionRegistry?> { null }

private class UiActionHandleHolder {
    var handle: UiActionHandle? = null
}

/**
 * 在 Composition 中把一个真实控件动作注册到 [LocalUiActionRegistry]。
 *
 * - 不绘制任何内容、不占布局，只通过 [DisposableEffect] 注册/注销；
 * - 回调与元数据使用 [rememberUpdatedState]，避免重组合后仍调用旧闭包；
 * - [onInput] 非空时额外支持 `ui input <id> --text ...`，走与控件相同的 onValueChange。
 */
@Composable
fun UiTestAction(
    id: String,
    enabled: Boolean = true,
    text: String = "",
    selected: Boolean? = null,
    kind: String = "action",
    onInput: ((String) -> Unit)? = null,
    onAction: () -> Unit = {}
) {
    val registry = LocalUiActionRegistry.current ?: return
    val currentEnabled by rememberUpdatedState(enabled)
    val currentText by rememberUpdatedState(text)
    val currentSelected by rememberUpdatedState(selected)
    val currentOnAction by rememberUpdatedState(onAction)
    val currentOnInput by rememberUpdatedState(onInput)
    val holder = remember(registry, id) { UiActionHandleHolder() }
    val inputSupported = onInput != null
    val inputWrapper: ((String) -> Unit)? = if (inputSupported) {
        { value -> currentOnInput?.invoke(value) }
    } else {
        null
    }
    DisposableEffect(registry, id, inputSupported) {
        holder.handle = registry.register(
            id = id,
            enabled = currentEnabled,
            text = currentText,
            selected = currentSelected,
            kind = kind,
            onInput = inputWrapper,
            onAction = { currentOnAction() }
        )
        onDispose {
            holder.handle?.let(registry::unregister)
            holder.handle = null
        }
    }
    SideEffect {
        holder.handle?.let { handle ->
            registry.update(
                handle = handle,
                enabled = currentEnabled,
                text = currentText,
                selected = currentSelected,
                onInput = inputWrapper
            )
        }
    }
}
