package com.example.hardware

import android.content.Context
import android.os.StatFs
import android.os.SystemClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import kotlin.math.roundToInt
import kotlin.random.Random

enum class StorageBenchPhase(val label: String) {
    IDLE("Ready"),
    SEQ_WRITE("Sequential Write (fsync)"),
    SEQ_READ("Sequential Read"),
    RANDOM_WRITE("Random 4KB Write"),
    RANDOM_READ("Random 4KB Read"),
    DONE("Completed"),
}

data class StorageSpeedResult(
    val testFileSizeMb: Int,
    val seqWriteMbps: Float,
    val seqWriteMinMbps: Float,
    val seqWriteMaxMbps: Float,
    val seqReadMbps: Float,
    val randWriteMbps: Float,
    val randWriteIops: Int,
    val randReadMbps: Float,
    val randReadIops: Int,
    val estimatedTier: String,
    val autoPassed: Boolean,
    val verdictTitle: String,
    val verdictReason: String,
    val isBorderline: Boolean,
)

/**
 * Genuine internal flash storage benchmark using a temporary file inside cacheDir.
 * Measures sustained per-chunk fsync write speed (discarding the initial burst window and taking
 * the median to reduce run-to-run jitter), uses O_DSYNC ("rwd") for real uncached random 4KB
 * writes, and deletes the temp file immediately in finally.
 */
object StorageSpeedTester {

    private fun medianOf(values: List<Float>): Float {
        if (values.isEmpty()) return 0f
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2f
    }

    suspend fun runBenchmark(
        context: Context,
        onProgress: (phase: StorageBenchPhase, fraction: Float, liveMbps: Float) -> Unit,
    ): StorageSpeedResult = withContext(Dispatchers.IO) {
        suspend fun report(p: StorageBenchPhase, f: Float, speed: Float) {
            withContext(Dispatchers.Main) { onProgress(p, f, speed) }
        }
        val cacheDir = context.cacheDir
        val freeMb = runCatching {
            StatFs(cacheDir.path).availableBytes / (1024L * 1024L)
        }.getOrDefault(512L)

        // Adaptive file size so sustained writes outlast small DRAM/SLC burst buffers
        val fileMb = when {
            freeMb >= 2048L -> 256
            freeMb >= 1024L -> 128
            freeMb >= 384L -> 64
            freeMb >= 160L -> 32
            else -> throw IllegalStateException("Not enough free storage (need at least 160 MB free).")
        }
        val totalBytes = fileMb.toLong() * 1024L * 1024L
        val chunkSize = 1024 * 1024 // 1 MB chunk
        val buffer = ByteArray(chunkSize)
        Random(42L).nextBytes(buffer)

        val tempFile = File(cacheDir, "partguard_io_bench.tmp")
        if (tempFile.exists()) tempFile.delete()

        var seqWriteMbps = 0f
        var seqWriteMinMbps = 0f
        var seqWriteMaxMbps = 0f
        var seqReadMbps = 0f
        var randWriteMbps = 0f
        var randWriteIops = 0
        var randReadMbps = 0f
        var randReadIops = 0

        try {
            // 1. Sustained Sequential Write with 8 MB fsync windows; discard initial 25% warmup burst
            report(StorageBenchPhase.SEQ_WRITE, 0.02f, 0f)
            val syncEveryMb = 8
            val syncEveryBytes = syncEveryMb.toLong() * 1024L * 1024L
            val allChunkSpeeds = mutableListOf<Float>()
            val writeOverallStart = SystemClock.elapsedRealtimeNanos()

            FileOutputStream(tempFile).use { fos ->
                val fd = fos.fd
                var written = 0L
                var sinceSync = 0L
                var windowStart = SystemClock.elapsedRealtimeNanos()

                while (written < totalBytes) {
                    val mbIndex = (written shr 20).toInt()
                    // Vary multiple positions so controllers cannot deduplicate/compress blocks
                    buffer[0] = mbIndex.toByte()
                    buffer[chunkSize / 2] = (mbIndex * 73 xor 0x3C).toByte()
                    buffer[chunkSize - 1] = (mbIndex xor 0x5A).toByte()
                    fos.write(buffer, 0, chunkSize)
                    written += chunkSize
                    sinceSync += chunkSize
                    if (sinceSync >= syncEveryBytes) {
                        fos.flush()
                        fd.sync()
                        val now = SystemClock.elapsedRealtimeNanos()
                        val windowSec = ((now - windowStart) / 1e9).coerceAtLeast(0.001)
                        val chunkMbps = ((sinceSync / (1024.0 * 1024.0)) / windowSec).toFloat()
                        allChunkSpeeds.add(chunkMbps)
                        sinceSync = 0L
                        windowStart = now

                        val frac = (written.toFloat() / totalBytes.toFloat()) * 0.42f
                        report(StorageBenchPhase.SEQ_WRITE, frac, chunkMbps)
                    }
                }
                if (sinceSync > 0L) {
                    fos.flush()
                    fd.sync()
                    val windowSec = ((SystemClock.elapsedRealtimeNanos() - windowStart) / 1e9).coerceAtLeast(0.001)
                    allChunkSpeeds.add(((sinceSync / (1024.0 * 1024.0)) / windowSec).toFloat())
                }
            }

            val overallWriteSec = ((SystemClock.elapsedRealtimeNanos() - writeOverallStart) / 1e9).coerceAtLeast(0.001)
            val fallbackWriteMbps = ((totalBytes / (1024.0 * 1024.0)) / overallWriteSec).toFloat()
            // Discard first 25% of windows to filter out initial DRAM/SLC cache burst
            val warmupSkip = (allChunkSpeeds.size / 4).coerceAtMost((allChunkSpeeds.size - 1).coerceAtLeast(0))
            val steadySamples = if (allChunkSpeeds.size > warmupSkip) {
                allChunkSpeeds.subList(warmupSkip, allChunkSpeeds.size)
            } else {
                allChunkSpeeds
            }
            seqWriteMbps = if (steadySamples.isNotEmpty()) medianOf(steadySamples) else fallbackWriteMbps
            seqWriteMinMbps = steadySamples.minOrNull() ?: seqWriteMbps
            seqWriteMaxMbps = steadySamples.maxOrNull() ?: seqWriteMbps

            // 2. Sequential Read (note: Android page cache often serves recently written data from RAM)
            report(StorageBenchPhase.SEQ_READ, 0.44f, 0f)
            val readBuf = ByteArray(chunkSize)
            val readStart = SystemClock.elapsedRealtimeNanos()
            var readTotal = 0L
            var checksum = 0
            FileInputStream(tempFile).use { fis ->
                var stepCount = 0
                while (true) {
                    val n = fis.read(readBuf)
                    if (n <= 0) break
                    checksum += readBuf[0].toInt()
                    readTotal += n
                    stepCount++
                    if (stepCount % 16 == 0) {
                        val elapsedSec = ((SystemClock.elapsedRealtimeNanos() - readStart) / 1e9).coerceAtLeast(0.001)
                        val live = ((readTotal / (1024.0 * 1024.0)) / elapsedSec).toFloat()
                        val frac = 0.44f + (readTotal.toFloat() / totalBytes.toFloat()) * 0.22f
                        report(StorageBenchPhase.SEQ_READ, frac, live)
                    }
                }
            }
            val readSec = ((SystemClock.elapsedRealtimeNanos() - readStart) / 1e9).coerceAtLeast(0.001)
            seqReadMbps = ((readTotal / (1024.0 * 1024.0)) / readSec).toFloat() + (checksum and 0)

            // 3. Random 4KB Write using O_DSYNC ("rwd") so each 4KB block hits flash instead of OS RAM cache
            val block4k = 4096
            val maxBlocks = (totalBytes / block4k).toInt().coerceAtLeast(1)
            val rwOpsCount = if (fileMb >= 64) 240 else 160
            val rrOpsCount = if (fileMb >= 128) 900 else 500
            val rng = Random(1337L)
            val smallBuf = ByteArray(block4k) { (it * 31 + 7).toByte() }

            val rwMode = try {
                RandomAccessFile(tempFile, "rwd").close()
                "rwd"
            } catch (_: Throwable) {
                "rw"
            }

            RandomAccessFile(tempFile, rwMode).use { raf ->
                val fd = raf.fd
                val manualSyncEvery = if (rwMode == "rwd") 0 else 16
                report(StorageBenchPhase.RANDOM_WRITE, 0.68f, 0f)
                val rwStart = SystemClock.elapsedRealtimeNanos()
                for (i in 0 until rwOpsCount) {
                    val pos = rng.nextInt(maxBlocks).toLong() * block4k.toLong()
                    raf.seek(pos)
                    smallBuf[0] = i.toByte()
                    raf.write(smallBuf)
                    if (manualSyncEvery > 0 && (i + 1) % manualSyncEvery == 0) {
                        fd.sync()
                    }
                    if ((i + 1) % 30 == 0) {
                        val elapsedSec = ((SystemClock.elapsedRealtimeNanos() - rwStart) / 1e9).coerceAtLeast(0.001)
                        val live = (((i + 1) * block4k.toDouble() / (1024.0 * 1024.0)) / elapsedSec).toFloat()
                        report(StorageBenchPhase.RANDOM_WRITE, 0.68f + ((i + 1).toFloat() / rwOpsCount) * 0.16f, live)
                    }
                }
                if (manualSyncEvery > 0) fd.sync()
                val rwSec = ((SystemClock.elapsedRealtimeNanos() - rwStart) / 1e9).coerceAtLeast(0.001)
                val rwBytes = rwOpsCount.toDouble() * block4k.toDouble()
                randWriteMbps = ((rwBytes / (1024.0 * 1024.0)) / rwSec).toFloat()
                randWriteIops = (rwOpsCount / rwSec).roundToInt()
            }

            // 4. Random 4KB Read
            RandomAccessFile(tempFile, "r").use { raf ->
                report(StorageBenchPhase.RANDOM_READ, 0.85f, 0f)
                val rrStart = SystemClock.elapsedRealtimeNanos()
                for (i in 0 until rrOpsCount) {
                    val pos = rng.nextInt(maxBlocks).toLong() * block4k.toLong()
                    raf.seek(pos)
                    raf.readFully(smallBuf)
                    if ((i + 1) % 150 == 0) {
                        val elapsedSec = ((SystemClock.elapsedRealtimeNanos() - rrStart) / 1e9).coerceAtLeast(0.001)
                        val live = (((i + 1) * block4k.toDouble() / (1024.0 * 1024.0)) / elapsedSec).toFloat()
                        report(StorageBenchPhase.RANDOM_READ, 0.85f + ((i + 1).toFloat() / rrOpsCount) * 0.14f, live)
                    }
                }
                val rrSec = ((SystemClock.elapsedRealtimeNanos() - rrStart) / 1e9).coerceAtLeast(0.001)
                val rrBytes = rrOpsCount.toDouble() * block4k.toDouble()
                randReadMbps = ((rrBytes / (1024.0 * 1024.0)) / rrSec).toFloat()
                randReadIops = (rrOpsCount / rrSec).roundToInt()
            }
        } finally {
            runCatching { if (tempFile.exists()) tempFile.delete() }
        }

        // Honest speed-based tier estimate with an overlap band between fast eMMC 5.1 and entry UFS 2.0
        // (avoids hair-trigger flipping when a phone hovers near 145-200 MB/s).
        val estimatedTier = when {
            seqWriteMbps >= 1700f -> "UFS 4.0 class (est.)"
            seqWriteMbps >= 850f -> "UFS 3.1 class (est.)"
            seqWriteMbps >= 420f -> "UFS 2.2 / 3.0 class (est.)"
            seqWriteMbps >= 225f -> "UFS 2.0 / 2.1 class (est.)"
            seqWriteMbps >= 175f -> "eMMC 5.1 / UFS 2.0 overlap"
            else -> "eMMC 5.1 class (est.)"
        }
        val isBorderline = seqWriteMbps in 175f..<225f

        val (autoPassed, title, reason) = when {
            seqWriteMbps < 35f || randWriteIops < 40 -> Triple(
                false,
                "Very Slow Flash Detected",
                "Median write (${seqWriteMbps.roundToInt()} MB/s) is abnormally slow. Storage may be nearly full, degraded, or faulty.",
            )
            isBorderline -> Triple(
                true,
                "Borderline Speed Zone (eMMC / Entry UFS)",
                "Median sustained write is ${seqWriteMbps.roundToInt()} MB/s (range ${seqWriteMinMbps.roundToInt()}–${seqWriteMaxMbps.roundToInt()} MB/s). Fast eMMC 5.1 and entry UFS 2.0 overlap here—check official phone specs.",
            )
            seqWriteMbps < 175f -> Triple(
                true,
                "Normal eMMC 5.1 Flash Speed",
                "Median sustained write is ${seqWriteMbps.roundToInt()} MB/s (range ${seqWriteMinMbps.roundToInt()}–${seqWriteMaxMbps.roundToInt()} MB/s), typical for budget eMMC 5.1 storage. Verify it matches this model's spec sheet.",
            )
            else -> Triple(
                true,
                "Healthy $estimatedTier Performance",
                "Median sustained write hit ${seqWriteMbps.roundToInt()} MB/s (range ${seqWriteMinMbps.roundToInt()}–${seqWriteMaxMbps.roundToInt()} MB/s) with $randWriteIops uncached 4KB write IOPS.",
            )
        }

        report(StorageBenchPhase.DONE, 1f, seqWriteMbps)
        StorageSpeedResult(
            testFileSizeMb = fileMb,
            seqWriteMbps = seqWriteMbps,
            seqWriteMinMbps = seqWriteMinMbps,
            seqWriteMaxMbps = seqWriteMaxMbps,
            seqReadMbps = seqReadMbps,
            randWriteMbps = randWriteMbps,
            randWriteIops = randWriteIops,
            randReadMbps = randReadMbps,
            randReadIops = randReadIops,
            estimatedTier = estimatedTier,
            autoPassed = autoPassed,
            verdictTitle = title,
            verdictReason = reason,
            isBorderline = isBorderline,
        )
    }
}
