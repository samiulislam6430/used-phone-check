package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface InspectionReportDao {
    @Query("SELECT * FROM inspection_reports ORDER BY createdAtMillis DESC")
    fun observeAllReports(): Flow<List<InspectionReportEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertReport(report: InspectionReportEntity): Long

    @Query("DELETE FROM inspection_reports WHERE id = :reportId")
    suspend fun deleteReportById(reportId: Long)
}
