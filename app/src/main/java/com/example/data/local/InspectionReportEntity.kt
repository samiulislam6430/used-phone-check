package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "inspection_reports")
data class InspectionReportEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val createdAtMillis: Long,
    val deviceTitle: String,
    val socLabel: String,
    val androidVersion: String,
    val integrityScore: Int,
    val verdict: String,
    val verifiedBoot: String,
    val widevineLevel: String,
    val keystoreLevel: String,
    val batterySummary: String,
    val displaySummary: String,
    val cameraSummary: String,
    val sensorCount: Int,
    val manualPassed: Int,
    val manualFailed: Int,
    val manualTotal: Int,
    val checklistDone: Int,
    val checklistTotal: Int,
    val buyerNote: String,
    val fullReportText: String,
)
