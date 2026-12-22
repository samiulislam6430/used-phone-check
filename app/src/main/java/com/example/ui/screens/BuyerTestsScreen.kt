package com.example.ui.screens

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Brightness6
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.BatteryTelemetry
import com.example.model.CheckStatus
import com.example.model.ManualTestId
import com.example.model.PhysicalChecklistItem
import com.example.model.TestResult
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.statusColor
import com.example.ui.components.statusContainerColor
import com.example.ui.theme.MonoTextStyle

@Composable
fun BuyerTestsScreen(
    manualResults: Map<ManualTestId, TestResult>,
    checklist: List<PhysicalChecklistItem>,
    battery: BatteryTelemetry,
    onOpenTest: (ManualTestId) -> Unit,
    onToggleChecklist: (String) -> Unit,
    onRefreshBattery: () -> Unit,
    onResetAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            SectionHeader(
                title = "Interactive Hardware Tests",
                subtitle = "Run each quick test while holding the phone",
                trailing = {
                    TextButton(
                        onClick = onResetAll,
                        modifier = Modifier.testTag("reset_tests_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.size(4.dp))
                        Text(stringResource(R.string.action_reset))
                    }
                },
            )
        }

        items(ManualTestId.entries, key = { it.name }) { testId ->
            val result = manualResults[testId] ?: TestResult.UNTESTED
            BuyerTestCard(
                testId = testId,
                result = result,
                icon = testIcon(testId),
                onClick = { onOpenTest(testId) },
            )
        }

        // Live Charging Port Check Strip
        item {
            Spacer(Modifier.height(6.dp))
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.medium)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)
                    .clickable { onRefreshBattery() },
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Live Port & Power Readout (tap to refresh)",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        val currentText = battery.currentNowUa?.let { "${it / 1000} mA" } ?: "—"
                        Text(
                            text = "${battery.chargingStatus} (${battery.pluggedLabel}) • ${battery.voltageMv} mV • $currentText",
                            style = MonoTextStyle.copy(color = MaterialTheme.colorScheme.primary),
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Refresh battery",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }

        item {
            Spacer(Modifier.height(6.dp))
            SectionHeader(
                title = "Physical Buyer Checklist",
                subtitle = "${checklist.count { it.checked }} / ${checklist.size} visual checks completed",
            )
        }

        items(checklist, key = { it.id }) { item ->
            ChecklistRow(
                item = item,
                onToggle = { onToggleChecklist(item.id) },
            )
        }
    }
}

@Composable
private fun BuyerTestCard(
    testId: ManualTestId,
    result: TestResult,
    icon: ImageVector,
    onClick: () -> Unit,
) {
    val status = when (result) {
        TestResult.PASS -> CheckStatus.PASS
        TestResult.FAIL -> CheckStatus.ALERT
        TestResult.UNSUPPORTED -> CheckStatus.INFO
        TestResult.UNTESTED -> CheckStatus.INFO
    }
    val badgeText = when (result) {
        TestResult.PASS -> "PASS"
        TestResult.FAIL -> "ISSUE"
        TestResult.UNSUPPORTED -> "N/A"
        TestResult.UNTESTED -> "RUN"
    }
    val accent = statusColor(status)

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .border(
                1.dp,
                when (result) {
                    TestResult.PASS -> accent.copy(alpha = 0.45f)
                    TestResult.FAIL -> accent.copy(alpha = 0.55f)
                    else -> MaterialTheme.colorScheme.outlineVariant
                },
                MaterialTheme.shapes.medium,
            )
            .clickable { onClick() }
            .testTag("test_card_${testId.name.lowercase()}"),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        if (result == TestResult.UNTESTED) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            statusContainerColor(status)
                        }
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = stringResource(R.string.cd_test_status),
                    tint = if (result == TestResult.UNTESTED) MaterialTheme.colorScheme.primary else accent,
                    modifier = Modifier.size(22.dp),
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = testId.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = testId.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "Checks: ${testId.partFocus}",
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Medium,
                    ),
                )
            }
            if (result == TestResult.UNTESTED) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(50))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = "Start test",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            } else {
                StatusPill(label = badgeText, status = status)
            }
        }
    }
}

@Composable
private fun ChecklistRow(
    item: PhysicalChecklistItem,
    onToggle: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.small)
            .clickable { onToggle() }
            .testTag("checklist_${item.id}"),
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(
                checked = item.checked,
                onCheckedChange = { onToggle() },
                colors = CheckboxDefaults.colors(
                    checkedColor = MaterialTheme.colorScheme.primary,
                ),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = item.hint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private fun testIcon(testId: ManualTestId): ImageVector = when (testId) {
    ManualTestId.DISPLAY_UNIFORMITY -> Icons.Rounded.Brightness6
    ManualTestId.TOUCH_DIGITIZER -> Icons.Rounded.TouchApp
    ManualTestId.PROXIMITY_LIGHT -> Icons.Rounded.Sensors
    ManualTestId.BAROMETER_SEAL -> Icons.Rounded.Compress
    ManualTestId.SPEAKER_AUDIO -> Icons.AutoMirrored.Rounded.VolumeUp
    ManualTestId.MICROPHONE_TEST -> Icons.Rounded.Mic
    ManualTestId.CAMERA_VERIFY -> Icons.Rounded.CameraAlt
    ManualTestId.VIBRATION_TORCH -> Icons.Rounded.FlashlightOn
    ManualTestId.CPU_GPU_STRESS -> Icons.Rounded.Speed
    ManualTestId.STORAGE_SPEED -> Icons.Rounded.Storage
    ManualTestId.REFRESH_RATE_PUSH -> Icons.Rounded.Tune
}
