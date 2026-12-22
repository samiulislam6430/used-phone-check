package com.example.ui.screens

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import android.view.TextureView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.example.R
import com.example.model.CameraSpec
import com.example.model.TestResult
import com.example.ui.theme.LocalStatusColors
import com.example.ui.theme.MonoTextStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.log10
import kotlin.math.sqrt

@SuppressLint("MissingPermission")
@Composable
fun LiveCameraVerifyTest(
    cameras: List<CameraSpec>,
    onResult: (TestResult) -> Unit,
    onClose: () -> Unit,
) {
    BackHandler { onClose() }
    val context = LocalContext.current

    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> hasPermission = granted }

    var selectedIdx by remember { mutableIntStateOf(0) }
    val verifiedIds = remember { mutableStateListOf<String>() }
    var statusMessage by remember { mutableStateOf("Opening camera preview...") }
    var previewError by remember { mutableStateOf<String?>(null) }

    val selectedCamera = cameras.getOrNull(selectedIdx)
    var textureViewRef by remember { mutableStateOf<TextureView?>(null) }
    var activeDevice by remember { mutableStateOf<CameraDevice?>(null) }
    var activeSession by remember { mutableStateOf<CameraCaptureSession?>(null) }

    val bgThread = remember {
        HandlerThread("PartGuardCam").apply { start() }
    }
    val bgHandler = remember { Handler(bgThread.looper) }

    fun closeCamera() {
        runCatching { activeSession?.close() }
        activeSession = null
        runCatching { activeDevice?.close() }
        activeDevice = null
    }

    fun openCameraById(cameraId: String, tv: TextureView) {
        if (!hasPermission || !tv.isAvailable) return
        closeCamera()
        previewError = null
        statusMessage = "Opening Camera ID $cameraId..."

        val cm = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return
        try {
            cm.openCamera(cameraId, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    activeDevice = camera
                    try {
                        val st = tv.surfaceTexture ?: return
                        st.setDefaultBufferSize(1280, 720)
                        val surface = Surface(st)
                        val req = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                            addTarget(surface)
                        }
                        @Suppress("DEPRECATION")
                        camera.createCaptureSession(
                            listOf(surface),
                            object : CameraCaptureSession.StateCallback() {
                                override fun onConfigured(session: CameraCaptureSession) {
                                    activeSession = session
                                    runCatching {
                                        session.setRepeatingRequest(req.build(), null, bgHandler)
                                        statusMessage = "Live preview active — Lens ID $cameraId"
                                        if (!verifiedIds.contains(cameraId)) verifiedIds.add(cameraId)
                                    }.onFailure {
                                        previewError = "Could not stream lens ID $cameraId"
                                    }
                                }

                                override fun onConfigureFailed(session: CameraCaptureSession) {
                                    previewError = "Failed to configure preview for lens ID $cameraId"
                                }
                            },
                            bgHandler,
                        )
                    } catch (e: Exception) {
                        previewError = "Preview error: ${e.message ?: "unknown"}"
                    }
                }

                override fun onDisconnected(camera: CameraDevice) {
                    camera.close()
                    previewError = "Camera ID $cameraId disconnected"
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    camera.close()
                    previewError = "Camera ID $cameraId error (code $error) — lens may be busy or faulty"
                }
            }, bgHandler)
        } catch (e: Exception) {
            previewError = "Cannot open camera ID $cameraId: ${e.message ?: "unavailable"}"
        }
    }

    LaunchedEffect(hasPermission, selectedCamera?.id, textureViewRef) {
        val cam = selectedCamera ?: return@LaunchedEffect
        val tv = textureViewRef ?: return@LaunchedEffect
        if (hasPermission && tv.isAvailable) {
            openCameraById(cam.id, tv)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            closeCamera()
            bgThread.quitSafely()
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                IconButton(onClick = onClose, modifier = Modifier.testTag("camera_test_back")) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.action_back))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text("All Camera Lenses Test", style = MaterialTheme.typography.titleLarge)
                    Text(
                        text = "Checked ${verifiedIds.size} / ${cameras.size} detected camera IDs",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (!hasPermission) {
                Box(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.padding(24.dp),
                    ) {
                        Icon(
                            Icons.Rounded.CameraAlt,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(56.dp),
                        )
                        Text("Camera Permission Needed", style = MaterialTheme.typography.titleLarge)
                        Text(
                            text = "Grant camera access to open live previews of every rear & front lens and confirm none are dead, blurry, or dusty.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                        Button(
                            onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                            modifier = Modifier.testTag("grant_camera_permission"),
                        ) {
                            Text("Allow Camera Preview")
                        }
                    }
                }
            } else if (cameras.isEmpty()) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text("No camera modules reported by this device.", color = LocalStatusColors.current.alert)
                }
            } else {
                // Lens selector chips
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    cameras.forEachIndexed { idx, cam ->
                        val verified = verifiedIds.contains(cam.id)
                        FilterChip(
                            selected = idx == selectedIdx,
                            onClick = { selectedIdx = idx },
                            label = {
                                Text("${cam.facing} ${cam.id} (${cam.megapixels})${if (verified) " ✓" else ""}")
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.primary,
                            ),
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.large)
                        .background(Color.Black)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.large),
                ) {
                    AndroidView(
                        factory = { ctx ->
                            TextureView(ctx).apply {
                                textureViewRef = this
                                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                                    override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                                        selectedCamera?.let { openCameraById(it.id, this@apply) }
                                    }

                                    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) = Unit
                                    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                                        closeCamera()
                                        return true
                                    }

                                    override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
                                }
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                    Surface(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(12.dp),
                        color = Color.Black.copy(alpha = 0.65f),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text(
                            text = previewError ?: statusMessage,
                            style = MonoTextStyle.copy(
                                color = if (previewError != null) Color(0xFFF87171) else Color(0xFF10B981),
                            ),
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            textAlign = TextAlign.Center,
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Tap each lens chip above. Check for black spots, shake/OIS jitter, fog inside glass, or autofocus lag.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedButton(
                    onClick = { onResult(TestResult.FAIL) },
                    modifier = Modifier.weight(1f).height(50.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = LocalStatusColors.current.alert),
                ) {
                    Icon(Icons.Rounded.Cancel, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.action_fail))
                }
                Button(
                    onClick = { onResult(TestResult.PASS) },
                    modifier = Modifier.weight(1f).height(50.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = LocalStatusColors.current.pass, contentColor = Color.White),
                ) {
                    Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.action_pass))
                }
            }
        }
    }
}

@SuppressLint("MissingPermission")
@Composable
fun MicrophoneLiveTest(
    onResult: (TestResult) -> Unit,
    onClose: () -> Unit,
) {
    BackHandler { onClose() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> hasPermission = granted }

    var isRecording by remember { mutableStateOf(false) }
    var isPlaying by remember { mutableStateOf(false) }
    var dbLevel by remember { mutableFloatStateOf(-60f) }
    var peakDb by remember { mutableFloatStateOf(-60f) }
    var recordedPcm by remember { mutableStateOf<ShortArray?>(null) }
    var errorText by remember { mutableStateOf<String?>(null) }
    val meterBars = remember { mutableStateListOf<Float>().apply { repeat(28) { add(0.05f) } } }
    var recordJob by remember { mutableStateOf<Job?>(null) }

    val sampleRate = 16000

    fun stopRecording() {
        recordJob?.cancel()
        recordJob = null
        isRecording = false
    }

    fun startRecording() {
        if (!hasPermission || isRecording || isPlaying) return
        errorText = null
        peakDb = -60f
        isRecording = true
        recordJob = scope.launch(Dispatchers.IO) {
            val minBuf = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            ).coerceAtLeast(2048)

            val recorder = runCatching {
                AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf,
                )
            }.getOrNull()

            if (recorder == null || recorder.state != AudioRecord.STATE_INITIALIZED) {
                withContext(Dispatchers.Main) {
                    errorText = "Could not initialize microphone hardware."
                    isRecording = false
                }
                return@launch
            }

            val maxSamples = sampleRate * 4
            val captured = ShortArray(maxSamples)
            var capturedCount = 0
            val chunk = ShortArray(minBuf / 2)

            try {
                recorder.startRecording()
                while (isActive && capturedCount < maxSamples) {
                    val read = recorder.read(chunk, 0, chunk.size)
                    if (read > 0) {
                        var sumSq = 0.0
                        for (i in 0 until read) {
                            val s = chunk[i].toDouble()
                            sumSq += s * s
                            if (capturedCount < maxSamples) {
                                captured[capturedCount++] = chunk[i]
                            }
                        }
                        val rms = sqrt(sumSq / read).coerceAtLeast(1.0)
                        val db = (20.0 * log10(rms / 32767.0)).toFloat().coerceIn(-60f, 0f)
                        val normalized = ((db + 60f) / 60f).coerceIn(0.05f, 1.0f)

                        withContext(Dispatchers.Main) {
                            dbLevel = db
                            if (db > peakDb) peakDb = db
                            meterBars.add(normalized)
                            if (meterBars.size > 28) meterBars.removeAt(0)
                        }
                    }
                }
            } finally {
                runCatching { recorder.stop() }
                runCatching { recorder.release() }
                val finalClip = if (capturedCount > 0) captured.copyOf(capturedCount) else null
                withContext(Dispatchers.Main) {
                    recordedPcm = finalClip
                    isRecording = false
                }
            }
        }
    }

    fun playClip() {
        val clip = recordedPcm ?: return
        if (isPlaying || isRecording) return
        isPlaying = true
        scope.launch(Dispatchers.IO) {
            val track = runCatching {
                AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(clip.size * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
            }.getOrNull()

            if (track != null) {
                try {
                    track.write(clip, 0, clip.size)
                    track.play()
                    val ms = (clip.size * 1000L) / sampleRate + 150L
                    Thread.sleep(ms)
                } finally {
                    runCatching { track.stop() }
                    runCatching { track.release() }
                }
            }
            withContext(Dispatchers.Main) { isPlaying = false }
        }
    }

    DisposableEffect(Unit) {
        onDispose { stopRecording() }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                IconButton(onClick = { stopRecording(); onClose() }) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.action_back))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text("Microphone & Playback", style = MaterialTheme.typography.titleLarge)
                    Text(
                        text = "Speak normally for 4s, then play back to check clarity",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (!hasPermission) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.padding(24.dp),
                    ) {
                        Icon(Icons.Rounded.Mic, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(56.dp))
                        Text("Microphone Permission Needed", style = MaterialTheme.typography.titleLarge)
                        Text(
                            text = "Grant mic access to measure live input volume and record a short in-memory voice clip (never saved or uploaded).",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                        Button(
                            onClick = { permissionLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                            modifier = Modifier.testTag("grant_mic_permission"),
                        ) {
                            Text("Allow Microphone Test")
                        }
                    }
                }
            } else {
                Column(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val accent = if (isRecording) LocalStatusColors.current.pass else MaterialTheme.colorScheme.primary
                    Text(
                        text = String.format(Locale.US, "%.0f dBFS", dbLevel),
                        style = MaterialTheme.typography.displayMedium.copy(color = accent, fontWeight = FontWeight.Bold),
                    )
                    Text(
                        text = "Peak: ${String.format(Locale.US, "%.0f dBFS", peakDb)}",
                        style = MonoTextStyle.copy(color = MaterialTheme.colorScheme.onSurfaceVariant),
                    )
                    Spacer(Modifier.height(16.dp))

                    // Real Live Audio Waveform Meter
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(130.dp)
                            .clip(MaterialTheme.shapes.medium)
                            .background(MaterialTheme.colorScheme.surfaceContainerLow)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)
                            .padding(horizontal = 12.dp, vertical = 14.dp),
                    ) {
                        val barCount = meterBars.size
                        val slot = size.width / barCount
                        val barW = slot * 0.62f
                        meterBars.forEachIndexed { idx, norm ->
                            val barH = (norm * size.height).coerceAtLeast(6f)
                            drawRoundRect(
                                color = accent,
                                topLeft = Offset(idx * slot + (slot - barW) / 2f, (size.height - barH) / 2f),
                                size = Size(barW, barH),
                                cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                            )
                        }
                    }

                    errorText?.let {
                        Spacer(Modifier.height(10.dp))
                        Text(it, color = LocalStatusColors.current.alert, style = MaterialTheme.typography.bodySmall)
                    }

                    Spacer(Modifier.height(22.dp))
                    Button(
                        onClick = { if (isRecording) stopRecording() else startRecording() },
                        enabled = !isPlaying,
                        modifier = Modifier.fillMaxWidth().height(50.dp).testTag("mic_record_button"),
                    ) {
                        Icon(if (isRecording) Icons.Rounded.Stop else Icons.Rounded.Mic, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(if (isRecording) "Stop Recording" else "Record 4-Second Test")
                    }
                    Spacer(Modifier.height(10.dp))
                    FilledTonalButton(
                        onClick = { playClip() },
                        enabled = recordedPcm != null && !isRecording && !isPlaying,
                        modifier = Modifier.fillMaxWidth().height(50.dp).testTag("mic_play_button"),
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(if (isPlaying) "Playing Back..." else "Play Recorded Clip")
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "Listen for static, muffling, or very low volume—common signs of a blocked mesh or damaged mic flex after repair.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedButton(
                    onClick = { stopRecording(); onResult(TestResult.FAIL) },
                    modifier = Modifier.weight(1f).height(50.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = LocalStatusColors.current.alert),
                ) {
                    Icon(Icons.Rounded.Cancel, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.action_fail))
                }
                Button(
                    onClick = { stopRecording(); onResult(TestResult.PASS) },
                    modifier = Modifier.weight(1f).height(50.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = LocalStatusColors.current.pass, contentColor = Color.White),
                ) {
                    Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.action_pass))
                }
            }
        }
    }
}
