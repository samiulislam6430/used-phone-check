package com.example.model

enum class CheckStatus {
    PASS,
    CAUTION,
    ALERT,
    INFO,
}

enum class PartCategory(val label: String) {
    ALL("All"),
    SECURITY("Security"),
    BATTERY("Battery"),
    DISPLAY("Display"),
    CAMERAS("Cameras"),
    SENSORS("Sensors"),
    SYSTEM("System"),
}

data class DiagnosticItem(
    val id: String,
    val category: PartCategory,
    val label: String,
    val value: String,
    val status: CheckStatus,
    val detail: String,
    val buyerTip: String,
)

data class CameraSpec(
    val id: String,
    val facing: String,
    val megapixels: String,
    val sensorSizeMm: String,
    val focalLengthMm: String,
    val aperture: String,
    val hardwareLevel: String,
    val hasOis: Boolean,
    val hasFlash: Boolean,
    val supportsRaw: Boolean,
    val physicalIds: List<String>,
)

data class SensorSpec(
    val name: String,
    val vendor: String,
    val typeName: String,
    val resolution: String,
    val powerMa: String,
    val isKeyHardware: Boolean,
)

data class BatteryTelemetry(
    val levelPercent: Int,
    val healthLabel: String,
    val healthStatus: CheckStatus,
    val temperatureCelsius: Float,
    val voltageMv: Int,
    val technology: String,
    val pluggedLabel: String,
    val chargingStatus: String,
    val currentNowUa: Int?,
    val chargeCounterMah: Int?,
    val cycleCount: Int?,
    val designCapacityMah: Int?,
)

data class DisplayTelemetry(
    val widthPx: Int,
    val heightPx: Int,
    val currentRefreshHz: Float,
    val supportedRefreshHz: List<Float>,
    val densityDpi: Int,
    val xDpi: Float,
    val yDpi: Float,
    val isWideColorGamut: Boolean,
    val hdrCapabilities: List<String>,
    val approximateDiagonalInches: Double,
)

data class DeviceIdentity(
    val manufacturer: String,
    val brand: String,
    val model: String,
    val device: String,
    val board: String,
    val hardware: String,
    val socLabel: String,
    val androidVersion: String,
    val sdkInt: Int,
    val securityPatch: String,
    val fingerprint: String,
    val bootloader: String,
    val ramTotalGb: Double,
    val ramAvailableGb: Double,
    val storageTotalGb: Double,
    val storageAvailableGb: Double,
)

data class CriticalSignal(
    val id: String,
    val title: String,
    val value: String,
    val subtitle: String,
    val status: CheckStatus,
)

data class HardwareSnapshot(
    val scannedAtMillis: Long,
    val identity: DeviceIdentity,
    val criticalSignals: List<CriticalSignal>,
    val diagnosticItems: List<DiagnosticItem>,
    val battery: BatteryTelemetry,
    val display: DisplayTelemetry,
    val cameras: List<CameraSpec>,
    val sensors: List<SensorSpec>,
    val hasBarometer: Boolean,
    val hasProximity: Boolean,
    val hasLightSensor: Boolean,
    val hasVibrator: Boolean,
    val hasAmplitudeVibrator: Boolean,
    val hasTorch: Boolean,
    val widevineLevel: String,
    val verifiedBootState: String,
    val keystoreLevel: String,
    val rootIndicatorFound: Boolean,
)

enum class ManualTestId(
    val title: String,
    val subtitle: String,
    val partFocus: String,
) {
    DISPLAY_UNIFORMITY(
        title = "Display Color & Dead Pixels",
        subtitle = "Spot dead pixels, burn-in, tint, or bleed across 6 solid colors",
        partFocus = "Screen Panel",
    ),
    TOUCH_DIGITIZER(
        title = "Touch Grid & Multi-Touch",
        subtitle = "Swipe every tile and test multi-finger response for dead zones",
        partFocus = "Digitizer / Glass",
    ),
    PROXIMITY_LIGHT(
        title = "Proximity & Ambient Light",
        subtitle = "Cover the top earpiece to verify sensors survived past repairs",
        partFocus = "Top Flex / Screen",
    ),
    BAROMETER_SEAL(
        title = "Water-Seal Pressure Test",
        subtitle = "Gently press the screen to check airtight gasket pressure spike",
        partFocus = "Adhesive / Opened?",
    ),
    SPEAKER_AUDIO(
        title = "Speaker & Channel Test",
        subtitle = "Play Left, Right & Stereo tones to detect rattles or muffled output",
        partFocus = "Speaker / Earpiece",
    ),
    VIBRATION_TORCH(
        title = "Haptic Motor & Flash Test",
        subtitle = "Check vibration crispness and rear camera flash response",
        partFocus = "Motor / Flash LED",
    ),
    CPU_GPU_STRESS(
        title = "CPU & GPU Stress Test",
        subtitle = "Heavy multi-core + 3D shader load to catch restarts, throttling, or battery sag",
        partFocus = "SoC / Battery / Thermal",
    ),
}

enum class TestResult {
    UNTESTED,
    PASS,
    FAIL,
    UNSUPPORTED,
}

data class PhysicalChecklistItem(
    val id: String,
    val title: String,
    val hint: String,
    val checked: Boolean = false,
)

data class IntegrityScoreBreakdown(
    val totalScore: Int,
    val verdict: String,
    val verdictStatus: CheckStatus,
    val autoChecksPassed: Int,
    val autoChecksTotal: Int,
    val manualPassed: Int,
    val manualFailed: Int,
    val manualTotal: Int,
    val cautionFlags: Int,
    val alertFlags: Int,
)
