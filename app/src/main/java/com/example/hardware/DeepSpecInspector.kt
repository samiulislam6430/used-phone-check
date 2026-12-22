package com.example.hardware

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.TelephonyManager
import com.example.model.CheckStatus
import com.example.model.DeepHardwareSpecs
import com.example.model.DisplayTelemetry
import com.example.model.FeatureCheckItem
import com.example.model.SensorSpec
import java.io.File
import java.util.Locale

/**
 * Inspects low-level hardware specifications (CPU clocks/ABI, RAM DDR type hints,
 * Storage UFS/eMMC hints, Display panel type hints, and essential device features)
 * strictly from real Android APIs, system properties, and readable kernel nodes.
 */
object DeepSpecInspector {

    fun inspect(
        context: Context,
        display: DisplayTelemetry,
        sensors: List<SensorSpec>,
        hasVibrator: Boolean,
        hasTorch: Boolean,
    ): DeepHardwareSpecs {
        val (cpuName, coreCount, clockRangeStr, abiStr) = inspectCpu()
        val (ramTypeLabel, ramDetail) = inspectRamType()
        val (storageTypeLabel, storageDetail) = inspectStorageType()
        val (displayPanelLabel, displayPanelHint, displayPanelVerified) = inspectDisplayPanelType(display)
        val essentials = inspectEssentialFeatures(context, sensors, hasVibrator, hasTorch)

        return DeepHardwareSpecs(
            processorName = cpuName,
            coreCount = coreCount,
            clockSpeedSummary = clockRangeStr,
            architectureAbi = abiStr,
            ramType = ramTypeLabel,
            ramTypeDetail = ramDetail,
            storageType = storageTypeLabel,
            storageTypeDetail = storageDetail,
            displayPanelType = displayPanelLabel,
            displayPanelHint = displayPanelHint,
            displayPanelKernelVerified = displayPanelVerified,
            essentialFeatures = essentials,
        )
    }

    private data class CpuInfo(
        val name: String,
        val cores: Int,
        val clocks: String,
        val abi: String,
    )

    private fun inspectCpu(): CpuInfo {
        val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        val abi = Build.SUPPORTED_ABIS.firstOrNull().orEmpty().ifBlank { "Unknown" }

        val socModel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            listOf(Build.SOC_MANUFACTURER, Build.SOC_MODEL)
                .filter { it.isNotBlank() && !it.equals("unknown", ignoreCase = true) }
                .joinToString(" ")
        } else {
            ""
        }

        val cpuInfoText = readFileSafely("/proc/cpuinfo").orEmpty()
        val hwLine = cpuInfoText.lineSequence()
            .firstOrNull { it.startsWith("Hardware", ignoreCase = true) }
            ?.substringAfter(":")
            ?.trim()
            .orEmpty()
        val modelLine = cpuInfoText.lineSequence()
            .firstOrNull { it.startsWith("model name", ignoreCase = true) }
            ?.substringAfter(":")
            ?.trim()
            .orEmpty()

        val propPlatform = readSystemProperty("ro.board.platform")
        val propChip = readSystemProperty("ro.hardware.chipname")

        val cpuName = listOf(socModel, propChip, hwLine, modelLine, Build.HARDWARE, propPlatform)
            .firstOrNull { it.isNotBlank() && !it.equals("unknown", ignoreCase = true) }
            ?: "Unknown Processor"

        val maxFreqsMhz = (0 until cores).mapNotNull { idx ->
            readFileSafely("/sys/devices/system/cpu/cpu$idx/cpufreq/cpuinfo_max_freq")
                ?.toLongOrNull()
                ?.let { it / 1000L }
                ?.takeIf { it > 100L }
        }
        val clockStr = if (maxFreqsMhz.isNotEmpty()) {
            val minG = maxFreqsMhz.minOrNull()!! / 1000.0
            val maxG = maxFreqsMhz.maxOrNull()!! / 1000.0
            if (maxFreqsMhz.distinct().size > 1) {
                String.format(Locale.US, "%.2f – %.2f GHz", minG, maxG)
            } else {
                String.format(Locale.US, "%.2f GHz max", maxG)
            }
        } else {
            "Clock freq restricted"
        }

        return CpuInfo(cpuName, cores, clockStr, abi)
    }

    private fun inspectRamType(): Pair<String, String> {
        // Real system property probes used by Qualcomm/MediaTek/Exynos/Unisoc builds
        val propCandidates = listOf(
            "ro.boot.ddr_type",
            "ro.vendor.ddr.type",
            "ro.vendor.dram.type",
            "ro.boot.ramtype",
            "ro.config.ddr_type",
        )
        for (prop in propCandidates) {
            val v = readSystemProperty(prop).trim()
            if (v.isNotBlank()) {
                val clean = normalizeRamType(v)
                return clean to "Read from system property ($prop)"
            }
        }

        // Check readable sysfs hints if SELinux permits
        val sysfsCandidates = listOf(
            "/sys/devices/system/memory/ddr_type",
            "/sys/kernel/ddr_info/ddr_type",
            "/sys/class/devfreq/soc:qcom,memlat-cpu0/name",
            "/sys/bus/platform/drivers/ddr_type",
        )
        for (path in sysfsCandidates) {
            val v = readFileSafely(path)?.trim().orEmpty()
            if (v.isNotBlank() && v.contains("ddr", ignoreCase = true)) {
                return normalizeRamType(v) to "Read from kernel node"
            }
        }

        return "Hidden by Android OS" to
            "Android blocks exact LPDDR4X/LPDDR5 type on most retail phones without root. Compare total RAM size against the official spec sheet."
    }

    private fun normalizeRamType(raw: String): String {
        val upper = raw.uppercase(Locale.US)
        return when {
            "LPDDR5X" in upper -> "LPDDR5X"
            "LPDDR5" in upper -> "LPDDR5"
            "LPDDR4X" in upper -> "LPDDR4X"
            "LPDDR4" in upper -> "LPDDR4"
            "LPDDR3" in upper -> "LPDDR3"
            else -> raw
        }
    }

    private fun inspectStorageType(): Pair<String, String> {
        val bootDevice = readSystemProperty("ro.boot.bootdevice").lowercase(Locale.US)
        val storageProp = readSystemProperty("ro.boot.storage_type").lowercase(Locale.US)
        val propHardware = readSystemProperty("ro.hardware.bootdevice").lowercase(Locale.US)
        val combinedProp = "$bootDevice $storageProp $propHardware"

        val ufsModel = readFileSafely("/sys/block/sda/device/model")?.trim()
        val ufsVendor = readFileSafely("/sys/block/sda/device/vendor")?.trim()
        val ufsRev = readFileSafely("/sys/block/sda/device/rev")?.trim()
        val ufsSpec = readFileSafely("/sys/devices/platform/soc/${bootDevice}/spec_version")?.trim()
            ?: readFileSafely("/sys/block/sda/device/spec_version")?.trim()
        val emmcName = readFileSafely("/sys/block/mmcblk0/device/name")?.trim()
        val emmcType = readFileSafely("/sys/block/mmcblk0/device/type")?.trim()
        val mmcExists = runCatching { File("/sys/block/mmcblk0").exists() }.getOrDefault(false)
        val sdaExists = runCatching { File("/sys/block/sda").exists() }.getOrDefault(false)

        val formattedUfsVersion = formatUfsSpec(ufsSpec)

        return when {
            "ufs" in combinedProp || ufsModel != null || (sdaExists && "emmc" !in combinedProp) -> {
                val versionLabel = when {
                    formattedUfsVersion != null -> "UFS $formattedUfsVersion"
                    "ufs4" in combinedProp -> "UFS 4.x"
                    "ufs3" in combinedProp -> "UFS 3.x"
                    "ufs2" in combinedProp -> "UFS 2.x"
                    else -> "UFS (version hidden)"
                }
                val detail = buildString {
                    if (!ufsVendor.isNullOrBlank() || !ufsModel.isNullOrBlank()) {
                        append("Chip: ${listOfNotNull(ufsVendor, ufsModel).joinToString(" ")}")
                        if (!ufsRev.isNullOrBlank()) append(" (rev $ufsRev)")
                    } else if (bootDevice.isNotBlank()) {
                        append("Boot device: $bootDevice")
                    } else {
                        append("Detected via UFS SCSI block node (/sys/block/sda).")
                    }
                }
                versionLabel to detail
            }
            "emmc" in combinedProp || emmcName != null || mmcExists -> {
                val detail = buildString {
                    if (!emmcName.isNullOrBlank()) append("Chip: $emmcName")
                    if (!emmcType.isNullOrBlank()) append(" • Type: $emmcType")
                    if (isEmpty()) append("Detected via MMC block node (/sys/block/mmcblk0).")
                }
                "eMMC" to detail
            }
            "nvme" in combinedProp -> "NVMe" to "Boot device: $bootDevice"
            else -> "Hidden by Android OS" to
                "SELinux blocks direct UFS/eMMC chip nodes on this build. Check sequential storage speed or official model specs."
        }
    }

    private fun formatUfsSpec(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val clean = raw.trim().lowercase(Locale.US).removePrefix("0x")
        return when (clean) {
            "0400", "400" -> "4.0"
            "0410", "410" -> "4.1"
            "0310", "310" -> "3.1"
            "0300", "300" -> "3.0"
            "0220", "220" -> "2.2"
            "0210", "210" -> "2.1"
            "0200", "200" -> "2.0"
            else -> null
        }
    }

    private fun inspectDisplayPanelType(display: DisplayTelemetry): Triple<String, String, Boolean> {
        val sysfsNodes = listOf(
            "/sys/class/lcd/panel/lcd_type",
            "/sys/class/graphics/fb0/name",
            "/sys/class/drm/card0-DSI-1/panel_name",
            "/sys/devices/virtual/graphics/fb0/msm_fb_panel_info",
            "/proc/driver/lcd",
        )
        for (node in sysfsNodes) {
            val content = readFileSafely(node)?.trim().orEmpty()
            if (content.isNotBlank()) {
                val upper = content.uppercase(Locale.US)
                val label = when {
                    "SUPER_AMOLED" in upper || "SAMOLED" in upper -> "Super AMOLED"
                    "AMOLED" in upper -> "AMOLED"
                    "LTPO" in upper -> "LTPO OLED"
                    "OLED" in upper || "POLED" in upper -> "OLED / P-OLED"
                    "IPS" in upper -> "IPS LCD"
                    "TFT" in upper || "LCD" in upper -> "LCD / TFT"
                    else -> null
                }
                if (label != null) {
                    return Triple(
                        label,
                        "Reported by kernel display node ($node). Run the Pure Black screen check to confirm it wasn't swapped with an LCD.",
                        true,
                    )
                }
            }
        }

        // Honest capability-based hint (clearly labeled as NOT guaranteed hardware panel ID)
        val hasHdr = display.hdrCapabilities.isNotEmpty()
        val hasDolbyOrHdr10Plus = display.hdrCapabilities.any {
            it.contains("Dolby", ignoreCase = true) || it.contains("HDR10+", ignoreCase = true)
        }
        return when {
            hasDolbyOrHdr10Plus && display.isWideColorGamut -> Triple(
                "Likely OLED / AMOLED (Hint)",
                "Supports ${display.hdrCapabilities.joinToString(", ")} & Wide Color Gamut. Android hides exact panel names—verify true pitch-black glow in Display Test!",
                false,
            )
            hasHdr && display.isWideColorGamut -> Triple(
                "OLED or High-End IPS (Hint)",
                "Reports HDR (${display.hdrCapabilities.joinToString(", ")}) + Wide Color Gamut. Check pure black in a dark room: OLED glows zero, LCD glows gray.",
                false,
            )
            else -> Triple(
                "Standard / IPS LCD or Unverified",
                "No HDR or Wide Color Gamut reported. Android hides exact AMOLED/IPS model strings—check bezels, viewing angles, and pure-black glow.",
                false,
            )
        }
    }

    private fun inspectEssentialFeatures(
        context: Context,
        sensors: List<SensorSpec>,
        hasVibrator: Boolean,
        hasTorch: Boolean,
    ): List<FeatureCheckItem> {
        val pm = context.packageManager
        val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
        val simCount = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching { tm?.activeModemCount ?: 1 }.getOrDefault(1)
        } else {
            @Suppress("DEPRECATION")
            runCatching { tm?.phoneCount ?: 1 }.getOrDefault(1)
        }

        val hasWifi = pm.hasSystemFeature(PackageManager.FEATURE_WIFI)
        val hasBt = pm.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH)
        val hasBle = pm.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)
        val hasNfc = pm.hasSystemFeature(PackageManager.FEATURE_NFC)
        val hasGps = pm.hasSystemFeature(PackageManager.FEATURE_LOCATION_GPS)
        val hasMic = pm.hasSystemFeature(PackageManager.FEATURE_MICROPHONE)
        val hasFp = pm.hasSystemFeature(PackageManager.FEATURE_FINGERPRINT)
        val hasFace = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            pm.hasSystemFeature(PackageManager.FEATURE_FACE)
        val hasIr = pm.hasSystemFeature(PackageManager.FEATURE_CONSUMER_IR)
        val hasUsbHost = pm.hasSystemFeature(PackageManager.FEATURE_USB_HOST)
        val hasAccel = sensors.any { it.typeName.contains("Accelerometer", ignoreCase = true) }
        val hasGyro = sensors.any { it.typeName.contains("Gyro", ignoreCase = true) }
        val hasMag = sensors.any { it.typeName.contains("Magnetometer", ignoreCase = true) }
        val hasProx = sensors.any { it.typeName.contains("Proximity", ignoreCase = true) }
        val hasLight = sensors.any { it.typeName.contains("Light", ignoreCase = true) }
        val hasBaro = sensors.any { it.typeName.contains("Pressure", ignoreCase = true) }

        return listOf(
            FeatureCheckItem("Wi-Fi Radio", hasWifi, if (hasWifi) "Present" else "Missing", if (hasWifi) CheckStatus.PASS else CheckStatus.ALERT),
            FeatureCheckItem("Bluetooth / BLE", hasBt, if (hasBle) "BT + BLE" else if (hasBt) "Classic" else "Missing", if (hasBt) CheckStatus.PASS else CheckStatus.ALERT),
            FeatureCheckItem("SIM / Cellular", pm.hasSystemFeature(PackageManager.FEATURE_TELEPHONY), "$simCount SIM slot(s)", if (pm.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)) CheckStatus.PASS else CheckStatus.INFO),
            FeatureCheckItem("GPS / Navigation", hasGps, if (hasGps) "Present" else "Missing", if (hasGps) CheckStatus.PASS else CheckStatus.CAUTION),
            FeatureCheckItem("Microphone HW", hasMic, if (hasMic) "Present (test live)" else "Missing", if (hasMic) CheckStatus.PASS else CheckStatus.ALERT),
            FeatureCheckItem("Flash LED", hasTorch, if (hasTorch) "Present" else "Missing", if (hasTorch) CheckStatus.PASS else CheckStatus.CAUTION),
            FeatureCheckItem("Vibration Motor", hasVibrator, if (hasVibrator) "Present" else "Missing", if (hasVibrator) CheckStatus.PASS else CheckStatus.ALERT),
            FeatureCheckItem("Fingerprint Sensor", hasFp, if (hasFp) "Present" else "None", if (hasFp) CheckStatus.PASS else CheckStatus.INFO),
            FeatureCheckItem("NFC", hasNfc, if (hasNfc) "Present" else "None", if (hasNfc) CheckStatus.PASS else CheckStatus.INFO),
            FeatureCheckItem("Face Unlock HW", hasFace, if (hasFace) "Present" else "None", if (hasFace) CheckStatus.PASS else CheckStatus.INFO),
            FeatureCheckItem("USB OTG Host", hasUsbHost, if (hasUsbHost) "Supported" else "No", if (hasUsbHost) CheckStatus.PASS else CheckStatus.INFO),
            FeatureCheckItem("IR Blaster", hasIr, if (hasIr) "Present" else "None", CheckStatus.INFO),
            FeatureCheckItem("Accelerometer", hasAccel, if (hasAccel) "Present" else "Missing", if (hasAccel) CheckStatus.PASS else CheckStatus.ALERT),
            FeatureCheckItem("Gyroscope", hasGyro, if (hasGyro) "Present" else "Missing", if (hasGyro) CheckStatus.PASS else CheckStatus.CAUTION),
            FeatureCheckItem("Magnetometer", hasMag, if (hasMag) "Present" else "Missing", if (hasMag) CheckStatus.PASS else CheckStatus.CAUTION),
            FeatureCheckItem("Proximity Sensor", hasProx, if (hasProx) "Present" else "Missing", if (hasProx) CheckStatus.PASS else CheckStatus.ALERT),
            FeatureCheckItem("Light Sensor", hasLight, if (hasLight) "Present" else "Missing", if (hasLight) CheckStatus.PASS else CheckStatus.CAUTION),
            FeatureCheckItem("Barometer (Seal)", hasBaro, if (hasBaro) "Present" else "N/A", if (hasBaro) CheckStatus.PASS else CheckStatus.INFO),
        )
    }

    private fun readFileSafely(path: String): String? {
        return runCatching {
            val file = File(path)
            if (file.exists() && file.canRead()) file.readText() else null
        }.getOrNull()
    }

    @SuppressLint("PrivateApi")
    private fun readSystemProperty(key: String): String {
        return try {
            val clazz = Class.forName("android.os.SystemProperties")
            val method = clazz.getMethod("get", String::class.java, String::class.java)
            (method.invoke(null, key, "") as? String).orEmpty()
        } catch (_: Exception) {
            ""
        }
    }
}
