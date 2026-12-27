package com.example.wardrive.ui

import android.Manifest
import android.app.AlertDialog
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.example.wardrive.R
import com.example.wardrive.data.WardriveDatabase
import com.example.wardrive.data.WifiScan
import com.example.wardrive.export.Exporter
import com.example.wardrive.scan.ScanService
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

class MainActivity : AppCompatActivity() {

    private enum class Tab { WIFI, BLE, TRACK }

    private lateinit var dao: com.example.wardrive.data.WardriveDao
    private lateinit var listAdapter: ScanItemAdapter
    private lateinit var chart: BarChartView

    private var currentTab = Tab.WIFI
    private var scanning = false
    private var pendingStartAfterPermissions = false

    private var wifiItems = emptyList<WifiScan>()
    private var bleItems = emptyList<com.example.wardrive.data.BleDevice>()
    private var trackItems = emptyList<com.example.wardrive.data.TrackPoint>()
    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)

    private val requestPermissions =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
            val allGranted = grants.values.all { it }
            if (pendingStartAfterPermissions) {
                pendingStartAfterPermissions = false
                if (allGranted) startScan()
                else Toast.makeText(this, "Location permission is required to scan", Toast.LENGTH_LONG).show()
            }
        }

    private var pendingExportFormat: String? = null
    private var pendingExportName: String? = null

    private val createDocument =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
            val format = pendingExportFormat ?: return@registerForActivityResult
            val name = pendingExportName ?: return@registerForActivityResult
            pendingExportFormat = null
            pendingExportName = null
            uri ?: return@registerForActivityResult
            lifecycleScope.launch {
                val wifi = dao.allWifiWithLocation()
                val ble = dao.allBleWithLocation()
                val track = dao.allTrackPoints()
                try {
                    when (format) {
                        "gpx" -> Exporter.exportGpx(this@MainActivity, uri, wifi, ble, track)
                        "kml" -> Exporter.exportKml(this@MainActivity, uri, wifi, ble, track)
                        "csv" -> Exporter.exportCsv(this@MainActivity, uri, wifi, ble, track)
                    }
                    Toast.makeText(this@MainActivity, "Exported $name", Toast.LENGTH_SHORT).show()
                } catch (e: Exception) {
                    Toast.makeText(this@MainActivity, "Export failed: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            init()
        } catch (t: Throwable) {
            showError(t)
        }
    }

    private fun showError(t: Throwable) {
        val root = android.widget.LinearLayout(this)
        root.orientation = android.widget.LinearLayout.VERTICAL

        val scroll = android.widget.ScrollView(this)
        val tv = TextView(this)
        tv.setTextColor(android.graphics.Color.WHITE)
        tv.textSize = 11f
        tv.setPadding(40, 40, 40, 40)
        tv.typeface = android.graphics.Typeface.MONOSPACE
        tv.text = "INIT ERROR\n\n${t}\n\n${t.stackTraceToString().take(2500)}"
        scroll.addView(tv)

        val btn = Button(this)
        btn.text = "RETRY"
        btn.setOnClickListener { recreate() }

        root.addView(scroll, android.widget.LinearLayout.LayoutParams(
            android.widget.LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(btn)
        setContentView(root)
    }

    private fun init() {
        setContentView(R.layout.activity_main)

        dao = WardriveDatabase.get(this).dao()
        listAdapter = ScanItemAdapter(this)
        findViewById<ListView>(R.id.list).adapter = listAdapter
        chart = findViewById(R.id.chart)

        findViewById<Button>(R.id.btnToggle).setOnClickListener {
            if (scanning) stopScan() else requestPermissionsAndStart()
        }
        findViewById<Button>(R.id.btnMap).setOnClickListener {
            startActivity(android.content.Intent(this, MapActivity::class.java))
        }
        findViewById<Button>(R.id.btnExportGpx).setOnClickListener { export("gpx") }
        findViewById<Button>(R.id.btnExportKml).setOnClickListener { export("kml") }
        findViewById<Button>(R.id.btnExportCsv).setOnClickListener { export("csv") }
        findViewById<Button>(R.id.btnClear).setOnClickListener { confirmClear() }

        findViewById<Button>(R.id.tabWifi).setOnClickListener { selectTab(Tab.WIFI) }
        findViewById<Button>(R.id.tabBle).setOnClickListener { selectTab(Tab.BLE) }
        findViewById<Button>(R.id.tabTrack).setOnClickListener { selectTab(Tab.TRACK) }
        selectTab(Tab.WIFI)

        refreshLists()
        startStatsLoop()
        requestPermissionsAtLaunch()
    }

    private fun selectTab(tab: Tab) {
        currentTab = tab
        val active = ContextCompat.getColor(this, R.color.neon_cyan)
        val dim = ContextCompat.getColor(this, R.color.text_dim)
        fun style(btn: Int, selected: Boolean) {
            findViewById<Button>(btn).apply {
                setTextColor(if (selected) active else dim)
                setBackgroundResource(if (selected) R.drawable.bg_btn_ghost else R.drawable.bg_btn_tab)
            }
        }
        style(R.id.tabWifi, tab == Tab.WIFI)
        style(R.id.tabBle, tab == Tab.BLE)
        style(R.id.tabTrack, tab == Tab.TRACK)
        renderList()
        renderChart()
    }

    private fun requiredPermissions(): Array<String> {
        val perms = mutableListOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.BLUETOOTH_CONNECT
        )
        if (Build.VERSION.SDK_INT >= 33) perms.add(Manifest.permission.POST_NOTIFICATIONS)
        if (Build.VERSION.SDK_INT >= 29) perms.add(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        return perms.toTypedArray()
    }

    private fun requestPermissionsAndStart() {
        val needed = requiredPermissions().filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (needed.isEmpty()) startScan()
        else {
            pendingStartAfterPermissions = true
            requestPermissions.launch(needed.toTypedArray())
        }
    }

    private fun startScan() {
        try {
            ScanService.start(this)
            scanning = true
            findViewById<Button>(R.id.btnToggle).apply {
                text = "STOP"
                setBackgroundResource(R.drawable.bg_btn_stop)
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.neon_magenta))
            }
        } catch (e: Exception) {
            Toast.makeText(this, "Cannot start scan: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun stopScan() {
        ScanService.stop(this)
        scanning = false
        findViewById<Button>(R.id.btnToggle).apply {
            text = "START"
            setBackgroundResource(R.drawable.bg_btn_primary)
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.bg_dark))
        }
    }

    private fun requestPermissionsAtLaunch() {
        val needed = requiredPermissions().filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (needed.isNotEmpty()) {
            requestPermissions.launch(needed.toTypedArray())
        }
    }

    private fun confirmClear() {
        AlertDialog.Builder(this)
            .setTitle("CLEAR DATABASE")
            .setMessage("Удалить все Wi-Fi, BLE и трек-записи? Действие необратимо.")
            .setPositiveButton("DELETE") { _, _ -> clearData() }
            .setNegativeButton("CANCEL", null)
            .show()
    }

    private fun clearData() {
        lifecycleScope.launch {
            dao.clearWifi()
            dao.clearBle()
            dao.clearTrack()
            refreshLists()
            Toast.makeText(this@MainActivity, "Database cleared", Toast.LENGTH_SHORT).show()
        }
    }

    private fun computeDbSizeKb(): Long {
        val dbFile = this.getDatabasePath("wardrive.db")
        return if (dbFile.exists()) dbFile.length() / 1024 else 0
    }

    private fun export(format: String) {
        val name = "wardrive-${SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())}.$format"
        pendingExportFormat = format
        pendingExportName = name
        createDocument.launch(name)
    }

    private fun refreshLists() {
        if (!::dao.isInitialized) return
        lifecycleScope.launch {
            wifiItems = dao.recentWifi(500)
            bleItems = dao.recentBle(500)
            trackItems = dao.allTrackPoints()

            findViewById<TextView>(R.id.statWifi).text = "${dao.wifiCount()}"
            findViewById<TextView>(R.id.statBle).text = "${dao.bleCount()}"
            findViewById<TextView>(R.id.statTrack).text = "${trackItems.size}"
            findViewById<TextView>(R.id.statDist).text = "%.2f".format(trackDistanceKm(trackItems))
            findViewById<TextView>(R.id.statDb).text = "DB: ${computeDbSizeKb()} KB"

            renderList()
            renderChart()
        }
    }

    private fun renderList() {
        listAdapter.clear()
        when (currentTab) {
            Tab.WIFI -> {
                wifiItems.groupBy { it.bssid ?: it.ssid ?: it.id.toString() }
                    .values.map { it.first() to it.size }
                    .forEach { (s, count) ->
                        listAdapter.add(
                            ScanItem(
                                title = (s.ssid ?: s.bssid ?: "hidden") + if (count > 1) "  ×$count" else "",
                                detail = "BSSID ${s.bssid ?: "?"} • ${s.rssi} dBm • ${band(s.frequency)} ${s.frequency} MHz • ${security(s.capabilities)}",
                                coords = coords(s.latitude, s.longitude, s.altitude, s.timestamp),
                                rssi = s.rssi
                            )
                        )
                    }
            }
            Tab.BLE -> {
                bleItems.groupBy { it.address ?: it.id.toString() }
                    .values.map { it.first() to it.size }
                    .forEach { (d, count) ->
                        listAdapter.add(
                            ScanItem(
                                title = (d.name ?: d.address ?: "BLE device") + if (count > 1) "  ×$count" else "",
                                detail = "${d.address ?: "?"} • ${d.rssi} dBm • svc ${d.serviceUuids?.split(",")?.size ?: 0} • mfr ${if (d.manufacturerData.isNullOrEmpty()) "-" else "yes"}",
                                coords = coords(d.latitude, d.longitude, d.altitude, d.timestamp),
                                rssi = d.rssi
                            )
                        )
                    }
            }
            Tab.TRACK -> {
                trackItems.takeLast(500).forEach { p ->
                    listAdapter.add(
                        ScanItem(
                            title = timeFmt.format(Date(p.timestamp)),
                            detail = "spd ${"%.1f".format(p.speed ?: 0f)} m/s • acc ±${"%.0f".format(p.accuracy ?: 0f)} m",
                            coords = "%.6f, %.6f".format(p.latitude, p.longitude)
                        )
                    )
                }
            }
        }
    }

    private fun renderChart() {
        when (currentTab) {
            Tab.WIFI -> {
                chart.title = "RSSI DISTRIBUTION // WI-FI"
                chart.barColor = 0xFF00F0FF.toInt()
                val buckets = IntArray(6)
                wifiItems.forEach { s ->
                    val idx = when {
                        s.rssi >= -50 -> 5
                        s.rssi >= -60 -> 4
                        s.rssi >= -70 -> 3
                        s.rssi >= -80 -> 2
                        s.rssi >= -90 -> 1
                        else -> 0
                    }
                    buckets[idx]++
                }
                chart.labels = arrayOf("-95", "-85", "-75", "-65", "-55", "-45")
                chart.values = buckets
            }
            Tab.BLE -> {
                chart.title = "RSSI DISTRIBUTION // BLE"
                chart.barColor = 0xFF39FF13.toInt()
                val buckets = IntArray(6)
                bleItems.forEach { d ->
                    val idx = when {
                        d.rssi >= -50 -> 5
                        d.rssi >= -60 -> 4
                        d.rssi >= -70 -> 3
                        d.rssi >= -80 -> 2
                        d.rssi >= -90 -> 1
                        else -> 0
                    }
                    buckets[idx]++
                }
                chart.labels = arrayOf("-95", "-85", "-75", "-65", "-55", "-45")
                chart.values = buckets
            }
            Tab.TRACK -> {
                chart.title = "SPEED // M/S"
                chart.barColor = 0xFFFF2E88.toInt()
                val buckets = IntArray(5)
                trackItems.forEach { p ->
                    val v = p.speed ?: 0f
                    val idx = when {
                        v < 2 -> 0
                        v < 5 -> 1
                        v < 10 -> 2
                        v < 20 -> 3
                        else -> 4
                    }
                    buckets[idx]++
                }
                chart.labels = arrayOf("<2", "2-5", "5-10", "10-20", "20+")
                chart.values = buckets
            }
        }
        chart.invalidate()
    }

    private fun band(freq: Int): String = when {
        freq in 2400..2500 -> "2.4G"
        freq in 4900..5950 -> "5G"
        freq in 5925..7125 -> "6G"
        else -> "?"
    }

    private fun security(caps: String?): String {
        if (caps.isNullOrEmpty()) return "OPEN"
        return when {
            caps.contains("WPA3") || caps.contains("SAE") -> "WPA3"
            caps.contains("WPA2") || caps.contains("RSN") -> "WPA2"
            caps.contains("WPA") -> "WPA"
            caps.contains("WEP") -> "WEP"
            else -> "OPEN?"
        }
    }

    private fun coords(lat: Double?, lon: Double?, alt: Double?, ts: Long): String =
        if (lat != null && lon != null)
            "%.6f, %.6f • %s • %s".format(lat, lon,
                alt?.let { "%.0f m".format(it) } ?: "-",
                timeFmt.format(Date(ts)))
        else "no GPS"

    private fun trackDistanceKm(points: List<com.example.wardrive.data.TrackPoint>): Double {
        if (points.size < 2) return 0.0
        var d = 0.0
        for (i in 1 until points.size) {
            val a = points[i - 1]; val b = points[i]
            val dLat = Math.toRadians(b.latitude - a.latitude)
            val dLon = Math.toRadians(b.longitude - a.longitude)
            val h = sin(dLat / 2).pow(2) +
                cos(Math.toRadians(a.latitude)) * cos(Math.toRadians(b.latitude)) * sin(dLon / 2).pow(2)
            d += 2 * 6371.0 * atan2(sqrt(h), sqrt(1 - h))
        }
        return d
    }

    private fun startStatsLoop() {
        lifecycleScope.launch {
            while (isActive) {
                refreshLists()
                delay(3000)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshLists()
    }
}
