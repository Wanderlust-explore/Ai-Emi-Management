package `in`.emiguard.feature.compatibility

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import `in`.emiguard.core.designsystem.components.AgreementStatusChip
import `in`.emiguard.core.designsystem.components.BannerTone
import `in`.emiguard.core.designsystem.components.EmptyStateView
import `in`.emiguard.core.designsystem.components.InlineBanner
import `in`.emiguard.core.designsystem.components.MetricCard
import `in`.emiguard.core.designsystem.components.SectionHeader
import `in`.emiguard.core.designsystem.theme.EmiGuardSpacing
import `in`.emiguard.core.security.AdminAlertUi
import `in`.emiguard.core.security.DeviceHealthSnapshot
import `in`.emiguard.core.security.DeviceRestrictionPolicy
import `in`.emiguard.core.security.FinancingFeatureFlag
import `in`.emiguard.core.security.FullRestrictionApprovalItem
import `in`.emiguard.core.security.GeneratedRestrictionConfig
import `in`.emiguard.core.security.NoticeRecordUi

/**
 * Admin Device Health & Financing Control Console.
 * Provides:
 * - Device health telemetry (last seen, app version, permissions, connectivity, pending/failed commands)
 * - Two-person approval queue for full restriction (blocks self-approval)
 * - Single-person Unlock & Permanent Release actions (never blocked by flags)
 * - Notices & delivery confirmation log
 * - Relocation & SLA breach alerts (strictly notify-only — never auto-locks)
 */
@Composable
fun AdminDeviceHealthConsole(
    currentStaffUid: String,
    healthSnapshots: List<DeviceHealthSnapshot>,
    pendingApprovals: List<FullRestrictionApprovalItem>,
    notices: List<NoticeRecordUi>,
    alerts: List<AdminAlertUi>,
    restoreSlaCountdownMinutes: Int?,
    onRequestFullRestriction: (agreementId: String, reason: String) -> Unit,
    onApproveFullRestriction: (requestId: String) -> Unit,
    onRejectFullRestriction: (requestId: String) -> Unit,
    onUnlockDevice: (agreementId: String) -> Unit,
    onReleaseDevice: (agreementId: String) -> Unit
) {
    val masterOn = DeviceRestrictionPolicy.REAL_RESTRICTIONS_ENABLED
    val lockOn = DeviceRestrictionPolicy.isFeatureEnabled(FinancingFeatureFlag.LOCK)
    var requestAgreementId by remember { mutableStateOf("") }
    var requestReason by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = EmiGuardSpacing.Lg),
        verticalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Md)
    ) {
        item {
            Spacer(modifier = Modifier.height(EmiGuardSpacing.Md))
            Text("Device Health & Controls", style = MaterialTheme.typography.headlineMedium)
            Text(
                "Central flags: master=${masterOn}, lock=${lockOn}, provider=${DeviceRestrictionPolicy.PROVIDER_MODE}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (!masterOn) {
            item {
                InlineBanner(
                    message = "All restriction flags are OFF by default. Unlock and Release remain available for safety and reconciliation.",
                    tone = BannerTone.INFO
                )
            }
        }

        if (restoreSlaCountdownMinutes != null) {
            item {
                InlineBanner(
                    message = if (restoreSlaCountdownMinutes >= 0) {
                        "1-hour restoration SLA active: ${restoreSlaCountdownMinutes} min remaining after payment."
                    } else {
                        "1-hour restoration SLA breached! Confirm device unlock immediately (₹250/hr delay compensation applies)."
                    },
                    tone = if (restoreSlaCountdownMinutes >= 0) BannerTone.WARNING else BannerTone.DANGER
                )
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Sm)
            ) {
                MetricCard(
                    title = "Tracked Devices",
                    value = healthSnapshots.size.toString(),
                    subtitle = "${healthSnapshots.count { it.isOnline }} online",
                    modifier = Modifier.weight(1f)
                )
                MetricCard(
                    title = "Pending Commands",
                    value = healthSnapshots.sumOf { it.pendingCommandCount }.toString(),
                    subtitle = "${healthSnapshots.sumOf { it.failedCommandCount }} failed",
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item {
            SectionHeader(title = "Device Health", countLabel = healthSnapshots.size.toString())
        }
        if (healthSnapshots.isEmpty()) {
            item {
                EmptyStateView(
                    title = "No device heartbeats yet",
                    description = "Enrolled devices report last seen, app version, permissions, connectivity, and command queue counts here."
                )
            }
        } else {
            items(healthSnapshots, key = { "${it.agreementId}_${it.deviceId}" }) { snap ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier.padding(EmiGuardSpacing.Md),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("${snap.deviceId} (${snap.agreementId})", style = MaterialTheme.typography.titleMedium)
                            AgreementStatusChip(status = if (snap.isOnline) "ACTIVE" else "OVERDUE")
                        }
                        Text(
                            "Last seen: ${snap.lastSeenAtIso} • App v${snap.appVersion} • Mode: ${snap.providerMode}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            "Pending: ${snap.pendingCommandCount} • Failed: ${snap.failedCommandCount} • Active: ${snap.activeRestrictions.joinToString(", ").ifBlank { "None" }}",
                            style = MaterialTheme.typography.bodySmall
                        )
                        val missingPerms = snap.permissions.filterValues { !it }.keys
                        Text(
                            if (missingPerms.isEmpty()) "Permissions: OK" else "Missing permissions: ${missingPerms.joinToString(", ")}",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (missingPerms.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Sm)) {
                            OutlinedButton(
                                onClick = { onUnlockDevice(snap.agreementId) },
                                modifier = Modifier.weight(1f)
                            ) { Text("Unlock (1 Staff)") }
                            OutlinedButton(
                                onClick = { onReleaseDevice(snap.agreementId) },
                                modifier = Modifier.weight(1f)
                            ) { Text("Release Device") }
                        }
                    }
                }
            }
        }

        item {
            SectionHeader(title = "Two-Person Approval Queue (${GeneratedRestrictionConfig.FULL_RESTRICTION_MIN_DPD}+ DPD)")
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
                        "Full restrictions require two distinct authorized staff members. Self-approval is strictly blocked.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = requestAgreementId,
                        onValueChange = { requestAgreementId = it },
                        label = { Text("Agreement ID") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = requestReason,
                        onValueChange = { requestReason = it },
                        label = { Text("Reason (after 60-DPD notice delivered)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = {
                            if (requestAgreementId.isNotBlank() && requestReason.isNotBlank()) {
                                onRequestFullRestriction(requestAgreementId.trim(), requestReason.trim())
                                requestReason = ""
                            }
                        },
                        enabled = lockOn && requestAgreementId.isNotBlank() && requestReason.isNotBlank(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (lockOn) "Request Full Restriction" else "Lock Flag Disabled")
                    }
                }
            }
        }

        items(pendingApprovals, key = { it.requestId }) { item ->
            val isSelfRequest = item.requesterUid == currentStaffUid
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier.padding(EmiGuardSpacing.Md),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("${item.requestId} • ${item.agreementId}", style = MaterialTheme.typography.titleMedium)
                        AgreementStatusChip(status = item.status)
                    }
                    Text("Requested by ${item.requesterUid} (${item.requesterRole})", style = MaterialTheme.typography.labelSmall)
                    Text("Reason: ${item.reason}", style = MaterialTheme.typography.bodySmall)
                    if (item.status == "PENDING") {
                        Row(horizontalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Sm)) {
                            Button(
                                onClick = { onApproveFullRestriction(item.requestId) },
                                enabled = !isSelfRequest && lockOn,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(if (isSelfRequest) "Needs 2nd Staff" else "Approve")
                            }
                            OutlinedButton(
                                onClick = { onRejectFullRestriction(item.requestId) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Reject")
                            }
                        }
                    }
                }
            }
        }

        item {
            SectionHeader(title = "Alerts (Notify Only — Never Auto-Lock)", countLabel = alerts.size.toString())
        }
        items(alerts, key = { it.alertId }) { alert ->
            InlineBanner(
                message = "${alert.type.replace('_', ' ')}: ${alert.message}",
                tone = if (alert.type == "RESTORE_SLA_BREACH") BannerTone.DANGER else BannerTone.WARNING
            )
        }

        item {
            SectionHeader(title = "Advance Notices & Delivery Log", countLabel = notices.size.toString())
        }
        items(notices, key = { it.noticeId }) { n ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(EmiGuardSpacing.Md),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("${n.kind.name.replace('_', ' ')} • ${n.channel}", style = MaterialTheme.typography.titleSmall)
                        AgreementStatusChip(status = n.status)
                    }
                    Text(n.message, style = MaterialTheme.typography.bodySmall)
                    Text(
                        "Sent: ${n.sentAtIso}" + (n.deliveredAtIso?.let { " • Delivered: $it" } ?: ""),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        item { Spacer(modifier = Modifier.height(EmiGuardSpacing.Lg)) }
    }
}
