package com.example.wardrive.ui

import android.graphics.Color
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.overlay.Polygon
import kotlin.math.cos

/**
 * Signal-strength heatmap built from filled circle polygons.
 * Strong signals (RSSI near -30) are hot, weak (-95+) fade to dim red.
 */
object Heatmap {

    fun colorForRssi(rssi: Int): Int {
        val t = ((rssi + 95) / 65f).coerceIn(0f, 1f)
        return when {
            t < 0.33f -> Color.argb(90, 255, 40, 40)
            t < 0.66f -> Color.argb(110, 255, 140, 0)
            t < 0.9f -> Color.argb(130, 255, 46, 136)
            else -> Color.argb(150, 0, 240, 255)
        }
    }

    private fun radiusMetersForRssi(rssi: Int): Double {
        val t = ((rssi + 95) / 65f).coerceIn(0f, 1f)
        return 25.0 + 120.0 * t
    }

    fun circlePolygon(center: GeoPoint, rssi: Int): Polygon {
        val radiusM = radiusMetersForRssi(rssi)
        val dLat = radiusM / 111_320.0
        val dLon = radiusM / (111_320.0 * cos(Math.toRadians(center.latitude)).coerceAtLeast(0.01))

        val points = ArrayList<GeoPoint>(24)
        for (i in 0 until 24) {
            val a = Math.toRadians(i * 15.0)
            points.add(
                GeoPoint(
                    center.latitude + dLat * kotlin.math.sin(a),
                    center.longitude + dLon * kotlin.math.cos(a)
                )
            )
        }

        val p = Polygon()
        p.points = points
        p.fillPaint.color = colorForRssi(rssi)
        p.outlinePaint.color = Color.TRANSPARENT
        return p
    }
}
