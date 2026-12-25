// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.roboparty.desktop

import com.gamepad.controller.platform.AppLogger
import java.awt.Dimension
import java.awt.GraphicsConfiguration
import java.awt.Insets
import java.awt.Toolkit
import java.awt.Window
import java.awt.GraphicsEnvironment
import java.awt.Rectangle
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import java.beans.PropertyChangeListener
import javax.swing.Timer
import kotlin.math.roundToInt

/** 逻辑坐标/尺寸矩形（AWT 用户空间，与 Compose dp 在桌面窗口 1:1 对应）。 */
data class DesktopRect(val x: Int, val y: Int, val width: Int, val height: Int) {
    val right: Int get() = x + width
    val bottom: Int get() = y + height
}

data class DesktopInsets(val left: Int = 0, val top: Int = 0, val right: Int = 0, val bottom: Int = 0)

/**
 * 桌面窗口视口与位置纯计算（可单测，不依赖 AWT 窗口实例）。
 *
 * 设备视口按 dp 固定：窗口内容区 = device dp 尺寸，不附加桌面专用工具条/切页栏。
 * AWT 窗口尺寸包含窗口装饰（Linux 上 insets.top 为标题栏），因此设置窗口外框时
 * 要加回 insets，让 contentPane 正好等于设备 dp 视口。
 */
object DesktopGeometry {
    const val DEFAULT_MARGIN = 20

    fun workArea(bounds: DesktopRect, insets: DesktopInsets): DesktopRect {
        val width = (bounds.width - insets.left - insets.right).coerceAtLeast(1)
        val height = (bounds.height - insets.top - insets.bottom).coerceAtLeast(1)
        return DesktopRect(
            x = bounds.x + insets.left,
            y = bounds.y + insets.top,
            width = width,
            height = height
        )
    }

    /** 把内容区 dp 尺寸换算为 AWT 窗口外框尺寸（加回窗口装饰 insets）。 */
    fun frameSize(contentWidthDp: Float, contentHeightDp: Float, insets: DesktopInsets): Pair<Int, Int> {
        val contentW = contentWidthDp.coerceAtLeast(1f).roundToInt()
        val contentH = contentHeightDp.coerceAtLeast(1f).roundToInt()
        return (contentW + insets.left + insets.right) to (contentH + insets.top + insets.bottom)
    }

    /** 逻辑像素尺寸：同一设备 dp 视口在不同系统缩放下对应的物理像素尺寸。 */
    fun physicalViewportSize(widthDp: Float, heightDp: Float, scale: Float): Pair<Int, Int> {
        val s = scale.takeIf { it > 0f } ?: 1f
        return (widthDp * s).roundToInt() to (heightDp * s).roundToInt()
    }

    /** 给定显示器工作区，把窗口内容尺寸按 margin 居中并夹在工作区内，避让任务栏/屏幕边界。 */
    fun placeInArea(
        area: DesktopRect,
        widthDp: Float,
        heightDp: Float,
        margin: Int = DEFAULT_MARGIN
    ): Pair<Int, Int> {
        val w = widthDp.coerceAtLeast(1f).roundToInt()
        val h = heightDp.coerceAtLeast(1f).roundToInt()
        val availableW = (area.width - w).coerceAtLeast(0)
        val availableH = (area.height - h).coerceAtLeast(0)
        val marginX = margin.coerceAtMost(availableW / 2)
        val marginY = margin.coerceAtMost(availableH / 2)
        val centeredX = area.x + ((area.width - w) / 2f).roundToInt()
        val centeredY = area.y + ((area.height - h) / 2f).roundToInt()
        val minX = area.x + marginX
        val maxX = area.x + availableW - marginX
        val minY = area.y + marginY
        val maxY = area.y + availableH - marginY
        val x = if (availableW == 0) area.x else centeredX.coerceIn(minX, maxX)
        val y = if (availableH == 0) area.y else centeredY.coerceIn(minY, maxY)
        return x to y
    }

    /** 拖动/跨屏/DPI 变化后，把窗口外框约束在当前显示器工作区内。 */
    fun clampFramePosition(
        x: Int,
        y: Int,
        frameWidth: Int,
        frameHeight: Int,
        workArea: DesktopRect,
        margin: Int = DEFAULT_MARGIN
    ): Pair<Int, Int> {
        val maxX = workArea.x + (workArea.width - frameWidth).coerceAtLeast(0)
        val maxY = workArea.y + (workArea.height - frameHeight).coerceAtLeast(0)
        val limitX = (margin.coerceAtMost((maxX - workArea.x).coerceAtLeast(0) / 2))
        val limitY = (margin.coerceAtMost((maxY - workArea.y).coerceAtLeast(0) / 2))
        val clampedX = x.coerceIn(workArea.x + limitX, (maxX - limitX).coerceAtLeast(workArea.x + limitX))
        val clampedY = y.coerceIn(workArea.y + limitY, (maxY - limitY).coerceAtLeast(workArea.y + limitY))
        return clampedX to clampedY
    }

    /**
     * 多显示器初始位置：
     * - 多屏：左屏放掌机、右屏放平板，各自按工作区居中并夹紧；
     * - 单屏能并排就并排，否则级联错开；
     * - 所有位置都在各自工作区内，不出现被负坐标/任务栏截断的窗口。
     */
    fun computePositions(
        screens: List<DesktopRect>,
        handheldWidthDp: Float,
        handheldHeightDp: Float,
        tabletWidthDp: Float,
        tabletHeightDp: Float,
        margin: Int = DEFAULT_MARGIN
    ): Map<String, Pair<Int, Int>> {
        if (screens.isEmpty()) {
            return mapOf("handheld" to (margin to margin), "tablet" to (900 to margin))
        }
        if (screens.size >= 2) {
            val ordered = screens.sortedWith(compareBy({ it.x }, { it.y }))
            return mapOf(
                "handheld" to placeInArea(ordered.first(), handheldWidthDp, handheldHeightDp, margin),
                "tablet" to placeInArea(ordered.last(), tabletWidthDp, tabletHeightDp, margin)
            )
        }
        val screen = screens.first()
        val handheldW = handheldWidthDp.coerceAtLeast(1f).roundToInt()
        val tabletW = tabletWidthDp.coerceAtLeast(1f).roundToInt()
        val totalWidth = handheldW + tabletW + margin * 3
        if (screen.width >= totalWidth) {
            val maxX = screen.x + screen.width
            val handheldX = (screen.x + margin).coerceAtMost(maxX - handheldW).coerceAtLeast(screen.x)
            val tabletX = (handheldX + handheldW + margin)
                .coerceAtMost(maxX - tabletW)
                .coerceAtLeast(screen.x + handheldW + margin)
            val handheldY = placeInArea(
                DesktopRect(screen.x, screen.y, handheldW.coerceAtMost(screen.width), screen.height),
                handheldWidthDp,
                handheldHeightDp,
                margin
            ).second
            val tabletY = placeInArea(
                DesktopRect(screen.x, screen.y, tabletW.coerceAtMost(screen.width), screen.height),
                tabletWidthDp,
                tabletHeightDp,
                margin
            ).second
            return mapOf(
                "handheld" to (handheldX to handheldY),
                "tablet" to (tabletX to tabletY)
            )
        }
        val cascade = minOf(120, (screen.width - tabletW).coerceAtLeast(0).coerceAtLeast(margin))
        val handheld = placeInArea(
            DesktopRect(screen.x, screen.y, minOf(handheldW, screen.width), screen.height),
            handheldWidthDp,
            handheldHeightDp,
            margin
        ).let { (x, y) -> x.coerceIn(screen.x, screen.right - 1) to y }
        val tablet = placeInArea(
            DesktopRect(screen.x + cascade, screen.y, screen.width - cascade, screen.height),
            tabletWidthDp,
            tabletHeightDp,
            0
        ).let { (x, y) ->
            val nx = x.coerceAtMost((screen.right - tabletW).coerceAtLeast(screen.x))
            val ny = y.coerceAtMost((screen.bottom - tabletHeightDp.roundToInt()).coerceAtLeast(screen.y))
            nx to ny
        }
        return mapOf("handheld" to handheld, "tablet" to tablet)
    }

    fun screenInsets(toolkit: Toolkit, config: GraphicsConfiguration): DesktopInsets =
        runCatching { toolkit.getScreenInsets(config) }.getOrNull()?.toDesktopInsets()
            ?: DesktopInsets()

    fun workAreaOf(config: GraphicsConfiguration, toolkit: Toolkit = Toolkit.getDefaultToolkit()): DesktopRect {
        val bounds = config.bounds
        return workArea(
            DesktopRect(bounds.x, bounds.y, bounds.width.coerceAtLeast(1), bounds.height.coerceAtLeast(1)),
            screenInsets(toolkit, config)
        )
    }
}

fun Insets.toDesktopInsets(): DesktopInsets =
    DesktopInsets(left = left, top = top, right = right, bottom = bottom)

/** 当前 AWT 显示器信息（bounds/workArea 均为 AWT 用户空间逻辑坐标）。 */
data class DesktopDisplayInfo(
    val bounds: DesktopRect,
    val workArea: DesktopRect,
    val scale: Float
)

fun detectDesktopDisplays(): List<DesktopDisplayInfo> = runCatching {
    val ge = GraphicsEnvironment.getLocalGraphicsEnvironment()
    val toolkit = Toolkit.getDefaultToolkit()
    ge.screenDevices.map { device ->
        val config = device.defaultConfiguration
        val bounds = config.bounds
        val scale = config.defaultTransform.scaleX.toFloat().takeIf { it > 0f } ?: 1f
        DesktopDisplayInfo(
            bounds = DesktopRect(
                bounds.x,
                bounds.y,
                bounds.width.coerceAtLeast(1),
                bounds.height.coerceAtLeast(1)
            ),
            workArea = DesktopGeometry.workAreaOf(config, toolkit),
            scale = scale
        )
    }
}.getOrDefault(emptyList())

private fun DesktopRect.intersectionArea(other: DesktopRect): Int {
    val left = maxOf(x, other.x)
    val top = maxOf(y, other.y)
    val right = minOf(right, other.right)
    val bottom = minOf(bottom, other.bottom)
    if (right <= left || bottom <= top) return 0
    return (right - left) * (bottom - top)
}

private fun pickDisplay(displays: List<DesktopDisplayInfo>, bounds: Rectangle): DesktopDisplayInfo? {
    if (displays.isEmpty()) return null
    val frame = DesktopRect(bounds.x, bounds.y, bounds.width, bounds.height)
    return displays.maxByOrNull { it.bounds.intersectionArea(frame) }
}

private fun DesktopRect.contains(inner: Rectangle): Boolean =
    inner.x >= x && inner.y >= y && inner.x + inner.width <= right && inner.y + inner.height <= bottom

/** AWT 窗口与设备视口绑定：固定内容尺寸、跨屏/DPI 变化时重算并约束位置。 */
class DesktopViewportBinder(
    private val window: Window,
    private val profile: WindowProfile,
    private val initialPosition: Pair<Int, Int>,
    private val logger: AppLogger,
    private val onScaleChanged: (Float) -> Unit
) {
    private var applying = false
    private var shown = false
    private var lastScale: Float = 1f
    private var lastDisplay: DesktopDisplayInfo? = null
    private var settleTimer: Timer? = null

    private val componentListener = object : ComponentAdapter() {
        override fun componentShown(e: ComponentEvent) {
            shown = true
            applyViewport(forceClamp = false)
            if (window.x != initialPosition.first || window.y != initialPosition.second) {
                applying = true
                try {
                    window.setLocation(initialPosition.first, initialPosition.second)
                } finally {
                    applying = false
                }
            }
            lastDisplay = pickDisplay(detectDesktopDisplays(), window.bounds)
            scheduleSettle()
        }

        override fun componentResized(e: ComponentEvent) {
            if (shown && !applying) applyViewport(forceClamp = false)
        }

        override fun componentMoved(e: ComponentEvent) {
            if (!shown || applying) return
            val display = pickDisplay(detectDesktopDisplays(), window.bounds) ?: return
            if (display != lastDisplay) {
                lastDisplay = display
                scheduleSettle()
            }
        }
    }

    private val propertyListener = PropertyChangeListener { event ->
        if (event.propertyName == "graphicsConfiguration" && shown && !applying) {
            applyViewport(forceClamp = false)
            scheduleSettle()
        }
    }

    fun attach() {
        window.addComponentListener(componentListener)
        window.addPropertyChangeListener("graphicsConfiguration", propertyListener)
    }

    fun detach() {
        settleTimer?.stop()
        settleTimer = null
        window.removeComponentListener(componentListener)
        window.removePropertyChangeListener("graphicsConfiguration", propertyListener)
    }

    private fun scheduleSettle() {
        settleTimer?.stop()
        settleTimer = Timer(280) {
            settleTimer = null
            applyViewport(forceClamp = true)
        }.also { it.isRepeats = false; it.start() }
    }

    private fun applyViewport(forceClamp: Boolean) {
        if (applying || !shown || !window.isDisplayable) return
        val displays = detectDesktopDisplays()
        val display = pickDisplay(displays, window.bounds) ?: return
        val scale = display.scale
        if (scale != lastScale || lastDisplay == null) {
            val changed = scale != lastScale
            lastScale = scale
            lastDisplay = display
            if (changed) onScaleChanged(scale)
        } else if (display != lastDisplay) {
            lastDisplay = display
        }
        val insets = runCatching { window.insets }.getOrNull()?.toDesktopInsets()
            ?: DesktopInsets()
        val (targetW, targetH) = DesktopGeometry.frameSize(profile.widthDp, profile.heightDp, insets)
        applying = true
        try {
            if (window.width != targetW || window.height != targetH) {
                window.size = Dimension(targetW, targetH)
                logger.info(
                    "DesktopViewport",
                    "profile=${profile.id} viewport=${profile.widthDp}x${profile.heightDp} " +
                        "frame=${targetW}x$targetH insets=$insets scale=$scale"
                )
            }
            if (forceClamp && !display.workArea.contains(window.bounds)) {
                val (x, y) = DesktopGeometry.clampFramePosition(
                    window.x,
                    window.y,
                    window.width,
                    window.height,
                    display.workArea,
                    margin = 0
                )
                if (x != window.x || y != window.y) {
                    window.setLocation(x, y)
                    logger.info("DesktopViewport", "profile=${profile.id} clamp=$x,$y area=${display.workArea}")
                }
            }
        } finally {
            applying = false
        }
    }
}
