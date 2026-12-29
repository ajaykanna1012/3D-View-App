package com.app.glance

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.View

/**
 * Draws part labels and connector lines on top of a model container.
 * Uses preallocated paints and rects so drawing creates no garbage.
 */
class LabelOverlayView(context: Context) : View(context) {

    private val density = resources.displayMetrics.density

    private var texts: List<String> = emptyList()
    private var points: FloatArray = FloatArray(0)

    var labelsVisible = false
        set(value) {
            field = value
            invalidate()
        }

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        strokeWidth = density
        style = Paint.Style.STROKE
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }
    private val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xCC000000.toInt()
        style = Paint.Style.FILL
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 12 * density
    }
    private val boxRect = RectF()

    fun setLabels(texts: List<String>, points: FloatArray) {
        this.texts = texts
        this.points = points
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!labelsVisible) return

        val pad = 6 * density
        val boxHeight = 22 * density
        val offset = 24 * density

        for (i in texts.indices) {
            if (2 * i + 1 >= points.size) break
            val x = points[2 * i]
            val y = points[2 * i + 1]
            if (x.isNaN() || y.isNaN()) continue

            val text = texts[i]
            val bx = x + offset
            val by = y - offset
            val textWidth = textPaint.measureText(text)

            boxRect.set(bx, by - boxHeight, bx + textWidth + 2 * pad, by)
            canvas.drawLine(x, y, bx, by, linePaint)
            canvas.drawCircle(x, y, 3 * density, dotPaint)
            canvas.drawRoundRect(boxRect, 6 * density, 6 * density, boxPaint)
            canvas.drawText(text, bx + pad, by - 7 * density, textPaint)
        }
    }
}