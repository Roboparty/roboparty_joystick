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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.dp
import com.gamepad.controller.presentation.components.rp.RpFocusBg
import com.gamepad.controller.presentation.components.settings.navigation.NavDirection
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * 我的设备页二维焦点控制器（统一焦点/滚动引擎的页面实现之一）。
 *
 * - 所有可聚焦项（含屏幕外项）用未裁剪的 root 坐标参与导航；
 * - 同一视觉行的项左右切换，上下按行跨组，不循环，记住每行上次焦点；
 * - 历史设备整行是一个停靠点，行内左右在「详情 / 连接」子操作间切换，A 激活当前子操作；
 * - 焦点变化自动 bringIntoView，触摸点击与手柄共用同一焦点状态。
 */
class MyDevicesNavController {
    private data class Entry(
        val id: String,
        var bounds: Rect? = null,
        var enabled: Boolean = true,
        var onConfirm: () -> Unit = {},
        var parentId: String? = null,
        var rowChildren: List<String> = emptyList()
    )

    var focusedId by mutableStateOf<String?>(null)
        private set

    /** 整行停靠点内部当前选中的子操作；null 表示默认第一个子操作。 */
    var selectedChildId by mutableStateOf<String?>(null)
        private set

    private var version by mutableIntStateOf(0)
    private val entries = LinkedHashMap<String, Entry>()
    private val lastFocusedInBand = mutableMapOf<Int, String>()

    fun register(id: String) {
        if (entries.containsKey(id)) return
        entries[id] = Entry(id)
        version++
    }

    fun unregister(id: String) {
        val removed = entries.remove(id) ?: return
        if (removed.parentId == null) {
            entries.values.forEach { if (it.parentId == id) it.parentId = null }
        }
        if (focusedId == id || selectedChildId == id) {
            focusedId = null
            selectedChildId = null
        }
        version++
    }

    fun update(id: String, enabled: Boolean, onConfirm: () -> Unit) {
        val entry = entries.getOrPut(id) { Entry(id).also { version++ } }
        entry.enabled = enabled
        entry.onConfirm = onConfirm
    }

    fun updateParent(id: String, parentId: String?) {
        val entry = entries.getOrPut(id) { Entry(id).also { version++ } }
        entry.parentId = parentId
        version++
    }

    fun updateChildren(id: String, children: List<String>) {
        val entry = entries.getOrPut(id) { Entry(id).also { version++ } }
        if (entry.rowChildren != children) {
            entry.rowChildren = children
            version++
        }
    }

    fun updateBounds(id: String, bounds: Rect) {
        val entry = entries.getOrPut(id) { Entry(id).also { version++ } }
        entry.bounds = bounds
    }

    fun focus(id: String) {
        val entry = entries[id] ?: return
        if (!entry.enabled) return
        val parentId = entry.parentId
        if (parentId != null) {
            focusedId = parentId
            selectedChildId = id
        } else {
            focusedId = id
            selectedChildId = null
        }
    }

    fun clearFocus() {
        focusedId = null
        selectedChildId = null
    }

    private fun measured(entry: Entry): Boolean {
        val b = entry.bounds ?: return false
        return b.width > 0f && b.height > 0f
    }

    private fun stops(): List<Entry> = entries.values
        .filter { it.enabled && it.parentId == null && measured(it) }
        .sortedWith(compareBy<Entry> { it.bounds!!.top }.thenBy { it.bounds!!.left })

    private fun childrenOf(row: Entry): List<Entry> = row.rowChildren
        .mapNotNull { entries[it]?.takeIf { child -> child.enabled && measured(child) } }
        .sortedBy { it.bounds!!.left }

    private data class Band(val top: Float, val bottom: Float, val items: List<Entry>)

    private fun bands(): List<Band> {
        val result = mutableListOf<Band>()
        for (entry in stops()) {
            val b = entry.bounds!!
            val overlapping = result.indexOfLast { band ->
                val overlap = min(b.bottom, band.bottom) - max(b.top, band.top)
                overlap > min(b.height, band.bottom - band.top) * 0.5f
            }
            if (overlapping >= 0) {
                val band = result[overlapping]
                val items = (band.items + entry).sortedBy { it.bounds!!.left }
                result[overlapping] = Band(
                    top = min(band.top, b.top),
                    bottom = max(band.bottom, b.bottom),
                    items = items
                )
            } else {
                result.add(Band(b.top, b.bottom, listOf(entry)))
                result.sortBy { it.top }
            }
        }
        return result
    }

    private fun bandIndexFor(id: String, bands: List<Band>): Int {
        val entry = entries[id] ?: return -1
        return bands.indexOfFirst { band -> band.items.any { it.id == entry.id } }
    }

    /**
     * 方向移动。返回 true 表示焦点变化或已在当前横向行内处理（LEFT 在横向行边界停住）；
     * 返回 false 表示当前项没有可去的焦点（例如 LEFT 在单列区域，可交还给左侧导航列）。
     */
    fun move(direction: NavDirection): Boolean {
        val allBands = bands()
        if (allBands.isEmpty()) return false
        val current = focusedId?.let { entries[it] }?.takeIf { it.enabled && measured(it) }
        if (current == null) {
            when (direction) {
                NavDirection.DOWN, NavDirection.RIGHT -> {
                    val first = allBands.first().items.first()
                    select(first)
                }
                NavDirection.UP, NavDirection.LEFT -> {
                    val last = allBands.last().items.last()
                    select(last)
                }
            }
            return true
        }
        val rowChildren = childrenOf(current)
        if (rowChildren.isNotEmpty() && direction in listOf(NavDirection.LEFT, NavDirection.RIGHT)) {
            val active = activeChildId(current)
            val idx = rowChildren.indexOfFirst { it.id == active }.coerceAtLeast(0)
            val nextIdx = if (direction == NavDirection.RIGHT) {
                (idx + 1).coerceAtMost(rowChildren.lastIndex)
            } else {
                (idx - 1).coerceAtLeast(0)
            }
            val next = rowChildren[nextIdx]
            selectedChildId = next.id
            lastFocusedInBand[bandIndexFor(current.id, allBands)] = current.id
            return true
        }
        val bandIdx = bandIndexFor(current.id, allBands)
        return when (direction) {
            NavDirection.LEFT, NavDirection.RIGHT -> {
                val band = allBands[bandIdx]
                if (band.items.size <= 1) return false
                val curCenter = current.bounds!!.center.x
                val candidates = band.items.filter { it.id != current.id }
                val target = if (direction == NavDirection.RIGHT) {
                    candidates
                        .filter { it.bounds!!.center.x > curCenter + 2f }
                        .minByOrNull { it.bounds!!.center.x }
                } else {
                    candidates
                        .filter { it.bounds!!.center.x < curCenter - 2f }
                        .maxByOrNull { it.bounds!!.center.x }
                }
                if (target != null) {
                    select(target)
                    lastFocusedInBand[bandIdx] = target.id
                }
                // 在横向行内到达边界：停住，不交还左侧导航列。
                true
            }
            NavDirection.UP, NavDirection.DOWN -> {
                val nextBandIdx = if (direction == NavDirection.DOWN) {
                    (bandIdx + 1).coerceAtMost(allBands.lastIndex)
                } else {
                    (bandIdx - 1).coerceAtLeast(0)
                }
                if (nextBandIdx == bandIdx) return true
                val nextBand = allBands[nextBandIdx]
                val remembered = lastFocusedInBand[nextBandIdx]
                    ?.let { rememberedId -> nextBand.items.firstOrNull { it.id == rememberedId } }
                val target = remembered ?: nearestInBand(nextBand, current.bounds!!.center.x)
                select(target)
                lastFocusedInBand[nextBandIdx] = target.id
                true
            }
        }
    }

    private fun select(entry: Entry) {
        focusedId = entry.id
        selectedChildId = null
    }

    private fun nearestInBand(band: Band, centerX: Float): Entry =
        band.items.minByOrNull { abs(it.bounds!!.center.x - centerX) } ?: band.items.first()

    private fun activeChildId(row: Entry): String? {
        val children = childrenOf(row)
        if (children.isEmpty()) return null
        return selectedChildId?.takeIf { id -> children.any { it.id == id } } ?: children.first().id
    }

    fun activeChild(id: String): String? {
        val entry = entries[id] ?: return null
        return activeChildId(entry)
    }

    fun isFocused(id: String): Boolean {
        val entry = entries[id] ?: return false
        val parentId = entry.parentId
        if (parentId != null) {
            val parent = entries[parentId] ?: return false
            return focusedId == parentId && activeChildId(parent) == id
        }
        return focusedId == id
    }

    fun confirmFocused(): Boolean {
        val entry = focusedId?.let { entries[it] }?.takeIf { it.enabled } ?: return false
        val rowChildren = childrenOf(entry)
        if (rowChildren.isNotEmpty()) {
            val active = activeChildId(entry)
            val child = rowChildren.firstOrNull { it.id == active }
            if (child != null && child.enabled) {
                child.onConfirm.invoke()
                return true
            }
        }
        entry.onConfirm.invoke()
        return true
    }

    /** 兼容旧测试/调用方：按视觉行上下移动（同一行内左右仍由 [move] 负责）。 */
    fun moveVertical(delta: Int) {
        if (delta >= 0) move(NavDirection.DOWN) else move(NavDirection.UP)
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
    return this.onGloballyPositioned { controller.updateBounds(id, it.unclippedRootBounds()) }
}

private fun androidx.compose.ui.layout.LayoutCoordinates.unclippedRootBounds(): Rect {
    val pos: Offset = positionInRoot()
    return Rect(pos.x, pos.y, pos.x + size.width, pos.y + size.height)
}

/**
 * 可点击 + 注册焦点项：点击同时把焦点移到该项，实现触摸与手柄焦点统一。
 * [parentId] 非空时作为整行停靠点的子操作（行内左右切换）；[rowChildren] 声明整行停靠点的子操作顺序。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Modifier.myDevicesNavItem(
    id: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    shape: Shape = RoundedCornerShape(10.dp),
    parentId: String? = null,
    rowChildren: List<String> = emptyList()
): Modifier {
    val controller = LocalMyDevicesNavController.current ?: return this.clickable(enabled = enabled, onClick = onClick)
    val currentOnClick by rememberUpdatedState(onClick)
    val currentEnabled by rememberUpdatedState(enabled)
    DisposableEffect(controller, id) {
        controller.register(id)
        onDispose { controller.unregister(id) }
    }
    androidx.compose.runtime.SideEffect {
        controller.updateParent(id, parentId)
        controller.updateChildren(id, rowChildren)
        controller.update(id, currentEnabled) {
            controller.focus(id)
            currentOnClick()
        }
    }
    val focused = controller.isFocused(id)
    val requester = remember(id) { BringIntoViewRequester() }
    LaunchedEffect(focused, id) {
        if (focused) requester.bringIntoView()
    }
    return this
        .onGloballyPositioned { controller.updateBounds(id, it.unclippedRootBounds()) }
        .bringIntoViewRequester(requester)
        .clip(shape)
        .background(if (focused) RpFocusBg else androidx.compose.ui.graphics.Color.Transparent)
        .clickable(enabled = currentEnabled) {
            controller.focus(id)
            currentOnClick()
        }
}
