// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.components.settings.navigation

import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp

/** 设置页当前焦点所在区域。 */
enum class SettingsPane { SIDEBAR, CONTENT }

/** 弹窗打开期间接管 A/B 两个键。 */
interface SettingsNavDialogHandler {
    fun confirm()
    fun dismiss()
}

private class SettingsNavItem(val id: String) {
    var bounds: Rect? = null
    var enabled: Boolean = true
    var focusable: Boolean = true
    var confirm: (() -> Unit)? = null
    var adjustLeft: (() -> Unit)? = null
    var adjustRight: (() -> Unit)? = null
    var editStart: (() -> Unit)? = null
    var editEnd: (() -> Unit)? = null
}

/**
 * 设置页面焦点与导航状态。
 *
 * 左侧是单选列表；右侧按控件在屏幕上的纵向位置排序。右侧只在**完整可见**的
 * 可用控件间移动焦点；目标控件在屏幕外时保持焦点不动，改为滚动内容区 50% 屏高。
 */
class SettingsNavController {

    var selectedNavIndex by mutableIntStateOf(0)
        private set

    var pane by mutableStateOf(SettingsPane.SIDEBAR)
        private set

    var focusedContentId by mutableStateOf<String?>(null)
        private set

    var editingId by mutableStateOf<String?>(null)
        private set

    /** 左右可调控件进入调整态后的控件 id；A 进入，左右调值，A/B 退出。 */
    var adjustingId by mutableStateOf<String?>(null)
        private set

    /** 注册/启用状态变化时递增，驱动界面重新校验焦点。 */
    var registryVersion by mutableIntStateOf(0)
        private set

    var navItemCount: Int = 0

    /** 给内容区滚动一步（±50% 视口高度），由 SettingsPanel 注入。 */
    var onScrollContent: ((NavDirection) -> Unit)? = null

    var onClosePanel: (() -> Unit)? = null
    var onEstop: (() -> Unit)? = null

    private var viewportBounds: Rect? = null
    private val items = mutableMapOf<String, SettingsNavItem>()
    private val dialogs = ArrayDeque<SettingsNavDialogHandler>()

    // ==================== 左侧导航 ====================

    /** 方向移动：切换分类，右侧焦点重置。 */
    fun selectNav(index: Int) {
        val clamped = index.coerceIn(0, (navItemCount - 1).coerceAtLeast(0))
        if (clamped == selectedNavIndex) return
        finishEditingIfNeeded()
        selectedNavIndex = clamped
        focusedContentId = null
        editingId = null
        adjustingId = null
    }

    /** 触屏点选分类：除切换内容外把焦点也放回左侧。 */
    fun focusSidebarFromTap(index: Int) {
        selectNav(index)
        if (selectedNavIndex == index) {
            finishEditingIfNeeded()
            adjustingId = null
            pane = SettingsPane.SIDEBAR
            focusedContentId = null
        }
    }

    // ==================== 内容区注册 ====================

    fun registerItem(id: String) {
        if (items.containsKey(id)) return
        items[id] = SettingsNavItem(id)
        registryVersion++
    }

    fun updateItemBounds(id: String, bounds: Rect) {
        val item = items[id] ?: SettingsNavItem(id).also { items[id] = it }
        val wasMeasured = item.bounds?.let { it.width > 0f && it.height > 0f } == true
        item.bounds = bounds
        val nowMeasured = bounds.width > 0f && bounds.height > 0f
        // 从“未测量/零尺寸”变成真实布局后，才允许参与排序与聚焦。
        if (!wasMeasured && nowMeasured) registryVersion++
    }

    fun updateItem(
        id: String,
        enabled: Boolean,
        confirm: (() -> Unit)?,
        adjustLeft: (() -> Unit)?,
        adjustRight: (() -> Unit)?,
        editStart: (() -> Unit)?,
        editEnd: (() -> Unit)?,
        focusable: Boolean = enabled
    ) {
        val item = items[id] ?: SettingsNavItem(id).also { items[id] = it }
        val changed = item.enabled != enabled || item.focusable != focusable
        item.enabled = enabled
        item.focusable = focusable
        item.confirm = confirm
        item.adjustLeft = adjustLeft
        item.adjustRight = adjustRight
        item.editStart = editStart
        item.editEnd = editEnd
        if (changed) registryVersion++
    }

    /** 卡片确认后进入内部可调控件的调整态（焦点仍停在卡片上）。 */
    fun startAdjusting(id: String) {
        val item = items[id] ?: return
        if (!item.enabled) return
        if (item.adjustLeft == null && item.adjustRight == null) return
        adjustingId = id
    }

    fun unregisterItem(id: String) {
        val removed = items.remove(id) ?: return
        if (editingId == id) {
            editingId = null
        }
        if (adjustingId == id) {
            adjustingId = null
        }
        if (focusedContentId == id) {
            focusedContentId = null
        }
        removed.confirm = null
        registryVersion++
    }

    fun setViewport(bounds: Rect) {
        viewportBounds = bounds
    }

    fun pushDialog(handler: SettingsNavDialogHandler) {
        dialogs.addLast(handler)
    }

    fun popDialog(handler: SettingsNavDialogHandler) {
        dialogs.remove(handler)
    }

    /** 输入框因触屏等原因失焦时，退出编辑态，避免方向键被一直吞掉。 */
    fun clearEditing(id: String) {
        if (editingId == id) editingId = null
    }

    /** 移动焦点到指定内容项（供单选等横向控件联动使用）。 */
    fun focusContentItem(id: String) {
        if (pane != SettingsPane.CONTENT) return
        val item = items[id] ?: return
        if (item.enabled) focusedContentId = id
    }

    /** 控件显隐/禁用变化后保证焦点仍落在可用控件上。 */
    fun validateFocus() {
        if (pane != SettingsPane.CONTENT) return

        val editing = editingId?.let { items[it] }
        if (editingId != null && (editing == null || !editing.enabled)) {
            editingId = null
            editing?.editEnd?.invoke()
        }
        val adjusting = adjustingId?.let { items[it] }
        if (adjustingId != null && (adjusting == null || !adjusting.enabled)) {
            adjustingId = null
        }

        val enabledItems = enabledItemsSorted()
        if (focusedContentId == null || enabledItems.none { it.id == focusedContentId }) {
            focusedContentId = enabledItems.firstOrNull()?.id
        }
    }

    // ==================== 语义事件 ====================

    fun handle(event: NavGestureEvent) {
        when (event) {
            is NavGestureEvent.Direction -> onDirection(event.direction)
            NavGestureEvent.Confirm -> onConfirm()
            NavGestureEvent.Back -> onBack()
            NavGestureEvent.Estop -> onEstop?.invoke()
        }
    }

    private fun onDirection(direction: NavDirection) {
        if (dialogs.isNotEmpty() || editingId != null) return
        if (adjustingId != null) {
            val item = items[adjustingId] ?: run { adjustingId = null; return }
            if (!item.enabled) {
                adjustingId = null
                return
            }
            when (direction) {
                NavDirection.LEFT -> item.adjustLeft?.invoke()
                NavDirection.RIGHT -> item.adjustRight?.invoke()
                NavDirection.UP, NavDirection.DOWN -> Unit
            }
            return
        }
        when (pane) {
            SettingsPane.SIDEBAR -> when (direction) {
                NavDirection.UP -> selectNav(selectedNavIndex - 1)
                NavDirection.DOWN -> selectNav(selectedNavIndex + 1)
                NavDirection.RIGHT -> enterContent()
                NavDirection.LEFT -> Unit
            }
            SettingsPane.CONTENT -> when (direction) {
                NavDirection.UP, NavDirection.DOWN -> navigateContent(direction)
                NavDirection.LEFT, NavDirection.RIGHT -> handleHorizontal(direction)
            }
        }
    }

    private fun enterContent() {
        finishEditingIfNeeded()
        adjustingId = null
        pane = SettingsPane.CONTENT
        focusedContentId = null
        validateFocus()
    }

    private fun handleHorizontal(direction: NavDirection) {
        // 普通焦点态下左右不再直接改值；可调控件要按 A 进入调整态。
        if (direction == NavDirection.LEFT) {
            finishEditingIfNeeded()
            adjustingId = null
            pane = SettingsPane.SIDEBAR
            focusedContentId = null
        }
    }

    private fun navigateContent(direction: NavDirection) {
        val enabledItems = enabledItemsSorted()
        if (enabledItems.isEmpty()) {
            onScrollContent?.invoke(direction)
            return
        }

        var currentIndex = enabledItems.indexOfFirst { it.id == focusedContentId }
        if (currentIndex == -1) {
            focusedContentId = enabledItems.first().id
            return
        }

        val delta = if (direction == NavDirection.DOWN) 1 else -1
        val nextIndex = currentIndex + delta
        if (nextIndex !in enabledItems.indices) {
            onScrollContent?.invoke(direction)
            return
        }

        val target = enabledItems[nextIndex]
        val targetBounds = target.bounds
        val viewport = viewportBounds
        val fullyVisible = viewport == null || targetBounds == null ||
            (targetBounds.top >= viewport.top - 1f && targetBounds.bottom <= viewport.bottom + 1f)
        if (fullyVisible) {
            focusedContentId = target.id
        } else {
            onScrollContent?.invoke(direction)
        }
    }

    private fun onConfirm() {
        dialogs.lastOrNull()?.let {
            it.confirm()
            return
        }
        if (editingId != null) return

        if (pane == SettingsPane.SIDEBAR) {
            enterContent()
            return
        }

        if (adjustingId != null) {
            adjustingId = null
            return
        }

        val item = focusedContentId?.let { items[it] }?.takeIf { it.enabled } ?: return
        val editStart = item.editStart
        when {
            item.adjustLeft != null || item.adjustRight != null -> {
                adjustingId = item.id
            }
            editStart != null -> {
                editingId = item.id
                editStart.invoke()
            }
            else -> item.confirm?.invoke()
        }
    }

    private fun onBack() {
        dialogs.lastOrNull()?.let {
            it.dismiss()
            return
        }
        if (adjustingId != null) {
            adjustingId = null
            return
        }
        if (editingId != null) {
            finishEditingIfNeeded()
            return
        }
        if (pane == SettingsPane.CONTENT) {
            pane = SettingsPane.SIDEBAR
            focusedContentId = null
            return
        }
        onClosePanel?.invoke()
    }

    private fun finishEditingIfNeeded() {
        val id = editingId ?: return
        editingId = null
        items[id]?.editEnd?.invoke()
    }

    private fun enabledItemsSorted(): List<SettingsNavItem> =
        items.values
            .filter { item ->
                val bounds = item.bounds
                item.enabled && item.focusable && bounds != null &&
                    bounds.width > 0f && bounds.height > 0f
            }
            .sortedBy { it.bounds!!.top }
}

val LocalSettingsNavController = staticCompositionLocalOf<SettingsNavController?> { null }

/**
 * 把可交互控件登记为设置页导航焦点项，并在获得焦点时画蓝色描边。
 * 没有外层控制器（例如单独预览）时原样返回。
 */
@Composable
fun Modifier.settingsNavItem(
    id: String,
    shape: Shape = RoundedCornerShape(12.dp),
    enabled: Boolean = true,
    focusable: Boolean = enabled,
    onConfirm: (() -> Unit)? = null,
    onAdjustLeft: (() -> Unit)? = null,
    onAdjustRight: (() -> Unit)? = null,
    onEditStart: (() -> Unit)? = null,
    onEditEnd: (() -> Unit)? = null
): Modifier {
    val controller = LocalSettingsNavController.current ?: return this

    val currentEnabled by rememberUpdatedState(enabled)
    val currentFocusable by rememberUpdatedState(focusable)
    val currentConfirm by rememberUpdatedState(onConfirm)
    val currentAdjustLeft by rememberUpdatedState(onAdjustLeft)
    val currentAdjustRight by rememberUpdatedState(onAdjustRight)
    val currentEditStart by rememberUpdatedState(onEditStart)
    val currentEditEnd by rememberUpdatedState(onEditEnd)

    DisposableEffect(controller, id) {
        controller.registerItem(id)
        onDispose { controller.unregisterItem(id) }
    }
    SideEffect {
        controller.updateItem(
            id = id,
            enabled = currentEnabled,
            confirm = currentConfirm,
            adjustLeft = currentAdjustLeft,
            adjustRight = currentAdjustRight,
            editStart = currentEditStart,
            editEnd = currentEditEnd,
            focusable = currentFocusable
        )
    }

    val focused = controller.pane == SettingsPane.CONTENT && controller.focusedContentId == id &&
        controller.adjustingId == null
    val adjustingControl = controller.pane == SettingsPane.CONTENT &&
        controller.adjustingId == id
    return this
        .onGloballyPositioned { controller.updateItemBounds(id, it.boundsInWindow()) }
        .then(
            if (focused || adjustingControl) {
                Modifier.border(2.dp, Color(0xFF2D7FF9), shape)
            } else {
                Modifier
            }
        )
}

/** 弹窗打开期间让 A=确认、B=取消，并忽略底层页面的方向导航。 */
@Composable
fun SettingsNavDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit
) {
    val controller = LocalSettingsNavController.current
    val currentConfirm by rememberUpdatedState(onConfirm)
    val currentDismiss by rememberUpdatedState(onDismiss)

    if (controller != null) {
        DisposableEffect(controller) {
            val handler = object : SettingsNavDialogHandler {
                override fun confirm() = currentConfirm()
                override fun dismiss() = currentDismiss()
            }
            controller.pushDialog(handler)
            onDispose { controller.popDialog(handler) }
        }
    }
    content()
}
