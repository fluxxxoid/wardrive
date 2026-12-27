package com.example.wardrive.ui

import android.graphics.Color
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.example.wardrive.R
import com.example.wardrive.data.WardriveDatabase
import kotlinx.coroutines.launch
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.util.MapTileIndex
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline

class MapActivity : AppCompatActivity() {

    // Carto basemaps (OSM data, allows app usage) — official OSM tiles block apps with 403
    private val cartoVoyager = object : OnlineTileSourceBase(
        "Carto Voyager", 0, 20, 256, ".png",
        arrayOf("a", "b", "c", "d"),
        "© OpenStreetMap contributors © CARTO"
    ) {
        override fun getTileURLString(pMapTileIndex: Long): String {
            val zoom = MapTileIndex.getZoom(pMapTileIndex)
            val x = MapTileIndex.getX(pMapTileIndex)
            val y = MapTileIndex.getY(pMapTileIndex)
            val server = servers[Math.floorMod(x * 31 + y, servers.size)]
            return "https://$server.basemaps.cartocdn.com/rastertiles/voyager/$zoom/$x/$y.png"
        }
    }

    private lateinit var mapView: MapView
    private lateinit var dao: com.example.wardrive.data.WardriveDao

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_map)

        Configuration.getInstance().load(this, getSharedPreferences("osmdroid", MODE_PRIVATE))
        Configuration.getInstance().userAgentValue = packageName

        mapView = findViewById(R.id.map)
        mapView.setTileSource(cartoVoyager)
        mapView.setMultiTouchControls(true)

        dao = WardriveDatabase.get(this).dao()
        loadData()
    }

    private fun loadData() {
        lifecycleScope.launch {
            val wifi = dao.allWifiWithLocation()
            val ble = dao.allBleWithLocation()
            val track = dao.allTrackPoints()

            val wifiIcon = ContextCompat.getDrawable(this@MapActivity, R.drawable.ic_marker_wifi)
            val bleIcon = ContextCompat.getDrawable(this@MapActivity, R.drawable.ic_marker_ble)

            wifi.groupBy { it.bssid ?: it.ssid ?: it.id.toString() }
                .values.forEach { group ->
                    val s = group.first()
                    addMarker(s.latitude!!, s.longitude!!, s.ssid ?: s.bssid ?: "Wi-Fi",
                        "Wi-Fi • RSSI ${s.rssi} • ${s.frequency} MHz • seen ×${group.size} • ${s.capabilities ?: ""}",
                        wifiIcon)
                }
            ble.groupBy { it.address ?: it.id.toString() }
                .values.forEach { group ->
                    val d = group.first()
                    addMarker(d.latitude!!, d.longitude!!, d.name ?: d.address ?: "BLE",
                        "BLE • RSSI ${d.rssi} • seen ×${group.size} • ${d.serviceUuids ?: ""}",
                        bleIcon)
                }

            if (track.size > 1) {
                val line = Polyline()
                line.outlinePaint.color = Color.RED
                line.outlinePaint.strokeWidth = 8f
                track.forEach { line.addPoint(GeoPoint(it.latitude, it.longitude)) }
                mapView.overlays.add(line)
            }

            val points = mutableListOf<GeoPoint>()
            points.addAll(track.map { GeoPoint(it.latitude, it.longitude) })
            points.addAll(wifi.map { GeoPoint(it.latitude!!, it.longitude!!) })
            points.addAll(ble.map { GeoPoint(it.latitude!!, it.longitude!!) })

            if (points.isNotEmpty()) {
                mapView.zoomToBoundingBox(BoundingBox.fromGeoPoints(points).increaseByScale(1.2f), false)
            } else {
                mapView.controller.setZoom(15.0)
            }
            mapView.invalidate()
        }
    }

    private fun addMarker(lat: Double, lon: Double, title: String, snippet: String, icon: android.graphics.drawable.Drawable?) {
        val marker = Marker(mapView)
        marker.position = GeoPoint(lat, lon)
        marker.title = title
        marker.snippet = snippet
        marker.icon = icon
        marker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
        mapView.overlays.add(marker)
    }

    override fun onResume() {
        super.onResume()
        mapView.onResume()
    }

    override fun onPause() {
        mapView.onPause()
        super.onPause()
    }
}
