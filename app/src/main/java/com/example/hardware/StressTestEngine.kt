package com.example.hardware

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

enum class StressMode(val label: String) {
    COMBINED("CPU + GPU + RAM"),
    CPU_ONLY("CPU + RAM"),
    GPU_ONLY("GPU Extreme"),
}

enum class StressDuration(val seconds: Int, val label: String) {
    QUICK(30, "30s"),
    STANDARD(60, "60s"),
    HEAVY(120, "120s"),
}

data class StressSample(
    val elapsedSeconds: Int,
    val cpuKopsPerSec: Float,
    val memBandwidthMbps: Float,
    val gpuFps: Float,
    val batteryTempC: Float,
    val voltageMv: Int,
    val currentUa: Int?,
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
        val duration = prefs.getInt(KEY_DURATION, 60)
        return if (startedAt > 0L) {
            StressCrashMarker(startedAt, mode, duration)
        } else {
            null
        }
    }
}

/**
 * Heavy multi-core SoC & memory benchmark runner:
 * - Stage 1: 12x12 floating-point matrix multiplication
 * - Stage 2: SHA-256 integer/crypto hashing
 * - Stage 3: Streaming RAM copy bandwidth stress (2 MB buffer per worker)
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
        // Smaller RAM buffer on low-RAM phones to avoid OOM while still stressing cache/RAM
        val bufferSizeBytes = if (isLowRamDevice) 512 * 1024 else 2 * 1024 * 1024
        threads.clear()

        for (workerId in 0 until threadCount) {
            val thread = Thread({
                val digest = MessageDigest.getInstance("SHA-256")
                val input = ByteArray(128) { (it + workerId * 17).toByte() }
                val matSize = 12
                val a = DoubleArray(matSize * matSize) { (it + workerId + 1) * 0.013 }
                val b = DoubleArray(matSize * matSize) { (it * 3 + workerId + 2) * 0.007 }
                val c = DoubleArray(matSize * matSize)

                val memSrc = ByteArray(bufferSizeBytes) { (it xor workerId).toByte() }
                val memDst = ByteArray(bufferSizeBytes)
                val memChunk = if (isLowRamDevice) 128 * 1024 else 512 * 1024
                var memOffset = 0

                var acc = 1.0001 + workerId * 0.17
                var localOps = 0L
                var localBytes = 0L

                while (running.get()) {
                    // 1. Real 12x12 FP64 matrix multiply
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
                    acc += c[workerId % c.size] * 0.0001
                    if (acc > 10_000.0) acc -= 9_999.0

                    // 2. Trig + Crypto SHA-256 mix
                    for (i in 0 until 80) {
                        val x = acc + i * 0.0021
                        acc = sqrt(sin(x) * sin(x) + cos(x) * cos(x) + x)
                    }
                    input[0] = (localOps and 0xFF).toByte()
                    input[1] = ((localOps shr 8) and 0xFF).toByte()
                    val hash = digest.digest(input)
                    input[2] = hash[0]
                    input[3] = hash[15]

                    // 3. Streaming RAM copy bandwidth
                    System.arraycopy(memSrc, memOffset, memDst, memOffset, memChunk)
                    memOffset = (memOffset + memChunk) % bufferSizeBytes
                    localBytes += memChunk.toLong()

                    localOps += 1L
                    if (localOps and 0x07L == 0L) {
                        opsCounter.addAndGet(8L)
                        bytesCopiedCounter.addAndGet(localBytes)
                        localBytes = 0L
                    }
                }
            }, "PartGuard-Bench-$workerId")
            // NORM_PRIORITY - 1 puts serious load on all cores while leaving UI thread snappy
            thread.priority = (Thread.NORM_PRIORITY - 1).coerceAtLeast(Thread.MIN_PRIORITY + 1)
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
        return StressSample(
            elapsedSeconds = elapsedSeconds,
            cpuKopsPerSec = cpuKopsPerSec,
            memBandwidthMbps = memBandwidthMbps,
            gpuFps = gpuFps,
            batteryTempC = battery.temperatureCelsius,
            voltageMv = battery.voltageMv,
            currentUa = battery.currentNowUa,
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
        val tailCpu = if (cpuPoints.size >= 3) cpuPoints.takeLast((cpuPoints.size / 3).coerceAtLeast(2)).average().toFloat() else avgCpu
        val cpuStability = if (peakCpu > 0f) ((tailCpu / peakCpu) * 100f).toInt().coerceIn(1, 100) else 100

        val peakFps = fpsPoints.maxOrNull() ?: 0f
        val avgFps = if (fpsPoints.isEmpty()) 0f else fpsPoints.average().toFloat()
        val lowFps = if (fpsPoints.size >= 3) fpsPoints.sorted().take((fpsPoints.size / 3).coerceAtLeast(2)).average().toFloat() else avgFps
        val gpuStability = if (peakFps > 0f) ((lowFps / peakFps) * 100f).toInt().coerceIn(1, 100) else 100

        val overallStability = when (mode) {
            StressMode.COMBINED -> ((cpuStability * 0.5f) + (gpuStability * 0.5f)).toInt()
            StressMode.CPU_ONLY -> cpuStability
            StressMode.GPU_ONLY -> gpuStability
        }.coerceIn(0, 100)

        val avgMemMbps = if (memPoints.isEmpty()) 0f else memPoints.average().toFloat()
        val resMegapixels = ((widthPx.toLong() * heightPx.toLong()).toFloat() / 1_000_000f).coerceIn(0.8f, 8.0f)

        // PartGuard deterministic benchmark scale (for comparing used phones side-by-side)
        val cpuScore = (avgCpu * 14500f).toInt().coerceAtLeast(0)
        val memScore = (avgMemMbps * 18f).toInt().coerceAtLeast(0)
        val gpuScore = (avgFps * resMegapixels * 480f).toInt().coerceAtLeast(0)
        val totalScore = cpuScore + gpuScore + memScore

        val tier = when {
            totalScore >= 220_000 -> "Flagship"
            totalScore >= 120_000 -> "Upper Mid-Range"
            totalScore >= 60_000 -> "Mid-Range"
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
                "No restart, safe voltage sag (-${voltageSagMv} mV), and strong sustained stability under heavy load.",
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
