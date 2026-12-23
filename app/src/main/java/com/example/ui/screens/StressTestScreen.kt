package com.example.ui.screens

import android.opengl.GLSurfaceView
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material.icons.rounded.WarningAmber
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.hardware.BenchmarkSummary
import com.example.hardware.CpuStressRunner
import com.example.hardware.GpuStressRenderer
import com.example.hardware.StressCrashGuard
import com.example.hardware.StressCrashMarker
import com.example.hardware.StressDuration
import com.example.hardware.StressMode
import com.example.hardware.StressSample
import com.example.hardware.StressTelemetrySampler
import com.example.model.CheckStatus
import com.example.model.TestResult
import com.example.ui.components.StatusPill
import com.example.ui.components.statusColor
import com.example.ui.theme.LocalStatusColors
import com.example.ui.theme.MonoTextStyle
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.roundToInt

private enum class StressRunState {
    IDLE,
    RUNNING,
    COMPLETED,
    STOPPED_EARLY,
    STOPPED_THERMAL,
}

@Composable
fun StressTestScreen(
    previousCrash: StressCrashMarker?,
    displayWidthPx: Int = 1080,
    displayHeightPx: Int = 2400,
    onDismissPreviousCrash: () -> Unit,
    onAutoResult: (TestResult) -> Unit = {},
    onResult: (TestResult) -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var selectedMode by remember { mutableStateOf(StressMode.COMBINED) }
    var selectedDuration by remember { mutableStateOf(StressDuration.STANDARD) }
    var runState by remember { mutableStateOf(StressRunState.IDLE) }

    val isLowRamDevice = remember(context) {
        val am = context.getSystemService(android.content.Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
        am?.isLowRamDevice == true
    }
    val cpuRunner = remember { CpuStressRunner() }
    var liveFps by remember { mutableFloatStateOf(0f) }
    var glSurfaceViewRef by remember { mutableStateOf<GLSurfaceView?>(null) }
    val renderer = remember {
        GpuStressRenderer { measuredFps ->
            liveFps = measuredFps
        }.apply {
            this.isLowRamDevice = isLowRamDevice
        }
    }

    var elapsedSeconds by remember { mutableIntStateOf(0) }
    val samples = remember { mutableStateListOf<StressSample>() }
    var initialTempC by remember { mutableFloatStateOf(0f) }
    var initialVoltageMv by remember { mutableIntStateOf(0) }
    var peakCpuKops by remember { mutableFloatStateOf(0f) }
    var peakMemMbps by remember { mutableFloatStateOf(0f) }
    var minVoltageMv by remember { mutableIntStateOf(Int.MAX_VALUE) }
    var maxTempC by remember { mutableFloatStateOf(0f) }
    var maxCpuTempC by remember { mutableFloatStateOf(0f) }
    var benchmarkSummary by remember { mutableStateOf<BenchmarkSummary?>(null) }

    fun stopLoad(targetState: StressRunState) {
        cpuRunner.stop()
        renderer.isHeavyMode = false
        StressCrashGuard.markCompletedCleanly(context)
        runState = targetState
        if (targetState == StressRunState.COMPLETED || targetState == StressRunState.STOPPED_THERMAL) {
            val sag = if (initialVoltageMv > 0 && minVoltageMv < Int.MAX_VALUE) {
                (initialVoltageMv - minVoltageMv).coerceAtLeast(0)
            } else {
                0
            }
            val summary = StressTelemetrySampler.computeBenchmarkSummary(
                mode = selectedMode,
                samples = samples.toList(),
                widthPx = displayWidthPx,
                heightPx = displayHeightPx,
                voltageSagMv = sag,
                stoppedThermal = targetState == StressRunState.STOPPED_THERMAL,
            )
            benchmarkSummary = summary
            onAutoResult(if (summary.autoPassed) TestResult.PASS else TestResult.FAIL)
        }
    }

    fun startLoad() {
        samples.clear()
        elapsedSeconds = 0
        peakCpuKops = 0f
        peakMemMbps = 0f
        minVoltageMv = Int.MAX_VALUE
        maxTempC = 0f
        maxCpuTempC = 0f
        benchmarkSummary = null

        val baseline = StressTelemetrySampler.sample(context, 0, 0f, 0f, liveFps)
        initialTempC = baseline.batteryTempC
        initialVoltageMv = baseline.voltageMv
        maxTempC = baseline.batteryTempC
        baseline.cpuTempC?.let { maxCpuTempC = it }
        if (baseline.voltageMv > 0) minVoltageMv = baseline.voltageMv
        samples.add(baseline)

        StressCrashGuard.markStarted(context, selectedMode, selectedDuration.seconds)
        onDismissPreviousCrash()

        if (selectedMode != StressMode.GPU_ONLY) {
            cpuRunner.start(cpuRunner.coreCount, isLowRamDevice)
        }
        renderer.isHeavyMode = selectedMode != StressMode.CPU_ONLY
        runState = StressRunState.RUNNING
    }

    BackHandler {
        if (runState == StressRunState.RUNNING) {
            stopLoad(StressRunState.STOPPED_EARLY)
        }
        onClose()
    }

    // Keep screen awake during active stress test
    DisposableEffect(runState) {
        val window = (context as? android.app.Activity)?.window
        if (runState == StressRunState.RUNNING) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    // Pause/Resume GLSurfaceView properly with lifecycle and clean up threads on exit
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> glSurfaceViewRef?.onPause()
                Lifecycle.Event.ON_RESUME -> glSurfaceViewRef?.onResume()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            cpuRunner.stop()
            renderer.isHeavyMode = false
            if (runState == StressRunState.RUNNING) {
                StressCrashGuard.markCompletedCleanly(context)
            }
        }
    }

    // Live sampling loop every 1 second while running
    LaunchedEffect(runState, selectedMode, selectedDuration) {
        if (runState != StressRunState.RUNNING) return@LaunchedEffect
        val total = selectedDuration.seconds
        for (sec in 1..total) {
            delay(1000L)
            val (cpuRate, memMbps) = if (selectedMode != StressMode.GPU_ONLY) {
                cpuRunner.pollMetrics()
            } else {
                0f to 0f
            }
            val sample = StressTelemetrySampler.sample(context, sec, cpuRate, memMbps, liveFps)
            samples.add(sample)
            elapsedSeconds = sec
            if (cpuRate > peakCpuKops) peakCpuKops = cpuRate
            if (memMbps > peakMemMbps) peakMemMbps = memMbps
            if (sample.batteryTempC > maxTempC) maxTempC = sample.batteryTempC
            sample.cpuTempC?.let { if (it > maxCpuTempC) maxCpuTempC = it }
            if (sample.voltageMv in 1000 until minVoltageMv) minVoltageMv = sample.voltageMv

            if (sample.isThermalHigh) {
                stopLoad(StressRunState.STOPPED_THERMAL)
                return@LaunchedEffect
            }
        }
        stopLoad(StressRunState.COMPLETED)
    }

    // Initial idle reading
    LaunchedEffect(Unit) {
        if (samples.isEmpty()) {
            val idle = StressTelemetrySampler.sample(context, 0, 0f, 0f, 0f)
            samples.add(idle)
            initialTempC = idle.batteryTempC
            initialVoltageMv = idle.voltageMv
            maxTempC = idle.batteryTempC
            idle.cpuTempC?.let { maxCpuTempC = it }
            minVoltageMv = idle.voltageMv
        }
    }

    val latest = samples.lastOrNull()
    val voltageSagMv = if (initialVoltageMv > 0 && minVoltageMv < Int.MAX_VALUE) {
        (initialVoltageMv - minVoltageMv).coerceAtLeast(0)
    } else {
        0
    }
    val tempRiseC = (maxTempC - initialTempC).coerceAtLeast(0f)
    val avgFps = remember(samples.size) {
        val fpsPoints = samples.drop(1).map { it.gpuFps }.filter { it > 0.5f }
        if (fpsPoints.isEmpty()) 0f else fpsPoints.average().toFloat()
    }
    val throttleDropPct = remember(samples.size, peakCpuKops) {
        val cpuPoints = samples.drop(1).map { it.cpuKopsPerSec }.filter { it > 0f }
        if (peakCpuKops <= 0f || cpuPoints.size < 4) {
            0
        } else {
            val tailAvg = cpuPoints.takeLast(3).average().toFloat()
            (((peakCpuKops - tailAvg) / peakCpuKops) * 100f).roundToInt().coerceIn(0, 99)
        }
    }
    val liveCpuStability = remember(samples.size, peakCpuKops) {
        val cpuPoints = samples.drop(1).map { it.cpuKopsPerSec }.filter { it > 0f }
        if (peakCpuKops <= 0f || cpuPoints.isEmpty()) {
            null
        } else {
            val tail = if (cpuPoints.size >= 3) cpuPoints.takeLast((cpuPoints.size / 3).coerceAtLeast(2)).average().toFloat() else cpuPoints.average().toFloat()
            ((tail / peakCpuKops) * 100f).toInt().coerceIn(1, 100)
        }
    }
    val liveGpuStability = remember(samples.size) {
        val fpsPoints = samples.drop(1).map { it.gpuFps }.filter { it > 0.5f }
        val peakFps = fpsPoints.maxOrNull() ?: 0f
        if (peakFps <= 0f || fpsPoints.isEmpty()) {
            null
        } else {
            val low = if (fpsPoints.size >= 3) fpsPoints.sorted().take((fpsPoints.size / 3).coerceAtLeast(2)).average().toFloat() else fpsPoints.average().toFloat()
            ((low / peakFps) * 100f).toInt().coerceIn(1, 100)
        }
    }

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
            // Top bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                IconButton(
                    onClick = {
                        if (runState == StressRunState.RUNNING) stopLoad(StressRunState.STOPPED_EARLY)
                        onClose()
                    },
                    modifier = Modifier.testTag("stress_back_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.action_back),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "CPU & GPU Stress Test",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "${cpuRunner.coreCount} CPU cores • Heavy benchmark • Thermal stop 47.5°C",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                val summary = benchmarkSummary
                StatusPill(
                    label = when (runState) {
                        StressRunState.IDLE -> "READY"
                        StressRunState.RUNNING -> "LOADING"
                        StressRunState.COMPLETED -> if (summary?.autoPassed == true) "AUTO PASS" else "ISSUE"
                        StressRunState.STOPPED_EARLY -> "STOPPED"
                        StressRunState.STOPPED_THERMAL -> "HOT STOP"
                    },
                    status = when (runState) {
                        StressRunState.RUNNING -> CheckStatus.CAUTION
                        StressRunState.COMPLETED -> if (summary?.autoPassed == true) CheckStatus.PASS else CheckStatus.ALERT
                        StressRunState.STOPPED_THERMAL -> CheckStatus.ALERT
                        else -> CheckStatus.INFO
                    },
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Previous unexpected restart alert banner
                AnimatedVisibility(visible = previousCrash != null) {
                    previousCrash?.let { crash ->
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(
                                    1.dp,
                                    LocalStatusColors.current.alert.copy(alpha = 0.6f),
                                    MaterialTheme.shapes.medium,
                                ),
                            color = LocalStatusColors.current.alertContainer,
                            shape = MaterialTheme.shapes.medium,
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.WarningAmber,
                                    contentDescription = null,
                                    tint = LocalStatusColors.current.alert,
                                    modifier = Modifier.size(20.dp),
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Previous Stress Test Interrupted",
                                        style = MaterialTheme.typography.titleSmall.copy(
                                            color = LocalStatusColors.current.alert,
                                            fontWeight = FontWeight.Bold,
                                        ),
                                    )
                                    Text(
                                        text = "The last ${crash.modeLabel} (${crash.durationSeconds}s) run did not finish cleanly. If the phone restarted or froze, treat this as a serious battery/board red flag.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                            }
                        }
                    }
                }

                // Real OpenGL ES 2.0 GPU Stress Viewport
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(172.dp)
                        .clip(MaterialTheme.shapes.large)
                        .border(
                            1.dp,
                            if (runState == StressRunState.RUNNING) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)
                            } else {
                                MaterialTheme.colorScheme.outlineVariant
                            },
                            MaterialTheme.shapes.large,
                        ),
                ) {
                    AndroidView(
                        factory = { ctx ->
                            GLSurfaceView(ctx).apply {
                                setEGLContextClientVersion(2)
                                setRenderer(renderer)
                                renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
                                glSurfaceViewRef = this
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                    // HUD Overlay on GL viewport
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.TopCenter)
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(Color.Black.copy(alpha = 0.58f))
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                        ) {
                            Text(
                                text = when {
                                    runState == StressRunState.RUNNING && selectedMode == StressMode.CPU_ONLY -> "GPU: Idle (CPU + RAM Burn)"
                                    runState == StressRunState.RUNNING && isLowRamDevice -> "GPU FBO: 640² (32x)"
                                    runState == StressRunState.RUNNING -> "GPU FBO: 1280²×2 (64x)"
                                    else -> "GPU FBO: STANDBY"
                                },
                                style = MonoTextStyle.copy(color = Color(0xFFC2EBFF)),
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(Color.Black.copy(alpha = 0.58f))
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                        ) {
                            Text(
                                text = String.format(Locale.US, "%.0f FPS", liveFps),
                                style = MonoTextStyle.copy(
                                    color = Color(0xFF10B981),
                                    fontWeight = FontWeight.Bold,
                                ),
                            )
                        }
                    }
                    // Bottom thermal overlay
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.BottomCenter)
                            .background(Color.Black.copy(alpha = 0.42f))
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val drawText = latest?.powerDrawMa?.let { " • ${it} mA" } ?: ""
                        Text(
                            text = "Thermal: ${latest?.thermalLabel ?: "—"}$drawText",
                            style = MonoTextStyle.copy(color = Color.White),
                        )
                        Text(
                            text = if (runState == StressRunState.RUNNING) {
                                "${elapsedSeconds}s / ${selectedDuration.seconds}s"
                            } else {
                                "RAM Free: ${latest?.availableRamMb ?: 0} MB"
                            },
                            style = MonoTextStyle.copy(color = Color.White.copy(alpha = 0.85f)),
                        )
                    }
                }

                // Controls (Mode & Duration)
                if (runState != StressRunState.RUNNING) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Workload Mode",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            StressMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = selectedMode == mode,
                                    onClick = { selectedMode = mode },
                                    label = { Text(mode.label, maxLines = 1) },
                                    modifier = Modifier.testTag("stress_mode_${mode.name.lowercase()}"),
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                        selectedLabelColor = MaterialTheme.colorScheme.primary,
                                    ),
                                )
                            }
                        }
                        Text(
                            text = "Duration",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            StressDuration.entries.forEach { dur ->
                                FilterChip(
                                    selected = selectedDuration == dur,
                                    onClick = { selectedDuration = dur },
                                    label = { Text(dur.label, maxLines = 1) },
                                    modifier = Modifier.testTag("stress_dur_${dur.seconds}"),
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                        selectedLabelColor = MaterialTheme.colorScheme.primary,
                                    ),
                                )
                            }
                        }
                    }
                } else {
                    LinearProgressIndicator(
                        progress = { elapsedSeconds.toFloat() / selectedDuration.seconds.toFloat() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(4.dp)),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    )
                }

                // Start / Stop primary control
                if (runState == StressRunState.RUNNING) {
                    Button(
                        onClick = { stopLoad(StressRunState.STOPPED_EARLY) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("stress_stop_button"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = LocalStatusColors.current.alert,
                            contentColor = Color.White,
                        ),
                    ) {
                        Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Stop Test (${selectedDuration.seconds - elapsedSeconds}s left)")
                    }
                } else {
                    Button(
                        onClick = { startLoad() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("stress_start_button"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (runState == StressRunState.IDLE) {
                                "Start ${selectedMode.label} Test (${selectedDuration.label})"
                            } else {
                                "Run Again (${selectedDuration.label})"
                            }
                        )
                    }
                }

                // 4 Live Hardware Telemetry Tiles
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    StressMetricTile(
                        title = "CPU Rate",
                        value = String.format(Locale.US, "%.1f k/s", latest?.cpuKopsPerSec ?: 0f),
                        sub = if (throttleDropPct > 0) "Throttle -$throttleDropPct%" else "Peak ${String.format(Locale.US, "%.1f", peakCpuKops)}",
                        icon = Icons.Rounded.Memory,
                        status = if (throttleDropPct >= 35) CheckStatus.CAUTION else CheckStatus.INFO,
                        modifier = Modifier.weight(1f),
                    )
                    StressMetricTile(
                        title = "GPU Frame Rate",
                        value = String.format(Locale.US, "%.0f FPS", liveFps),
                        sub = if (avgFps > 0f) "Avg ${String.format(Locale.US, "%.0f", avgFps)} FPS" else "OpenGL ES 2.0",
                        icon = Icons.Rounded.Speed,
                        status = if ((liveGpuStability ?: 100) < 70) CheckStatus.CAUTION else CheckStatus.INFO,
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    StressMetricTile(
                        title = "Battery Temp",
                        value = String.format(Locale.US, "%.1f°C", latest?.batteryTempC ?: 0f),
                        sub = "Rise +${String.format(Locale.US, "%.1f°C", tempRiseC)}",
                        icon = Icons.Rounded.Thermostat,
                        status = when {
                            (latest?.batteryTempC ?: 0f) >= 44f -> CheckStatus.ALERT
                            (latest?.batteryTempC ?: 0f) >= 40f -> CheckStatus.CAUTION
                            else -> CheckStatus.PASS
                        },
                        modifier = Modifier.weight(1f),
                    )
                    StressMetricTile(
                        title = "Battery Voltage",
                        value = "${latest?.voltageMv ?: 0} mV",
                        sub = "Sag -${voltageSagMv} mV",
                        icon = Icons.Rounded.BatteryAlert,
                        status = when {
                            voltageSagMv >= 280 -> CheckStatus.ALERT
                            voltageSagMv >= 160 -> CheckStatus.CAUTION
                            else -> CheckStatus.PASS
                        },
                        modifier = Modifier.weight(1f),
                    )
                }

                // RAM Bandwidth + Live Stability strip
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    StressMetricTile(
                        title = "RAM Bandwidth",
                        value = String.format(Locale.US, "%.0f MB/s", latest?.memBandwidthMbps ?: 0f),
                        sub = if (peakMemMbps > 0f) "Peak ${String.format(Locale.US, "%.0f", peakMemMbps)} MB/s" else "Streaming copy",
                        icon = Icons.Rounded.Storage,
                        status = CheckStatus.INFO,
                        modifier = Modifier.weight(1f),
                    )
                    StressMetricTile(
                        title = "Live Stability",
                        value = "C ${liveCpuStability?.let { "$it%" } ?: "—"} • G ${liveGpuStability?.let { "$it%" } ?: "—"}",
                        sub = "Target ≥ 70% stable",
                        icon = Icons.Rounded.CheckCircle,
                        status = when {
                            (liveCpuStability ?: 100) < 70 || (liveGpuStability ?: 100) < 70 -> CheckStatus.CAUTION
                            liveCpuStability != null || liveGpuStability != null -> CheckStatus.PASS
                            else -> CheckStatus.INFO
                        },
                        modifier = Modifier.weight(1f),
                    )
                }

                // CPU / SoC Temperature + Live Power Draw row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val cpuTempNow = latest?.cpuTempC
                    StressMetricTile(
                        title = "CPU / SoC Temp",
                        value = cpuTempNow?.let { String.format(Locale.US, "%.1f°C", it) } ?: "Blocked",
                        sub = if (cpuTempNow != null) {
                            val peakStr = if (maxCpuTempC > 0f) "Peak ${String.format(Locale.US, "%.1f°C", maxCpuTempC)}" else "Live"
                            val src = latest.cpuTempSource?.let { " • $it" }.orEmpty()
                            "$peakStr$src"
                        } else {
                            "Hidden by Android OS"
                        },
                        icon = Icons.Rounded.Thermostat,
                        status = when {
                            cpuTempNow == null -> CheckStatus.INFO
                            cpuTempNow >= 85f -> CheckStatus.ALERT
                            cpuTempNow >= 70f -> CheckStatus.CAUTION
                            else -> CheckStatus.PASS
                        },
                        modifier = Modifier.weight(1f),
                    )
                    val powerMa = latest?.powerDrawMa
                    StressMetricTile(
                        title = "Power Draw",
                        value = powerMa?.let { "$it mA" } ?: "N/A",
                        sub = "Thermal: ${latest?.thermalLabel ?: "Nominal"}",
                        icon = Icons.Rounded.Speed,
                        status = if (latest?.isThermalHigh == true) CheckStatus.ALERT else CheckStatus.INFO,
                        modifier = Modifier.weight(1f),
                    )
                }

                // Live Sparkline Charts
                if (samples.size > 1) {
                    SparklineCard(
                        title = if (selectedMode == StressMode.GPU_ONLY) "GPU FPS History" else "CPU Throughput Trend (k ops/s)",
                        values = if (selectedMode == StressMode.GPU_ONLY) {
                            samples.drop(1).map { it.gpuFps }
                        } else {
                            samples.drop(1).map { it.cpuKopsPerSec }
                        },
                        color = MaterialTheme.colorScheme.primary,
                    )
                    SparklineCard(
                        title = "Battery Voltage Stability (mV)",
                        values = samples.map { it.voltageMv.toFloat() },
                        color = when {
                            voltageSagMv >= 280 -> LocalStatusColors.current.alert
                            voltageSagMv >= 160 -> LocalStatusColors.current.caution
                            else -> LocalStatusColors.current.pass
                        },
                    )
                }

                // Post-run Benchmark & Stability Results Card
                val summary = benchmarkSummary
                if ((runState == StressRunState.COMPLETED || runState == StressRunState.STOPPED_THERMAL) && summary != null) {
                    BenchmarkResultsCard(
                        summary = summary,
                        tempRiseC = tempRiseC,
                        voltageSagMv = voltageSagMv,
                        avgFps = avgFps,
                    )
                } else if (runState == StressRunState.IDLE) {
                    Text(
                        text = "Tip: Heat Soak mode runs full-priority big-core 24×24 FP64 matrix math, SHA-256/512 hashing, 8 MB RAM burn, and 2× 1280×1280 offscreen FBO 64-iteration OpenGL passes per frame. Run 3–5 min unplugged to truly warm the phone, expose throttling, and catch weak batteries.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Pass / Issue Footer
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp, bottom = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        if (runState == StressRunState.RUNNING) stopLoad(StressRunState.STOPPED_EARLY)
                        onResult(TestResult.FAIL)
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("stress_mark_fail_button"),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = LocalStatusColors.current.alert,
                    ),
                ) {
                    Icon(Icons.Rounded.Cancel, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.action_fail))
                }
                Button(
                    onClick = {
                        if (runState == StressRunState.RUNNING) stopLoad(StressRunState.STOPPED_EARLY)
                        onResult(TestResult.PASS)
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("stress_mark_pass_button"),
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
    }
}

@Composable
private fun StressMetricTile(
    title: String,
    value: String,
    sub: String,
    icon: ImageVector,
    status: CheckStatus,
    modifier: Modifier = Modifier,
) {
    val accent = statusColor(status)
    Surface(
        modifier = modifier
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                ),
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
private fun SparklineCard(
    title: String,
    values: List<Float>,
    color: Color,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                val min = values.minOrNull() ?: 0f
                val max = values.maxOrNull() ?: 0f
                Text(
                    text = String.format(Locale.US, "%.0f – %.0f", min, max),
                    style = MonoTextStyle.copy(color = MaterialTheme.colorScheme.onSurfaceVariant),
                )
            }
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(66.dp),
            ) {
                if (values.size < 2) return@Canvas
                val minVal = values.minOrNull() ?: 0f
                val maxVal = values.maxOrNull() ?: 1f
                val span = (maxVal - minVal).coerceAtLeast(1f)
                val stepX = size.width / (values.size - 1).coerceAtLeast(1)
                val path = Path()
                values.forEachIndexed { idx, v ->
                    val x = idx * stepX
                    val norm = (v - minVal) / span
                    val y = size.height - (norm * size.height * 0.78f + size.height * 0.11f)
                    if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(
                    path = path,
                    color = color,
                    style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round),
                )
            }
        }
    }
}

@Composable
private fun BenchmarkResultsCard(
    summary: BenchmarkSummary,
    tempRiseC: Float,
    voltageSagMv: Int,
    avgFps: Float,
) {
    val verdictStatus = if (summary.autoPassed) CheckStatus.PASS else CheckStatus.ALERT
    val verdictColor = statusColor(verdictStatus)

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.5.dp, verdictColor.copy(alpha = 0.65f), MaterialTheme.shapes.medium)
            .testTag("benchmark_results_card"),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StatusPill(
                    label = if (summary.autoPassed) "AUTO-RECORDED: PASS" else "AUTO-RECORDED: ISSUE",
                    status = verdictStatus,
                )
                StatusPill(
                    label = summary.tierLabel,
                    status = CheckStatus.INFO,
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = String.format(Locale.US, "%,d", summary.totalScore),
                    style = MaterialTheme.typography.displaySmall.copy(
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    ),
                )
                Text(
                    text = "PartGuard Benchmark Score (for side-by-side comparison)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ScoreChipBox("CPU", String.format(Locale.US, "%,d", summary.cpuScore), Modifier.weight(1f))
                ScoreChipBox("GPU", String.format(Locale.US, "%,d", summary.gpuScore), Modifier.weight(1f))
                ScoreChipBox("RAM", String.format(Locale.US, "%,d", summary.memScore), Modifier.weight(1f))
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                StabilityBarRow("CPU Stability", summary.cpuStabilityPct)
                StabilityBarRow("GPU Stability", summary.gpuStabilityPct)
                StabilityBarRow("Overall Stability", summary.overallStabilityPct, emphasized = true)
            }

            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = summary.verdictTitle,
                        style = MaterialTheme.typography.titleSmall.copy(
                            color = verdictColor,
                            fontWeight = FontWeight.Bold,
                        ),
                    )
                    Text(
                        text = summary.verdictReason,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "Temp rise +${String.format(Locale.US, "%.1f°C", tempRiseC)} • Voltage sag -${voltageSagMv} mV • Avg ${String.format(Locale.US, "%.0f", avgFps)} FPS",
                        style = MonoTextStyle.copy(color = MaterialTheme.colorScheme.onSurface),
                    )
                }
            }
        }
    }
}

@Composable
private fun ScoreChipBox(
    label: String,
    score: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(MaterialTheme.shapes.small)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = score,
            style = MonoTextStyle.copy(
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun StabilityBarRow(
    label: String,
    percent: Int,
    emphasized: Boolean = false,
) {
    val status = when {
        percent >= 80 -> CheckStatus.PASS
        percent >= 70 -> CheckStatus.CAUTION
        else -> CheckStatus.ALERT
    }
    val barColor = statusColor(status)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = if (emphasized) {
                    MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                } else {
                    MaterialTheme.typography.bodySmall
                },
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = "$percent%",
                style = MonoTextStyle.copy(
                    color = barColor,
                    fontWeight = FontWeight.Bold,
                ),
            )
        }
        LinearProgressIndicator(
            progress = { (percent / 100f).coerceIn(0f, 1f) },
            modifier = Modifier
                .fillMaxWidth()
                .height(if (emphasized) 9.dp else 6.dp)
                .clip(RoundedCornerShape(5.dp)),
            color = barColor,
            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        )
    }
}
