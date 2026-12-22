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
    COMBINED("CPU + GPU"),
    CPU_ONLY("CPU Only"),
    GPU_ONLY("GPU Only"),
}

enum class StressDuration(val seconds: Int, val label: String) {
    QUICK(30, "30s"),
    STANDARD(60, "60s"),
    HEAVY(120, "120s"),
}

data class StressSample(
    val elapsedSeconds: Int,
    val cpuKopsPerSec: Float,
    val gpuFps: Float,
    val batteryTempC: Float,
    val voltageMv: Int,
    val currentUa: Int?,
    val thermalLabel: String,
    val isThermalHigh: Boolean,
    val availableRamMb: Long,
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
 * Genuine multi-core CPU workload runner (FP64 trig/sqrt + SHA-256 hashing)
 * with live throughput counting and safe cooperative cancellation.
 */
class CpuStressRunner {
    private val running = AtomicBoolean(false)
    private val opsCounter = AtomicLong(0L)
    private val threads = mutableListOf<Thread>()

    val coreCount: Int = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)

    @Volatile
    private var lastSampleTimeMs: Long = 0L

    @Volatile
    private var lastOpsSnapshot: Long = 0L

    fun start(loadThreads: Int = coreCount) {
        if (running.getAndSet(true)) return
        opsCounter.set(0L)
        lastSampleTimeMs = SystemClock.elapsedRealtime()
        lastOpsSnapshot = 0L

        val threadCount = loadThreads.coerceIn(1, 16)
        threads.clear()

        for (workerId in 0 until threadCount) {
            val thread = Thread({
                val digest = MessageDigest.getInstance("SHA-256")
                val input = ByteArray(64) { (it + workerId * 13).toByte() }
                var acc = 1.0001 + workerId * 0.17
                var localOps = 0L

                while (running.get()) {
                    // Mixed FP64 ALU + trigonometric load
                    for (i in 0 until 200) {
                        val x = acc + i * 0.0013
                        acc = sqrt(sin(x) * sin(x) + cos(x) * cos(x) + x)
                        if (acc > 10_000.0) acc -= 9_999.0
                    }
                    // Cryptographic hash load to stress integer & cache pipelines
                    input[0] = (localOps and 0xFF).toByte()
                    input[1] = ((localOps shr 8) and 0xFF).toByte()
                    val hash = digest.digest(input)
                    input[2] = hash[0]

                    localOps += 1L
                    if (localOps and 0x1FL == 0L) {
                        opsCounter.addAndGet(32L)
                    }
                }
            }, "PartGuard-CPU-$workerId")
            // Keep UI & Stop button responsive even on low-end quad-core devices
            thread.priority = Thread.MIN_PRIORITY + 1
            thread.isDaemon = true
            thread.start()
            threads.add(thread)
        }
    }

    /**
     * Returns real measured kilo-iterations per second since previous call.
     */
    fun pollThroughputKopsPerSec(): Float {
        if (!running.get()) return 0f
        val now = SystemClock.elapsedRealtime()
        val currentOps = opsCounter.get()
        val elapsedMs = (now - lastSampleTimeMs).coerceAtLeast(1L)
        val deltaOps = (currentOps - lastOpsSnapshot).coerceAtLeast(0L)
        lastSampleTimeMs = now
        lastOpsSnapshot = currentOps
        return (deltaOps.toFloat() * 1000f / elapsedMs.toFloat()) / 1000f
    }

    fun stop() {
        if (!running.getAndSet(false)) return
        threads.forEach { it.interrupt() }
        threads.clear()
    }
}

object StressTelemetrySampler {

    const val THERMAL_SAFETY_LIMIT_C = 46.0f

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
        gpuFps: Float,
    ): StressSample {
        val battery = HardwareSubsystemInspector.inspectBattery(context)
        val (thermalLabel, thermalHigh) = readThermalStatus(context)
        return StressSample(
            elapsedSeconds = elapsedSeconds,
            cpuKopsPerSec = cpuKopsPerSec,
            gpuFps = gpuFps,
            batteryTempC = battery.temperatureCelsius,
            voltageMv = battery.voltageMv,
            currentUa = battery.currentNowUa,
            thermalLabel = thermalLabel,
            isThermalHigh = thermalHigh || battery.temperatureCelsius >= THERMAL_SAFETY_LIMIT_C,
            availableRamMb = readAvailableRamMb(context),
        )
    }
}
