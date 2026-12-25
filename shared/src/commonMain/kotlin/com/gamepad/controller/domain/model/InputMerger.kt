// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

import com.gamepad.controller.data.model.enums.GamepadButton
import com.gamepad.controller.data.model.packet.AxesState

/** 合并时按组取值的字段分组；两个扳机各算一组，一侧被注入不会顶掉另一侧。 */
enum class FieldGroup { LEFT_STICK, RIGHT_STICK, TRIGGER_LT, TRIGGER_RT }

/**
 * 每个输入源一份快照；每个字段组记住写过它的源（最近在前），合并时取最近写过它的那个源，
 * 源被移除才回落到下一个。只在主线程用，[current] 的结果再发布给控制线程。
 */
class InputMerger {

    private val sources = mutableMapOf<InputSourceId, ControlSnapshot>()
    private val writers = mutableMapOf<FieldGroup, MutableList<InputSourceId>>()

    /** 设备轴事件一次带全部轴；只有真的变了才接管对应组，免得扳机动一下把虚拟摇杆顶掉。 */
    fun writeAxes(id: InputSourceId, axes: AxesState) {
        val previous = source(id).axes
        sources[id] = source(id).copy(axes = axes)
        if (axes.lx != previous.lx || axes.ly != previous.ly) writers.claim(FieldGroup.LEFT_STICK, id)
        if (axes.rx != previous.rx || axes.ry != previous.ry) writers.claim(FieldGroup.RIGHT_STICK, id)
        if (axes.lt != previous.lt) writers.claim(FieldGroup.TRIGGER_LT, id)
        if (axes.rt != previous.rt) writers.claim(FieldGroup.TRIGGER_RT, id)
    }

    fun writeStick(id: InputSourceId, group: FieldGroup, x: Float, y: Float) {
        val axes = source(id).axes
        val next = if (group == FieldGroup.LEFT_STICK) axes.copy(lx = x, ly = y) else axes.copy(rx = x, ry = y)
        sources[id] = source(id).copy(axes = next)
        writers.claim(group, id)
    }

    /** 丢弃所有输入来源：路由被接管时立刻回到中性。 */
    fun reset() {
        sources.clear()
        writers.clear()
    }

    /** 只 claim 真正写过的那一侧，另一侧的其它源继续有效。 */
    fun writeTrigger(id: InputSourceId, lt: Float?, rt: Float?) {
        val axes = source(id).axes
        sources[id] = source(id).copy(
            axes = axes.copy(lt = lt ?: axes.lt, rt = rt ?: axes.rt)
        )
        if (lt != null) writers.claim(FieldGroup.TRIGGER_LT, id)
        if (rt != null) writers.claim(FieldGroup.TRIGGER_RT, id)
    }

    fun press(id: InputSourceId, button: GamepadButton) = writeButtons(id, source(id).buttons + button)

    fun release(id: InputSourceId, button: GamepadButton) = writeButtons(id, source(id).buttons - button)

    /** 源被移除：只丢它自己的贡献，同一字段组回落到下一个写过它的源。 */
    fun drop(id: InputSourceId) {
        sources.remove(id)
        writers.values.forEach { it.remove(id) }
    }

    /** 合并结果：扳机折算在各源自己的快照里做；按键取所有源的并集。 */
    fun current(): ControlSnapshot = ControlSnapshot(
        axes = AxesState(
            lx = pick(FieldGroup.LEFT_STICK)?.lx ?: 0f,
            ly = pick(FieldGroup.LEFT_STICK)?.ly ?: 0f,
            rx = pick(FieldGroup.RIGHT_STICK)?.rx ?: 0f,
            ry = pick(FieldGroup.RIGHT_STICK)?.ry ?: 0f,
            lt = pickTrigger(FieldGroup.TRIGGER_LT, ltSide = true),
            rt = pickTrigger(FieldGroup.TRIGGER_RT, ltSide = false)
        ),
        buttons = sources.values.flatMapTo(mutableSetOf()) { it.buttons }
    )

    /** 扳机按键也算对扳机组的一次写入，否则纯按键模式的设备拿不到这一组。 */
    private fun writeButtons(id: InputSourceId, buttons: Set<GamepadButton>) {
        val previous = source(id).buttons
        sources[id] = source(id).copy(buttons = buttons)
        if (buttons.any { it.isTrigger } != previous.any { it.isTrigger }) {
            writers.claim(FieldGroup.TRIGGER_LT, id)
            writers.claim(FieldGroup.TRIGGER_RT, id)
        }
    }

    private fun source(id: InputSourceId): ControlSnapshot = sources[id] ?: ControlSnapshot()

    private fun pick(group: FieldGroup): AxesState? =
        writers[group]?.firstOrNull()?.let { sources[it] }?.axes

    private fun pickTrigger(group: FieldGroup, ltSide: Boolean): Float {
        val axes = writers[group]?.firstOrNull()?.let { sources[it] }?.effectiveAxes() ?: return 0f
        return if (ltSide) axes.lt else axes.rt
    }

    private fun MutableMap<FieldGroup, MutableList<InputSourceId>>.claim(
        group: FieldGroup,
        id: InputSourceId
    ) {
        getOrPut(group) { mutableListOf() }.apply {
            remove(id)
            add(0, id)
        }
    }
}
