// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.loadtest

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import java.util.Locale

/**
 * 隐藏负载测试 HUD（原生 Canvas View，独立于 Compose 重组）：
 * 2–4Hz 快照更新只重绘这块 HUD，不触发整页重组，避免测量 2D UI 帧率时自身造成卡顿。
 */
class LoadTestHudView(context: Context) : View(context) {
    private var snapshot: LoadTestSnapshot? = null
    private val density = resources.displayMetrics.density
    @Suppress("DEPRECATION")
    private val scaledDensity = resources.displayMetrics.scaledDensity
    private val compact = resources.configuration.screenWidthDp < 1000
    private val panelRect = RectF()

    private val panelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E60A0F18")
        style = Paint.Style.FILL
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#6693C5FD")
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
    }
    private val titlePaint = makePaint(Color.parseColor("#EDF3FF"), if (compact) 14f else 16f, true)
    private val bodyPaint = makePaint(Color.parseColor("#EDF3FF"), if (compact) 11f else 13f, false)
    private val accentPaint = makePaint(Color.parseColor("#56D9A2"), if (compact) 11f else 13f, false)
    private val dimPaint = makePaint(Color.parseColor("#9FB0C8"), if (compact) 11f else 13f, false)
    private val warnPaint = makePaint(Color.parseColor("#FFD166"), if (compact) 11f else 13f, false)
    private val tinyPaint = makePaint(Color.parseColor("#9FB0C8"), if (compact) 10.5f else 12.5f, false)

    private fun makePaint(color: Int, sizeSp: Float, bold: Boolean): Paint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            textSize = sizeSp * scaledDensity
            typeface = Typeface.create(
                Typeface.MONOSPACE,
                if (bold) Typeface.BOLD else Typeface.NORMAL
            )
        }

    fun setSnapshot(value: LoadTestSnapshot) {
        if (snapshot == value) return
        snapshot = value
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val snap = snapshot ?: return
        val leftWidth = (if (compact) 350f else 440f) * density
        val rightWidth = (if (compact) 250f else 330f) * density
        val margin = 16f * density
        val top = 14f * density

        val leftLines = buildList {
            val threeD = if (snap.paused) {
                "3D 暂停（0fps）"
            } else {
                "3D ${formatFpsInterval(snap.threeDFps, snap.threeDFrameMs)}" +
                    if (snap.threeDDisplayMs > 0) String.format(Locale.US, " · 显示 %.1fms", snap.threeDDisplayMs) else ""
            }
            add(HudRow(threeD, bodyPaint))
            add(
                HudRow(
                    "2D ${formatFpsInterval(snap.twoDFps, snap.twoDFrameMs)}" +
                        if (snap.twoDP95Ms > 0) String.format(Locale.US, " · p95 %.1fms", snap.twoDP95Ms) else "",
                    bodyPaint
                )
            )
            formatCpuGpu(snap).forEach { add(HudRow(it, accentPaint)) }
            add(HudRow("${formatPss(snap)} · 关节 ${if (snap.jointHz > 0) "${snap.jointHz}Hz" else "关"}", dimPaint))
            formatBatteryLines(snap.battery).forEach { add(HudRow(it, warnPaint)) }
            add(HudRow(formatJointLine(snap), accentPaint))
            formatControlLines(snap).forEach { add(HudRow(it, dimPaint)) }
            add(HudRow(formatThreadsLine(snap), dimPaint))
        }
        val rightLines = buildList {
            snap.qualityText.split('\n').forEach { add(HudRow(it, dimPaint)) }
            add(HudRow(snap.capabilities?.summary ?: "能力探测回退", tinyPaint))
        }

        val leftRows = wrapRows(leftLines, leftWidth - 24f * density)
        val rightRows = wrapRows(rightLines, rightWidth - 24f * density)
        val statusText = "${snap.scene.uppercase(Locale.US)} · ${snap.targetFps}fps · ${snap.tierLabel} · ${snap.status}"
        val bodyLineHeight = (if (compact) 15.5f else 18.5f) * scaledDensity
        val titleHeight = (if (compact) 21f else 24f) * scaledDensity
        val pad = 12f * density
        val leftHeight = pad * 2 + titleHeight + 4f * density + leftRows.size * bodyLineHeight
        val rightHeight = pad * 2 + titleHeight + 4f * density + rightRows.size * bodyLineHeight

        drawPanel(canvas, margin, top, leftWidth, leftHeight, "隐藏渲染负载测试", statusText, accentPaint, leftRows, bodyLineHeight)
        drawPanel(
            canvas, width - margin - rightWidth, top, rightWidth, rightHeight,
            "配置 / 设备能力", null, accentPaint, rightRows, bodyLineHeight
        )
    }

    private data class HudRow(val text: String, val paint: Paint)

    private fun wrapRows(rows: List<HudRow>, maxWidth: Float): List<Pair<String, Paint>> {
        val out = ArrayList<Pair<String, Paint>>()
        for (row in rows) {
            for (paragraph in row.text.split('\n')) {
                if (paragraph.isEmpty()) {
                    out += "" to row.paint
                    continue
                }
                val tokens = paragraph.split(' ').filter { it.isNotEmpty() }
                var current = ""
                for (token in tokens) {
                    val candidate = if (current.isEmpty()) token else "$current $token"
                    if (row.paint.measureText(candidate) <= maxWidth) {
                        current = candidate
                    } else {
                        if (current.isNotEmpty()) {
                            out += current to row.paint
                            current = ""
                        }
                        if (row.paint.measureText(token) <= maxWidth) {
                            current = token
                        } else {
                            var rest = token
                            while (rest.isNotEmpty()) {
                                val count = row.paint.breakText(rest, true, maxWidth, null).coerceAtLeast(1)
                                val chunk = rest.substring(0, count)
                                rest = rest.substring(count)
                                if (rest.isEmpty()) current = chunk
                                else out += chunk to row.paint
                            }
                        }
                    }
                }
                if (current.isNotEmpty() || tokens.isEmpty()) out += current to row.paint
            }
        }
        return out
    }

    private fun drawPanel(
        canvas: Canvas,
        left: Float,
        top: Float,
        panelWidth: Float,
        panelHeight: Float,
        title: String,
        status: String?,
        statusPaint: Paint,
        rows: List<Pair<String, Paint>>,
        lineHeight: Float
    ) {
        val pad = 12f * density
        panelRect.set(left, top, left + panelWidth, top + panelHeight)
        val radius = 10f * density
        canvas.drawRoundRect(panelRect, radius, radius, panelPaint)
        canvas.drawRoundRect(panelRect, radius, radius, borderPaint)

        val x = left + pad
        var y = top + pad + titlePaint.textSize
        canvas.drawText(title, x, y, titlePaint)
        if (status != null) {
            val available = panelWidth - pad * 2 - titlePaint.measureText(title) - 8f * density
            if (available > 0 && statusPaint.measureText(status) <= available) {
                canvas.drawText(status, left + panelWidth - pad - statusPaint.measureText(status), y, statusPaint)
            } else {
                y += lineHeight
                drawWrappedSingle(canvas, status, x, y, panelWidth - pad * 2, statusPaint, lineHeight)
            }
        }
        y += 4f * density
        for ((text, paint) in rows) {
            y += lineHeight
            canvas.drawText(text, x, y, paint)
        }
    }

    private fun drawWrappedSingle(
        canvas: Canvas,
        text: String,
        x: Float,
        y: Float,
        maxWidth: Float,
        paint: Paint,
        lineHeight: Float
    ) {
        var rest = text
        var yy = y
        while (rest.isNotEmpty()) {
            val count = paint.breakText(rest, true, maxWidth, null).coerceAtLeast(1)
            canvas.drawText(rest.substring(0, count), x, yy, paint)
            rest = rest.substring(count)
            yy += lineHeight
        }
    }
}
