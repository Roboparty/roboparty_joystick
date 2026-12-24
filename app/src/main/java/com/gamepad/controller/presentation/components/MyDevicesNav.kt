// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp

/**
 * 我的设备页简单竖向焦点控制器：触摸点击与手柄上下/A 共用同一份焦点状态，
 * 项目按屏幕从上到下排序；方向键不循环，B/返回由外层统一处理。
 */
class MyDevicesNavController {
    private data class Entry(
        val id: String,
        var bounds: Rect? = null,
        var enabled: Boolean = true,
        var onConfirm: () -> Unit = {}
    )

    var focusedId by mutableStateOf<String?>(null)
        private set
    private var version by mutableIntStateOf(0)
    private val entries = LinkedHashMap<String, Entry>()

    fun register(id: String) {
        if (entries.containsKey(id)) return
        entries[id] = Entry(id)
        version++
    }

    fun update(id: String, enabled: Boolean, onConfirm: () -> Unit) {
        val entry = entries.getOrPut(id) { Entry(id).also { version++ } }
        entry.enabled = enabled
        entry.onConfirm = onConfirm
    }

    fun updateBounds(id: String, bounds: Rect) {
        val entry = entries.getOrPut(id) { Entry(id).also { version++ } }
        entry.bounds = bounds
    }

    fun unregister(id: String) {
        if (entries.remove(id) != null) {
            if (focusedId == id) focusedId = null
            version++
        }
    }

    fun focus(id: String) {
        val entry = entries[id] ?: return
        if (entry.enabled) focusedId = id
    }

    fun clearFocus() {
        focusedId = null
    }

    private fun ordered(): List<Entry> {
        val measured = entries.values.filter {
            val b = it.bounds
            it.enabled && b != null && b.width > 0f && b.height > 0f
        }
        return measured.sortedWith(compareBy<Entry> { it.bounds!!.top }.thenBy { it.bounds!!.left })
    }

    fun moveVertical(delta: Int) {
        val items = ordered()
        if (items.isEmpty()) return
        val current = items.indexOfFirst { it.id == focusedId }
        val next = if (current < 0) {
            if (delta > 0) 0 else items.lastIndex
        } else {
            (current + delta).coerceIn(0, items.lastIndex)
        }
        focusedId = items[next].id
    }

    fun confirmFocused(): Boolean {
        val entry = focusedId?.let { entries[it] }?.takeIf { it.enabled } ?: return false
        entry.onConfirm.invoke()
        return true
    }
}

val LocalMyDevicesNavController = staticCompositionLocalOf<MyDevicesNavController?> { null }

/** 注册焦点项但不接管点击（用于自己已有可点击样式的按钮）。 */
@Composable
fun Modifier.myDevicesNavTarget(
    id: String,
    onConfirm: () -> Unit,
    enabled: Boolean = true
): Modifier {
    val controller = LocalMyDevicesNavController.current ?: return this
    val currentConfirm by rememberUpdatedState(onConfirm)
    val currentEnabled by rememberUpdatedState(enabled)
    DisposableEffect(controller, id) {
        controller.register(id)
        onDispose { controller.unregister(id) }
    }
    androidx.compose.runtime.SideEffect {
        controller.update(id, currentEnabled) { currentConfirm() }
    }
    return this.onGloballyPositioned { controller.updateBounds(id, it.boundsInRoot()) }
}

/** 可点击 + 注册焦点项：点击同时把焦点移到该项，实现触摸与手柄焦点统一。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Modifier.myDevicesNavItem(
    id: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    shape: Shape = RoundedCornerShape(10.dp)
): Modifier {
    val controller = LocalMyDevicesNavController.current ?: return this.clickable(enabled = enabled, onClick = onClick)
    val currentOnClick by rememberUpdatedState(onClick)
    val currentEnabled by rememberUpdatedState(enabled)
    DisposableEffect(controller, id) {
        controller.register(id)
        onDispose { controller.unregister(id) }
    }
    androidx.compose.runtime.SideEffect {
        controller.update(id, currentEnabled) {
            controller.focus(id)
            currentOnClick()
        }
    }
    val focused = controller.focusedId == id
    val requester = androidx.compose.runtime.remember(id) { BringIntoViewRequester() }
    androidx.compose.runtime.LaunchedEffect(focused, id) {
        if (focused) requester.bringIntoView()
    }
    return this
        .onGloballyPositioned { controller.updateBounds(id, it.boundsInRoot()) }
        .bringIntoViewRequester(requester)
        .clip(shape)
        .background(if (focused) Color(0x24FFFFFF) else Color.Transparent)
        .clickable(enabled = currentEnabled) {
            controller.focus(id)
            currentOnClick()
        }
}
