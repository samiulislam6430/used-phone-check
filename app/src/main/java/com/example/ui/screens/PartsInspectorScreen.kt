package com.example.ui.screens

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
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
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.BatteryTelemetry
import com.example.model.CameraSpec
import com.example.model.CheckStatus
import com.example.model.FeatureCheckItem
import com.example.model.HardwareSnapshot
import com.example.model.PartCategory
import com.example.model.SensorSpec
import com.example.ui.components.DiagnosticRowCard
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.statusColor
import com.example.ui.components.statusContainerColor
import com.example.ui.theme.MonoTextStyle
import java.util.Locale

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
            if (selectedCategory == PartCategory.ALL || selectedCategory == PartCategory.SYSTEM) {
                item {
                    CoreHardwareSummaryCard(snapshot = snapshot)
                }
            }

            if (selectedCategory == PartCategory.BATTERY || selectedCategory == PartCategory.ALL) {
                item {
                    BatteryHealthMeterCard(battery = snapshot.battery)
                }
            }

            if (selectedCategory == PartCategory.SENSORS) {
                item {
                    LiveSensorActivityCard()
                }
            }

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

            if (selectedCategory == PartCategory.ALL || selectedCategory == PartCategory.SYSTEM) {
                item {
                    Spacer(Modifier.height(4.dp))
                    EssentialFeaturesCard(features = snapshot.deepSpecs.essentialFeatures)
                }
            }

            if (showCameras && snapshot.cameras.isNotEmpty()) {
                item {
                    Spacer(Modifier.height(4.dp))
                    SectionHeader(
                        title = "Camera Modules (${snapshot.cameras.size})",
                        subtitle = "Parsed from Camera2 logical, physical & auxiliary lens IDs",
                    )
                }
                item {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(
                                1.dp,
                                MaterialTheme.colorScheme.outlineVariant,
                                MaterialTheme.shapes.small,
                            ),
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                    ) {
                        Text(
                            text = "Note: Some brands (Xiaomi/Redmi, Oppo, Realme) restrict Ultrawide, Macro, or Depth lenses from third-party apps in firmware. If a lens is missing here, test 0.6x, Macro, and Portrait modes directly in the stock Camera app.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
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
                        text = "${camera.facing} • ID ${camera.id}",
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
private fun CoreHardwareSummaryCard(snapshot: HardwareSnapshot) {
    val deep = snapshot.deepSpecs
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f), MaterialTheme.shapes.medium)
            .testTag("core_hardware_summary_card"),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Memory, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                }
                Column {
                    Text("Core Hardware Profile", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "${snapshot.identity.brand} ${snapshot.identity.model} • ${deep.architectureAbi}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SpecBox("Processor", "${deep.processorName} (${deep.coreCount}C)", deep.clockSpeedSummary, Modifier.weight(1f))
                SpecBox("Display Panel", deep.displayPanelType, if (deep.displayPanelKernelVerified) "Kernel verified" else "Capability hint", Modifier.weight(1f))
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SpecBox("RAM Type", deep.ramType, String.format(Locale.US, "%.1f GB total", snapshot.identity.ramTotalGb), Modifier.weight(1f))
                SpecBox("Storage Type", deep.storageType, String.format(Locale.US, "%.0f GB total", snapshot.identity.storageTotalGb), Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun SpecBox(title: String, value: String, sub: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(MaterialTheme.shapes.small)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(title, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            text = value,
            style = MonoTextStyle.copy(color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun EssentialFeaturesCard(features: List<FeatureCheckItem>) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)
            .testTag("essential_features_card"),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SectionHeader(
                title = "All Phone Functions Audit",
                subtitle = "${features.count { it.present }} / ${features.size} hardware features detected",
            )
            features.chunked(2).forEach { pair ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pair.forEach { feat ->
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainer)
                                .padding(horizontal = 8.dp, vertical = 7.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = feat.name,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = feat.valueLabel,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    color = statusColor(feat.status),
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                maxLines = 1,
                            )
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun LiveSensorActivityCard() {
    val context = LocalContext.current
    val readings = remember { mutableStateMapOf<Int, String>() }
    val activeSensors = remember {
        listOf(
            Sensor.TYPE_ACCELEROMETER to "Accelerometer",
            Sensor.TYPE_GYROSCOPE to "Gyroscope",
            Sensor.TYPE_MAGNETIC_FIELD to "Magnetometer",
            Sensor.TYPE_PROXIMITY to "Proximity",
            Sensor.TYPE_LIGHT to "Ambient Light",
            Sensor.TYPE_PRESSURE to "Barometer",
        )
    }

    DisposableEffect(Unit) {
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val text = when (event.sensor.type) {
                    Sensor.TYPE_ACCELEROMETER,
                    Sensor.TYPE_GYROSCOPE,
                    Sensor.TYPE_MAGNETIC_FIELD -> String.format(
                        Locale.US,
                        "%.1f, %.1f, %.1f",
                        event.values.getOrNull(0) ?: 0f,
                        event.values.getOrNull(1) ?: 0f,
                        event.values.getOrNull(2) ?: 0f,
                    )
                    Sensor.TYPE_PROXIMITY -> String.format(Locale.US, "%.1f cm", event.values.getOrNull(0) ?: 0f)
                    Sensor.TYPE_LIGHT -> String.format(Locale.US, "%.0f lux", event.values.getOrNull(0) ?: 0f)
                    Sensor.TYPE_PRESSURE -> String.format(Locale.US, "%.1f hPa", event.values.getOrNull(0) ?: 0f)
                    else -> "Active"
                }
                readings[event.sensor.type] = text
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        activeSensors.forEach { (type, _) ->
            sm?.getDefaultSensor(type)?.let { sensor ->
                sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
            }
        }
        onDispose { sm?.unregisterListener(listener) }
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f), MaterialTheme.shapes.medium),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionHeader(
                title = "Live Sensor Activity Check",
                subtitle = "Tilt phone or cover top bezel to verify real sensor response",
            )
            activeSensors.forEach { (type, label) ->
                val value = readings[type]
                val working = value != null
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(label, style = MaterialTheme.typography.titleSmall)
                    StatusPill(
                        label = value ?: "NO DATA",
                        status = if (working) CheckStatus.PASS else CheckStatus.INFO,
                    )
                }
            }
        }
    }
}

@Composable
private fun BatteryHealthMeterCard(battery: BatteryTelemetry) {
    val pct = battery.estimatedHealthPercent
    val status = when {
        pct == null -> battery.healthStatus
        pct >= 85 -> CheckStatus.PASS
        pct >= 75 -> CheckStatus.CAUTION
        else -> CheckStatus.ALERT
    }
    val accent = statusColor(status)

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, accent.copy(alpha = 0.45f), MaterialTheme.shapes.medium)
            .testTag("battery_health_meter_card"),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(statusContainerColor(status)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.BatteryChargingFull,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(24.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Battery Health Capacity",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = battery.healthSourceLabel ?: "OEM OS hides exact %",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = pct?.let { "~$it%" } ?: battery.healthLabel,
                    style = MaterialTheme.typography.headlineMedium.copy(
                        color = accent,
                        fontWeight = FontWeight.Bold,
                    ),
                )
            }

            if (pct != null) {
                LinearProgressIndicator(
                    progress = { (pct / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp)),
                    color = accent,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                SpecChip(
                    label = "Est. Full",
                    value = battery.estimatedFullMah?.let { "$it mAh" } ?: "—",
                )
                SpecChip(
                    label = "Design",
                    value = battery.designCapacityMah?.let { "$it mAh" } ?: "—",
                )
                SpecChip(
                    label = "Cycles",
                    value = battery.cycleCount?.toString() ?: "—",
                )
                SpecChip(
                    label = "Charge",
                    value = "${battery.levelPercent}%",
                )
            }

            Text(
                text = if (pct != null) {
                    "Most accurate when charged to 90–100%. Also run the CPU & GPU Stress Test to check voltage sag under load."
                } else {
                    "Unlike iPhone, Android restricts exact % on this model. Use the CPU & GPU Stress Test voltage-sag readout to spot a worn battery."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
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
