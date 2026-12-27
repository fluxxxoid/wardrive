package com.example.wardrive.ui

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import org.osmdroid.util.GeoPoint
import org.osmdroid.util.PixelPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Overlay

/**
 * Draws a signal-strength heatmap: a colored circle per scan point.
 * Strong signals (RSSI near -30) are hot, weak (-95+) fade to dim red.
 */
class HeatmapOverlay(
    private val points: List<Pair<GeoPoint, Int>> // GeoPoint to RSSI
) : Overlay() {

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val pixel = PixelPoint()

    private fun colorForRssi(rssi: Int): Int {
        // t: 0 = weak (-95), 1 = strong (-30)
        val t = ((rssi + 95) / 65f).coerceIn(0f, 1f)
        // dim red -> orange -> magenta -> cyan hot core
        return when {
            t < 0.33f -> Color.argb(70, 255, 40, 40)
            t < 0.66f -> Color.argb(90, 255, 140, 0)
            t < 0.9f -> Color.argb(110, 255, 46, 136)
            else -> Color.argb(130, 0, 240, 255)
        }
    }

    private fun radiusForRssi(rssi: Int): Float {
        val t = ((rssi + 95) / 65f).coerceIn(0f, 1f)
        return 6f + 26f * t
    }

    override fun draw(canvas: Canvas, mapView: MapView, shadow: Boolean) {
        if (shadow) return
        for ((geo, rssi) in points) {
            mapView.projection.toPixels(geo, pixel)
            fillPaint.color = colorForRssi(rssi)
            canvas.drawCircle(pixel.x.toFloat(), pixel.y.toFloat(), radiusForRssi(rssi), fillPaint)
        }
    }
}
