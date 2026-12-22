package com.example.hardware

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import kotlin.math.PI
import kotlin.math.sin

enum class AudioChannelTest {
    LEFT,
    RIGHT,
    STEREO_SWEEP,
}

object AudioAndHapticsController {

    fun triggerHapticPulse(context: Context, strong: Boolean) {
        val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            vm?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
        if (vibrator?.hasVibrator() != true) return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val effect = if (strong) {
                VibrationEffect.createWaveform(longArrayOf(0, 140, 80, 220), intArrayOf(0, 255, 0, 255), -1)
            } else {
                VibrationEffect.createOneShot(45, VibrationEffect.DEFAULT_AMPLITUDE)
            }
            vibrator.vibrate(effect)
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(if (strong) 220L else 55L)
        }
    }

    fun setTorchEnabled(context: Context, enabled: Boolean): Boolean {
        return try {
            val cm = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return false
            val flashCamId = cm.cameraIdList.firstOrNull { id ->
                val chars = cm.getCameraCharacteristics(id)
                val isBack = chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
                val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                isBack && hasFlash
            } ?: return false
            cm.setTorchMode(flashCamId, enabled)
            true
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Plays a clean short synthesized test tone via AudioTrack. Call from a background dispatcher.
     */
    fun playSpeakerTone(channel: AudioChannelTest, durationMs: Int = 1200) {
        val sampleRate = 44100
        val totalFrames = (sampleRate * durationMs) / 1000
        val pcm = ShortArray(totalFrames * 2)

        for (i in 0 until totalFrames) {
            val t = i.toDouble() / sampleRate
            val progress = i.toDouble() / totalFrames
            // Smooth fade-in and fade-out envelope to prevent clicks
            val envelope = when {
                progress < 0.05 -> progress / 0.05
                progress > 0.92 -> (1.0 - progress) / 0.08
                else -> 1.0
            }
            val freq = when (channel) {
                AudioChannelTest.LEFT -> 520.0
                AudioChannelTest.RIGHT -> 680.0
                AudioChannelTest.STEREO_SWEEP -> 260.0 + (progress * 1100.0)
            }
            val sample = (sin(2.0 * PI * freq * t) * envelope * 0.45 * Short.MAX_VALUE).toInt().toShort()
            pcm[i * 2] = if (channel == AudioChannelTest.RIGHT) 0 else sample
            pcm[i * 2 + 1] = if (channel == AudioChannelTest.LEFT) 0 else sample
        }

        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .build()
            )
            .setBufferSizeInBytes(pcm.size * 2)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()

        try {
            track.write(pcm, 0, pcm.size)
            track.play()
            Thread.sleep(durationMs.toLong() + 100L)
        } finally {
            runCatching { track.stop() }
            runCatching { track.release() }
        }
    }
}
