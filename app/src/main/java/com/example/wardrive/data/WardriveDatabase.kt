package com.example.wardrive.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [WifiScan::class, BleDevice::class, TrackPoint::class],
    version = 1,
    exportSchema = false
)
abstract class WardriveDatabase : RoomDatabase() {
    abstract fun dao(): WardriveDao

    companion object {
        @Volatile
        private var instance: WardriveDatabase? = null

        fun get(context: Context): WardriveDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    WardriveDatabase::class.java,
                    "wardrive.db"
                ).build().also { instance = it }
            }
    }
}
