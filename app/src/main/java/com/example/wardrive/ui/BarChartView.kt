package com.example.wardrive.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import kotlin.math.max

class BarChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var labels = emptyArray<String>()
        set(value) { field = value; invalidate() }

    var values = IntArray(0)
        set(value) { field = value; invalidate() }

    var title = ""
        set(value) { field = value; invalidate() }

    var barColor = Color.parseColor("#00F0FF")
        set(value) { field = value; barPaint.color = value; invalidate() }

    private val bgPaint = Paint().apply {
        color = Color.parseColor("#0D1420")
        style = Paint.Style.FILL
    }
    private val gridPaint = Paint().apply {
        color = Color.parseColor("#1B2B3A")
        strokeWidth = 1f
        style = Paint.Style.STROKE
    }
    private val barPaint = Paint().apply {
        color = barColor
        style = Paint.Style.FILL
    }
    private val dimBarPaint = Paint().apply {
        color = Color.parseColor("#0E3A44")
        style = Paint.Style.FILL
    }
    private val textPaint = Paint().apply {
        color = Color.parseColor("#5B7290")
        textSize = 20f
        typeface = android.graphics.Typeface.MONOSPACE
    }
    private val valuePaint = Paint().apply {
        color = Color.parseColor("#D7E6F5")
        textSize = 18f
        typeface = android.graphics.Typeface.MONOSPACE
        isFakeBoldText = true
    }
    private val titlePaint = Paint().apply {
        color = Color.parseColor("#FF2E88")
        textSize = 22f
        typeface = android.graphics.Typeface.MONOSPACE
        isFakeBoldText = true
        letterSpacing = 0.15f
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

        if (title.isNotEmpty()) {
            canvas.drawText(title, 16f, 30f, titlePaint)
        }

        if (values.isEmpty()) {
            canvas.drawText("NO DATA", width / 2f - 50f, height / 2f, textPaint)
            return
        }

        val maxV = max(1, values.max())
        val left = 24f
        val right = width - 16f
        val top = 48f
        val bottom = height - 34f
        val chartH = bottom - top

        // grid lines
        for (i in 1..3) {
            val y = bottom - chartH * i / 4f
            canvas.drawLine(left, y, right, y, gridPaint)
        }

        val n = values.size
        val slot = (right - left) / n
        val barW = minOf(slot * 0.72f, 42f)

        for (i in 0 until n) {
            val v = values[i]
            val h = if (maxV > 0) chartH * v / maxV else 0f
            val x = left + slot * i + (slot - barW) / 2f
            val paint = if (v > 0) barPaint else dimBarPaint
            canvas.drawRect(x, bottom - h, x + barW, bottom, paint)

            // value on top
            if (v > 0) {
                val label = if (v >= 1000) "${v / 1000}k" else "$v"
                canvas.drawText(label, x + barW / 2f - valuePaint.measureText(label) / 2f, bottom - h - 6f, valuePaint)
            }
            // x label
            val lx = left + slot * i + slot / 2f - textPaint.measureText(labels.getOrElse(i) { "" }) / 2f
            canvas.drawText(labels.getOrElse(i) { "" }, lx, height - 12f, textPaint)
        }
    }
}
