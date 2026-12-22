package com.example.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.InspectionReportEntity
import com.example.data.local.PartGuardDatabase
import com.example.hardware.HardwareSubsystemInspector
import com.example.hardware.StressCrashGuard
import com.example.hardware.StressCrashMarker
import com.example.model.CheckStatus
import com.example.model.HardwareSnapshot
import com.example.model.IntegrityScoreBreakdown
import com.example.model.ManualTestId
import com.example.model.PartCategory
import com.example.model.PhysicalChecklistItem
import com.example.model.TestResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

data class PartGuardUiState(
    val isScanning: Boolean = true,
    val isDarkTheme: Boolean = true,
    val snapshot: HardwareSnapshot? = null,
    val scoreBreakdown: IntegrityScoreBreakdown? = null,
    val selectedCategory: PartCategory = PartCategory.ALL,
    val manualResults: Map<ManualTestId, TestResult> = ManualTestId.entries.associateWith { TestResult.UNTESTED },
    val checklist: List<PhysicalChecklistItem> = defaultChecklist(),
    val activeTest: ManualTestId? = null,
    val savedReports: List<InspectionReportEntity> = emptyList(),
    val honestyExpanded: Boolean = false,
    val previousStressCrash: StressCrashMarker? = null,
)

private fun defaultChecklist(): List<PhysicalChecklistItem> = listOf(
    PhysicalChecklistItem(
        id = "chk_screws",
        title = "Bottom screws & frame gap",
        hint = "Look for stripped screw heads, glue residue, or uneven screen edges.",
    ),
    PhysicalChecklistItem(
        id = "chk_cam_lens",
        title = "Camera lens clarity",
        hint = "Check under bright light for trapped dust, fog, or off-center rings.",
    ),
    PhysicalChecklistItem(
        id = "chk_buttons",
        title = "Power & volume buttons",
        hint = "Press each button—feel for crisp, equal clickiness with no mushiness.",
    ),
    PhysicalChecklistItem(
        id = "chk_usb",
        title = "Charging port grip",
        hint = "Plug in a cable gently; confirm snug fit and stable charging current.",
    ),
    PhysicalChecklistItem(
        id = "chk_imei",
        title = "Box & IMEI match (*#06#)",
        hint = "Compare *#06# IMEI digits against the SIM tray and original box sticker.",
    ),
    PhysicalChecklistItem(
        id = "chk_fingerprint",
        title = "Biometric unlock check",
        hint = "Register a finger/face briefly to confirm aftermarket glass didn't break it.",
    ),
)

class PartGuardViewModel(application: Application) : AndroidViewModel(application) {

    private val reportDao = PartGuardDatabase.getInstance(application).reportDao()

    private val _isScanning = MutableStateFlow(true)
    private val _isDarkTheme = MutableStateFlow(true)
    private val _snapshot = MutableStateFlow<HardwareSnapshot?>(null)
    private val _selectedCategory = MutableStateFlow(PartCategory.ALL)
    private val _manualResults = MutableStateFlow(
        ManualTestId.entries.associateWith { TestResult.UNTESTED }
    )
    private val _checklist = MutableStateFlow(defaultChecklist())
    private val _activeTest = MutableStateFlow<ManualTestId?>(null)
    private val _honestyExpanded = MutableStateFlow(false)
    private val _previousStressCrash = MutableStateFlow(
        StressCrashGuard.consumePreviousCrashMarker(application)
    )

    private val _savedReports = reportDao.observeAllReports()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val uiState: StateFlow<PartGuardUiState> = combine(
        combine(_isScanning, _isDarkTheme, _snapshot, _selectedCategory) { scanning, dark, snap, cat ->
            Quad(scanning, dark, snap, cat)
        },
        combine(_manualResults, _checklist, _activeTest, _honestyExpanded) { results, checks, test, honesty ->
            Quad(results, checks, test, honesty)
        },
        combine(_savedReports, _previousStressCrash) { reports, crash -> reports to crash },
    ) { left, right, reportsPair ->
        val snap = left.third
        val results = right.first
        PartGuardUiState(
            isScanning = left.first,
            isDarkTheme = left.second,
            snapshot = snap,
            scoreBreakdown = snap?.let { computeScore(it, results) },
            selectedCategory = left.fourth,
            manualResults = results,
            checklist = right.second,
            activeTest = right.third,
            savedReports = reportsPair.first,
            honestyExpanded = right.fourth,
            previousStressCrash = reportsPair.second,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PartGuardUiState())

    init {
        runFullScan()
    }

    fun runFullScan() {
        viewModelScope.launch {
            _isScanning.value = true
            val result = withContext(Dispatchers.Default) {
                HardwareSubsystemInspector.scanAll(getApplication())
            }
            _snapshot.value = result
            _manualResults.update { current ->
                current.toMutableMap().apply {
                    if (!result.hasBarometer && this[ManualTestId.BAROMETER_SEAL] == TestResult.UNTESTED) {
                        this[ManualTestId.BAROMETER_SEAL] = TestResult.UNSUPPORTED
                    }
                }
            }
            _isScanning.value = false
        }
    }

    fun refreshBatteryOnly() {
        val currentSnap = _snapshot.value ?: return
        viewModelScope.launch(Dispatchers.Default) {
            val freshBattery = HardwareSubsystemInspector.inspectBattery(getApplication())
            _snapshot.value = currentSnap.copy(battery = freshBattery)
        }
    }

    fun toggleTheme() {
        _isDarkTheme.update { !it }
    }

    fun selectCategory(category: PartCategory) {
        _selectedCategory.value = category
    }

    fun toggleHonestyExpanded() {
        _honestyExpanded.update { !it }
    }

    fun dismissStressCrashWarning() {
        StressCrashGuard.markCompletedCleanly(getApplication())
        _previousStressCrash.value = null
    }

    fun openTest(testId: ManualTestId) {
        _activeTest.value = testId
    }

    fun closeTest() {
        _activeTest.value = null
    }

    fun recordTestResult(testId: ManualTestId, result: TestResult, closeOverlay: Boolean = true) {
        _manualResults.update { it + (testId to result) }
        if (closeOverlay) {
            _activeTest.value = null
        }
    }

    fun toggleChecklistItem(id: String) {
        _checklist.update { list ->
            list.map { if (it.id == id) it.copy(checked = !it.checked) else it }
        }
    }

    fun resetManualChecks() {
        val hasBarometer = _snapshot.value?.hasBarometer == true
        _manualResults.value = ManualTestId.entries.associateWith { testId ->
            if (testId == ManualTestId.BAROMETER_SEAL && !hasBarometer) {
                TestResult.UNSUPPORTED
            } else {
                TestResult.UNTESTED
            }
        }
        _checklist.value = defaultChecklist()
    }

    fun saveCurrentReport(note: String, onSaved: () -> Unit) {
        val snap = _snapshot.value ?: return
        val score = computeScore(snap, _manualResults.value)
        val results = _manualResults.value
        val checks = _checklist.value
        val cleanNote = note.trim()

        val reportText = buildShareableReport(snap, score, results, checks, cleanNote)
        val deviceTitle = "${snap.identity.brand} ${snap.identity.model}".trim()
        val maxHz = snap.display.supportedRefreshHz.maxOrNull()?.roundToInt() ?: 60

        val entity = InspectionReportEntity(
            createdAtMillis = System.currentTimeMillis(),
            deviceTitle = deviceTitle,
            socLabel = snap.identity.socLabel,
            androidVersion = "Android ${snap.identity.androidVersion} (API ${snap.identity.sdkInt})",
            integrityScore = score.totalScore,
            verdict = score.verdict,
            verifiedBoot = snap.verifiedBootState,
            widevineLevel = snap.widevineLevel,
            keystoreLevel = snap.keystoreLevel,
            batterySummary = "${snap.battery.healthLabel} • ${snap.battery.levelPercent}% • ${
                String.format(Locale.US, "%.1f", snap.battery.temperatureCelsius)
            }°C${snap.battery.cycleCount?.let { " • $it cyc" } ?: ""}",
            displaySummary = "${snap.display.widthPx}×${snap.display.heightPx} • ${maxHz}Hz",
            cameraSummary = "${snap.cameras.count { !it.facing.startsWith("Front", ignoreCase = true) }} Rear / ${snap.cameras.count { it.facing.startsWith("Front", ignoreCase = true) }} Front",
            sensorCount = snap.sensors.size,
            manualPassed = score.manualPassed,
            manualFailed = score.manualFailed,
            manualTotal = score.manualTotal,
            checklistDone = checks.count { it.checked },
            checklistTotal = checks.size,
            buyerNote = cleanNote,
            fullReportText = reportText,
        )

        viewModelScope.launch(Dispatchers.IO) {
            reportDao.insertReport(entity)
            withContext(Dispatchers.Main) {
                onSaved()
            }
        }
    }

    fun deleteReport(reportId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            reportDao.deleteReportById(reportId)
        }
    }

    private fun computeScore(
        snapshot: HardwareSnapshot,
        manualResults: Map<ManualTestId, TestResult>,
    ): IntegrityScoreBreakdown {
        val scorableAuto = snapshot.diagnosticItems.filter { it.status != CheckStatus.INFO }
        val autoPassed = scorableAuto.count { it.status == CheckStatus.PASS }
        val cautions = scorableAuto.count { it.status == CheckStatus.CAUTION }
        val alerts = scorableAuto.count { it.status == CheckStatus.ALERT }

        val autoRatio = if (scorableAuto.isEmpty()) {
            0.75
        } else {
            val pts = scorableAuto.sumOf {
                when (it.status) {
                    CheckStatus.PASS -> 1.0
                    CheckStatus.CAUTION -> 0.5
                    CheckStatus.ALERT -> 0.0
                    CheckStatus.INFO -> 0.0
                }
            }
            pts / scorableAuto.size
        }

        val supportedManual = manualResults.entries.filter { it.value != TestResult.UNSUPPORTED }
        val manualPassed = supportedManual.count { it.value == TestResult.PASS }
        val manualFailed = supportedManual.count { it.value == TestResult.FAIL }
        val manualTested = manualPassed + manualFailed

        val scoreDouble = if (manualTested == 0) {
            autoRatio * 100.0
        } else {
            val manualRatio = manualPassed.toDouble() / manualTested.toDouble()
            (autoRatio * 65.0) + (manualRatio * 35.0)
        }

        val totalScore = scoreDouble.roundToInt().coerceIn(0, 100)
        val (verdict, verdictStatus) = when {
            alerts > 0 || manualFailed > 0 || totalScore < 65 -> "Inspect Carefully" to CheckStatus.ALERT
            cautions > 0 || totalScore < 85 -> "Minor Flags Found" to CheckStatus.CAUTION
            else -> "Strong Integrity" to CheckStatus.PASS
        }

        return IntegrityScoreBreakdown(
            totalScore = totalScore,
            verdict = verdict,
            verdictStatus = verdictStatus,
            autoChecksPassed = autoPassed,
            autoChecksTotal = scorableAuto.size,
            manualPassed = manualPassed,
            manualFailed = manualFailed,
            manualTotal = supportedManual.size,
            cautionFlags = cautions,
            alertFlags = alerts,
        )
    }

    private fun buildShareableReport(
        snap: HardwareSnapshot,
        score: IntegrityScoreBreakdown,
        results: Map<ManualTestId, TestResult>,
        checks: List<PhysicalChecklistItem>,
        note: String,
    ): String {
        val date = SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.getDefault())
            .format(Date(snap.scannedAtMillis))
        val sb = StringBuilder()
        sb.appendLine("PartGuard Hardware Inspection Report")
        sb.appendLine("Date: $date")
        sb.appendLine("Device: ${snap.identity.brand} ${snap.identity.model} (${snap.identity.device})")
        sb.appendLine("Chipset: ${snap.identity.socLabel}")
        sb.appendLine("Android: ${snap.identity.androidVersion} (API ${snap.identity.sdkInt}) • Patch ${snap.identity.securityPatch}")
        sb.appendLine("Score: ${score.totalScore}/100 — ${score.verdict}")
        sb.appendLine()
        sb.appendLine("Critical Signals:")
        sb.appendLine("• Verified Boot: ${snap.verifiedBootState}")
        sb.appendLine("• Widevine DRM: ${snap.widevineLevel}")
        sb.appendLine("• Hardware Keystore: ${snap.keystoreLevel}")
        sb.appendLine("• Root Check: ${if (snap.rootIndicatorFound) "Indicators Found" else "Clean"}")
        sb.appendLine("• Battery: ${snap.battery.healthLabel}, ${snap.battery.levelPercent}%, ${snap.battery.voltageMv} mV, ${snap.battery.temperatureCelsius}°C")
        sb.appendLine("• Display: ${snap.display.widthPx}x${snap.display.heightPx} (${snap.display.supportedRefreshHz.maxOrNull()?.roundToInt() ?: 60}Hz)")
        sb.appendLine("• Cameras: ${snap.cameras.count { !it.facing.startsWith("Front", ignoreCase = true) }} Rear / ${snap.cameras.count { it.facing.startsWith("Front", ignoreCase = true) }} Front")
        sb.appendLine("• Sensors: ${snap.sensors.size} detected")
        sb.appendLine()
        sb.appendLine("Hands-On Buyer Tests:")
        ManualTestId.entries.forEach { id ->
            val r = results[id] ?: TestResult.UNTESTED
            sb.appendLine("• ${id.title}: ${r.name}")
        }
        sb.appendLine()
        sb.appendLine("Physical Checklist (${checks.count { it.checked }}/${checks.size}):")
        checks.forEach { item ->
            sb.appendLine("${if (item.checked) "[x]" else "[ ]"} ${item.title}")
        }
        if (note.isNotBlank()) {
            sb.appendLine()
            sb.appendLine("Buyer Note: $note")
        }
        sb.appendLine()
        sb.appendLine("Note: Software cannot read factory part serial pairing on Android. Always combine this report with physical inspection.")
        return sb.toString()
    }

    private data class Quad<A, B, C, D>(
        val first: A,
        val second: B,
        val third: C,
        val fourth: D,
    )
}
