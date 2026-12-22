package `in`.emiguard.feature.compatibility

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import `in`.emiguard.core.designsystem.components.EmptyStateView
import `in`.emiguard.core.designsystem.components.StatusChip
import `in`.emiguard.core.designsystem.theme.EmiGuardColors
import `in`.emiguard.core.designsystem.theme.EmiGuardSpacing
import `in`.emiguard.core.model.CompatibilityRegistryEntry
import `in`.emiguard.core.model.CompatibilityStatus
import `in`.emiguard.core.model.DeviceCapabilitySnapshot
import `in`.emiguard.core.model.TargetManufacturer

@Composable
fun CompatibilityDashboardScreen(
    localDeviceSnapshot: DeviceCapabilitySnapshot?,
    registryEntries: List<CompatibilityRegistryEntry>,
    onRefreshRegistry: () -> Unit,
    onRunLocalSelfCheck: () -> Unit
) {
    var selectedOem by remember { mutableStateOf<TargetManufacturer?>(null) }
    var selectedAndroidVersion by remember { mutableStateOf<String?>(null) }
    var modelQuery by remember { mutableStateOf("") }

    val filtered = remember(registryEntries, selectedOem, selectedAndroidVersion, modelQuery) {
        registryEntries.filter { entry ->
            (selectedOem == null || entry.manufacturer == selectedOem) &&
                (selectedAndroidVersion == null || entry.androidVersion == selectedAndroidVersion) &&
                (modelQuery.isBlank() ||
                    entry.model.contains(modelQuery, ignoreCase = true) ||
                    entry.manufacturer.displayName.contains(modelQuery, ignoreCase = true))
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = EmiGuardSpacing.Lg),
        verticalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Sm)
    ) {
        item {
            Spacer(modifier = Modifier.height(EmiGuardSpacing.Md))
            Text("Device Compatibility Registry", style = MaterialTheme.typography.headlineMedium)
            Text(
                "Never mark an untested model compatible. Commercial financing restrictions stay blocked until official authorization and physical QA pass.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))

            localDeviceSnapshot?.let { snap ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier.padding(EmiGuardSpacing.Md),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text("This Device Health Check", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "${snap.normalizedManufacturer.displayName} ${snap.model} • Android ${snap.androidRelease} (SDK ${snap.sdkInt})",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            "Firmware: ${snap.firmwareVersion} • DeviceLock API: ${if (snap.supportsOfficialDeviceLockApi) "Present (API 34+)" else "Unavailable"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StatusChip(
                                label = if (snap.officialFinancingAuthorized) "AUTH VERIFIED" else "NO FINANCING AUTH",
                                containerColor = if (snap.officialFinancingAuthorized)
                                    EmiGuardColors.StatusSuccessContainer else EmiGuardColors.StatusWarningContainer,
                                contentColor = if (snap.officialFinancingAuthorized)
                                    EmiGuardColors.StatusSuccess else EmiGuardColors.StatusWarning
                            )
                            StatusChip(
                                label = if (snap.isOnline) "ONLINE" else "OFFLINE",
                                containerColor = EmiGuardColors.StatusInfoContainer,
                                contentColor = EmiGuardColors.StatusInfo
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(onClick = onRunLocalSelfCheck, modifier = Modifier.weight(1f)) {
                    Text("Detect Device")
                }
                Button(onClick = onRefreshRegistry, modifier = Modifier.weight(1f)) {
                    Text("Sync Registry")
                }
            }
            Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))

            OutlinedTextField(
                value = modelQuery,
                onValueChange = { modelQuery = it },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                placeholder = { Text("Filter by model or brand") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(6.dp))

            // Android version filters (14, 15, 16+)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilterChip(
                    selected = selectedAndroidVersion == null,
                    onClick = { selectedAndroidVersion = null },
                    label = { Text("All Android") }
                )
                listOf("14", "15", "16").forEach { ver ->
                    FilterChip(
                        selected = selectedAndroidVersion == ver,
                        onClick = { selectedAndroidVersion = ver },
                        label = { Text("Android $ver") }
                    )
                }
            }

            // Target 14-manufacturer filters
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilterChip(
                    selected = selectedOem == null,
                    onClick = { selectedOem = null },
                    label = { Text("All OEMs") }
                )
                TargetManufacturer.entries
                    .filter { it != TargetManufacturer.OTHER }
                    .forEach { oem ->
                        FilterChip(
                            selected = selectedOem == oem,
                            onClick = { selectedOem = oem },
                            label = { Text(oem.displayName) }
                        )
                    }
            }
        }

        if (filtered.isEmpty()) {
            item {
                EmptyStateView(
                    title = "No matching devices in registry",
                    description = "Untested models are never assumed compatible. Run physical QA before adding evidence."
                )
            }
        } else {
            items(filtered, key = { it.entryId }) { entry ->
                CompatibilityEntryCard(entry)
            }
        }

        item { Spacer(modifier = Modifier.height(EmiGuardSpacing.Xl)) }
    }
}

@Composable
private fun CompatibilityEntryCard(entry: CompatibilityRegistryEntry) {
    val allowedForFinancing = entry.compatibilityStatus.allowsAuthorizedFinancingWorkflow(entry.authorizationVerified)
    val (bg, fg) = when (entry.compatibilityStatus) {
        CompatibilityStatus.AUTHORIZED_FINANCING_COMPATIBLE ->
            EmiGuardColors.StatusSuccessContainer to EmiGuardColors.StatusSuccess
        CompatibilityStatus.COMPATIBLE_ORDINARY_MANAGEMENT ->
            EmiGuardColors.StatusInfoContainer to EmiGuardColors.StatusInfo
        CompatibilityStatus.UNSUPPORTED, CompatibilityStatus.REGRESSION_DETECTED ->
            EmiGuardColors.StatusDangerContainer to EmiGuardColors.StatusDanger
        else -> EmiGuardColors.StatusWarningContainer to EmiGuardColors.StatusWarning
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.padding(EmiGuardSpacing.Md),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("${entry.manufacturer.displayName} ${entry.model}", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Android ${entry.androidVersion} (SDK ${entry.sdkInt}) • FW: ${entry.firmwareVersion}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                StatusChip(label = entry.compatibilityStatus.label, containerColor = bg, contentColor = fg)
            }

            if (!allowedForFinancing) {
                Surface(color = EmiGuardColors.StatusWarningContainer, shape = MaterialTheme.shapes.small) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp).fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.WarningAmber,
                            contentDescription = "Blocked",
                            tint = EmiGuardColors.StatusWarning,
                            modifier = Modifier.padding(end = 6.dp)
                        )
                        Text(
                            "Blocked from authorized financing workflow (status: ${entry.compatibilityStatus.label}, auth: ${if (entry.authorizationVerified) "verified" else "missing"}).",
                            style = MaterialTheme.typography.labelSmall,
                            color = EmiGuardColors.StatusWarning
                        )
                    }
                }
            }

            Text(
                "Tests — Enroll: ${entry.enrollmentTest} | Emergency: ${entry.emergencyAccessTest} | Restore: ${entry.restorationTest} | Offline: ${entry.offlineRecoveryTest} | Release: ${entry.permanentReleaseTest}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                "Provider: ${entry.recommendedProvider.label} • Last tested: ${entry.lastTestedDate ?: "Never"} • App v${entry.appVersion}",
                style = MaterialTheme.typography.labelSmall
            )
            if (entry.knownLimitations.isNotEmpty()) {
                Text(
                    "Limitations: ${entry.knownLimitations.joinToString("; ")}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            if (entry.evidenceSummary.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text("Evidence: ${entry.evidenceSummary}", style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}
