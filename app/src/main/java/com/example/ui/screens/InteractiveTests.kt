package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.FlashlightOff
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.hardware.AudioAndHapticsController
import com.example.hardware.AudioChannelTest
import com.example.hardware.LiveSensorMonitor
import com.example.hardware.ProximityLightReading
import com.example.hardware.StressCrashMarker
import com.example.model.HardwareSnapshot
import com.example.model.ManualTestId
import com.example.model.TestResult
import com.example.ui.theme.LocalStatusColors
import com.example.ui.theme.MonoTextStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs

@Composable
fun InteractiveTestOverlay(
    testId: ManualTestId,
    snapshot: HardwareSnapshot,
    previousCrash: StressCrashMarker? = null,
    onDismissPreviousCrash: () -> Unit = {},
    onResult: (TestResult) -> Unit,
    onAutoResult: (TestResult) -> Unit = {},
    onClose: () -> Unit,
) {
    BackHandler { onClose() }

    when (testId) {
        ManualTestId.DISPLAY_UNIFORMITY -> DisplayUniformityTest(onResult = onResult, onClose = onClose)
        ManualTestId.TOUCH_DIGITIZER -> TouchDigitizerTest(onResult = onResult, onClose = onClose)
        ManualTestId.PROXIMITY_LIGHT -> ProximityLightTest(onResult = onResult, onClose = onClose)
        ManualTestId.BAROMETER_SEAL -> BarometerSealTest(
            hasBarometer = snapshot.hasBarometer,
            onResult = onResult,
            onClose = onClose,
        )
        ManualTestId.SPEAKER_AUDIO -> SpeakerAudioTest(onResult = onResult, onClose = onClose)
        ManualTestId.MICROPHONE_TEST -> MicrophoneLiveTest(onResult = onResult, onClose = onClose)
        ManualTestId.CAMERA_VERIFY -> LiveCameraVerifyTest(
            cameras = snapshot.cameras,
            onResult = onResult,
            onClose = onClose,
        )
        ManualTestId.VIBRATION_TORCH -> VibrationTorchTest(
            hasVibrator = snapshot.hasVibrator,
            hasAmplitude = snapshot.hasAmplitudeVibrator,
            hasTorch = snapshot.hasTorch,
            onResult = onResult,
            onClose = onClose,
        )
        ManualTestId.CPU_GPU_STRESS -> StressTestScreen(
            previousCrash = previousCrash,
            displayWidthPx = snapshot.display.widthPx,
            displayHeightPx = snapshot.display.heightPx,
            onDismissPreviousCrash = onDismissPreviousCrash,
            onAutoResult = onAutoResult,
            onResult = onResult,
            onClose = onClose,
        )
        ManualTestId.STORAGE_SPEED -> StorageSpeedTestScreen(
            reportedStorageType = snapshot.deepSpecs.storageType,
            onAutoResult = onAutoResult,
            onResult = onResult,
            onClose = onClose,
        )
        ManualTestId.REFRESH_RATE_PUSH -> RefreshRatePushTestScreen(
            display = snapshot.display,
            onAutoResult = onAutoResult,
            onResult = onResult,
            onClose = onClose,
        )
    }
}

@Composable
private fun TestShell(
    title: String,
    instruction: String,
    onClose: () -> Unit,
    onPass: () -> Unit,
    onFail: () -> Unit,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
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
                IconButton(onClick = onClose, modifier = Modifier.testTag("test_back_button")) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.action_back),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = instruction,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                content()
            }

            PassFailFooter(onPass = onPass, onFail = onFail)
        }
    }
}

@Composable
private fun PassFailFooter(
    onPass: () -> Unit,
    onFail: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        OutlinedButton(
            onClick = onFail,
            modifier = Modifier
                .weight(1f)
                .height(50.dp)
                .testTag("test_mark_fail_button"),
            colors = ButtonDefaults.outlinedButtonColors(
                contentColor = LocalStatusColors.current.alert,
            ),
        ) {
            Icon(Icons.Rounded.Cancel, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.action_fail))
        }
        Button(
            onClick = onPass,
            modifier = Modifier
                .weight(1f)
                .height(50.dp)
                .testTag("test_mark_pass_button"),
            colors = ButtonDefaults.buttonColors(
                containerColor = LocalStatusColors.current.pass,
                contentColor = Color.White,
            ),
        ) {
            Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.action_pass))
        }
    }
}

@Composable
private fun DisplayUniformityTest(
    onResult: (TestResult) -> Unit,
    onClose: () -> Unit,
) {
    val swatches = remember {
        listOf(
            "Pure Red" to Color(0xFFFF0000),
            "Pure Green" to Color(0xFF00FF00),
            "Pure Blue" to Color(0xFF0000FF),
            "Pure White" to Color(0xFFFFFFFF),
            "Pure Black" to Color(0xFF000000),
            "50% Gray" to Color(0xFF808080),
        )
    }
    var step by remember { mutableIntStateOf(0) }
    val doneAll = step >= swatches.size

    if (!doneAll) {
        val (name, color) = swatches[step]
        val contentOnColor = if (color == Color.White || color == Color(0xFF00FF00)) Color.Black else Color.White
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(color)
                .clickable { step += 1 }
                .testTag("display_swatch_surface"),
        ) {
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(top = 16.dp, start = 16.dp, end = 16.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.Black.copy(alpha = 0.55f))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = "$name (${step + 1}/${swatches.size})",
                    style = MaterialTheme.typography.titleSmall.copy(color = Color.White),
                )
                Text(
                    text = "Check for dead pixels, burn-in, or green tint • Tap anywhere for next",
                    style = MaterialTheme.typography.bodySmall.copy(color = Color.White.copy(alpha = 0.85f)),
                    textAlign = TextAlign.Center,
                )
            }
            TextButtonCloseOverlay(
                label = "Exit",
                tint = contentOnColor,
                onClick = onClose,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 16.dp),
            )
        }
    } else {
        TestShell(
            title = "Display Uniformity",
            instruction = "Did all 6 colors look uniform with no dead pixels or burn-in?",
            onClose = onClose,
            onPass = { onResult(TestResult.PASS) },
            onFail = { onResult(TestResult.FAIL) },
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(56.dp),
                )
                Text(
                    text = "All 6 test colors viewed",
                    style = MaterialTheme.typography.titleLarge,
                )
                Text(
                    text = "Original OLED panels show deep pure blacks and even grays. Aftermarket LCDs often glow dark gray or show bright edge bleed.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
                FilledTonalButton(onClick = { step = 0 }) {
                    Text("Cycle Colors Again")
                }
            }
        }
    }
}

@Composable
private fun TextButtonCloseOverlay(
    label: String,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .clickable { onClick() },
        color = Color.Black.copy(alpha = 0.5f),
        shape = RoundedCornerShape(50),
    ) {
        Text(
            text = label,
            color = if (tint == Color.Black) Color.White else Color.White,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
        )
    }
}

@Composable
private fun TouchDigitizerTest(
    onResult: (TestResult) -> Unit,
    onClose: () -> Unit,
) {
    val cols = 6
    val rows = 9
    val totalCells = cols * rows
    val touched = remember { mutableStateListOf<Boolean>().apply { repeat(totalCells) { add(false) } } }
    val trail = remember { mutableStateListOf<Offset>() }
    var maxFingers by remember { mutableIntStateOf(0) }
    var activeFingers by remember { mutableIntStateOf(0) }
    var currentTouchHz by remember { mutableIntStateOf(0) }
    var peakTouchHz by remember { mutableIntStateOf(0) }
    var lastEventMs by remember { mutableStateOf(0L) }
    var eventCountInWindow by remember { mutableIntStateOf(0) }
    var windowStartMs by remember { mutableStateOf(0L) }
    var boxSize by remember { mutableStateOf(IntSize.Zero) }

    val cleared = touched.count { it }
    val passColor = LocalStatusColors.current.pass
    val gridColor = MaterialTheme.colorScheme.surfaceContainerHigh
    val borderColor = MaterialTheme.colorScheme.outlineVariant
    val trailColor = MaterialTheme.colorScheme.primary

    fun markAt(pos: Offset) {
        if (boxSize.width <= 0 || boxSize.height <= 0) return
        val col = ((pos.x / boxSize.width) * cols).toInt().coerceIn(0, cols - 1)
        val row = ((pos.y / boxSize.height) * rows).toInt().coerceIn(0, rows - 1)
        val idx = row * cols + col
        if (!touched[idx]) touched[idx] = true
    }

    TestShell(
        title = "Touch Response & Grid",
        instruction = "Swipe fast circles to check Hz lag + clear all tiles ($cleared/$totalCells)",
        onClose = onClose,
        onPass = { onResult(TestResult.PASS) },
        onFail = { onResult(TestResult.FAIL) },
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(
                        text = "Touch Rate: $currentTouchHz Hz (Peak: $peakTouchHz Hz)",
                        style = MonoTextStyle.copy(
                            color = when {
                                peakTouchHz >= 110 -> LocalStatusColors.current.pass
                                peakTouchHz in 50..109 -> LocalStatusColors.current.caution
                                else -> MaterialTheme.colorScheme.primary
                            },
                            fontWeight = FontWeight.Bold,
                        ),
                    )
                    Text(
                        text = "Fingers: $activeFingers (Peak: $maxFingers) • Original panels feel smooth",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(
                    onClick = {
                        for (i in touched.indices) touched[i] = false
                        trail.clear()
                        maxFingers = 0
                        currentTouchHz = 0
                        peakTouchHz = 0
                    }
                ) {
                    Text("Reset")
                }
            }

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(MaterialTheme.shapes.medium)
                    .onSizeChanged { boxSize = it }
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent()
                                val pressed = event.changes.filter { it.pressed }
                                activeFingers = pressed.size
                                if (pressed.size > maxFingers) maxFingers = pressed.size

                                if (pressed.isNotEmpty()) {
                                    val now = android.os.SystemClock.uptimeMillis()
                                    if (windowStartMs == 0L || now - windowStartMs > 700L) {
                                        windowStartMs = now
                                        eventCountInWindow = 0
                                    }
                                    val sampleBump = 1 + pressed.sumOf { it.historical.size }
                                    eventCountInWindow += sampleBump
                                    val span = (now - windowStartMs).coerceAtLeast(1L)
                                    if (span >= 120L && lastEventMs != now) {
                                        val hz = ((eventCountInWindow * 1000L) / span).toInt().coerceIn(0, 600)
                                        currentTouchHz = hz
                                        if (hz > peakTouchHz) peakTouchHz = hz
                                    }
                                    lastEventMs = now
                                }

                                pressed.forEach { change ->
                                    markAt(change.position)
                                    trail.add(change.position)
                                    if (trail.size > 60) trail.removeAt(0)
                                    change.historical.forEach { hist ->
                                        markAt(hist.position)
                                    }
                                    change.consume()
                                }
                            }
                        }
                    },
            ) {
                val cellW = size.width / cols
                val cellH = size.height / rows
                val pad = 3.dp.toPx()

                for (r in 0 until rows) {
                    for (c in 0 until cols) {
                        val isDone = touched[r * cols + c]
                        drawRoundRect(
                            color = if (isDone) passColor.copy(alpha = 0.85f) else gridColor,
                            topLeft = Offset(c * cellW + pad, r * cellH + pad),
                            size = Size(cellW - pad * 2, cellH - pad * 2),
                            cornerRadius = CornerRadius(8.dp.toPx(), 8.dp.toPx()),
                        )
                        drawRoundRect(
                            color = if (isDone) passColor else borderColor,
                            topLeft = Offset(c * cellW + pad, r * cellH + pad),
                            size = Size(cellW - pad * 2, cellH - pad * 2),
                            cornerRadius = CornerRadius(8.dp.toPx(), 8.dp.toPx()),
                            style = Stroke(width = 1.dp.toPx()),
                        )
                    }
                }
                if (trail.size > 1) {
                    val path = Path()
                    trail.forEachIndexed { idx, p ->
                        if (idx == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
                    }
                    drawPath(
                        path = path,
                        color = trailColor.copy(alpha = 0.9f),
                        style = Stroke(width = 4.dp.toPx()),
                    )
                }
            }

            Text(
                text = "Cheap replaced displays often feel jittery, miss edge tiles, or sample lower (~60 Hz) than original 120–240 Hz panels.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ProximityLightTest(
    onResult: (TestResult) -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val proxLightFlow = remember(context) {
        LiveSensorMonitor.observeProximityAndLight(context)
    }
    val reading by proxLightFlow.collectAsState(
        initial = ProximityLightReading(
            hasProximity = true,
            proximityCm = null,
            proximityMaxRange = null,
            hasLight = true,
            lightLux = null,
        )
    )
    val maxRangeThreshold = (reading.proximityMaxRange ?: 5f).let { if (it <= 0f) 1f else it }
    val isNear = reading.proximityCm != null && reading.proximityCm!! < maxRangeThreshold

    var wasNear by remember { mutableStateOf(false) }
    var nearTriggers by remember { mutableIntStateOf(0) }
    var minLux by remember { mutableStateOf<Float?>(null) }
    var maxLux by remember { mutableStateOf<Float?>(null) }

    DisposableEffect(isNear, reading.lightLux) {
        if (isNear && !wasNear) {
            nearTriggers += 1
        }
        wasNear = isNear
        reading.lightLux?.let { lux ->
            minLux = minLux?.let { minOf(it, lux) } ?: lux
            maxLux = maxLux?.let { maxOf(it, lux) } ?: lux
        }
        onDispose { }
    }

    val activeColor = when {
        isNear -> LocalStatusColors.current.pass
        reading.proximityCm != null -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.secondary
    }

    TestShell(
        title = "Proximity & Light Sensor",
        instruction = "Cover the top speaker/camera bezel to trigger NEAR and drop lux",
        onClose = onClose,
        onPass = { onResult(TestResult.PASS) },
        onFail = { onResult(TestResult.FAIL) },
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(168.dp)
                    .clip(CircleShape)
                    .background(activeColor.copy(alpha = 0.16f))
                    .border(3.dp, activeColor, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = when {
                            !reading.hasProximity -> "N/A"
                            reading.proximityCm == null -> "READY"
                            isNear -> "NEAR"
                            else -> "FAR"
                        },
                        style = MaterialTheme.typography.headlineMedium.copy(
                            color = activeColor,
                            fontWeight = FontWeight.Bold,
                        ),
                    )
                    Text(
                        text = reading.proximityCm?.let {
                            String.format(Locale.US, "%.1f cm", it)
                        } ?: "Wave hand near bezel",
                        style = MonoTextStyle.copy(color = MaterialTheme.colorScheme.onSurfaceVariant),
                    )
                }
            }

            if (reading.hasProximity) {
                Text(
                    text = if (nearTriggers > 0) {
                        "Proximity triggered $nearTriggers× ✓"
                    } else {
                        "Waiting for hand wave over top bezel"
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = if (nearTriggers > 0) LocalStatusColors.current.pass else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = "Ambient Light Sensor",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = when {
                            !reading.hasLight -> "Not present on this phone"
                            reading.lightLux == null -> "Waiting..."
                            else -> String.format(Locale.US, "%.0f lux", reading.lightLux)
                        },
                        style = MaterialTheme.typography.headlineMedium.copy(
                            color = MaterialTheme.colorScheme.onSurface,
                        ),
                    )
                    if (minLux != null && maxLux != null) {
                        Text(
                            text = String.format(Locale.US, "Min %.0f lux  •  Max %.0f lux", minLux, maxLux),
                            style = MonoTextStyle.copy(color = MaterialTheme.colorScheme.primary),
                        )
                    }
                    Text(
                        text = "Cover the top bezel: lux should drop near 0 and proximity should switch to NEAR.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

@Composable
private fun BarometerSealTest(
    hasBarometer: Boolean,
    onResult: (TestResult) -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val barometerFlow = remember(context) {
        LiveSensorMonitor.observeBarometer(context)
    }
    val currentHpa by barometerFlow.collectAsState(initial = null)
    val history = remember { mutableStateListOf<Float>() }
    var baseline by remember { mutableFloatStateOf(0f) }
    var maxDelta by remember { mutableFloatStateOf(0f) }

    DisposableEffect(currentHpa) {
        currentHpa?.let { value ->
            if (baseline == 0f) baseline = value
            history.add(value)
            if (history.size > 60) history.removeAt(0)
            val delta = abs(value - baseline)
            if (delta > maxDelta) maxDelta = delta
        }
        onDispose { }
    }

    TestShell(
        title = "Water-Seal Pressure Test",
        instruction = if (hasBarometer) {
            "Gently press the center of the screen with 2 fingers"
        } else {
            "Hardware barometer sensor not fitted on this model"
        },
        onClose = onClose,
        onPass = { onResult(if (hasBarometer) TestResult.PASS else TestResult.UNSUPPORTED) },
        onFail = { onResult(if (hasBarometer) TestResult.FAIL else TestResult.UNSUPPORTED) },
    ) {
        if (!hasBarometer) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(16.dp),
            ) {
                Text(
                    text = "No Barometer Sensor",
                    style = MaterialTheme.typography.headlineMedium,
                )
                Text(
                    text = "Only water-resistant flagships usually include an internal barometer. This check is marked N/A so it won't hurt this phone's score.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Button(onClick = { onResult(TestResult.UNSUPPORTED) }) {
                    Text("Mark N/A & Return")
                }
            }
        } else {
            val sealGood = maxDelta >= 0.45f
            val accent = if (sealGood) LocalStatusColors.current.pass else MaterialTheme.colorScheme.primary
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(
                    text = currentHpa?.let { String.format(Locale.US, "%.2f hPa", it) } ?: "Reading sensor...",
                    style = MaterialTheme.typography.displayMedium.copy(color = accent),
                )
                Text(
                    text = "Peak delta: ${String.format(Locale.US, "%.2f", maxDelta)} hPa",
                    style = MonoTextStyle.copy(
                        color = if (sealGood) LocalStatusColors.current.pass else LocalStatusColors.current.caution,
                    ),
                )
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(160.dp)
                        .clip(MaterialTheme.shapes.medium)
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium),
                ) {
                    if (history.size > 1) {
                        val minV = history.minOrNull() ?: baseline
                        val maxV = history.maxOrNull() ?: baseline
                        val span = (maxV - minV).coerceAtLeast(1.0f)
                        val stepX = size.width / (history.size - 1).coerceAtLeast(1)
                        val path = Path()
                        history.forEachIndexed { idx, v ->
                            val x = idx * stepX
                            val norm = (v - minV) / span
                            val y = size.height - (norm * size.height * 0.75f + size.height * 0.12f)
                            if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                        }
                        drawPath(path, color = accent, style = Stroke(width = 3.dp.toPx()))
                    }
                }
                Text(
                    text = if (sealGood) {
                        "Good air-pressure spike detected! Factory gasket appears intact."
                    } else {
                        "Gently press the screen firmly (don't squeeze hard). Opened/repaired phones leak air and show minimal delta (< 0.3 hPa)."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                FilledTonalButton(onClick = {
                    baseline = currentHpa ?: 0f
                    maxDelta = 0f
                    history.clear()
                }) {
                    Text("Reset Baseline")
                }
            }
        }
    }
}

@Composable
private fun SpeakerAudioTest(
    onResult: (TestResult) -> Unit,
    onClose: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var playingChannel by remember { mutableStateOf<AudioChannelTest?>(null) }

    fun play(channel: AudioChannelTest) {
        if (playingChannel != null) return
        playingChannel = channel
        scope.launch {
            withContext(Dispatchers.IO) {
                AudioAndHapticsController.playSpeakerTone(channel)
            }
            playingChannel = null
        }
    }

    TestShell(
        title = "Speaker & Audio Test",
        instruction = "Listen closely for buzzing, rattling, or quiet/dead channels",
        onClose = onClose,
        onPass = { onResult(TestResult.PASS) },
        onFail = { onResult(TestResult.FAIL) },
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(56.dp),
            )
            Text(
                text = if (playingChannel == null) "Tap a button to play a test tone" else "Playing ${playingChannel!!.name}...",
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(Modifier.height(6.dp))
            Button(
                onClick = { play(AudioChannelTest.LEFT) },
                enabled = playingChannel == null,
                modifier = Modifier.fillMaxWidth().height(50.dp),
            ) {
                Text("Play Left / Earpiece Channel")
            }
            Button(
                onClick = { play(AudioChannelTest.RIGHT) },
                enabled = playingChannel == null,
                modifier = Modifier.fillMaxWidth().height(50.dp),
            ) {
                Text("Play Right / Bottom Speaker")
            }
            FilledTonalButton(
                onClick = { play(AudioChannelTest.STEREO_SWEEP) },
                enabled = playingChannel == null,
                modifier = Modifier.fillMaxWidth().height(50.dp),
            ) {
                Text("Play Stereo Frequency Sweep")
            }
            Text(
                text = "Turn media volume up slightly before testing. Crackling often means a torn speaker mesh or water damage.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

@Composable
private fun VibrationTorchTest(
    hasVibrator: Boolean,
    hasAmplitude: Boolean,
    hasTorch: Boolean,
    onResult: (TestResult) -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    var torchOn by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose {
            if (torchOn) {
                AudioAndHapticsController.setTorchEnabled(context, false)
            }
        }
    }

    TestShell(
        title = "Haptic Motor & Flash",
        instruction = "Check crispness of vibration & brightness of rear LED flash",
        onClose = {
            if (torchOn) AudioAndHapticsController.setTorchEnabled(context, false)
            onClose()
        },
        onPass = {
            if (torchOn) AudioAndHapticsController.setTorchEnabled(context, false)
            onResult(TestResult.PASS)
        },
        onFail = {
            if (torchOn) AudioAndHapticsController.setTorchEnabled(context, false)
            onResult(TestResult.FAIL)
        },
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = if (hasVibrator) {
                            if (hasAmplitude) "Vibration Motor: Linear / Amplitude" else "Vibration Motor: Standard"
                        } else {
                            "No Vibrator Detected"
                        },
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = { AudioAndHapticsController.triggerHapticPulse(context, strong = false) },
                            enabled = hasVibrator,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Rounded.Vibration, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Crisp Tap")
                        }
                        FilledTonalButton(
                            onClick = { AudioAndHapticsController.triggerHapticPulse(context, strong = true) },
                            enabled = hasVibrator,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Strong Pulse")
                        }
                    }
                }
            }

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = if (hasTorch) "Rear Camera Flash LED" else "Flash LED Not Available",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Button(
                        onClick = {
                            val next = !torchOn
                            val ok = AudioAndHapticsController.setTorchEnabled(context, next)
                            if (ok) torchOn = next
                        },
                        enabled = hasTorch,
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                    ) {
                        Icon(
                            imageVector = if (torchOn) Icons.Rounded.FlashlightOff else Icons.Rounded.FlashlightOn,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(if (torchOn) "Turn Flash Off" else "Turn Flash On")
                    }
                }
            }

            Text(
                text = "Loose screws or replaced frames can make haptics buzz loudly instead of tapping cleanly.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}
