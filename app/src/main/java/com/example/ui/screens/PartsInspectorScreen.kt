package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.CameraSpec
import com.example.model.CheckStatus
import com.example.model.HardwareSnapshot
import com.example.model.PartCategory
import com.example.model.SensorSpec
import com.example.ui.components.DiagnosticRowCard
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.theme.MonoTextStyle

@Composable
fun PartsInspectorScreen(
    snapshot: HardwareSnapshot,
    selectedCategory: PartCategory,
    onSelectCategory: (PartCategory) -> Unit,
    modifier: Modifier = Modifier,
) {
    val filteredItems = if (selectedCategory == PartCategory.ALL) {
        snapshot.diagnosticItems
    } else {
        snapshot.diagnosticItems.filter { it.category == selectedCategory }
    }

    val showCameras = selectedCategory == PartCategory.ALL || selectedCategory == PartCategory.CAMERAS
    val showSensors = selectedCategory == PartCategory.ALL || selectedCategory == PartCategory.SENSORS
    val showFingerprint = selectedCategory == PartCategory.ALL || selectedCategory == PartCategory.SYSTEM

    Column(modifier = modifier.fillMaxSize()) {
        // Horizontal Filter Chip Strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PartCategory.entries.forEach { category ->
                val selected = category == selectedCategory
                FilterChip(
                    selected = selected,
                    onClick = { onSelectCategory(category) },
                    label = {
                        Text(
                            text = category.label,
                            style = MaterialTheme.typography.labelLarge,
                        )
                    },
                    modifier = Modifier.testTag("filter_chip_${category.name.lowercase()}"),
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.primary,
                    ),
                )
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text(
                    text = "Tap any check below to see what buyers should watch out for.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 2.dp),
                )
            }

            items(filteredItems, key = { it.id }) { item ->
                DiagnosticRowCard(item = item)
            }

            if (showCameras && snapshot.cameras.isNotEmpty()) {
                item {
                    Spacer(Modifier.height(4.dp))
                    SectionHeader(
                        title = "Camera Modules (${snapshot.cameras.size})",
                        subtitle = "Detected directly from Camera2 hardware metadata",
                    )
                }
                items(snapshot.cameras, key = { "cam_${it.id}" }) { cam ->
                    CameraModuleCard(camera = cam)
                }
            }

            if (showSensors && snapshot.sensors.isNotEmpty()) {
                item {
                    Spacer(Modifier.height(4.dp))
                    SectionHeader(
                        title = "Sensor Inventory (${snapshot.sensors.size})",
                        subtitle = "Check actual vendor names to spot missing or swapped parts",
                    )
                }
                items(
                    items = snapshot.sensors.take(if (selectedCategory == PartCategory.ALL) 10 else 100),
                    key = { "${it.typeName}_${it.name}_${it.vendor}" },
                ) { sensor ->
                    SensorRowCard(sensor = sensor)
                }
                if (selectedCategory == PartCategory.ALL && snapshot.sensors.size > 10) {
                    item {
                        Text(
                            text = "Select the 'Sensors' tab above to view all ${snapshot.sensors.size} sensors.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(vertical = 4.dp),
                        )
                    }
                }
            }

            if (showFingerprint) {
                item {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(
                                1.dp,
                                MaterialTheme.colorScheme.outlineVariant,
                                MaterialTheme.shapes.medium,
                            ),
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = "Build Fingerprint",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = snapshot.identity.fingerprint.ifBlank { "Not available" },
                                style = MonoTextStyle.copy(
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                ),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CameraModuleCard(camera: CameraSpec) {
    val levelStatus = when (camera.hardwareLevel) {
        "LEVEL_3", "FULL" -> CheckStatus.PASS
        "LIMITED" -> CheckStatus.INFO
        else -> CheckStatus.CAUTION
    }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CameraAlt,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${camera.facing} Camera • ID ${camera.id}",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "${camera.megapixels} • ${camera.aperture} • ${camera.focalLengthMm}",
                        style = MonoTextStyle.copy(color = MaterialTheme.colorScheme.primary),
                    )
                }
                StatusPill(label = camera.hardwareLevel, status = levelStatus)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                SpecChip("Sensor", camera.sensorSizeMm)
                SpecChip("OIS", if (camera.hasOis) "Yes" else "No")
                SpecChip("RAW", if (camera.supportsRaw) "Yes" else "No")
                SpecChip("Flash", if (camera.hasFlash) "Yes" else "No")
            }
            if (camera.physicalIds.isNotEmpty()) {
                Text(
                    text = "Logical group physical lenses: ${camera.physicalIds.joinToString(", ")}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun SpecChip(label: String, value: String) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MonoTextStyle.copy(
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.SemiBold,
            ),
        )
    }
}

@Composable
private fun SensorRowCard(sensor: SensorSpec) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.small),
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Sensors,
                contentDescription = null,
                tint = if (sensor.isKeyHardware) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = sensor.typeName,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${sensor.name} • ${sensor.vendor}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = sensor.powerMa,
                style = MonoTextStyle.copy(color = MaterialTheme.colorScheme.onSurfaceVariant),
            )
        }
    }
}
