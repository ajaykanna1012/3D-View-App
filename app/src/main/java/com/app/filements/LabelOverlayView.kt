package com.app.filements

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import androidx.core.content.ContextCompat
import com.app.filaments.R

/**
 * Draws part labels (dark rounded boxes) and teal connector lines on top of the preview.
 * Paints and rects are preallocated so drawing creates no garbage.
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

    private val lineColor = ContextCompat.getColor(context, R.color.accent_teal)
    private val boxColor = ContextCompat.getColor(context, R.color.label_bg)
    private val textColor = ContextCompat.getColor(context, R.color.text_primary)

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = lineColor
        strokeWidth = 2 * density
        style = Paint.Style.STROKE
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = lineColor
        style = Paint.Style.FILL
    }
    private val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = boxColor
        style = Paint.Style.FILL
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = textColor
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

        val pad = 8 * density
        val boxHeight = 24 * density
        val offsetX = 28 * density
        val offsetY = -22 * density
        val radius = 6 * density

        for (i in texts.indices) {
            if (2 * i + 1 >= points.size) break
            val x = points[2 * i]
            val y = points[2 * i + 1]
            if (x.isNaN() || y.isNaN()) continue

            val text = texts[i]
            val bx = x + offsetX
            val by = y + offsetY
            val textWidth = textPaint.measureText(text)

            boxRect.set(bx, by, bx + textWidth + 2 * pad, by + boxHeight)
            canvas.drawLine(x, y, bx, by + boxHeight / 2, linePaint)
            canvas.drawCircle(x, y, 3 * density, dotPaint)
            canvas.drawRoundRect(boxRect, radius, radius, boxPaint)
            canvas.drawText(text, bx + pad, by + boxHeight / 2 + textPaint.textSize / 3, textPaint)
        }
    }
}