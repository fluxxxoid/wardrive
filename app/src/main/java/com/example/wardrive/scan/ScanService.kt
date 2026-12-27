package com.example.wardrive.scan

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.wifi.ScanResult as WifiScanResult
import android.net.wifi.WifiManager
import android.net.wifi.WifiManager.ScanListener
import android.net.wifi.WifiManager.ScanResults
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.wardrive.R
import com.example.wardrive.data.BleDevice
import com.example.wardrive.data.TrackPoint
import com.example.wardrive.data.WardriveDatabase
import com.example.wardrive.data.WifiScan
import com.example.wardrive.ui.MainActivity
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.Tasks
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.TimeUnit

class ScanService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var dao: com.example.wardrive.data.WardriveDao
    private lateinit var fusedLocation: FusedLocationProviderClient

    private var wifiManager: WifiManager? = null
    private var bluetoothAdapter: BluetoothAdapter? = null
    private var bleScanner: android.bluetooth.le.BluetoothLeScanner? = null
    private var scanning = false

    @Volatile private var lastLocation: android.location.Location? = null

    private val wifiBatch = ConcurrentLinkedQueue<WifiScan>()
    private val bleBatch = ConcurrentLinkedQueue<BleDevice>()

    private val lastWifiSeen = ConcurrentHashMap<String, Long>()
    private val lastBleSeen = ConcurrentHashMap<String, Long>()
    private val dedupeMs = 60_000L

    private val bleCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            enqueueBle(result)
        }
        override fun onBatchScanResults(results: MutableList<ScanResult>) {
            results.forEach { enqueueBle(it) }
        }
        override fun onScanFailed(errorCode: Int) {
            // Scan failed — will retry on next cycle
        }
    }

    private val locationCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            val loc = result.lastLocation ?: return
            lastLocation = loc
            scope.launch {
                dao.insertTrackPoint(
                    TrackPoint(
                        timestamp = System.currentTimeMillis(),
                        latitude = loc.latitude,
                        longitude = loc.longitude,
                        altitude = if (loc.hasAltitude()) loc.altitude else null,
                        speed = loc.speed,
                        accuracy = loc.accuracy
                    )
                )
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        dao = WardriveDatabase.get(this).dao()
        fusedLocation = LocationServices.getFusedLocationProviderClient(this)
        wifiManager = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        bluetoothAdapter = (getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> { stopSelf(); return START_NOT_STICKY }
        }
        startForegroundWithNotification()
        if (!scanning) startScanning()
        return START_STICKY
    }

    private fun startForegroundWithNotification() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Wardrive scan", NotificationManager.IMPORTANCE_LOW)
        )
        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Wardrive: scanning")
            .setContentText("Collecting Wi-Fi and Bluetooth data")
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentIntent(pi)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(
                NOTIFICATION_ID, notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun hasPermission(p: String) =
        ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

    private fun startScanning() {
        if (!hasPermission(android.Manifest.permission.ACCESS_FINE_LOCATION)) {
            stopSelf()
            return
        }
        scanning = true

        // Location updates for the track
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1000L)
            .setMinUpdateIntervalMillis(500L)
            .setMinUpdateDistanceMeters(2f)
            .build()
        try {
            fusedLocation.requestLocationUpdates(request, locationCallback, Looper.getMainLooper())
            fusedLocation.lastLocation.addOnSuccessListener { loc ->
                if (lastLocation == null) lastLocation = loc
            }
        } catch (e: SecurityException) { /* permission revoked */ }

        scope.launch { scanLoop() }
    }

    private suspend fun scanLoop() {
        while (scanning) {
            try {
                val wifi = scanWifiOnce()
                if (wifi.isNotEmpty()) wifiBatch.addAll(wifi)
            } catch (e: Exception) { /* wifi unavailable */ }
            try {
                scanBleOnce()
            } catch (e: Exception) { /* ble unavailable */ }
            flushBatches()
            kotlinx.coroutines.delay(WIFI_INTERVAL_MS)
        }
    }

    private suspend fun scanWifiOnce(): List<WifiScan> {
        val wm = wifiManager ?: return emptyList()
        if (!hasPermission(android.Manifest.permission.ACCESS_FINE_LOCATION)) return emptyList()

        // startScan() is asynchronous: read fresh results via ScanListener instead of
        // the stale scanResults cache that lags one full scan cycle behind.
        val results: ScanResults? = suspendCancellableCoroutine { cont ->
            val listener = object : ScanListener {
                override fun onSuccess(results: ScanResults?) {
                    cont.resume(results)
                }
                override fun onFailure() {
                    cont.resume(null)
                }
            }
            cont.invokeOnCancellation {
                try { wm.unregisterScanListener(listener) } catch (_: Exception) {}
            }
            wm.registerScanListener(listener, Handler(Looper.getMainLooper()))
            try {
                wm.startScan()
            } catch (e: Exception) {
                try { wm.unregisterScanListener(listener) } catch (_: Exception) {}
                cont.resume(null)
            }
        }

        val now = System.currentTimeMillis()
        val loc = lastLocation ?: lastKnownLocation()
        val out = mutableListOf<WifiScan>()
        (results?.scanResults ?: emptyList()).forEach { r ->
            val key = r.BSSID ?: r.SSID ?: return@forEach
            val prev = lastWifiSeen[key]
            if (prev != null && now - prev < dedupeMs) return@forEach
            lastWifiSeen[key] = now
            out.add(
                WifiScan(
                    timestamp = now,
                    ssid = r.SSID?.takeIf { it.isNotBlank() && it != "<unknown ssid>" },
                    bssid = r.BSSID,
                    rssi = r.level,
                    frequency = r.frequency,
                    capabilities = r.capabilities,
                    latitude = loc?.latitude,
                    longitude = loc?.longitude,
                    altitude = loc?.altitude
                )
            )
        }
        return out
    }

    private fun scanBleOnce() {
        val scanner = bleScanner ?: run {
            val adapter = bluetoothAdapter ?: return
            if (!adapter.isEnabled) return
            bleScanner = adapter.bluetoothLeScanner
            bleScanner
        } ?: return

        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()
        try {
            scanner.startScan(null, settings, bleCallback)
            android.os.Handler(Looper.getMainLooper()).postDelayed({
                try { scanner.stopScan(bleCallback) } catch (_: Exception) {}
            }, BLE_SCAN_WINDOW_MS)
        } catch (e: SecurityException) { /* missing BLUETOOTH_SCAN */ }
        catch (e: IllegalStateException) { /* bt off */ }
    }

    private fun lastKnownLocation(): android.location.Location? = try {
        Tasks.await(fusedLocation.lastLocation, 300, TimeUnit.MILLISECONDS)
    } catch (e: Exception) { null }

    private fun enqueueBle(result: ScanResult) {
        val record = result.scanRecord
        val loc = lastLocation ?: lastKnownLocation()
        val now = System.currentTimeMillis()
        val key = result.device.address ?: return
        val prev = lastBleSeen[key]
        if (prev != null && now - prev < dedupeMs) return
        lastBleSeen[key] = now
        bleBatch.add(
            BleDevice(
                timestamp = System.currentTimeMillis(),
                address = result.device.address,
                name = result.device.name ?: record?.deviceName,
                rssi = result.rssi,
                serviceUuids = record?.serviceUuids?.joinToString(",") { it.uuid.toString() },
                manufacturerData = record?.manufacturerSpecificData?.let { data ->
                    val sb = StringBuilder()
                    for (i in 0 until data.size()) {
                        sb.append(data.keyAt(i)).append(':')
                            .append(data.valueAt(i).joinToString("") { "%02x".format(it) })
                            .append(';')
                    }
                    sb.toString()
                },
                latitude = loc?.latitude,
                longitude = loc?.longitude,
                altitude = loc?.altitude
            )
        )
    }

    private suspend fun flushBatches() {
        val wifi = mutableListOf<WifiScan>()
        while (true) wifiBatch.poll()?.let { wifi.add(it) } ?: break
        if (wifi.isNotEmpty()) dao.insertWifiAll(wifi)

        val ble = mutableListOf<BleDevice>()
        while (true) bleBatch.poll()?.let { ble.add(it) } ?: break
        if (ble.isNotEmpty()) dao.insertBleAll(ble)
    }

    override fun onDestroy() {
        scanning = false
        try {
            bleScanner?.stopScan(bleCallback)
            fusedLocation.removeLocationUpdates(locationCallback)
        } catch (_: Exception) {}
        scope.launch { flushBatches() }
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START = "com.example.wardrive.action.START"
        const val ACTION_STOP = "com.example.wardrive.action.STOP"
        private const val CHANNEL_ID = "wardrive_scan"
        private const val NOTIFICATION_ID = 1
        private const val WIFI_INTERVAL_MS = 10_000L
        private const val BLE_SCAN_WINDOW_MS = 8_000L

        fun start(context: Context) {
            val intent = Intent(context, ScanService::class.java).setAction(ACTION_START)
            if (Build.VERSION.SDK_INT >= 26) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.startService(
                Intent(context, ScanService::class.java).setAction(ACTION_STOP)
            )
        }
    }
}
