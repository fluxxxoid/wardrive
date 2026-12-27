package com.example.wardrive.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.ListView
import android.widget.TabHost
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.example.wardrive.R
import com.example.wardrive.data.WardriveDatabase
import com.example.wardrive.export.Exporter
import com.example.wardrive.scan.ScanService
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var dao: com.example.wardrive.data.WardriveDao

    private lateinit var wifiAdapter: ScanItemAdapter
    private lateinit var bleAdapter: ScanItemAdapter
    private lateinit var trackAdapter: ScanItemAdapter

    private var scanning = false

    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)

    private val requestPermissions =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
            if (grants.values.all { it }) {
                startScan()
            } else {
                Toast.makeText(this, "Location permission is required to scan", Toast.LENGTH_LONG).show()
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
        setContentView(R.layout.activity_main)

        dao = WardriveDatabase.get(this).dao()

        wifiAdapter = ScanItemAdapter(this)
        bleAdapter = ScanItemAdapter(this)
        trackAdapter = ScanItemAdapter(this)

        findViewById<ListView>(R.id.listWifi).adapter = wifiAdapter
        findViewById<ListView>(R.id.listBle).adapter = bleAdapter
        findViewById<ListView>(R.id.listTrack).adapter = trackAdapter

        setupTabs()
        setupButtons()
        refreshLists()
        startStatsLoop()
    }

    private fun setupTabs() {
        val tabHost = findViewById<TabHost>(android.R.id.tabhost)
        tabHost.setup()

        fun addTab(tag: String, label: String, listId: Int) {
            val spec = tabHost.newTabSpec(tag).setIndicator(label)
            spec.setContent(listId)
            tabHost.addTab(spec)
        }
        addTab("wifi", "Wi-Fi", R.id.listWifi)
        addTab("ble", "BLE", R.id.listBle)
        addTab("track", "Track", R.id.listTrack)
    }

    private fun setupButtons() {
        findViewById<Button>(R.id.btnToggle).setOnClickListener {
            if (scanning) stopScan() else requestPermissionsAndStart()
        }
        findViewById<Button>(R.id.btnMap).setOnClickListener {
            startActivity(android.content.Intent(this, MapActivity::class.java))
        }
        findViewById<Button>(R.id.btnExportGpx).setOnClickListener { export("gpx") }
        findViewById<Button>(R.id.btnExportKml).setOnClickListener { export("kml") }
        findViewById<Button>(R.id.btnExportCsv).setOnClickListener { export("csv") }
    }

    private fun requiredPermissions(): Array<String> {
        val perms = mutableListOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.BLUETOOTH_CONNECT
        )
        if (Build.VERSION.SDK_INT >= 33) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (Build.VERSION.SDK_INT >= 29) {
            perms.add(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        }
        return perms.toTypedArray()
    }

    private fun requestPermissionsAndStart() {
        val needed = requiredPermissions().filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (needed.isEmpty()) startScan()
        else requestPermissions.launch(needed.toTypedArray())
    }

    private fun startScan() {
        try {
            ScanService.start(this)
            scanning = true
            findViewById<Button>(R.id.btnToggle).text = "Stop scan"
        } catch (e: Exception) {
            Toast.makeText(this, "Cannot start scan: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun stopScan() {
        ScanService.stop(this)
        scanning = false
        findViewById<Button>(R.id.btnToggle).text = "Start scan"
    }

    private fun export(format: String) {
        val name = "wardrive-${SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())}.$format"
        pendingExportFormat = format
        pendingExportName = name
        createDocument.launch(name)
    }

    private fun refreshLists() {
        lifecycleScope.launch {
            val wifi = dao.recentWifi(500)
            val ble = dao.recentBle(500)
            val track = dao.allTrackPoints()

            wifiAdapter.clear()
            wifi.groupBy { it.bssid ?: it.ssid ?: it.id.toString() }
                .values.map { it.first() to it.size }
                .forEach { (s, count) ->
                    wifiAdapter.add(
                        ScanItem(
                            title = (s.ssid ?: s.bssid ?: "hidden") + if (count > 1) "  ×$count" else "",
                            detail = "BSSID ${s.bssid ?: "?"} • RSSI ${s.rssi} • ${s.frequency} MHz • ${s.capabilities ?: ""}",
                            coords = coords(s.latitude, s.longitude, s.altitude)
                        )
                    )
                }

            bleAdapter.clear()
            ble.groupBy { it.address ?: it.id.toString() }
                .values.map { it.first() to it.size }
                .forEach { (d, count) ->
                    bleAdapter.add(
                        ScanItem(
                            title = (d.name ?: d.address ?: "BLE device") + if (count > 1) "  ×$count" else "",
                            detail = "${d.address ?: "?"} • RSSI ${d.rssi} • ${d.serviceUuids ?: ""}",
                            coords = coords(d.latitude, d.longitude, d.altitude)
                        )
                    )
                }

            trackAdapter.clear()
            track.takeLast(500).forEach { p ->
                trackAdapter.add(
                    ScanItem(
                        title = timeFmt.format(Date(p.timestamp)),
                        detail = "speed ${"%.1f".format(p.speed ?: 0f)} m/s • acc ${"%.0f".format(p.accuracy ?: 0f)} m",
                        coords = "%.6f, %.6f".format(p.latitude, p.longitude)
                    )
                )
            }

            findViewById<TextView>(R.id.tvStats).text =
                "Wi-Fi: ${dao.wifiCount()} | BLE: ${dao.bleCount()} | Track: ${track.size}"
        }
    }

    private fun coords(lat: Double?, lon: Double?, alt: Double?): String =
        if (lat != null && lon != null)
            "%.6f, %.6f%s".format(lat, lon, alt?.let { " • %.0f m".format(it) } ?: "")
        else "no GPS"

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
