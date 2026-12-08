// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.service

import android.os.SystemClock
import com.gamepad.controller.BuildConfig

/**
 * 临时埋点：测量「手柄事件 → 摇杆绘制」延迟，定位端到端各段耗时。
 *
 * 时间基准统一用 uptimeMillis：MotionEvent.eventTime 就是 uptime 基准，
 * 用 currentTimeMillis 会和它差一个开机时长。
 *
 * 只在 debug 包生效，release 包整段被裁掉。
 */
object StickLatencyProbe {

    private val enabled: Boolean = BuildConfig.DEBUG

    @Volatile var eventTime: Long = 0L
        private set

    @Volatile var dispatchTime: Long = 0L
        private set

    @Volatile var stateTime: Long = 0L
        private set

    private val lastDrawn = HashMap<String, Pair<Float, Float>>()
    private var seq = 0

    fun onMotionEvent(eventUptime: Long) {
        if (!enabled) return
        eventTime = eventUptime
        dispatchTime = SystemClock.uptimeMillis()
    }

    fun onStateApplied() {
        if (!enabled) return
        stateTime = SystemClock.uptimeMillis()
    }

    /**
     * 仅在某个摇杆的绘制值发生变化时返回一行日志。
     *
     * queue 段包含 InputReader/InputDispatcher 的排队与 EV_SYN 批量投递，
     * compose 段包含重组 + 提交 + 录制显示列表。
     */
    @Synchronized
    fun onDraw(label: String, x: Float, y: Float): String? {
        if (!enabled) return null

        val prev = lastDrawn.put(label, x to y)
        if (prev != null && prev.first == x && prev.second == y) return null

        val event = eventTime
        if (event == 0L) return null

        val now = SystemClock.uptimeMillis()
        seq++
        return "seq=$seq label=$label total=${now - event} " +
                "queue=${dispatchTime - event} vm=${stateTime - dispatchTime} " +
                "compose=${now - stateTime} x=$x y=$y"
    }
}
