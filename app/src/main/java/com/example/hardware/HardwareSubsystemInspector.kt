package com.example.hardware

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.display.DisplayManager
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.Vibrator
import android.os.VibratorManager
import android.util.DisplayMetrics
import android.view.Display
import com.example.model.BatteryTelemetry
import com.example.model.CameraSpec
import com.example.model.CheckStatus
import com.example.model.CriticalSignal
import com.example.model.DeviceIdentity
import com.example.model.DiagnosticItem
import com.example.model.DisplayTelemetry
import com.example.model.HardwareSnapshot
import com.example.model.PartCategory
import com.example.model.SensorSpec
import java.util.Locale
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sqrt

object HardwareSubsystemInspector {

    fun scanAll(context: Context): HardwareSnapshot {
        val tamper = SystemTamperInspector.inspect(context)
        val identity = inspectIdentity(context)
        val battery = inspectBattery(context)
        val display = inspectDisplay(context)
        val cameras = inspectCameras(context)
        val sensors = inspectSensors(context)
        val pm = context.packageManager

        val hasBarometer = sensors.any { it.typeName.contains("Pressure", ignoreCase = true) }
        val hasProximity = sensors.any { it.typeName.contains("Proximity", ignoreCase = true) }
        val hasLight = sensors.any { it.typeName.contains("Light", ignoreCase = true) }
        val (hasVibrator, hasAmplitude) = inspectVibrator(context)
        val hasTorch = cameras.any { it.hasFlash }

        val items = mutableListOf<DiagnosticItem>()
        items.addAll(tamper.items)

        // Battery items
        items.add(
            DiagnosticItem(
                id = "bat_health",
                category = PartCategory.BATTERY,
                label = "Battery Health",
                value = "${battery.healthLabel} (${battery.levelPercent}%)",
                status = battery.healthStatus,
                detail = buildString {
                    append("${String.format(Locale.US, "%.1f", battery.temperatureCelsius)}°C • ")
                    append("${battery.voltageMv} mV • ${battery.technology}")
                },
                buyerTip = "Aftermarket batteries sometimes misreport voltage/temp or overheat quickly. Watch voltage drop under load."
            )
        )
        if (battery.cycleCount != null) {
            val cycleStatus = when {
                battery.cycleCount < 350 -> CheckStatus.PASS
                battery.cycleCount < 700 -> CheckStatus.CAUTION
                else -> CheckStatus.ALERT
            }
            items.add(
                DiagnosticItem(
                    id = "bat_cycles",
                    category = PartCategory.BATTERY,
                    label = "Charge Cycle Count",
                    value = "${battery.cycleCount} cycles",
                    status = cycleStatus,
                    detail = "Reported directly by Android BatteryManager.",
                    buyerTip = "Over 500–700 cycles means a heavily used battery. If a 3-year-old phone reports 0–5 cycles, the battery was likely replaced or reset."
                )
            )
        }
        if (battery.designCapacityMah != null && battery.designCapacityMah > 0) {
            items.add(
                DiagnosticItem(
                    id = "bat_design_cap",
                    category = PartCategory.BATTERY,
                    label = "Design Capacity",
                    value = "${battery.designCapacityMah} mAh",
                    status = CheckStatus.INFO,
                    detail = "Factory rated capacity from system power profile.",
                    buyerTip = "Compare this number against the official spec sheet of this exact model."
                )
            )
        }
        if (battery.chargeCounterMah != null && battery.chargeCounterMah > 0) {
            items.add(
                DiagnosticItem(
                    id = "bat_counter",
                    category = PartCategory.BATTERY,
                    label = "Remaining Charge",
                    value = "${battery.chargeCounterMah} mAh",
                    status = CheckStatus.INFO,
                    detail = "Live coulomb counter readout at ${battery.levelPercent}%.",
                    buyerTip = "At 100% charge, compare remaining mAh against Design Capacity to estimate real wear."
                )
            )
        }

        // Display items
        val maxHz = display.supportedRefreshHz.maxOrNull() ?: display.currentRefreshHz
        items.add(
            DiagnosticItem(
                id = "disp_mode",
                category = PartCategory.DISPLAY,
                label = "Display Resolution & Hz",
                value = "${display.widthPx}×${display.heightPx} • ${maxHz.roundToInt()} Hz",
                status = if (maxHz >= 90f) CheckStatus.PASS else CheckStatus.INFO,
                detail = "Active: ${display.currentRefreshHz.roundToInt()} Hz • Modes: ${
                    display.supportedRefreshHz.joinToString(", ") { "${it.roundToInt()}Hz" }
                }",
                buyerTip = "Cheap aftermarket LCDs often lock a 120Hz phone down to 60Hz or show lower resolution and thick bezels."
            )
        )
        items.add(
            DiagnosticItem(
                id = "disp_hdr",
                category = PartCategory.DISPLAY,
                label = "HDR & Wide Color Gamut",
                value = if (display.hdrCapabilities.isEmpty()) "Standard (SDR)" else display.hdrCapabilities.joinToString(", "),
                status = if (display.hdrCapabilities.isNotEmpty() && display.isWideColorGamut) CheckStatus.PASS else CheckStatus.INFO,
                detail = "Wide gamut: ${if (display.isWideColorGamut) "Supported" else "No"} • ${display.densityDpi} dpi (~${
                    String.format(Locale.US, "%.1f", display.approximateDiagonalInches)
                }\")",
                buyerTip = "Flagship OLED panels report HDR10/HLG/Dolby Vision and Wide Color Gamut. Always compare brightness & blacks with the original model."
            )
        )

        // Camera summary
        val rearCount = cameras.count { it.facing == "Rear" }
        val frontCount = cameras.count { it.facing == "Front" }
        val oisCount = cameras.count { it.hasOis }
        val hasLevel3OrFull = cameras.any { it.hardwareLevel == "LEVEL_3" || it.hardwareLevel == "FULL" }
        items.add(
            DiagnosticItem(
                id = "cam_modules",
                category = PartCategory.CAMERAS,
                label = "Camera Modules Found",
                value = "$rearCount Rear • $frontCount Front",
                status = if (cameras.isNotEmpty()) CheckStatus.PASS else CheckStatus.ALERT,
                detail = buildString {
                    append(if (oisCount > 0) "OIS detected ($oisCount) • " else "No OIS reported • ")
                    append(if (hasLevel3OrFull) "FULL/LEVEL_3 pipeline" else "LIMITED/LEGACY pipeline")
                },
                buyerTip = "Clone or badly repaired phones often fail to list ultrawide/telephoto sub-cameras, lose OIS, or drop to LEGACY camera level."
            )
        )

        // Sensor summary
        val missingKey = buildList {
            if (!hasProximity) add("Proximity")
            if (!hasLight) add("Light")
            if (sensors.none { it.typeName.contains("Accelerometer", ignoreCase = true) }) add("Accel")
            if (sensors.none { it.typeName.contains("Gyro", ignoreCase = true) }) add("Gyro")
        }
        items.add(
            DiagnosticItem(
                id = "sensor_suite",
                category = PartCategory.SENSORS,
                label = "Hardware Sensors",
                value = "${sensors.size} Detected",
                status = when {
                    missingKey.isEmpty() -> CheckStatus.PASS
                    missingKey.size == 1 -> CheckStatus.CAUTION
                    else -> CheckStatus.ALERT
                },
                detail = if (missingKey.isEmpty()) {
                    "Core sensors present: Accel, Gyro, Proximity, Light."
                } else {
                    "Not reported: ${missingKey.joinToString(", ")}"
                },
                buyerTip = "Missing Proximity or Ambient Light sensor is a classic clue of a damaged flex cable during screen replacement."
            )
        )

        // System identity & features
        items.add(
            DiagnosticItem(
                id = "sys_soc",
                category = PartCategory.SYSTEM,
                label = "SoC / Platform Board",
                value = identity.socLabel,
                status = CheckStatus.INFO,
                detail = "Board: ${identity.board} • Hardware: ${identity.hardware}",
                buyerTip = "Cross-check the chipset name against the official retail spec sheet to spot fake clone phones."
            )
        )
        items.add(
            DiagnosticItem(
                id = "sys_mem_storage",
                category = PartCategory.SYSTEM,
                label = "RAM & Internal Storage",
                value = "${formatGb(identity.ramTotalGb)} RAM • ${formatGb(identity.storageTotalGb)} Storage",
                status = CheckStatus.INFO,
                detail = "Free: ${formatGb(identity.ramAvailableGb)} RAM • ${formatGb(identity.storageAvailableGb)} Storage",
                buyerTip = "Verify RAM and storage match the box and seller's listing. Fake devices often spoof higher numbers in Settings."
            )
        )
        val hasNfc = pm.hasSystemFeature(PackageManager.FEATURE_NFC)
        val hasFp = pm.hasSystemFeature(PackageManager.FEATURE_FINGERPRINT)
        val hasBle = pm.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)
        items.add(
            DiagnosticItem(
                id = "sys_features",
                category = PartCategory.SYSTEM,
                label = "Biometric & Radio Features",
                value = listOfNotNull(
                    if (hasFp) "Fingerprint" else null,
                    if (hasNfc) "NFC" else null,
                    if (hasBle) "BLE" else null,
                    if (hasBarometer) "Barometer" else null,
                ).joinToString(" • ").ifBlank { "Basic" },
                status = CheckStatus.INFO,
                detail = "Vibrator: ${if (hasVibrator) if (hasAmplitude) "Amplitude/Linear" else "Standard" else "Missing"}",
                buyerTip = "After screen repairs on OLED phones, test fingerprint unlock carefully—aftermarket displays often break under-display readers."
            )
        )
        items.add(
            DiagnosticItem(
                id = "sys_patch",
                category = PartCategory.SYSTEM,
                label = "Android & Security Patch",
                value = "Android ${identity.androidVersion} (API ${identity.sdkInt})",
                status = CheckStatus.INFO,
                detail = "Patch: ${identity.securityPatch} • Bootloader: ${identity.bootloader}",
                buyerTip = "An unusually old security patch on a newer phone can indicate a stalled/unofficial ROM or clone."
            )
        )

        val criticalSignals = listOf(
            CriticalSignal(
                id = "sig_boot",
                title = "Bootloader",
                value = tamper.verifiedBootState.substringBefore(" "),
                subtitle = tamper.verifiedBootState,
                status = tamper.verifiedBootStatus,
            ),
            CriticalSignal(
                id = "sig_widevine",
                title = "Widevine DRM",
                value = tamper.widevineLevel,
                subtitle = if (tamper.widevineLevel == "L1") "HD hardware DRM" else "Check firmware",
                status = tamper.widevineStatus,
            ),
            CriticalSignal(
                id = "sig_keystore",
                title = "HW Keystore",
                value = tamper.keystoreLevel,
                subtitle = if (tamper.keystoreStatus == CheckStatus.PASS) "Secure chip intact" else "Verify board",
                status = tamper.keystoreStatus,
            ),
            CriticalSignal(
                id = "sig_battery",
                title = "Battery",
                value = battery.healthLabel,
                subtitle = battery.cycleCount?.let { "$it cycles • ${battery.levelPercent}%" }
                    ?: "${String.format(Locale.US, "%.1f", battery.temperatureCelsius)}°C • ${battery.voltageMv}mV",
                status = battery.healthStatus,
            ),
        )

        return HardwareSnapshot(
            scannedAtMillis = System.currentTimeMillis(),
            identity = identity,
            criticalSignals = criticalSignals,
            diagnosticItems = items,
            battery = battery,
            display = display,
            cameras = cameras,
            sensors = sensors,
            hasBarometer = hasBarometer,
            hasProximity = hasProximity,
            hasLightSensor = hasLight,
            hasVibrator = hasVibrator,
            hasAmplitudeVibrator = hasAmplitude,
            hasTorch = hasTorch,
            widevineLevel = tamper.widevineLevel,
            verifiedBootState = tamper.verifiedBootState,
            keystoreLevel = tamper.keystoreLevel,
            rootIndicatorFound = tamper.rootIndicatorFound,
        )
    }

    fun inspectBattery(context: Context): BatteryTelemetry {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager

        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val percent = if (level >= 0 && scale > 0) ((level * 100f) / scale).roundToInt() else 0

        val healthInt = intent?.getIntExtra(BatteryManager.EXTRA_HEALTH, BatteryManager.BATTERY_HEALTH_UNKNOWN)
            ?: BatteryManager.BATTERY_HEALTH_UNKNOWN
        val (healthLabel, healthStatus) = when (healthInt) {
            BatteryManager.BATTERY_HEALTH_GOOD -> "Good" to CheckStatus.PASS
            BatteryManager.BATTERY_HEALTH_OVERHEAT -> "Overheat" to CheckStatus.ALERT
            BatteryManager.BATTERY_HEALTH_DEAD -> "Dead" to CheckStatus.ALERT
            BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "Over Volt" to CheckStatus.ALERT
            BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE -> "Failure" to CheckStatus.ALERT
            BatteryManager.BATTERY_HEALTH_COLD -> "Cold" to CheckStatus.CAUTION
            else -> "Unknown" to CheckStatus.INFO
        }

        val tempRaw = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0
        val voltage = intent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0
        val tech = intent?.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY).orEmpty().ifBlank { "Li-ion" }

        val pluggedInt = intent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val plugged = when (pluggedInt) {
            BatteryManager.BATTERY_PLUGGED_AC -> "AC Adapter"
            BatteryManager.BATTERY_PLUGGED_USB -> "USB Port"
            BatteryManager.BATTERY_PLUGGED_WIRELESS -> "Wireless"
            BatteryManager.BATTERY_PLUGGED_DOCK -> "Dock"
            else -> "Unplugged"
        }

        val statusInt = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN)
            ?: BatteryManager.BATTERY_STATUS_UNKNOWN
        val status = when (statusInt) {
            BatteryManager.BATTERY_STATUS_CHARGING -> "Charging"
            BatteryManager.BATTERY_STATUS_DISCHARGING -> "Discharging"
            BatteryManager.BATTERY_STATUS_FULL -> "Full"
            BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "Not Charging"
            else -> "Unknown"
        }

        val currentNow = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
            ?.takeIf { it != Int.MIN_VALUE }
        val chargeCounterMah = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
            ?.takeIf { it > 0 && it != Int.MIN_VALUE }
            ?.let { it / 1000 }

        val cycleCount = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            intent?.getIntExtra(BatteryManager.EXTRA_CYCLE_COUNT, -1)?.takeIf { it >= 0 }
        } else {
            null
        }

        val designCapacity = readDesignBatteryCapacityMah(context)

        return BatteryTelemetry(
            levelPercent = percent,
            healthLabel = healthLabel,
            healthStatus = healthStatus,
            temperatureCelsius = tempRaw / 10f,
            voltageMv = voltage,
            technology = tech,
            pluggedLabel = plugged,
            chargingStatus = status,
            currentNowUa = currentNow,
            chargeCounterMah = chargeCounterMah,
            cycleCount = cycleCount,
            designCapacityMah = designCapacity,
        )
    }

    @SuppressLint("PrivateApi")
    private fun readDesignBatteryCapacityMah(context: Context): Int? {
        return try {
            val clazz = Class.forName("com.android.internal.os.PowerProfile")
            val instance = clazz.getConstructor(Context::class.java).newInstance(context)
            val capacity = clazz.getMethod("getBatteryCapacity").invoke(instance) as? Double
            capacity?.roundToInt()?.takeIf { it in 500..20000 }
        } catch (_: Exception) {
            null
        }
    }

    private fun inspectDisplay(context: Context): DisplayTelemetry {
        val dm = context.getSystemService(DisplayManager::class.java)
        val display = dm?.getDisplay(Display.DEFAULT_DISPLAY)
        val metrics: DisplayMetrics = context.resources.displayMetrics

        val activeMode = display?.mode
        val widthPx = activeMode?.physicalWidth ?: metrics.widthPixels
        val heightPx = activeMode?.physicalHeight ?: metrics.heightPixels
        val currentHz = activeMode?.refreshRate ?: display?.refreshRate ?: 60f

        val supportedHz = display?.supportedModes
            ?.map { (it.refreshRate * 10f).roundToInt() / 10f }
            ?.distinct()
            ?.sorted()
            ?: listOf(currentHz)

        val isWideGamut = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            display?.isWideColorGamut == true
        } else {
            false
        }

        val hdrList: List<String> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && display != null) {
            display.hdrCapabilities?.supportedHdrTypes?.toList()?.mapNotNull { type ->
                when (type) {
                    Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION -> "Dolby Vision"
                    Display.HdrCapabilities.HDR_TYPE_HDR10 -> "HDR10"
                    Display.HdrCapabilities.HDR_TYPE_HDR10_PLUS -> "HDR10+"
                    Display.HdrCapabilities.HDR_TYPE_HLG -> "HLG"
                    else -> null
                }
            }?.distinct().orEmpty()
        } else {
            emptyList()
        }

        val xDpi = metrics.xdpi.takeIf { it > 0f } ?: metrics.densityDpi.toFloat()
        val yDpi = metrics.ydpi.takeIf { it > 0f } ?: metrics.densityDpi.toFloat()
        val diagonal = hypot(widthPx / xDpi.toDouble(), heightPx / yDpi.toDouble())

        return DisplayTelemetry(
            widthPx = widthPx,
            heightPx = heightPx,
            currentRefreshHz = currentHz,
            supportedRefreshHz = supportedHz,
            densityDpi = metrics.densityDpi,
            xDpi = xDpi,
            yDpi = yDpi,
            isWideColorGamut = isWideGamut,
            hdrCapabilities = hdrList,
            approximateDiagonalInches = diagonal,
        )
    }

    private fun inspectCameras(context: Context): List<CameraSpec> {
        val cm = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return emptyList()
        return try {
            cm.cameraIdList.mapNotNull { id ->
                runCatching {
                    val chars = cm.getCameraCharacteristics(id)
                    val facing = when (chars.get(CameraCharacteristics.LENS_FACING)) {
                        CameraCharacteristics.LENS_FACING_BACK -> "Rear"
                        CameraCharacteristics.LENS_FACING_FRONT -> "Front"
                        CameraCharacteristics.LENS_FACING_EXTERNAL -> "External"
                        else -> "Unknown"
                    }
                    val pixelArray = chars.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE)
                    val mp = if (pixelArray != null) {
                        val value = (pixelArray.width.toLong() * pixelArray.height.toLong()) / 1_000_000.0
                        String.format(Locale.US, "%.1f MP", value)
                    } else {
                        "Unknown"
                    }
                    val physSize = chars.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
                    val sensorMm = if (physSize != null) {
                        String.format(Locale.US, "%.2f × %.2f mm", physSize.width, physSize.height)
                    } else {
                        "—"
                    }
                    val focals = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
                    val focalStr = focals?.firstOrNull()?.let { String.format(Locale.US, "%.2f mm", it) } ?: "—"
                    val apertures = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES)
                    val apertureStr = apertures?.firstOrNull()?.let { String.format(Locale.US, "f/%.2f", it) } ?: "—"

                    val hwLevel = when (chars.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)) {
                        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "LEVEL_3"
                        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "FULL"
                        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "LIMITED"
                        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY -> "LEGACY"
                        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL -> "EXTERNAL"
                        else -> "UNKNOWN"
                    }
                    val oisModes = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION)
                    val hasOis = oisModes?.any { it == CameraCharacteristics.LENS_OPTICAL_STABILIZATION_MODE_ON } == true
                    val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                    val caps = chars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
                    val supportsRaw = caps?.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW) == true
                    val physicalIds = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        chars.physicalCameraIds.toList()
                    } else {
                        emptyList()
                    }

                    CameraSpec(
                        id = id,
                        facing = facing,
                        megapixels = mp,
                        sensorSizeMm = sensorMm,
                        focalLengthMm = focalStr,
                        aperture = apertureStr,
                        hardwareLevel = hwLevel,
                        hasOis = hasOis,
                        hasFlash = hasFlash,
                        supportsRaw = supportsRaw,
                        physicalIds = physicalIds,
                    )
                }.getOrNull()
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun inspectSensors(context: Context): List<SensorSpec> {
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return emptyList()
        val keyTypes = setOf(
            Sensor.TYPE_ACCELEROMETER,
            Sensor.TYPE_GYROSCOPE,
            Sensor.TYPE_MAGNETIC_FIELD,
            Sensor.TYPE_PROXIMITY,
            Sensor.TYPE_LIGHT,
            Sensor.TYPE_PRESSURE,
        )
        return sm.getSensorList(Sensor.TYPE_ALL).map { sensor ->
            SensorSpec(
                name = sensor.name.orEmpty().trim().ifBlank { "Unnamed Sensor" },
                vendor = sensor.vendor.orEmpty().trim().ifBlank { "Unknown vendor" },
                typeName = friendlySensorType(sensor.type, sensor.stringType),
                resolution = String.format(Locale.US, "%.4f", sensor.resolution),
                powerMa = String.format(Locale.US, "%.2f mA", sensor.power),
                isKeyHardware = sensor.type in keyTypes,
            )
        }.sortedByDescending { it.isKeyHardware }
    }

    private fun friendlySensorType(type: Int, stringType: String?): String = when (type) {
        Sensor.TYPE_ACCELEROMETER -> "Accelerometer"
        Sensor.TYPE_GYROSCOPE -> "Gyroscope"
        Sensor.TYPE_MAGNETIC_FIELD -> "Magnetometer"
        Sensor.TYPE_PROXIMITY -> "Proximity"
        Sensor.TYPE_LIGHT -> "Ambient Light"
        Sensor.TYPE_PRESSURE -> "Barometer (Pressure)"
        Sensor.TYPE_GRAVITY -> "Gravity"
        Sensor.TYPE_LINEAR_ACCELERATION -> "Linear Acceleration"
        Sensor.TYPE_ROTATION_VECTOR -> "Rotation Vector"
        Sensor.TYPE_STEP_COUNTER -> "Step Counter"
        Sensor.TYPE_STEP_DETECTOR -> "Step Detector"
        Sensor.TYPE_AMBIENT_TEMPERATURE -> "Ambient Temp"
        Sensor.TYPE_RELATIVE_HUMIDITY -> "Humidity"
        else -> stringType?.substringAfterLast('.')
            ?.replace('_', ' ')
            ?.lowercase()
            ?.replaceFirstChar { it.titlecase(Locale.US) }
            ?: "Sensor ($type)"
    }

    private fun inspectVibrator(context: Context): Pair<Boolean, Boolean> {
        val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            vm?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
        val has = vibrator?.hasVibrator() == true
        val amp = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator?.hasAmplitudeControl() == true
        } else {
            false
        }
        return has to amp
    }

    private fun inspectIdentity(context: Context): DeviceIdentity {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(memInfo)

        val statFs = StatFs(Environment.getDataDirectory().path)
        val totalBytes = statFs.totalBytes
        val availBytes = statFs.availableBytes

        val socLabel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            listOf(Build.SOC_MANUFACTURER, Build.SOC_MODEL)
                .filter { it.isNotBlank() && !it.equals("unknown", ignoreCase = true) }
                .joinToString(" ")
                .ifBlank { Build.HARDWARE }
        } else {
            Build.HARDWARE
        }

        val patch = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Build.VERSION.SECURITY_PATCH.ifBlank { "Unknown" }
        } else {
            "Unknown"
        }

        return DeviceIdentity(
            manufacturer = Build.MANUFACTURER.orEmpty().replaceFirstChar { it.titlecase(Locale.US) },
            brand = Build.BRAND.orEmpty().replaceFirstChar { it.titlecase(Locale.US) },
            model = Build.MODEL.orEmpty(),
            device = Build.DEVICE.orEmpty(),
            board = Build.BOARD.orEmpty(),
            hardware = Build.HARDWARE.orEmpty(),
            socLabel = socLabel,
            androidVersion = Build.VERSION.RELEASE.orEmpty(),
            sdkInt = Build.VERSION.SDK_INT,
            securityPatch = patch,
            fingerprint = Build.FINGERPRINT.orEmpty(),
            bootloader = Build.BOOTLOADER.orEmpty().ifBlank { "Unknown" },
            ramTotalGb = memInfo.totalMem / (1024.0 * 1024.0 * 1024.0),
            ramAvailableGb = memInfo.availMem / (1024.0 * 1024.0 * 1024.0),
            storageTotalGb = totalBytes / (1000.0 * 1000.0 * 1000.0),
            storageAvailableGb = availBytes / (1000.0 * 1000.0 * 1000.0),
        )
    }

    private fun formatGb(gb: Double): String {
        return if (gb >= 10.0) {
            "${gb.roundToInt()} GB"
        } else {
            String.format(Locale.US, "%.1f GB", gb)
        }
    }
}
