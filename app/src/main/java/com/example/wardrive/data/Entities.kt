package com.example.wardrive.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "wifi_scans")
data class WifiScan(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long,
    val ssid: String?,
    val bssid: String?,
    val rssi: Int,
    val frequency: Int,
    val capabilities: String?,
    val latitude: Double?,
    val longitude: Double?,
    val altitude: Double?
)

@Entity(tableName = "ble_devices")
data class BleDevice(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long,
    val address: String?,
    val name: String?,
    val rssi: Int,
    val serviceUuids: String?,
    val manufacturerData: String?,
    val latitude: Double?,
    val longitude: Double?,
    val altitude: Double?
)

@Entity(tableName = "track_points")
data class TrackPoint(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long,
    val latitude: Double,
    val longitude: Double,
    val altitude: Double?,
    val speed: Float?,
    val accuracy: Float?
)
