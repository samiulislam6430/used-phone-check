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
    val seqReadMbps: Float,
    val randWriteMbps: Float,
    val randWriteIops: Int,
    val randReadMbps: Float,
    val randReadIops: Int,
    val estimatedTier: String,
    val autoPassed: Boolean,
    val verdictTitle: String,
    val verdictReason: String,
)

/**
 * Genuine internal flash storage benchmark using a temporary file inside cacheDir.
 * Forces real flash commits via FileDescriptor.sync() during write phases and deletes
 * the temp file immediately in finally.
 */
object StorageSpeedTester {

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

        // Adaptive file size: 128 MB on spacious phones, 64 MB if tight, 32 MB if very low space
        val fileMb = when {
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
        var seqReadMbps = 0f
        var randWriteMbps = 0f
        var randWriteIops = 0
        var randReadMbps = 0f
        var randReadIops = 0

        try {
            // 1. Sequential Write with periodic fsync so real NAND flash speed is measured
            report(StorageBenchPhase.SEQ_WRITE, 0.02f, 0f)
            val writeStart = SystemClock.elapsedRealtimeNanos()
            FileOutputStream(tempFile).use { fos ->
                val fd = fos.fd
                var written = 0L
                var sinceSync = 0L
                val syncEvery = 16L * 1024L * 1024L
                while (written < totalBytes) {
                    // Vary first byte slightly so controllers cannot deduplicate zero/identical blocks
                    buffer[0] = (written shr 20).toByte()
                    buffer[chunkSize - 1] = ((written shr 20) xor 0x5A).toByte()
                    fos.write(buffer, 0, chunkSize)
                    written += chunkSize
                    sinceSync += chunkSize
                    if (sinceSync >= syncEvery) {
                        fos.flush()
                        fd.sync()
                        sinceSync = 0L
                        val elapsedSec = ((SystemClock.elapsedRealtimeNanos() - writeStart) / 1e9).coerceAtLeast(0.001)
                        val live = ((written / (1024.0 * 1024.0)) / elapsedSec).toFloat()
                        val frac = (written.toFloat() / totalBytes.toFloat()) * 0.38f
                        report(StorageBenchPhase.SEQ_WRITE, frac, live)
                    }
                }
                fos.flush()
                fd.sync()
            }
            val writeSec = ((SystemClock.elapsedRealtimeNanos() - writeStart) / 1e9).coerceAtLeast(0.001)
            seqWriteMbps = ((totalBytes / (1024.0 * 1024.0)) / writeSec).toFloat()

            // 2. Sequential Read
            report(StorageBenchPhase.SEQ_READ, 0.40f, 0f)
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
                        val frac = 0.38f + (readTotal.toFloat() / totalBytes.toFloat()) * 0.27f
                        report(StorageBenchPhase.SEQ_READ, frac, live)
                    }
                }
            }
            val readSec = ((SystemClock.elapsedRealtimeNanos() - readStart) / 1e9).coerceAtLeast(0.001)
            seqReadMbps = ((readTotal / (1024.0 * 1024.0)) / readSec).toFloat() + (checksum and 0)

            // 3. Random 4KB Write & Read (real flash controller & latency test)
            val block4k = 4096
            val maxBlocks = (totalBytes / block4k).toInt().coerceAtLeast(1)
            val opsCount = if (fileMb >= 128) 900 else 500
            val rng = Random(1337L)
            val smallBuf = ByteArray(block4k) { (it * 31 + 7).toByte() }

            RandomAccessFile(tempFile, "rw").use { raf ->
                val fd = raf.fd
                report(StorageBenchPhase.RANDOM_WRITE, 0.67f, 0f)
                val rwStart = SystemClock.elapsedRealtimeNanos()
                for (i in 0 until opsCount) {
                    val pos = rng.nextInt(maxBlocks).toLong() * block4k.toLong()
                    raf.seek(pos)
                    smallBuf[0] = i.toByte()
                    raf.write(smallBuf)
                    if ((i + 1) % 150 == 0) {
                        fd.sync()
                        val elapsedSec = ((SystemClock.elapsedRealtimeNanos() - rwStart) / 1e9).coerceAtLeast(0.001)
                        val live = (((i + 1) * block4k.toDouble() / (1024.0 * 1024.0)) / elapsedSec).toFloat()
                        report(StorageBenchPhase.RANDOM_WRITE, 0.67f + ((i + 1).toFloat() / opsCount) * 0.16f, live)
                    }
                }
                fd.sync()
                val rwSec = ((SystemClock.elapsedRealtimeNanos() - rwStart) / 1e9).coerceAtLeast(0.001)
                val rwBytes = opsCount.toDouble() * block4k.toDouble()
                randWriteMbps = ((rwBytes / (1024.0 * 1024.0)) / rwSec).toFloat()
                randWriteIops = (opsCount / rwSec).roundToInt()

                report(StorageBenchPhase.RANDOM_READ, 0.84f, 0f)
                val rrStart = SystemClock.elapsedRealtimeNanos()
                for (i in 0 until opsCount) {
                    val pos = rng.nextInt(maxBlocks).toLong() * block4k.toLong()
                    raf.seek(pos)
                    raf.readFully(smallBuf)
                    if ((i + 1) % 150 == 0) {
                        val elapsedSec = ((SystemClock.elapsedRealtimeNanos() - rrStart) / 1e9).coerceAtLeast(0.001)
                        val live = (((i + 1) * block4k.toDouble() / (1024.0 * 1024.0)) / elapsedSec).toFloat()
                        report(StorageBenchPhase.RANDOM_READ, 0.84f + ((i + 1).toFloat() / opsCount) * 0.15f, live)
                    }
                }
                val rrSec = ((SystemClock.elapsedRealtimeNanos() - rrStart) / 1e9).coerceAtLeast(0.001)
                val rrBytes = opsCount.toDouble() * block4k.toDouble()
                randReadMbps = ((rrBytes / (1024.0 * 1024.0)) / rrSec).toFloat()
                randReadIops = (opsCount / rrSec).roundToInt()
            }
        } finally {
            runCatching { if (tempFile.exists()) tempFile.delete() }
        }

        // Classify flash class honestly using fsync Sequential Write + Random 4KB
        val estimatedTier = when {
            seqWriteMbps >= 1700f -> "UFS 4.0 class"
            seqWriteMbps >= 850f -> "UFS 3.1 class"
            seqWriteMbps >= 380f -> "UFS 2.2 / 3.0 class"
            seqWriteMbps >= 145f -> "UFS 2.0 / 2.1 class"
            else -> "eMMC 5.1 class"
        }

        val (autoPassed, title, reason) = when {
            seqWriteMbps < 35f || randWriteIops < 40 -> Triple(
                false,
                "Very Slow Flash Detected",
                "Write speed (${seqWriteMbps.roundToInt()} MB/s) is abnormally slow. Storage may be nearly full, degraded, or faulty.",
            )
            seqWriteMbps < 145f -> Triple(
                true,
                "Normal eMMC Flash Speed",
                "Measured ${seqWriteMbps.roundToInt()} MB/s fsync write—typical for budget eMMC 5.1 storage. Verify it matches this model's spec sheet.",
            )
            else -> Triple(
                true,
                "Healthy $estimatedTier Performance",
                "Sustained fsync write hit ${seqWriteMbps.roundToInt()} MB/s with $randWriteIops random 4KB write IOPS. No flash slowdown detected.",
            )
        }

        report(StorageBenchPhase.DONE, 1f, seqWriteMbps)
        StorageSpeedResult(
            testFileSizeMb = fileMb,
            seqWriteMbps = seqWriteMbps,
            seqReadMbps = seqReadMbps,
            randWriteMbps = randWriteMbps,
            randWriteIops = randWriteIops,
            randReadMbps = randReadMbps,
            randReadIops = randReadIops,
            estimatedTier = estimatedTier,
            autoPassed = autoPassed,
            verdictTitle = title,
            verdictReason = reason,
        )
    }
}
