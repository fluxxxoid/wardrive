package com.example.wardrive.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Point
import android.graphics.Rect
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Overlay

/**
 * Bundled offline world map (equirectangular raster, public domain).
 * Drawn only when zoomed far out, where tile detail doesn't matter —
 * keeps the map usable with no network at all.
 */
class WorldOverlay(private val bitmap: Bitmap) : Overlay() {

    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    private val topLeft = Point()
    private val bottomRight = Point()

    companion object {
        private const val MAX_ZOOM = 7.5
        private val NORTH_WEST = GeoPoint(85.05112878, -180.0)
        private val SOUTH_EAST = GeoPoint(-85.05112878, 179.9999)
    }

    override fun draw(canvas: Canvas, mapView: MapView, shadow: Boolean) {
        if (shadow || mapView.zoomLevelDouble >= MAX_ZOOM) return
        val proj = mapView.projection
        proj.toPixels(NORTH_WEST, topLeft)
        proj.toPixels(SOUTH_EAST, bottomRight)
        if (bottomRight.x <= topLeft.x || bottomRight.y <= topLeft.y) return
        canvas.drawBitmap(
            bitmap, null,
            Rect(topLeft.x, topLeft.y, bottomRight.x, bottomRight.y),
            paint
        )
    }
}
