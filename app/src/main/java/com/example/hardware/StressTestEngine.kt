package com.example.hardware

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

enum class StressMode(val label: String) {
    COMBINED("AnTuTu Heat Soak"),
    CPU_ONLY("CPU + RAM Burn"),
    GPU_ONLY("GPU FBO Extreme"),
}

enum class StressDuration(val seconds: Int, val label: String) {
    SHORT(60, "1 min"),
    STANDARD(180, "3 min"),
    HEAVY(300, "5 min"),
    EXTREME(600, "10 min"),
}

data class StressSample(
    val elapsedSeconds: Int,
    val cpuKopsPerSec: Float,
    val memBandwidthMbps: Float,
    val gpuFps: Float,
    val batteryTempC: Float,
    val cpuTempC: Float? = null,
    val cpuTempSource: String? = null,
    val voltageMv: Int,
    val currentUa: Int?,
    val powerDrawMa: Int?,
    val thermalLabel: String,
    val isThermalHigh: Boolean,
    val availableRamMb: Long,
)

data class BenchmarkSummary(
    val cpuScore: Int,
    val gpuScore: Int,
    val memScore: Int,
    val totalScore: Int,
    val tierLabel: String,
    val cpuStabilityPct: Int,
    val gpuStabilityPct: Int,
    val overallStabilityPct: Int,
    val autoPassed: Boolean,
    val verdictTitle: String,
    val verdictReason: String,
)

data class StressCrashMarker(
    val startedAtMillis: Long,
    val modeLabel: String,
    val durationSeconds: Int,
)

object StressCrashGuard {
    private const val PREFS_NAME = "partguard_stress_guard"
    private const val KEY_ACTIVE = "stress_active"
    private const val KEY_STARTED_AT = "stress_started_at"
    private const val KEY_MODE = "stress_mode"
    private const val KEY_DURATION = "stress_duration"

    fun markStarted(context: Context, mode: StressMode, durationSeconds: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ACTIVE, true)
            .putLong(KEY_STARTED_AT, System.currentTimeMillis())
            .putString(KEY_MODE, mode.label)
            .putInt(KEY_DURATION, durationSeconds)
            .apply()
    }

    fun markCompletedCleanly(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ACTIVE, false)
            .remove(KEY_STARTED_AT)
            .remove(KEY_MODE)
            .remove(KEY_DURATION)
            .apply()
    }

    fun consumePreviousCrashMarker(context: Context): StressCrashMarker? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(KEY_ACTIVE, false)) return null
        val startedAt = prefs.getLong(KEY_STARTED_AT, 0L)
        val mode = prefs.getString(KEY_MODE, StressMode.COMBINED.label) ?: StressMode.COMBINED.label
        val duration = prefs.getInt(KEY_DURATION, 180)
        return if (startedAt > 0L) {
            StressCrashMarker(startedAt, mode, duration)
        } else {
            null
        }
    }
}

/**
 * Heavy multi-core SoC & memory heat-soak runner:
 * - Stage 1: 24x24 FP64 matrix multiply (pushes big performance cores & L1/L2 caches)
 * - Stage 2: 160 trig/sqrt ops + SHA-256 & SHA-512 crypto rounds
 * - Stage 3: Streaming 8 MB RAM copy + strided pointer-chase bus saturation (2 MB on low-RAM phones)
 */
class CpuStressRunner {
    private val running = AtomicBoolean(false)
    private val opsCounter = AtomicLong(0L)
    private val bytesCopiedCounter = AtomicLong(0L)
    private val threads = mutableListOf<Thread>()

    val coreCount: Int = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)

    @Volatile
    private var lastSampleTimeMs: Long = 0L

    @Volatile
    private var lastOpsSnapshot: Long = 0L

    @Volatile
    private var lastBytesSnapshot: Long = 0L

    fun start(loadThreads: Int = coreCount, isLowRamDevice: Boolean = false) {
        if (running.getAndSet(true)) return
        opsCounter.set(0L)
        bytesCopiedCounter.set(0L)
        lastSampleTimeMs = SystemClock.elapsedRealtime()
        lastOpsSnapshot = 0L
        lastBytesSnapshot = 0L

        val threadCount = loadThreads.coerceIn(1, 16)
        val bufferSizeBytes = if (isLowRamDevice) 2 * 1024 * 1024 else 8 * 1024 * 1024
        val memChunk = if (isLowRamDevice) 256 * 1024 else 1024 * 1024
        // Shared DRAM footprint avoids OutOfMemoryError on 3GB/4GB phones while thrashing L3/RAM bus
        val sharedMemSrc = ByteArray(bufferSizeBytes) { (it * 31 xor 0x5A).toByte() }
        threads.clear()

        for (workerId in 0 until threadCount) {
            val thread = Thread({
                val sha256 = MessageDigest.getInstance("SHA-256")
                val sha512 = MessageDigest.getInstance("SHA-512")
                val input = ByteArray(128) { (it + workerId * 17).toByte() }

                val matSize = 24
                val a = DoubleArray(matSize * matSize) { (it + workerId + 1) * 0.013 }
                val b = DoubleArray(matSize * matSize) { (it * 3 + workerId + 2) * 0.007 }
                val c = DoubleArray(matSize * matSize)

                val memDst = ByteArray(memChunk)
                var memOffset = (workerId * memChunk) % bufferSizeBytes
                var chaseIdx = (workerId * 97) % (bufferSizeBytes - 1)

                var acc = 1.0001 + workerId * 0.17
                var localOps = 0L
                var localBytes = 0L

                while (running.get()) {
                    // 1. Heavy 24x24 FP64 matrix multiply (13,824 MAC ops/iter)
                    for (r in 0 until matSize) {
                        val rowBase = r * matSize
                        for (col in 0 until matSize) {
                            var sum = 0.0
                            for (k in 0 until matSize) {
                                sum += a[rowBase + k] * b[k * matSize + col]
                            }
                            c[rowBase + col] = sum
                        }
                    }
                    acc += c[(workerId + localOps.toInt()) and 511] * 0.0001
                    if (acc > 10_000.0) acc -= 9_999.0

                    // 2. Heavy Trig + SHA-256 + SHA-512 crypto burn
                    for (i in 0 until 160) {
                        val x = acc + i * 0.0021
                        acc = sqrt(sin(x) * sin(x) + cos(x) * cos(x) + x)
                    }
                    input[0] = (localOps and 0xFF).toByte()
                    input[1] = ((localOps shr 8) and 0xFF).toByte()
                    val h256 = sha256.digest(input)
                    val h512 = sha512.digest(h256)
                    input[2] = h512[0]
                    input[3] = h512[31]

                    // 3. Streaming DRAM bandwidth + strided cache-miss hops across shared 8 MB array
                    System.arraycopy(sharedMemSrc, memOffset, memDst, 0, memChunk)
                    memOffset = (memOffset + memChunk) % bufferSizeBytes
                    localBytes += memChunk.toLong()
                    var mix = 0
                    for (step in 0 until 256) {
                        chaseIdx = (chaseIdx + 4099 + (mix and 0xFF)) % bufferSizeBytes
                        mix += sharedMemSrc[chaseIdx].toInt()
                    }
                    memDst[mix and (memChunk - 1)] = (mix and 0xFF).toByte()

                    localOps += 1L
                    if (localOps and 0x03L == 0L) {
                        opsCounter.addAndGet(4L)
                        bytesCopiedCounter.addAndGet(localBytes)
                        localBytes = 0L
                    }
                }
            }, "PartGuard-Burn-$workerId")
            // Full NORM_PRIORITY engages big performance cores (not stuck on LITTLE cores)
            thread.priority = Thread.NORM_PRIORITY
            thread.isDaemon = true
            thread.start()
            threads.add(thread)
        }
    }

    /**
     * Returns Pair(cpuKopsPerSec, memoryBandwidthMbps) measured over the elapsed window.
     */
    fun pollMetrics(): Pair<Float, Float> {
        if (!running.get()) return 0f to 0f
        val now = SystemClock.elapsedRealtime()
        val elapsedMs = (now - lastSampleTimeMs).coerceAtLeast(1L)

        val currentOps = opsCounter.get()
        val deltaOps = (currentOps - lastOpsSnapshot).coerceAtLeast(0L)
        lastOpsSnapshot = currentOps

        val currentBytes = bytesCopiedCounter.get()
        val deltaBytes = (currentBytes - lastBytesSnapshot).coerceAtLeast(0L)
        lastBytesSnapshot = currentBytes

        lastSampleTimeMs = now

        val kopsPerSec = (deltaOps.toFloat() * 1000f / elapsedMs.toFloat()) / 1000f
        val mbps = (deltaBytes.toFloat() / (1024f * 1024f)) * (1000f / elapsedMs.toFloat())
        return kopsPerSec to mbps
    }

    fun stop() {
        if (!running.getAndSet(false)) return
        threads.forEach { it.interrupt() }
        threads.clear()
    }
}

object StressTelemetrySampler {

    const val THERMAL_SAFETY_LIMIT_C = 47.5f

    // Cached thermal zone discovered on first probe so 1Hz polling avoids rescanning 60+ sysfs dirs
    @Volatile
    private var cpuZoneProbed = false
    @Volatile
    private var cachedCpuZoneTempPath: String? = null
    @Volatile
    private var cachedCpuZoneName: String? = null

    private fun parseThermalTemp(raw: String?): Float? {
        val value = raw?.trim()?.toFloatOrNull() ?: return null
        val tempC = when {
            value > 1000f -> value / 1000f
            value > 150f -> value / 10f
            else -> value
        }
        return if (tempC in 15f..115f) tempC else null
    }

    private fun readTextSafely(path: String): String? = runCatching {
        java.io.File(path).takeIf { it.canRead() }?.readText()?.trim()
    }.getOrNull()

    fun readCpuTempC(): Pair<Float?, String?> {
        cachedCpuZoneTempPath?.let { path ->
            val t = parseThermalTemp(readTextSafely(path))
            if (t != null) return t to cachedCpuZoneName
        }
        if (cpuZoneProbed && cachedCpuZoneTempPath == null) {
            return null to null
        }

        val highKeywords = listOf(
            "mtktscpu", "cpu_therm", "cpu-therm", "cpuss", "cpu-0", "cpu-1",
            "bigcore", "littlecore", "cluster", "tsens_tz_sensor", "ap_ntc", "cpu",
        )
        val mediumKeywords = listOf("soc_therm", "soc", "ap", "skin", "board")
        val skipKeywords = listOf(
            "battery", "batt", "charger", "chg", "usb", "pmic",
            "pa_therm", "mdm", "modem", "quiet", "wifi", "wlan", "cam", "flash",
        )

        var bestPriority = 0
        var bestTemp = -1f
        var bestPath: String? = null
        var bestLabel: String? = null

        for (i in 0..64) {
            val base = "/sys/class/thermal/thermal_zone$i"
            val type = readTextSafely("$base/type")?.lowercase() ?: continue
            if (skipKeywords.any { it in type }) continue
            val priority = when {
                highKeywords.any { it in type } -> 2
                mediumKeywords.any { it in type } -> 1
                else -> 0
            }
            if (priority == 0) continue
            val tempC = parseThermalTemp(readTextSafely("$base/temp")) ?: continue
            if (priority > bestPriority || (priority == bestPriority && tempC > bestTemp)) {
                bestPriority = priority
                bestTemp = tempC
                bestPath = "$base/temp"
                bestLabel = type.take(14)
            }
        }

        cpuZoneProbed = true
        if (bestPath != null && bestTemp > 0f) {
            cachedCpuZoneTempPath = bestPath
            cachedCpuZoneName = bestLabel
            return bestTemp to bestLabel
        }
        return null to null
    }

    fun readThermalStatus(context: Context): Pair<String, Boolean> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return "Standard" to false
        }
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            ?: return "Unknown" to false
        return when (pm.currentThermalStatus) {
            PowerManager.THERMAL_STATUS_NONE -> "Nominal" to false
            PowerManager.THERMAL_STATUS_LIGHT -> "Light" to false
            PowerManager.THERMAL_STATUS_MODERATE -> "Moderate" to false
            PowerManager.THERMAL_STATUS_SEVERE -> "Severe" to true
            PowerManager.THERMAL_STATUS_CRITICAL -> "Critical" to true
            PowerManager.THERMAL_STATUS_EMERGENCY -> "Emergency" to true
            PowerManager.THERMAL_STATUS_SHUTDOWN -> "Shutdown Risk" to true
            else -> "Nominal" to false
        }
    }

    fun readAvailableRamMb(context: Context): Long {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return 0L
        val info = ActivityManager.MemoryInfo()
        am.getMemoryInfo(info)
        return info.availMem / (1024L * 1024L)
    }

    fun sample(
        context: Context,
        elapsedSeconds: Int,
        cpuKopsPerSec: Float,
        memBandwidthMbps: Float,
        gpuFps: Float,
    ): StressSample {
        val battery = HardwareSubsystemInspector.inspectBattery(context)
        val (thermalLabel, thermalHigh) = readThermalStatus(context)
        val (cpuTempC, cpuTempSource) = readCpuTempC()
        // Some OEMs report BATTERY_PROPERTY_CURRENT_NOW in µA, others in mA
        val drawMa = battery.currentNowUa?.let { raw ->
            val mag = abs(raw)
            if (mag > 15_000) mag / 1000 else mag
        }
        return StressSample(
            elapsedSeconds = elapsedSeconds,
            cpuKopsPerSec = cpuKopsPerSec,
            memBandwidthMbps = memBandwidthMbps,
            gpuFps = gpuFps,
            batteryTempC = battery.temperatureCelsius,
            cpuTempC = cpuTempC,
            cpuTempSource = cpuTempSource,
            voltageMv = battery.voltageMv,
            currentUa = battery.currentNowUa,
            powerDrawMa = drawMa,
            thermalLabel = thermalLabel,
            isThermalHigh = thermalHigh || battery.temperatureCelsius >= THERMAL_SAFETY_LIMIT_C,
            availableRamMb = readAvailableRamMb(context),
        )
    }

    fun computeBenchmarkSummary(
        mode: StressMode,
        samples: List<StressSample>,
        widthPx: Int,
        heightPx: Int,
        voltageSagMv: Int,
        stoppedThermal: Boolean,
    ): BenchmarkSummary {
        val active = samples.drop(1)
        val cpuPoints = active.map { it.cpuKopsPerSec }.filter { it > 0f }
        val memPoints = active.map { it.memBandwidthMbps }.filter { it > 0f }
        val fpsPoints = active.map { it.gpuFps }.filter { it > 0.5f }

        val peakCpu = cpuPoints.maxOrNull() ?: 0f
        val avgCpu = if (cpuPoints.isEmpty()) 0f else cpuPoints.average().toFloat()
        val tailCpu = if (cpuPoints.size >= 3) {
            cpuPoints.takeLast((cpuPoints.size / 3).coerceAtLeast(2)).average().toFloat()
        } else {
            avgCpu
        }
        val cpuStability = if (peakCpu > 0f) ((tailCpu / peakCpu) * 100f).toInt().coerceIn(1, 100) else 100

        val peakFps = fpsPoints.maxOrNull() ?: 0f
        val avgFps = if (fpsPoints.isEmpty()) 0f else fpsPoints.average().toFloat()
        val lowFps = if (fpsPoints.size >= 3) {
            fpsPoints.sorted().take((fpsPoints.size / 3).coerceAtLeast(2)).average().toFloat()
        } else {
            avgFps
        }
        val gpuStability = if (peakFps > 0f) ((lowFps / peakFps) * 100f).toInt().coerceIn(1, 100) else 100

        val overallStability = when (mode) {
            StressMode.COMBINED -> ((cpuStability * 0.5f) + (gpuStability * 0.5f)).toInt()
            StressMode.CPU_ONLY -> cpuStability
            StressMode.GPU_ONLY -> gpuStability
        }.coerceIn(0, 100)

        val avgMemMbps = if (memPoints.isEmpty()) 0f else memPoints.average().toFloat()
        val resMegapixels = ((widthPx.toLong() * heightPx.toLong()).toFloat() / 1_000_000f).coerceIn(0.8f, 8.0f)

        // Recalibrated for heavier 24x24 matrix + SHA-512 + offscreen 1280x1280x2 FBO GPU passes
        val cpuScore = (avgCpu * 72_000f).toInt().coerceAtLeast(0)
        val memScore = (avgMemMbps * 20f).toInt().coerceAtLeast(0)
        val gpuScore = (avgFps * resMegapixels * 1_650f).toInt().coerceAtLeast(0)
        val totalScore = cpuScore + gpuScore + memScore

        val tier = when {
            totalScore >= 250_000 -> "Flagship"
            totalScore >= 135_000 -> "Upper Mid-Range"
            totalScore >= 65_000 -> "Mid-Range"
            totalScore > 0 -> "Entry / Budget"
            else -> "Pending"
        }

        val (autoPassed, title, reason) = when {
            stoppedThermal -> Triple(
                false,
                "Thermal Safety Stop",
                "Device hit safe temperature limit (47.5°C). Check cooling/paste or battery health.",
            )
            voltageSagMv >= 280 -> Triple(
                false,
                "High Battery Voltage Sag (-${voltageSagMv} mV)",
                "Steep voltage drop under load indicates a worn or cheap replacement battery that can cause sudden restarts.",
            )
            overallStability < 70 -> Triple(
                false,
                "Heavy Throttling ($overallStability% Stability)",
                "Performance dropped sharply under sustained load. Device may overheat during gaming.",
            )
            else -> Triple(
                true,
                "Stable & Passed ($overallStability% Stability)",
                "No restart, safe voltage sag (-${voltageSagMv} mV), and strong sustained stability under heavy heat soak.",
            )
        }

        return BenchmarkSummary(
            cpuScore = cpuScore,
            gpuScore = gpuScore,
            memScore = memScore,
            totalScore = totalScore,
            tierLabel = tier,
            cpuStabilityPct = cpuStability,
            gpuStabilityPct = gpuStability,
            overallStabilityPct = overallStability,
            autoPassed = autoPassed,
            verdictTitle = title,
            verdictReason = reason,
        )
    }
}
