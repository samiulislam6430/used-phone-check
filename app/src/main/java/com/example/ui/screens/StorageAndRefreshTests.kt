package com.example.ui.screens

import android.app.Activity
import android.hardware.display.DisplayManager
import android.view.Choreographer
import android.view.Display
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.hardware.StorageBenchPhase
import com.example.hardware.StorageSpeedResult
import com.example.hardware.StorageSpeedTester
import com.example.model.CheckStatus
import com.example.model.DisplayTelemetry
import com.example.model.TestResult
import com.example.ui.components.StatusPill
import com.example.ui.components.statusColor
import com.example.ui.theme.LocalStatusColors
import com.example.ui.theme.MonoTextStyle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun StorageSpeedTestScreen(
    reportedStorageType: String,
    onAutoResult: (TestResult) -> Unit,
    onResult: (TestResult) -> Unit,
    onClose: () -> Unit,
) {
    BackHandler { onClose() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var isRunning by remember { mutableStateOf(false) }
    var phase by remember { mutableStateOf(StorageBenchPhase.IDLE) }
    var progress by remember { mutableFloatStateOf(0f) }
    var liveMbps by remember { mutableFloatStateOf(0f) }
    var result by remember { mutableStateOf<StorageSpeedResult?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    fun startTest() {
        if (isRunning) return
        isRunning = true
        result = null
        errorMessage = null
        progress = 0f
        liveMbps = 0f
        phase = StorageBenchPhase.SEQ_WRITE
        scope.launch {
            runCatching {
                StorageSpeedTester.runBenchmark(context) { nextPhase, frac, speed ->
                    phase = nextPhase
                    progress = frac.coerceIn(0f, 1f)
                    liveMbps = speed
                }
            }.onSuccess { res ->
                result = res
                phase = StorageBenchPhase.DONE
                progress = 1f
                isRunning = false
                onAutoResult(if (res.autoPassed) TestResult.PASS else TestResult.FAIL)
            }.onFailure { err ->
                errorMessage = err.message ?: "Storage benchmark failed."
                phase = StorageBenchPhase.IDLE
                isRunning = false
            }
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
                IconButton(onClick = onClose, modifier = Modifier.testTag("storage_back_button")) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.action_back))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text("Storage Read / Write Test", style = MaterialTheme.typography.titleLarge)
                    Text(
                        text = "Detected: $reportedStorageType • Uses temp cache file (auto-deleted)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Hero Live Speed Panel
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f), MaterialTheme.shapes.large),
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Storage,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(36.dp),
                        )
                        Text(
                            text = if (isRunning) {
                                String.format(Locale.US, "%.0f MB/s", liveMbps)
                            } else {
                                result?.let { "${it.seqWriteMbps.roundToInt()} MB/s" } ?: "Ready"
                            },
                            style = MaterialTheme.typography.displaySmall.copy(
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                            ),
                        )
                        Text(
                            text = if (isRunning) phase.label else result?.estimatedTier ?: "Tap Start to measure real flash speed",
                            style = MonoTextStyle.copy(color = MaterialTheme.colorScheme.primary),
                        )
                        if (isRunning || progress > 0f) {
                            LinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(4.dp)),
                                color = MaterialTheme.colorScheme.primary,
                                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            )
                        }
                    }
                }

                errorMessage?.let { msg ->
                    Surface(
                        color = LocalStatusColors.current.alertContainer,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = msg,
                            color = LocalStatusColors.current.alert,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }

                Button(
                    onClick = { startTest() },
                    enabled = !isRunning,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("storage_start_button"),
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        when {
                            isRunning -> "Running ${phase.label}..."
                            result != null -> "Run Speed Test Again"
                            else -> "Start Storage Speed Test"
                        }
                    )
                }

                result?.let { res ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        MetricBox(
                            label = "Seq Write (fsync)",
                            value = String.format(Locale.US, "%.0f MB/s", res.seqWriteMbps),
                            sub = "Median ${res.seqWriteMinMbps.roundToInt()}–${res.seqWriteMaxMbps.roundToInt()}",
                            accent = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f),
                        )
                        MetricBox(
                            label = "Seq Read",
                            value = String.format(Locale.US, "%.0f MB/s", res.seqReadMbps),
                            sub = if (res.seqReadMbps > 450f && res.seqWriteMbps < 225f) "RAM cache inflated" else "May include OS cache",
                            accent = LocalStatusColors.current.pass,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        MetricBox(
                            label = "Random 4KB Write",
                            value = String.format(Locale.US, "%.1f MB/s", res.randWriteMbps),
                            sub = "${res.randWriteIops} IOPS (sync)",
                            accent = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.weight(1f),
                        )
                        MetricBox(
                            label = "Random 4KB Read",
                            value = String.format(Locale.US, "%.1f MB/s", res.randReadMbps),
                            sub = "${res.randReadIops} IOPS",
                            accent = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.weight(1f),
                        )
                    }

                    val vStatus = when {
                        !res.autoPassed -> CheckStatus.ALERT
                        res.isBorderline -> CheckStatus.CAUTION
                        else -> CheckStatus.PASS
                    }
                    val vColor = statusColor(vStatus)
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.5.dp, vColor.copy(alpha = 0.6f), MaterialTheme.shapes.medium)
                            .testTag("storage_result_card"),
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                StatusPill(
                                    label = if (res.autoPassed) "AUTO-RECORDED: PASS" else "AUTO-RECORDED: ISSUE",
                                    status = vStatus,
                                )
                                StatusPill(
                                    label = res.estimatedTier,
                                    status = if (res.isBorderline) CheckStatus.CAUTION else CheckStatus.INFO,
                                )
                            }
                            Text(
                                text = res.verdictTitle,
                                style = MaterialTheme.typography.titleSmall.copy(
                                    color = vColor,
                                    fontWeight = FontWeight.Bold,
                                ),
                            )
                            Text(
                                text = res.verdictReason,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    Text(
                        text = "Estimate guide (median sustained fsync Write, ${res.testFileSizeMb} MB file): <175 MB/s ≈ eMMC 5.1 • 175–225 MB/s = Overlap zone • 225–420 MB/s ≈ UFS 2.0/2.1 • 420–850 MB/s ≈ UFS 2.2/3.0 • 850–1700 MB/s ≈ UFS 3.1 • >1700 MB/s ≈ UFS 4.0.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } ?: run {
                    Text(
                        text = "Tip: Because Android hides the exact chip controller on most phones, this test uses a sustained median fsync write (discarding the initial cache burst) and uncached 4KB sync writes to estimate eMMC 5.1 vs UFS.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            SimplePassFailBar(
                onPass = { onResult(TestResult.PASS) },
                onFail = { onResult(TestResult.FAIL) },
            )
        }
    }
}

@Composable
fun RefreshRatePushTestScreen(
    display: DisplayTelemetry,
    onAutoResult: (TestResult) -> Unit,
    onResult: (TestResult) -> Unit,
    onClose: () -> Unit,
) {
    BackHandler { onClose() }
    val context = LocalContext.current
    val activity = context as? Activity

    val maxSupportedHz = remember(display) {
        display.supportedRefreshHz.maxOrNull() ?: display.currentRefreshHz
    }
    val maxHzInt = maxSupportedHz.roundToInt()

    var forceMaxHz by remember { mutableStateOf(false) }
    var isTesting by remember { mutableStateOf(false) }
    var elapsedSec by remember { mutableIntStateOf(0) }
    val testDurationSec = 10

    var activeModeHz by remember { mutableFloatStateOf(display.currentRefreshHz) }
    var measuredFps by remember { mutableFloatStateOf(display.currentRefreshHz) }
    var idleHz by remember { mutableFloatStateOf(0f) }
    var touchPeakHz by remember { mutableFloatStateOf(0f) }
    var peakFps by remember { mutableFloatStateOf(0f) }
    var droppedFrames by remember { mutableIntStateOf(0) }
    var avgJitterMs by remember { mutableFloatStateOf(0f) }
    var finished by remember { mutableStateOf(false) }
    var autoPassed by remember { mutableStateOf<Boolean?>(null) }
    var isTouching by remember { mutableStateOf(false) }
    var lastTouchAtMs by remember { mutableLongStateOf(0L) }

    val scrollState = rememberScrollState()
    val isScrolling = scrollState.isScrollInProgress
    val isActivelyInteracting = isTouching || isScrolling

    // Live state references so a single leak-proof Choreographer callback sees fresh values
    val currentTesting by rememberUpdatedState(isTesting)
    val currentTouching by rememberUpdatedState(isTouching)
    val currentScrolling by rememberUpdatedState(isScrolling)
    val currentForceMax by rememberUpdatedState(forceMaxHz)
    val currentLastTouchMs by rememberUpdatedState(lastTouchAtMs)

    var animTimeSec by remember { mutableFloatStateOf(0f) }

    // Apply preferred display mode ONLY when Force Max Hz or active 10s verification is ON.
    // In Adaptive mode (default), leave OS free to drop to 60Hz while idle and boost on touch/scroll!
    DisposableEffect(forceMaxHz, isTesting) {
        val window = activity?.window
        val dm = context.getSystemService(DisplayManager::class.java)
        val disp = dm?.getDisplay(Display.DEFAULT_DISPLAY)
        val bestMode = disp?.supportedModes?.maxByOrNull { it.refreshRate }
        if (window != null) {
            val lp = window.attributes
            if ((forceMaxHz || isTesting) && bestMode != null) {
                lp.preferredDisplayModeId = bestMode.modeId
                lp.preferredRefreshRate = bestMode.refreshRate
            } else {
                lp.preferredDisplayModeId = 0
                lp.preferredRefreshRate = 0f
            }
            window.attributes = lp
            activeModeHz = disp?.mode?.refreshRate ?: activeModeHz
        }
        onDispose {
            if (window != null && !forceMaxHz && !isTesting) {
                val lp = window.attributes
                lp.preferredDisplayModeId = 0
                lp.preferredRefreshRate = 0f
                window.attributes = lp
            }
        }
    }

    // Restore default mode cleanly when leaving screen
    DisposableEffect(Unit) {
        onDispose {
            activity?.window?.let { window ->
                val lp = window.attributes
                lp.preferredDisplayModeId = 0
                lp.preferredRefreshRate = 0f
                window.attributes = lp
            }
        }
    }

    // SINGLE leak-proof Choreographer callback + DisplayListener!
    // Uses `isDisposed` guard so removeFrameCallback race can NEVER stack duplicate callbacks.
    DisposableEffect(Unit) {
        val choreographer = Choreographer.getInstance()
        val dm = context.getSystemService(DisplayManager::class.java)
        val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
        val expectedIntervalMs = 1000f / maxSupportedHz.coerceAtLeast(30f)
        val saneMaxHz = maxOf(maxSupportedHz * 1.06f, 65f)

        var isDisposed = false
        var localLastFrameNanos = 0L
        var localWindowStartNanos = 0L
        var localWindowFrames = 0
        var localJitterAccumMs = 0f
        var localJitterSamples = 0
        var localDropped = 0
        var wasTesting = false

        val displayListener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = Unit
            override fun onDisplayRemoved(displayId: Int) = Unit
            override fun onDisplayChanged(displayId: Int) {
                if (isDisposed || displayId != Display.DEFAULT_DISPLAY) return
                dm?.getDisplay(Display.DEFAULT_DISPLAY)?.mode?.refreshRate?.let { modeHz ->
                    activeModeHz = modeHz
                }
            }
        }
        dm?.registerDisplayListener(displayListener, mainHandler)

        val callback = object : Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                if (isDisposed) return

                // Reset test counters cleanly when a new 10s run starts
                if (currentTesting && !wasTesting) {
                    localJitterAccumMs = 0f
                    localJitterSamples = 0
                    localDropped = 0
                }
                wasTesting = currentTesting

                val dtNanos = if (localLastFrameNanos == 0L) 0L else frameTimeNanos - localLastFrameNanos
                // Guard against duplicate/zero-delta vsync callbacks on quirky OEM ROMs (< 2.5ms)
                if (localLastFrameNanos != 0L && dtNanos >= 2_500_000L) {
                    val dtMs = dtNanos / 1_000_000f
                    animTimeSec += (dtMs / 1000f).coerceAtMost(0.08f)

                    if (currentTesting) {
                        localJitterAccumMs += abs(dtMs - expectedIntervalMs)
                        localJitterSamples++
                        if (dtMs > expectedIntervalMs * 1.55f) {
                            localDropped++
                        }
                    }

                    if (localWindowStartNanos == 0L) {
                        localWindowStartNanos = frameTimeNanos
                        localWindowFrames = 0
                    }
                    localWindowFrames++
                    val spanNanos = frameTimeNanos - localWindowStartNanos
                    if (spanNanos >= 350_000_000L) {
                        val rawFps = (localWindowFrames * 1_000_000_000f) / spanNanos.toFloat()
                        val fps = rawFps.coerceIn(1f, saneMaxHz)
                        measuredFps = fps
                        val liveModeHz = dm?.getDisplay(Display.DEFAULT_DISPLAY)?.mode?.refreshRate
                        if (liveModeHz != null && liveModeHz > 0f) {
                            activeModeHz = liveModeHz
                        }
                        if (currentTesting) {
                            if (fps > peakFps) peakFps = fps
                            droppedFrames = localDropped
                            if (localJitterSamples > 0) {
                                avgJitterMs = localJitterAccumMs / localJitterSamples.toFloat()
                            }
                        }
                        val nowMs = android.os.SystemClock.uptimeMillis()
                        val interactingRecently = currentTouching || currentScrolling ||
                            (currentLastTouchMs > 0L && (nowMs - currentLastTouchMs) < 900L)
                        if (interactingRecently) {
                            if (fps > touchPeakHz) touchPeakHz = fps
                        } else if (!currentForceMax && !currentTesting) {
                            idleHz = if (idleHz == 0f) fps else (idleHz * 0.72f) + (fps * 0.28f)
                        }
                        localWindowStartNanos = frameTimeNanos
                        localWindowFrames = 0
                    }
                }
                localLastFrameNanos = frameTimeNanos

                if (!isDisposed) {
                    choreographer.postFrameCallback(this)
                }
            }
        }
        choreographer.postFrameCallback(callback)
        onDispose {
            isDisposed = true
            choreographer.removeFrameCallback(callback)
            dm?.unregisterDisplayListener(displayListener)
        }
    }

    LaunchedEffect(isTesting) {
        if (!isTesting) return@LaunchedEffect
        for (sec in 1..testDurationSec) {
            delay(1000L)
            elapsedSec = sec
        }
        isTesting = false
        finished = true
        val effective = maxOf(peakFps, touchPeakHz, activeModeHz)
        val passThreshold = if (maxSupportedHz >= 85f) maxSupportedHz * 0.88f else 54f
        val passed = effective >= passThreshold
        autoPassed = passed
        onAutoResult(if (passed) TestResult.PASS else TestResult.FAIL)
    }

    fun startRun() {
        elapsedSec = 0
        peakFps = 0f
        droppedFrames = 0
        avgJitterMs = 0f
        finished = false
        autoPassed = null
        isTesting = true
    }

    val liveDisplayHz = measuredFps.roundToInt().coerceIn(0, maxOf((maxSupportedHz * 1.06f).roundToInt(), 65))
    val passThreshold = if (maxSupportedHz >= 85f) maxSupportedHz * 0.88f else 54f
    val reachedMaxNow = measuredFps >= passThreshold || activeModeHz >= maxSupportedHz - 3f
    val stuckAt60 = maxSupportedHz >= 85f && isActivelyInteracting && maxOf(measuredFps, activeModeHz) in 45f..66f
    val accent = when {
        reachedMaxNow -> LocalStatusColors.current.pass
        stuckAt60 -> LocalStatusColors.current.alert
        else -> LocalStatusColors.current.caution
    }
    val interactionLabel = when {
        isScrolling -> "SCROLLING"
        isTouching -> "TOUCHING"
        else -> "IDLE"
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .pointerInput(Unit) {
                    // Non-blocking Initial pass observes touch everywhere without intercepting scroll/buttons
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val anyDown = event.changes.any { it.pressed }
                            isTouching = anyDown
                            if (anyDown) {
                                lastTouchAtMs = android.os.SystemClock.uptimeMillis()
                            }
                        }
                    }
                },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    IconButton(onClick = onClose, modifier = Modifier.testTag("refresh_back_button")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Live Refresh Rate Tester", style = MaterialTheme.typography.titleLarge)
                        Text(
                            text = "Modes: ${display.supportedRefreshHz.joinToString("/") { "${it.roundToInt()}" }} Hz • Max: $maxHzInt Hz",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    StatusPill(
                        label = interactionLabel,
                        status = if (isActivelyInteracting) CheckStatus.PASS else CheckStatus.INFO,
                    )
                }

                // Mode toggle: Adaptive (real Idle vs Touch/Scroll!) vs Force Max Hz
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp, bottom = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = !forceMaxHz,
                        onClick = { forceMaxHz = false },
                        label = { Text("Adaptive (Touch/Scroll)") },
                        modifier = Modifier.weight(1f).testTag("refresh_mode_adaptive"),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.primary,
                        ),
                    )
                    FilterChip(
                        selected = forceMaxHz,
                        onClick = { forceMaxHz = true },
                        label = { Text("Force Max ($maxHzInt Hz)") },
                        modifier = Modifier.weight(1f).testTag("refresh_mode_force"),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.primary,
                        ),
                    )
                }

                // Pinned Floating Big Hz Overlay Card directly over the display
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp)
                        .border(2.dp, accent.copy(alpha = 0.8f), MaterialTheme.shapes.large)
                        .testTag("refresh_floating_hz_badge"),
                    shape = MaterialTheme.shapes.large,
                    color = Color(0xFF0A1219),
                    shadowElevation = 6.dp,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "$liveDisplayHz Hz",
                                style = MaterialTheme.typography.displaySmall.copy(
                                    fontSize = 40.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = accent,
                                ),
                            )
                            Text(
                                text = when {
                                    maxSupportedHz >= 85f && reachedMaxNow -> "FULL ${maxSupportedHz.roundToInt()} Hz ACTIVE!"
                                    maxSupportedHz >= 85f && isActivelyInteracting && liveDisplayHz in 45..66 -> "STUCK AT 60 Hz ON TOUCH!"
                                    maxSupportedHz >= 85f && liveDisplayHz in 45..66 -> "Idle at ${liveDisplayHz}Hz — Scroll to push!"
                                    maxSupportedHz < 85f && reachedMaxNow -> "60 Hz Panel Smooth"
                                    else -> "Touch or scroll screen..."
                                },
                                style = MonoTextStyle.copy(
                                    color = Color.White,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                            )
                        }
                        Column(
                            horizontalAlignment = Alignment.End,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = "MODE ${activeModeHz.roundToInt()} Hz",
                                style = MonoTextStyle.copy(color = Color(0xFF94A3B8)),
                            )
                            Text(
                                text = "PEAK ${maxOf(touchPeakHz, peakFps, measuredFps).roundToInt()} Hz",
                                style = MonoTextStyle.copy(
                                    color = accent,
                                    fontWeight = FontWeight.Bold,
                                ),
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(scrollState)
                        .padding(vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // Real-time TestUFO-style motion smoothness canvas
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(150.dp)
                            .clip(MaterialTheme.shapes.large)
                            .background(Color(0xFF0A0F14))
                            .border(1.dp, accent.copy(alpha = 0.5f), MaterialTheme.shapes.large),
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val lanes = 3
                            val laneH = size.height / lanes
                            val speeds = floatArrayOf(0.55f, 1.0f, 1.75f)
                            val colors = listOf(Color(0xFF38BDF8), Color(0xFF10B981), Color(0xFFF59E0B))
                            for (i in 0 until lanes) {
                                val cy = laneH * i + laneH / 2f
                                drawLine(
                                    color = Color.White.copy(alpha = 0.1f),
                                    start = Offset(0f, laneH * (i + 1)),
                                    end = Offset(size.width, laneH * (i + 1)),
                                    strokeWidth = 1.dp.toPx(),
                                )
                                val travel = size.width + 64.dp.toPx()
                                val x = ((animTimeSec * 240f * speeds[i]) % travel) - 32.dp.toPx()
                                drawRoundRect(
                                    color = colors[i],
                                    topLeft = Offset(x, cy - 14.dp.toPx()),
                                    size = Size(44.dp.toPx(), 28.dp.toPx()),
                                    cornerRadius = CornerRadius(8.dp.toPx(), 8.dp.toPx()),
                                )
                            }
                        }
                    }

                    if (isTesting) {
                        LinearProgressIndicator(
                            progress = { elapsedSec.toFloat() / testDurationSec.toFloat() },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(4.dp)),
                            color = accent,
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        )
                    }

                    Button(
                        onClick = { startRun() },
                        enabled = !isTesting,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("refresh_start_button"),
                    ) {
                        Icon(Icons.Rounded.Speed, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            when {
                                isTesting -> "Measuring Max Hz (${testDurationSec - elapsedSec}s left)..."
                                finished -> "Run 10s Test Again"
                                else -> "Run 10s Max Hz Verification"
                            }
                        )
                    }

                    // Live Idle vs Touch/Scroll Peak Breakdown
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        MetricBox(
                            label = "Idle Resting Hz",
                            value = if (idleHz > 0f) "${idleHz.roundToInt()} Hz" else "—",
                            sub = "When hands off",
                            accent = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f),
                        )
                        MetricBox(
                            label = "Touch / Scroll Peak",
                            value = if (touchPeakHz > 0f) "${touchPeakHz.roundToInt()} Hz" else "Scroll ↓",
                            sub = "Target ${maxSupportedHz.roundToInt()} Hz",
                            accent = if (touchPeakHz >= passThreshold) LocalStatusColors.current.pass else LocalStatusColors.current.caution,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        MetricBox(
                            label = "Frame Drops",
                            value = "$droppedFrames",
                            sub = "During 10s check",
                            accent = if (droppedFrames > 15) LocalStatusColors.current.caution else LocalStatusColors.current.pass,
                            modifier = Modifier.weight(1f),
                        )
                        MetricBox(
                            label = "Frame Jitter",
                            value = String.format(Locale.US, "%.2f ms", avgJitterMs),
                            sub = "Ideal ${String.format(Locale.US, "%.1f", 1000f / maxSupportedHz.coerceAtLeast(30f))} ms",
                            accent = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.weight(1f),
                        )
                    }

                    if (finished && autoPassed != null) {
                        val passed = autoPassed == true
                        val vStatus = if (passed) CheckStatus.PASS else CheckStatus.CAUTION
                        val vColor = statusColor(vStatus)
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.5.dp, vColor.copy(alpha = 0.6f), MaterialTheme.shapes.medium)
                                .testTag("refresh_result_card"),
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                StatusPill(
                                    label = if (passed) "AUTO-RECORDED: PASS" else "AUTO-RECORDED: CAPPED / ISSUE",
                                    status = vStatus,
                                )
                                Text(
                                    text = if (passed) {
                                        "Screen pushed ${maxOf(peakFps, touchPeakHz, measuredFps).roundToInt()} Hz smoothly!"
                                    } else {
                                        "Stuck near ${maxOf(peakFps, touchPeakHz, measuredFps).roundToInt()} Hz (max ${maxSupportedHz.roundToInt()} Hz)"
                                    },
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        color = vColor,
                                        fontWeight = FontWeight.Bold,
                                    ),
                                )
                                Text(
                                    text = if (passed) {
                                        "The display driver unlocked and sustained its highest refresh rate mode cleanly."
                                    } else {
                                        "Check Settings → Display → Refresh Rate and disable Battery Saver. If a 90/120Hz phone still stays locked at 60Hz while scrolling, it may have a cheap replaced display."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    // Scroll Arena Strip so user can flick up/down fast and watch the floating Hz jump live!
                    Text(
                        text = "Flick & Scroll Test Feed ↑↓",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    Text(
                        text = "Scroll fast up and down below while watching the big Hz number above jump to $maxHzInt Hz (or stay locked at 60 Hz).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    val stripColors = listOf(
                        Color(0xFF0EA5E9),
                        Color(0xFF10B981),
                        Color(0xFFF59E0B),
                        Color(0xFF6366F1),
                        Color(0xFFEC4899),
                        Color(0xFF14B8A6),
                    )
                    repeat(12) { idx ->
                        val stripeColor = stripColors[idx % stripColors.size]
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, stripeColor.copy(alpha = 0.4f), MaterialTheme.shapes.small),
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(14.dp)
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(stripeColor),
                                    )
                                    Text(
                                        text = "Motion Row #${idx + 1} — Flick fast!",
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                                Text(
                                    text = "$liveDisplayHz Hz",
                                    style = MonoTextStyle.copy(color = stripeColor, fontWeight = FontWeight.Bold),
                                )
                            }
                        }
                    }
                }

                SimplePassFailBar(
                    onPass = { onResult(TestResult.PASS) },
                    onFail = { onResult(TestResult.FAIL) },
                )
            }
        }
    }
}

@Composable
private fun MetricBox(
    label: String,
    value: String,
    sub: String,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                ),
                maxLines = 1,
            )
            Text(
                text = sub,
                style = MonoTextStyle.copy(color = accent),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SimplePassFailBar(
    onPass: () -> Unit,
    onFail: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp, bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        OutlinedButton(
            onClick = onFail,
            modifier = Modifier.weight(1f).height(50.dp),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = LocalStatusColors.current.alert),
        ) {
            Icon(Icons.Rounded.Cancel, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.action_fail))
        }
        Button(
            onClick = onPass,
            modifier = Modifier.weight(1f).height(50.dp),
            colors = ButtonDefaults.buttonColors(containerColor = LocalStatusColors.current.pass, contentColor = Color.White),
        ) {
            Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.action_pass))
        }
    }
}
