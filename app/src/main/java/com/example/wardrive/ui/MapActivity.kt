package com.example.wardrive.ui

import android.graphics.Color
import android.os.Bundle
import android.widget.Button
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
import org.osmdroid.views.overlay.Overlay
import org.osmdroid.views.overlay.Polyline
import kotlin.math.roundToInt

class MapActivity : AppCompatActivity() {

    // Carto basemaps (OSM data, allows app usage) — official OSM tiles block apps with 403
    private val cartoServers = arrayOf("a", "b", "c", "d")
    private val cartoVoyager = object : OnlineTileSourceBase(
        "Carto Voyager", 0, 20, 256, ".png",
        cartoServers,
        "© OpenStreetMap contributors © CARTO"
    ) {
        override fun getTileURLString(pMapTileIndex: Long): String {
            val zoom = MapTileIndex.getZoom(pMapTileIndex)
            val x = MapTileIndex.getX(pMapTileIndex)
            val y = MapTileIndex.getY(pMapTileIndex)
            val server = cartoServers[Math.floorMod(x * 31 + y, cartoServers.size)]
            return "https://$server.basemaps.cartocdn.com/rastertiles/voyager/$zoom/$x/$y.png"
        }
    }

    private lateinit var mapView: MapView
    private lateinit var dao: com.example.wardrive.data.WardriveDao

    private val dotOverlays = mutableListOf<Overlay>()
    private val heatOverlays = mutableListOf<Overlay>()
    private var trackOverlay: Polyline? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_map)

        Configuration.getInstance().load(this, getSharedPreferences("osmdroid", MODE_PRIVATE))
        Configuration.getInstance().userAgentValue = "${packageName}/1.0 (wardrive)"

        mapView = findViewById(R.id.map)
        mapView.setTileSource(cartoVoyager)
        mapView.setMultiTouchControls(true)
        mapView.isHorizontalMapRepetitionEnabled = false
        mapView.isVerticalMapRepetitionEnabled = false

        // offline world map under everything else
        try {
            assets.open("world_map.jpg").use { stream ->
                val bmp = android.graphics.BitmapFactory.decodeStream(stream)
                if (bmp != null) {
                    mapView.overlays.add(0, WorldOverlay(bmp))
                }
            }
        } catch (_: Exception) {}

        findViewById<Button>(R.id.btnHeat).setOnClickListener {
            val on = it.tag != "on"
            it.tag = if (on) "on" else "off"
            heatOverlays.forEach { o -> o.isEnabled = on }
            mapView.invalidate()
        }
        findViewById<Button>(R.id.btnDots).setOnClickListener {
            val on = (it as Button).tag != "on"
            it.tag = if (on) "on" else "off"
            dotOverlays.forEach { o -> o.isEnabled = on }
            mapView.invalidate()
        }
        findViewById<Button>(R.id.btnTrack).setOnClickListener { toggle(it as Button, trackOverlay) }
        findViewById<Button>(R.id.btnRefresh).setOnClickListener {
            clearOverlays()
            loadData()
        }

        dao = WardriveDatabase.get(this).dao()
        loadData()
    }

    private fun clearOverlays() {
        dotOverlays.forEach { mapView.overlays.remove(it) }
        dotOverlays.clear()
        heatOverlays.forEach { mapView.overlays.remove(it) }
        heatOverlays.clear()
        trackOverlay?.let { mapView.overlays.remove(it) }
        trackOverlay = null
    }

    private fun toggle(btn: Button, overlay: Overlay?) {
        if (overlay == null) return
        val on = btn.tag != "on"
        btn.tag = if (on) "on" else "off"
        overlay.isEnabled = on
        mapView.invalidate()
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
                        "Wi-Fi • RSSI ${s.rssi} • ${band(s.frequency)} ${s.frequency} MHz • ${sec(s.capabilities)} • seen ×${group.size}",
                        wifiIcon)
                }
            ble.groupBy { it.address ?: it.id.toString() }
                .values.forEach { group ->
                    val d = group.first()
                    addMarker(d.latitude!!, d.longitude!!, d.name ?: d.address ?: "BLE",
                        "BLE • RSSI ${d.rssi} • seen ×${group.size} • ${d.serviceUuids ?: ""}",
                        bleIcon)
                }

            // heatmap: strongest RSSI per ~11m grid cell to keep it light
            val heatCells = HashMap<Long, Pair<GeoPoint, Int>>()
            (wifi.map { WifiHeat(it.latitude!!, it.longitude!!, it.rssi) } +
             ble.map { WifiHeat(it.latitude!!, it.longitude!!, it.rssi) })
                .forEach { h ->
                    val key = (h.lat * 90000).roundToInt().toLong() * 1_000_000 +
                              (h.lon * 90000).roundToInt().toLong()
                    val prev = heatCells[key]
                    if (prev == null || h.rssi > prev.second) {
                        heatCells[key] = GeoPoint(h.lat, h.lon) to h.rssi
                    }
                }
            if (heatCells.isNotEmpty()) {
                heatCells.values.forEach { (geo, rssi) ->
                    val poly = Heatmap.circlePolygon(geo, rssi)
                    poly.isEnabled = false
                    heatOverlays.add(poly)
                    mapView.overlays.add(poly)
                }
            }

            // current position marker
            track.lastOrNull()?.let { last ->
                val meIcon = ContextCompat.getDrawable(this@MapActivity, R.drawable.ic_my_location)
                addMarker(last.latitude, last.longitude, "GPS",
                    "current position • acc ±${"%.0f".format(last.accuracy ?: 0f)} m • spd ${"%.1f".format(last.speed ?: 0f)} m/s",
                    meIcon)
            }

            if (track.size > 1) {
                val line = Polyline()
                line.outlinePaint.color = Color.parseColor("#39FF13")
                line.outlinePaint.strokeWidth = 10f
                track.forEach { line.addPoint(GeoPoint(it.latitude, it.longitude)) }
                mapView.overlays.add(line)
                trackOverlay = line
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

    private data class WifiHeat(val lat: Double, val lon: Double, val rssi: Int)

    private fun band(freq: Int) = when {
        freq in 2400..2500 -> "2.4G"
        freq in 4900..5950 -> "5G"
        freq in 5925..7125 -> "6G"
        else -> "?"
    }

    private fun sec(caps: String?): String {
        if (caps.isNullOrEmpty()) return "OPEN"
        return when {
            caps.contains("WPA3") || caps.contains("SAE") -> "WPA3"
            caps.contains("WPA2") || caps.contains("RSN") -> "WPA2"
            caps.contains("WPA") -> "WPA"
            caps.contains("WEP") -> "WEP"
            else -> "OPEN?"
        }
    }

    private fun addMarker(lat: Double, lon: Double, title: String, snippet: String, icon: android.graphics.drawable.Drawable?) {
        val marker = Marker(mapView)
        marker.position = GeoPoint(lat, lon)
        marker.title = title
        marker.snippet = snippet
        marker.icon = icon
        marker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
        dotOverlays.add(marker)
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
