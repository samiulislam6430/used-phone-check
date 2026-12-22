package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [InspectionReportEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class PartGuardDatabase : RoomDatabase() {
    abstract fun reportDao(): InspectionReportDao

    companion object {
        @Volatile
        private var INSTANCE: PartGuardDatabase? = null

        fun getInstance(context: Context): PartGuardDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    PartGuardDatabase::class.java,
                    "partguard_reports.db",
                ).build().also { INSTANCE = it }
            }
        }
    }
}
