package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.hardware.StressCrashMarker
import com.example.model.CheckStatus
import com.example.model.CriticalSignal
import com.example.model.HardwareSnapshot
import com.example.model.IntegrityScoreBreakdown
import com.example.model.ManualTestId
import com.example.model.PhysicalChecklistItem
import com.example.model.TestResult
import com.example.ui.components.IntegrityArcGauge
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.statusColor
import com.example.ui.components.statusContainerColor
import com.example.ui.theme.HeroScrimEnd
import com.example.ui.theme.HeroScrimStart
import com.example.ui.theme.HeroTextPrimary
import com.example.ui.theme.HeroTextSecondary
import com.example.ui.theme.LocalStatusColors
import com.example.ui.theme.MonoTextStyle

@Composable
fun OverviewScreen(
    snapshot: HardwareSnapshot,
    score: IntegrityScoreBreakdown,
    manualResults: Map<ManualTestId, TestResult>,
    checklist: List<PhysicalChecklistItem>,
    honestyExpanded: Boolean,
    previousStressCrash: StressCrashMarker? = null,
    onDismissStressCrash: () -> Unit = {},
    onToggleHonesty: () -> Unit,
    onRescan: () -> Unit,
    onNavigateToTests: () -> Unit,
    onNavigateToParts: () -> Unit,
    onOpenStressTest: () -> Unit = {},
    onOpenStorageTest: () -> Unit = {},
    onOpenRefreshRateTest: () -> Unit = {},
    onOpenSaveReport: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val supportedTests = manualResults.entries.filter { it.value != TestResult.UNSUPPORTED }
    val testedCount = supportedTests.count { it.value == TestResult.PASS || it.value == TestResult.FAIL }
    val passedCount = supportedTests.count { it.value == TestResult.PASS }
    val checklistDone = checklist.count { it.checked }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // 1. Hero Blueprint Banner with Animated Integrity Gauge
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.large)
                    .border(
                        1.dp,
                        MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                        MaterialTheme.shapes.large,
                    ),
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_hero_schematic_1797946794604),
                    contentDescription = stringResource(R.string.cd_hero_schematic),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.matchParentSize(),
                )
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(
                            Brush.horizontalGradient(
                                colors = listOf(HeroScrimStart, HeroScrimStart.copy(alpha = 0.72f), HeroScrimEnd)
                            )
                        ),
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            StatusPill(
                                label = score.verdict,
                                status = score.verdictStatus,
                            )
                            Text(
                                text = "${snapshot.identity.brand} ${snapshot.identity.model}",
                                style = MaterialTheme.typography.headlineMedium,
                                color = HeroTextPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = snapshot.identity.socLabel,
                                style = MonoTextStyle.copy(color = HeroTextSecondary),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "Android ${snapshot.identity.androidVersion} • ${snapshot.cameras.size} Cams • ${snapshot.sensors.size} Sensors",
                                style = MaterialTheme.typography.bodySmall,
                                color = HeroTextSecondary,
                            )
                        }
                        IntegrityArcGauge(
                            score = score.totalScore,
                            status = score.verdictStatus,
                            size = 116.dp,
                            strokeWidth = 10.dp,
                            onDarkBackdrop = true,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            onClick = onNavigateToTests,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("hero_run_tests_button"),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                            ),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Checklist,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.action_start_tests), maxLines = 1)
                        }
                        FilledTonalButton(
                            onClick = onRescan,
                            modifier = Modifier.testTag("hero_rescan_button"),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = Color.White.copy(alpha = 0.14f),
                                contentColor = HeroTextPrimary,
                            ),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = stringResource(R.string.action_scan_now),
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.action_scan_now))
                        }
                    }
                }
            }
        }

        // 2. Previous Stress-Test Restart Warning (if phone rebooted mid-test)
        if (previousStressCrash != null) {
            item {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(
                            1.dp,
                            LocalStatusColors.current.alert.copy(alpha = 0.65f),
                            MaterialTheme.shapes.medium,
                        )
                        .testTag("overview_crash_alert_card"),
                    color = LocalStatusColors.current.alertContainer,
                    shape = MaterialTheme.shapes.medium,
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.WarningAmber,
                                contentDescription = null,
                                tint = LocalStatusColors.current.alert,
                                modifier = Modifier.size(20.dp),
                            )
                            Text(
                                text = "Phone Restarted During Last Stress Test",
                                style = MaterialTheme.typography.titleSmall.copy(
                                    color = LocalStatusColors.current.alert,
                                    fontWeight = FontWeight.Bold,
                                ),
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Text(
                            text = "The previous ${previousStressCrash.modeLabel} (${previousStressCrash.durationSeconds}s) test never finished cleanly. This is a strong warning of battery sag or board instability under load.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = onOpenStressTest) {
                                Text("Open Stress Test")
                            }
                            TextButton(onClick = onDismissStressCrash) {
                                Text("Dismiss")
                            }
                        }
                    }
                }
            }
        }

        // 2a. Highlighted CPU & GPU Stress Test Card (immediately visible above the fold)
        item {
            val stressResult = manualResults[ManualTestId.CPU_GPU_STRESS] ?: TestResult.UNTESTED
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.medium)
                    .border(
                        1.5.dp,
                        MaterialTheme.colorScheme.secondary.copy(alpha = 0.6f),
                        MaterialTheme.shapes.medium,
                    )
                    .clickable { onOpenStressTest() }
                    .testTag("overview_stress_test_card"),
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.35f),
                shape = MaterialTheme.shapes.medium,
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.secondaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Speed,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "CPU & GPU Stress Test",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "Tap to test restart risk, voltage sag, FPS & heat",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    StatusPill(
                        label = when (stressResult) {
                            TestResult.PASS -> "PASS"
                            TestResult.FAIL -> "ISSUE"
                            else -> "START"
                        },
                        status = when (stressResult) {
                            TestResult.PASS -> CheckStatus.PASS
                            TestResult.FAIL -> CheckStatus.ALERT
                            else -> CheckStatus.INFO
                        },
                    )
                }
            }
        }

        // 2a-ii. Separate Dedicated Quick Cards: Storage Speed & Display Refresh Rate Hz
        item {
            val storageResult = manualResults[ManualTestId.STORAGE_SPEED] ?: TestResult.UNTESTED
            val refreshResult = manualResults[ManualTestId.REFRESH_RATE_PUSH] ?: TestResult.UNTESTED
            val maxHz = snapshot.display.supportedRefreshHz.maxOrNull()?.toInt() ?: 60
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                QuickToolCard(
                    title = "Storage Speed",
                    subtitle = "${snapshot.deepSpecs.storageType} • R/W",
                    icon = Icons.Rounded.Storage,
                    result = storageResult,
                    onClick = onOpenStorageTest,
                    testTag = "overview_storage_test_card",
                    modifier = Modifier.weight(1f),
                )
                QuickToolCard(
                    title = "Refresh Rate",
                    subtitle = "Push max $maxHz Hz",
                    icon = Icons.Rounded.Tune,
                    result = refreshResult,
                    onClick = onOpenRefreshRateTest,
                    testTag = "overview_refresh_test_card",
                    modifier = Modifier.weight(1f),
                )
            }
        }

        // 2b. Quick Score Breakdown Strip
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                MetricTile(
                    label = "Auto Passed",
                    value = "${score.autoChecksPassed}/${score.autoChecksTotal}",
                    color = LocalStatusColors.current.pass,
                    modifier = Modifier.weight(1f),
                )
                MetricTile(
                    label = "Cautions",
                    value = "${score.cautionFlags}",
                    color = LocalStatusColors.current.caution,
                    modifier = Modifier.weight(1f),
                )
                MetricTile(
                    label = "Alerts",
                    value = "${score.alertFlags}",
                    color = LocalStatusColors.current.alert,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        // 3. Honest Transparency Banner
        item {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.medium)
                    .border(
                        1.dp,
                        LocalStatusColors.current.caution.copy(alpha = 0.35f),
                        MaterialTheme.shapes.medium,
                    )
                    .clickable { onToggleHonesty() }
                    .testTag("honesty_banner_card"),
                color = LocalStatusColors.current.cautionContainer.copy(alpha = 0.55f),
                shape = MaterialTheme.shapes.medium,
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = LocalStatusColors.current.caution,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = stringResource(R.string.honesty_banner_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(
                            imageVector = if (honestyExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    AnimatedVisibility(visible = honestyExpanded) {
                        Text(
                            text = stringResource(R.string.honesty_banner_body),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.9f),
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                }
            }
        }

        // 4. Critical Integrity Signals (2x2 Grid)
        item {
            SectionHeader(
                title = stringResource(R.string.key_signals_title),
                subtitle = "Live signals most likely to reveal swaps or tampering",
                trailing = {
                    TextButton(onClick = onNavigateToParts) {
                        Text("All Parts")
                    }
                },
            )
        }

        item {
            val signals = snapshot.criticalSignals
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (signals.isNotEmpty()) {
                        SignalCard(
                            signal = signals[0],
                            icon = Icons.Rounded.Shield,
                            onClick = onNavigateToParts,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (signals.size > 1) {
                        SignalCard(
                            signal = signals[1],
                            icon = Icons.Rounded.VerifiedUser,
                            onClick = onNavigateToParts,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (signals.size > 2) {
                        SignalCard(
                            signal = signals[2],
                            icon = Icons.Rounded.Security,
                            onClick = onNavigateToParts,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (signals.size > 3) {
                        SignalCard(
                            signal = signals[3],
                            icon = Icons.Rounded.BatteryChargingFull,
                            onClick = onNavigateToParts,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }

        // 5. Buyer Hands-On Test Progress Card
        item {
            val totalInteractive = supportedTests.size.coerceAtLeast(1)
            val progress = testedCount.toFloat() / totalInteractive.toFloat()
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.medium)
                    .border(
                        1.dp,
                        MaterialTheme.colorScheme.outlineVariant,
                        MaterialTheme.shapes.medium,
                    )
                    .clickable { onNavigateToTests() }
                    .testTag("overview_buyer_tests_card"),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = MaterialTheme.shapes.medium,
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Memory,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.buyer_tests_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "$passedCount passed of $totalInteractive tests • $checklistDone/${checklist.size} physical checks",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                            contentDescription = "Open tests",
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(7.dp)
                            .clip(RoundedCornerShape(4.dp)),
                        color = if (score.manualFailed > 0) LocalStatusColors.current.alert else LocalStatusColors.current.pass,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    )
                }
            }
        }

        // 6. Save Snapshot Callout
        item {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.medium)
                    .clickable { onOpenSaveReport() }
                    .border(
                        1.dp,
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.3f),
                        MaterialTheme.shapes.medium,
                    ),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.32f),
                shape = MaterialTheme.shapes.medium,
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Save timestamped snapshot",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "Store this phone's readings locally or share with a technician.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricTile(
    label: String,
    value: String,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.Start,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge.copy(
                    color = color,
                    fontWeight = FontWeight.Bold,
                ),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SignalCard(
    signal: CriticalSignal,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val accent = statusColor(signal.status)
    Surface(
        modifier = modifier
            .clip(MaterialTheme.shapes.medium)
            .border(
                1.dp,
                if (signal.status == CheckStatus.ALERT) accent.copy(alpha = 0.55f) else MaterialTheme.colorScheme.outlineVariant,
                MaterialTheme.shapes.medium,
            )
            .clickable { onClick() },
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(statusContainerColor(signal.status)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(RoundedCornerShape(50))
                        .background(accent),
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = signal.title,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = signal.value,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = signal.subtitle,
                    style = MonoTextStyle.copy(color = accent),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun QuickToolCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    result: TestResult,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
) {
    val status = when (result) {
        TestResult.PASS -> CheckStatus.PASS
        TestResult.FAIL -> CheckStatus.ALERT
        else -> CheckStatus.INFO
    }
    val accent = statusColor(status)
    Surface(
        modifier = modifier
            .clip(MaterialTheme.shapes.medium)
            .border(
                1.dp,
                when (result) {
                    TestResult.PASS -> accent.copy(alpha = 0.55f)
                    TestResult.FAIL -> accent.copy(alpha = 0.6f)
                    else -> MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                },
                MaterialTheme.shapes.medium,
            )
            .clickable { onClick() }
            .testTag(testTag),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.medium,
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                }
                StatusPill(
                    label = when (result) {
                        TestResult.PASS -> "PASS"
                        TestResult.FAIL -> "ISSUE"
                        else -> "OPEN"
                    },
                    status = status,
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MonoTextStyle.copy(color = MaterialTheme.colorScheme.onSurfaceVariant),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
