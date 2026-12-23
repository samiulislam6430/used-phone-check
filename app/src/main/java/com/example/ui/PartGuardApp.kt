package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Assignment
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.rounded.Assignment
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.ManualTestId
import com.example.ui.screens.BuyerTestsScreen
import com.example.ui.screens.InteractiveTestOverlay
import com.example.ui.screens.OverviewScreen
import com.example.ui.screens.PartsInspectorScreen
import com.example.ui.screens.ReportsScreen
import com.example.viewmodel.PartGuardUiState
import com.example.viewmodel.PartGuardViewModel
import kotlinx.coroutines.launch

enum class AppTab(
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val tag: String,
) {
    OVERVIEW(R.string.nav_overview, Icons.Rounded.Shield, Icons.Outlined.Shield, "nav_overview"),
    PARTS(R.string.nav_parts, Icons.Rounded.Memory, Icons.Outlined.Memory, "nav_parts"),
    TESTS(R.string.nav_tests, Icons.Rounded.Checklist, Icons.Outlined.Checklist, "nav_tests"),
    REPORTS(R.string.nav_history, Icons.Rounded.Assignment, Icons.Outlined.Assignment, "nav_reports"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PartGuardApp(
    uiState: PartGuardUiState,
    viewModel: PartGuardViewModel,
) {
    var currentTab by rememberSaveable { mutableStateOf(AppTab.OVERVIEW) }
    var showSaveDialog by rememberSaveable { mutableStateOf(false) }
    var noteDraft by rememberSaveable { mutableStateOf("") }
    val snackbarHostState = remember { SnackbarHostState() }
    var pendingToast by remember { mutableStateOf<String?>(null) }

    val activeTest = uiState.activeTest
    val snapshot = uiState.snapshot

    // Show each confirmation message strictly once, and dismiss immediately if a test opens
    // so Material's SnackbarHostState never replays stale queued messages across overlay switches.
    LaunchedEffect(activeTest, pendingToast) {
        if (activeTest != null) {
            snackbarHostState.currentSnackbarData?.dismiss()
            pendingToast = null
            return@LaunchedEffect
        }
        val message = pendingToast ?: return@LaunchedEffect
        snackbarHostState.currentSnackbarData?.dismiss()
        try {
            snackbarHostState.showSnackbar(
                message = message,
                duration = SnackbarDuration.Short,
            )
        } finally {
            if (pendingToast == message) pendingToast = null
        }
    }

    // Full-screen interactive hardware test overlay
    if (activeTest != null && snapshot != null) {
        InteractiveTestOverlay(
            testId = activeTest,
            snapshot = snapshot,
            previousCrash = uiState.previousStressCrash,
            onDismissPreviousCrash = viewModel::dismissStressCrashWarning,
            onResult = { result ->
                val title = activeTest.title
                viewModel.recordTestResult(activeTest, result, closeOverlay = true)
                pendingToast = "Saved $title: ${result.name}"
            },
            onAutoResult = { result ->
                viewModel.recordTestResult(activeTest, result, closeOverlay = false)
            },
            onClose = { viewModel.closeTest() },
        )
        return
    }

    // Back from secondary tabs returns to Overview
    if (currentTab != AppTab.OVERVIEW) {
        BackHandler { currentTab = AppTab.OVERVIEW }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isExpanded = maxWidth >= 840.dp

        val screenContent: @Composable () -> Unit = {
            if (uiState.isScanning || snapshot == null || uiState.scoreBreakdown == null) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = "Inspecting hardware signals...",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Reading Bootloader, Widevine DRM, Keystore, Cameras & Sensors",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                Crossfade(
                    targetState = currentTab,
                    label = "tab_crossfade",
                    modifier = Modifier.fillMaxSize(),
                ) { tab ->
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        val constrainedModifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth()
                            .widthIn(max = 760.dp)
                        when (tab) {
                            AppTab.OVERVIEW -> OverviewScreen(
                                snapshot = snapshot,
                                score = uiState.scoreBreakdown,
                                manualResults = uiState.manualResults,
                                checklist = uiState.checklist,
                                honestyExpanded = uiState.honestyExpanded,
                                previousStressCrash = uiState.previousStressCrash,
                                onDismissStressCrash = viewModel::dismissStressCrashWarning,
                                onToggleHonesty = viewModel::toggleHonestyExpanded,
                                onRescan = viewModel::runFullScan,
                                onNavigateToTests = { currentTab = AppTab.TESTS },
                                onNavigateToParts = { currentTab = AppTab.PARTS },
                                onOpenStressTest = { viewModel.openTest(ManualTestId.CPU_GPU_STRESS) },
                                onOpenStorageTest = { viewModel.openTest(ManualTestId.STORAGE_SPEED) },
                                onOpenRefreshRateTest = { viewModel.openTest(ManualTestId.REFRESH_RATE_PUSH) },
                                onOpenSaveReport = { showSaveDialog = true },
                                modifier = constrainedModifier,
                            )
                            AppTab.PARTS -> PartsInspectorScreen(
                                snapshot = snapshot,
                                selectedCategory = uiState.selectedCategory,
                                onSelectCategory = viewModel::selectCategory,
                                modifier = constrainedModifier,
                            )
                            AppTab.TESTS -> BuyerTestsScreen(
                                manualResults = uiState.manualResults,
                                checklist = uiState.checklist,
                                battery = snapshot.battery,
                                onOpenTest = viewModel::openTest,
                                onToggleChecklist = viewModel::toggleChecklistItem,
                                onRefreshBattery = viewModel::refreshBatteryOnly,
                                onResetAll = viewModel::resetManualChecks,
                                modifier = constrainedModifier,
                            )
                            AppTab.REPORTS -> ReportsScreen(
                                reports = uiState.savedReports,
                                onOpenSaveDialog = { showSaveDialog = true },
                                onDeleteReport = viewModel::deleteReport,
                                modifier = constrainedModifier,
                            )
                        }
                    }
                }
            }
        }

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = {
                SnackbarHost(snackbarHostState) { data ->
                    Snackbar(
                        snackbarData = data,
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        actionColor = MaterialTheme.colorScheme.primary,
                    )
                }
            },
            topBar = {
                TopAppBar(
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Shield,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(24.dp),
                            )
                            Text(
                                text = when (currentTab) {
                                    AppTab.OVERVIEW -> stringResource(R.string.app_name)
                                    AppTab.PARTS -> "Parts Inspector"
                                    AppTab.TESTS -> "Buyer Tests"
                                    AppTab.REPORTS -> "Saved Reports"
                                },
                                style = MaterialTheme.typography.titleLarge,
                            )
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = viewModel::toggleTheme,
                            modifier = Modifier.testTag("theme_toggle_button"),
                        ) {
                            Icon(
                                imageVector = if (uiState.isDarkTheme) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                                contentDescription = stringResource(R.string.cd_app_theme_toggle),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        titleContentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                )
            },
            floatingActionButton = {
                if (snapshot != null && !uiState.isScanning && (currentTab == AppTab.OVERVIEW || currentTab == AppTab.REPORTS)) {
                    FloatingActionButton(
                        onClick = { showSaveDialog = true },
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.testTag("save_report_fab"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Save,
                            contentDescription = stringResource(R.string.action_save_report),
                        )
                    }
                }
            },
            bottomBar = {
                if (!isExpanded) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        windowInsets = WindowInsets.navigationBars,
                    ) {
                        AppTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes),
                                    )
                                },
                                label = { Text(stringResource(tab.labelRes)) },
                                modifier = Modifier.testTag(tab.tag),
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                ),
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            if (isExpanded) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                ) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxHeight(),
                    ) {
                        Spacer(Modifier.height(12.dp))
                        AppTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes),
                                    )
                                },
                                label = { Text(stringResource(tab.labelRes)) },
                                modifier = Modifier.testTag(tab.tag),
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                ),
                            )
                        }
                    }
                    Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                        screenContent()
                    }
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                ) {
                    screenContent()
                }
            }
        }
    }

    if (showSaveDialog) {
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            title = { Text(stringResource(R.string.action_save_report)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Save today's hardware scan and buyer test results locally on this phone.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = noteDraft,
                        onValueChange = { noteDraft = it },
                        label = { Text("Optional buyer note") },
                        placeholder = { Text("e.g., Shop name, seller price, condition") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("save_report_note_input"),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.saveCurrentReport(noteDraft) {
                            noteDraft = ""
                            showSaveDialog = false
                            currentTab = AppTab.REPORTS
                            pendingToast = "Inspection report saved locally"
                        }
                    },
                    modifier = Modifier.testTag("confirm_save_report_button"),
                ) {
                    Text(stringResource(R.string.action_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { showSaveDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}
