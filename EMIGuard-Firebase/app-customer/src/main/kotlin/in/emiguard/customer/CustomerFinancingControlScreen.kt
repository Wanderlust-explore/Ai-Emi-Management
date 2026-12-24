package `in`.emiguard.customer

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Phone
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import `in`.emiguard.core.common.InrFormatter
import `in`.emiguard.core.designsystem.components.AgreementStatusChip
import `in`.emiguard.core.designsystem.components.BannerTone
import `in`.emiguard.core.designsystem.components.InlineBanner
import `in`.emiguard.core.designsystem.components.MetricCard
import `in`.emiguard.core.designsystem.components.SectionHeader
import `in`.emiguard.core.designsystem.theme.EmiGuardSpacing
import `in`.emiguard.core.model.Agreement
import `in`.emiguard.core.security.ActiveRestrictionKind
import `in`.emiguard.core.security.DeviceControlState
import `in`.emiguard.core.security.DeviceRestrictionPolicy
import `in`.emiguard.core.security.EssentialServices
import `in`.emiguard.core.security.FinancingFeatureFlag
import `in`.emiguard.core.security.GeneratedRestrictionConfig
import kotlinx.coroutines.delay

/**
 * Customer-facing Device & Financing Controls screen.
 * Displays balance, due date & DPD, current backend-authoritative control state,
 * active restrictions and plain-language reason, Pay CTA, Raise Dispute CTA,
 * customer-only Ring/Stop with auto-timeout countdown, explicit Location Consent toggle,
 * Offline Release Token entry, and always-on Emergency Services guarantee.
 */
@Composable
fun CustomerFinancingControlScreen(
    agreement: Agreement,
    controlState: DeviceControlState,
    dpd: Int,
    activeRestrictions: List<ActiveRestrictionKind>,
    restrictionReason: String?,
    locationConsentGranted: Boolean,
    isRinging: Boolean,
    onBack: () -> Unit,
    onPayNow: () -> Unit,
    onRaiseDispute: () -> Unit,
    onStartRing: () -> Unit,
    onStopRing: () -> Unit,
    onToggleLocationConsent: (Boolean) -> Unit,
    onSubmitOfflineReleaseToken: (String) -> Unit
) {
    val masterOn = DeviceRestrictionPolicy.REAL_RESTRICTIONS_ENABLED
    val ringEnabled = DeviceRestrictionPolicy.isFeatureEnabled(FinancingFeatureFlag.RING)
    val locationEnabled = DeviceRestrictionPolicy.isFeatureEnabled(FinancingFeatureFlag.LOCATION)
    var offlineTokenInput by remember { mutableStateOf("") }
    var ringSecondsLeft by remember(isRinging) {
        mutableIntStateOf(if (isRinging) GeneratedRestrictionConfig.RING_MAX_DURATION_SECONDS else 0)
    }

    LaunchedEffect(isRinging) {
        if (isRinging) {
            ringSecondsLeft = GeneratedRestrictionConfig.RING_MAX_DURATION_SECONDS
            while (ringSecondsLeft > 0) {
                delay(1000L)
                ringSecondsLeft -= 1
            }
            onStopRing()
        } else {
            ringSecondsLeft = 0
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = EmiGuardSpacing.Lg),
        verticalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Md)
    ) {
        item {
            Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text("Financing & Device Controls", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "${agreement.productLabel} • ${agreement.agreementNumber}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                AgreementStatusChip(status = controlState.name)
            }
        }

        if (!masterOn) {
            item {
                InlineBanner(
                    message = "Device controls are OFF by default in this build (SIMULATED_ONLY). No real OS restrictions, tracking, or ringing are active.",
                    tone = BannerTone.INFO
                )
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Sm)
            ) {
                MetricCard(
                    title = "Balance Due",
                    value = InrFormatter.formatPaise(agreement.outstandingPaise),
                    subtitle = "EMI ${InrFormatter.formatPaise(agreement.regularInstallmentPaise)}/mo",
                    modifier = Modifier.weight(1f)
                )
                MetricCard(
                    title = "Next Due Date",
                    value = agreement.nextDueDate ?: "Settled",
                    subtitle = if (dpd > 0) "$dpd days overdue" else "On track",
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier.padding(EmiGuardSpacing.Md),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Security, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Active Restrictions", style = MaterialTheme.typography.titleMedium)
                    }
                    if (activeRestrictions.isEmpty()) {
                        Text(
                            "No restrictions are active on your device.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        activeRestrictions.forEach { kind ->
                            Text(
                                "• ${kind.name.replace('_', ' ')}",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                    if (!restrictionReason.isNullOrBlank()) {
                        Text(
                            "Reason: $restrictionReason",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        "Graduated rule: nothing before ${GeneratedRestrictionConfig.PARTIAL_RESTRICTION_MIN_DPD} DPD, full permitted set only from ${GeneratedRestrictionConfig.FULL_RESTRICTION_MIN_DPD} DPD with two-person approval.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Sm)
            ) {
                Button(onClick = onPayNow, modifier = Modifier.weight(1f)) {
                    Text("Pay EMI")
                }
                OutlinedButton(onClick = onRaiseDispute, modifier = Modifier.weight(1f)) {
                    Text("Raise Dispute")
                }
            }
        }

        item {
            InlineBanner(
                message = "Always allowed: ${EssentialServices.ALWAYS_ALLOWED.joinToString(", ") { it.replace('_', ' ').lowercase() }}. Emergency calls can never be blocked. Verified payment restores access within ${GeneratedRestrictionConfig.RESTORE_SLA_MINUTES} minutes.",
                tone = BannerTone.SUCCESS
            )
        }

        item {
            SectionHeader(title = "Find Lost Device (Customer Only)")
            Spacer(modifier = Modifier.height(EmiGuardSpacing.Xs))
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(EmiGuardSpacing.Md),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.NotificationsActive, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Customer Ring / Stop", style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        if (isRinging) {
                            "Ringing active • auto-stops in ${ringSecondsLeft}s."
                        } else {
                            "Available solely for locating a misplaced device at your request — never for collections. Auto-stops after ${GeneratedRestrictionConfig.RING_MAX_DURATION_SECONDS}s."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Sm)) {
                        Button(
                            onClick = onStartRing,
                            enabled = ringEnabled && !isRinging,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(if (ringEnabled) "Ring My Phone" else "Ring Disabled")
                        }
                        OutlinedButton(
                            onClick = onStopRing,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Stop Ring")
                        }
                    }
                }
            }
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(EmiGuardSpacing.Md),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.LocationOn, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Live Location Consent", style = MaterialTheme.typography.titleMedium)
                        }
                        Text(
                            if (locationEnabled) {
                                "Optional. Shows a visible notification and deletes samples after ${GeneratedRestrictionConfig.LOCATION_RETENTION_HOURS} hours."
                            } else {
                                "Location feature flag is OFF. No background or hidden tracking occurs."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = locationConsentGranted,
                        onCheckedChange = onToggleLocationConsent,
                        enabled = locationEnabled
                    )
                }
            }
        }

        item {
            SectionHeader(title = "Offline Release Token")
            Spacer(modifier = Modifier.height(EmiGuardSpacing.Xs))
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(EmiGuardSpacing.Md),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        "If your phone is offline after payoff or admin release, enter the signed single-use release token provided by the shop.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = offlineTokenInput,
                        onValueChange = { offlineTokenInput = it },
                        label = { Text("Signed Offline Release Token") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedButton(
                        onClick = {
                            if (offlineTokenInput.isNotBlank()) {
                                onSubmitOfflineReleaseToken(offlineTokenInput.trim())
                                offlineTokenInput = ""
                            }
                        },
                        enabled = offlineTokenInput.isNotBlank(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Apply Release Token")
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = EmiGuardSpacing.Lg),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(Icons.Outlined.Phone, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    "Need help? Emergency dialer and store support remain accessible at all times.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
