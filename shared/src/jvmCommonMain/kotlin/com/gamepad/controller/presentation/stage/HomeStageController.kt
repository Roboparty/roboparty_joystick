// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.stage

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

/** 触控指针位置（不依赖 Android MotionEvent，便于 JVM 单测）。 */
data class StagePointer(val id: Int, val x: Float, val y: Float)

/** 首页 3D 展示策略：失败时移除 GL 宿主并保留静态首帧；首帧就绪前静态层覆盖。 */
data class StagePresentation(
    val mountGlHost: Boolean,
    val showStaticFallback: Boolean
)

object StagePresentationPolicy {
    fun resolve(lifecycle: StageLifecycle): StagePresentation = when (lifecycle) {
        StageLifecycle.READY -> StagePresentation(mountGlHost = true, showStaticFallback = false)
        StageLifecycle.FAILED -> StagePresentation(mountGlHost = false, showStaticFallback = true)
        StageLifecycle.IDLE,
        StageLifecycle.STARTING,
        StageLifecycle.STOPPED -> StagePresentation(mountGlHost = true, showStaticFallback = true)
    }
}

/**
 * 首页查看器手势/相机状态机（移植原型 bindRPView / initRP1Viewer）：
 * - 单指旋转（yaw 循环、pitch 限幅）
 * - 双指缩放（0.65–2.3）
 * - 双击 300ms 缓动回正
 * - 详情模式（查看配对灯）期间屏蔽全部查看器手势，进入时居中、退出时恢复进入前姿态
 * 只通过 [RobotStage] 接口下发视图，不直接触碰 GL/Compose。
 */
class HomeStageController(
    private val stage: RobotStage,
    var density: Float = 1f,
    private val onViewChanged: (StageView) -> Unit = {}
) {
    var view: StageView = StageView()
        private set

    /** 首页“查看配对灯”模式的基础缩放；双击回正回到该基础视图。 */
    var baseZoom: Double = 1.0
        private set

    /** 详情模式期间查看器手势全部屏蔽（原型 bindRPView.blocked()）。 */
    var isDetailMode: Boolean = false
        private set

    private var savedPose: StageView? = null

    private var widthPx: Float = 1f
    private val pointers = LinkedHashMap<Int, StagePointer>()
    private var dragBaseView = StageView()
    private var dragBaseX = 0f
    private var dragBaseY = 0f
    private var moved = false

    private var pinchStartDist = 1.0
    private var pinchBaseZoom = 1.0

    private var lastTapTimeMs = 0L
    private var lastTapX = 0f
    private var lastTapY = 0f

    private var resetAnimating = false
    private var resetStartMs = 0L
    private var resetFrom = StageView()

    val isResetAnimating: Boolean get() = resetAnimating

    fun updateWidth(width: Float) {
        widthPx = max(1f, width)
    }

    /**
     * 详情模式切换（原型 showDetail + initRP1Viewer.sync）：
     * - 进入：保存当前姿态、取消进行中的手势/回正、立即居中到详情缩放；
     * - 退出：恢复进入前的姿态；
     * - 重复调用相同状态是幂等的。
     */
    fun setDetailMode(enabled: Boolean, nowMs: Long = 0L) {
        if (enabled == isDetailMode) return
        cancelReset()
        clearGestureState()
        if (enabled) {
            savedPose = view
            isDetailMode = true
            baseZoom = DETAIL_ZOOM
            view = StageView(yaw = 0.0, pitch = 0.0, zoom = DETAIL_ZOOM, pan = 0.0)
        } else {
            isDetailMode = false
            baseZoom = 1.0
            view = savedPose ?: StageView()
            savedPose = null
        }
        pushView(nowMs)
    }

    /**
     * 原型 centerView：退出详情模式并回正视图。
     * 返回 true 表示已启动 300ms 缓动回正动画。
     */
    fun centerView(nowMs: Long): Boolean {
        cancelReset()
        clearGestureState()
        isDetailMode = false
        savedPose = null
        baseZoom = 1.0
        startReset(nowMs)
        return true
    }

    @Suppress("UNUSED_PARAMETER")
    fun onDown(pointer: StagePointer, timeMs: Long) {
        if (isDetailMode) return
        cancelReset()
        pointers.clear()
        pointers[pointer.id] = pointer
        dragBaseView = view
        dragBaseX = pointer.x
        dragBaseY = pointer.y
        moved = false
    }

    @Suppress("UNUSED_PARAMETER")
    fun onPointerDown(pointer: StagePointer, timeMs: Long) {
        if (isDetailMode) return
        pointers[pointer.id] = pointer
        if (pointers.size == 2) {
            pinchStartDist = pointerDistance()
            pinchBaseZoom = view.zoom
            dragBaseView = view
            moved = true
            lastTapTimeMs = 0L
        }
    }

    fun onMove(positions: List<StagePointer>, timeMs: Long) {
        if (isDetailMode) return
        for (p in positions) {
            pointers[p.id] = p
        }
        if (pointers.size >= 2) {
            val dist = pointerDistance()
            val zoom = (pinchBaseZoom * (dist / pinchStartDist)).coerceIn(MIN_ZOOM, MAX_ZOOM)
            view = view.copy(zoom = zoom, pan = 0.0)
            pushView(timeMs)
        } else if (pointers.size == 1) {
            val p = pointers.values.first()
            val dx = p.x - dragBaseX
            val dy = p.y - dragBaseY
            if (!moved && hypot(dx, dy) < MOVE_SLOP_PX) return
            moved = true
            val baseWidth = max(1f, widthPx) * 1.5f
            val yaw = wrapAngle(dragBaseView.yaw + dx * TAU / (baseWidth * 1.7))
            val pitch = (dragBaseView.pitch + dy * 0.94 / baseWidth).coerceIn(MIN_PITCH, MAX_PITCH)
            view = view.copy(yaw = yaw, pitch = pitch, pan = 0.0)
            pushView(timeMs)
        }
    }

    @Suppress("UNUSED_PARAMETER")
    fun onPointerUp(pointerId: Int, timeMs: Long) {
        if (isDetailMode) return
        pointers.remove(pointerId)
        if (pointers.size == 1) {
            val remaining = pointers.values.first()
            dragBaseX = remaining.x
            dragBaseY = remaining.y
            dragBaseView = view
            pinchBaseZoom = view.zoom
            moved = true
        }
    }

    /** 返回 true 表示触发了双击回正动画；详情模式下屏蔽。 */
    fun onUp(pointer: StagePointer, timeMs: Long): Boolean {
        if (isDetailMode) return false
        pointers.remove(pointer.id)
        if (pointers.isNotEmpty()) return false
        if (moved) return false
        val doubleTap = lastTapTimeMs > 0 &&
            timeMs - lastTapTimeMs in 0..DOUBLE_TAP_WINDOW_MS &&
            hypot(pointer.x - lastTapX, pointer.y - lastTapY) < DOUBLE_TAP_SLOP_DP * density
        if (doubleTap) {
            lastTapTimeMs = 0L
            startReset(timeMs)
            return true
        }
        lastTapTimeMs = timeMs
        lastTapX = pointer.x
        lastTapY = pointer.y
        return false
    }

    fun onCancel() {
        pointers.clear()
        lastTapTimeMs = 0L
    }

    fun startReset(nowMs: Long) {
        cancelReset()
        resetAnimating = true
        resetStartMs = nowMs
        resetFrom = view
    }

    fun cancelReset() {
        resetAnimating = false
    }

    /** 驱动回正动画；返回 true 表示还需下一帧。 */
    fun advanceReset(frameTimeMs: Long): Boolean {
        if (!resetAnimating) return false
        val t = ((frameTimeMs - resetStartMs) / RESET_DURATION_MS.toDouble()).coerceIn(0.0, 1.0)
        val rem = (1.0 - t).pow(3)
        view = StageView(
            yaw = resetFrom.yaw * rem,
            pitch = resetFrom.pitch * rem,
            zoom = baseZoom + (resetFrom.zoom - baseZoom) * rem,
            pan = 0.0
        )
        if (t >= 1.0) {
            view = StageView(
                yaw = 0.0,
                pitch = 0.0,
                zoom = baseZoom,
                pan = 0.0
            )
            resetAnimating = false
            pushView(frameTimeMs)
            return false
        }
        pushView(frameTimeMs)
        return true
    }

    /**
     * 首页 3D 预览右摇杆旋转：X 轴 yaw、Y 轴 pitch，死区 0.15，速率按推杆幅度线性缩放；
     * 详情模式下屏蔽，不改焦点/缩放；返回 true 表示本帧有位移。
     */
    fun onRightStick(rx: Float, ry: Float, deltaMs: Float, nowMs: Long): Boolean {
        if (isDetailMode) return false
        val x = deadzone(rx)
        val y = deadzone(ry)
        if (x == 0f && y == 0f) return false
        cancelReset()
        val dt = deltaMs.coerceAtLeast(0f) / 1000f
        if (dt <= 0f) return false
        val yaw = wrapAngle(view.yaw + x * STICK_YAW_SPEED * dt)
        val pitch = (view.pitch + y * STICK_PITCH_SPEED * dt).coerceIn(MIN_PITCH, MAX_PITCH)
        view = view.copy(yaw = yaw, pitch = pitch, pan = 0.0)
        pointers.clear()
        pushView(nowMs)
        return true
    }

    private fun deadzone(value: Float): Float {
        val abs = kotlin.math.abs(value)
        if (abs <= STICK_DEADZONE) return 0f
        val sign = if (value > 0f) 1f else -1f
        return sign * ((abs - STICK_DEADZONE) / (1f - STICK_DEADZONE)).coerceIn(0f, 1f)
    }

    /**
     * 语义视角微调（桌面鼠标/无坐标测试与交互动作复用）：yaw/pitch 增量与手势公式一致，
     * 受详情模式屏蔽与 pitch 限幅约束。
     */
    fun nudge(deltaYaw: Double, deltaPitch: Double, nowMs: Long = 0L): Boolean {
        if (isDetailMode) return false
        cancelReset()
        view = view.copy(
            yaw = wrapAngle(view.yaw + deltaYaw),
            pitch = (view.pitch + deltaPitch).coerceIn(MIN_PITCH, MAX_PITCH),
            pan = 0.0
        )
        clearGestureState()
        pushView(nowMs)
        return true
    }

    /**
     * 滚轮/按钮缩放：按倍率缩放并夹在 0.65–2.3，详情模式屏蔽。
     */
    fun zoomBy(factor: Double, nowMs: Long = 0L): Boolean {
        if (isDetailMode || factor <= 0.0) return false
        cancelReset()
        val zoom = (view.zoom * factor).coerceIn(MIN_ZOOM, MAX_ZOOM)
        if (zoom == view.zoom) return false
        view = view.copy(zoom = zoom, pan = 0.0)
        clearGestureState()
        pushView(nowMs)
        return true
    }

    fun syncView(timeMs: Long = 0L) {
        pushView(timeMs)
    }

    private fun clearGestureState() {
        pointers.clear()
        moved = false
        lastTapTimeMs = 0L
        lastTapX = 0f
        lastTapY = 0f
    }

    private fun pushView(timeMs: Long) {
        stage.setView(view, timeMs * 1_000_000L)
        onViewChanged(view)
    }

    private fun pointerDistance(): Double {
        if (pointers.size < 2) return 1.0
        val it = pointers.values.iterator()
        val a = it.next()
        val b = it.next()
        return max(8.0, hypot((a.x - b.x).toDouble(), (a.y - b.y).toDouble()))
    }

    private fun wrapAngle(angle: Double): Double = atan2(sin(angle), cos(angle))

    companion object {
        const val TAU = PI * 2.0
        const val MIN_ZOOM = 0.65
        const val MAX_ZOOM = 2.3
        const val DETAIL_ZOOM = 1.35
        const val MIN_PITCH = -0.22
        const val MAX_PITCH = 0.29
        const val DOUBLE_TAP_WINDOW_MS = 340L
        const val DOUBLE_TAP_SLOP_DP = 22f
        const val RESET_DURATION_MS = 300L
        const val MOVE_SLOP_PX = 3f
        const val STICK_DEADZONE = 0.15f
        const val STICK_YAW_SPEED = 2.4f
        const val STICK_PITCH_SPEED = 1.2f
    }
}
