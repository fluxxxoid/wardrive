package com.example.wardrive.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query

@Dao
interface WardriveDao {

    @Insert
    suspend fun insertWifi(scan: WifiScan): Long

    @Insert
    suspend fun insertBle(device: BleDevice): Long

    @Insert
    suspend fun insertTrackPoint(point: TrackPoint): Long

    @Insert
    suspend fun insertWifiAll(scans: List<WifiScan>)

    @Insert
    suspend fun insertBleAll(devices: List<BleDevice>)

    @Query("SELECT * FROM wifi_scans ORDER BY timestamp DESC LIMIT :limit")
    suspend fun recentWifi(limit: Int = 500): List<WifiScan>

    @Query("SELECT * FROM ble_devices ORDER BY timestamp DESC LIMIT :limit")
    suspend fun recentBle(limit: Int = 500): List<BleDevice>

    @Query("SELECT * FROM track_points ORDER BY timestamp ASC")
    suspend fun allTrackPoints(): List<TrackPoint>

    @Query("SELECT COUNT(*) FROM wifi_scans")
    suspend fun wifiCount(): Int

    @Query("SELECT COUNT(*) FROM ble_devices")
    suspend fun bleCount(): Int

    @Query("SELECT * FROM wifi_scans WHERE latitude IS NOT NULL")
    suspend fun allWifiWithLocation(): List<WifiScan>

    @Query("SELECT * FROM ble_devices WHERE latitude IS NOT NULL")
    suspend fun allBleWithLocation(): List<BleDevice>

    @Query("DELETE FROM wifi_scans")
    suspend fun clearWifi()

    @Query("DELETE FROM ble_devices")
    suspend fun clearBle()

    @Query("DELETE FROM track_points")
    suspend fun clearTrack()
}
