package `in`.emiguard.feature.agreements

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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import `in`.emiguard.core.common.InrFormatter
import `in`.emiguard.core.designsystem.components.ActivityTimelineRow
import `in`.emiguard.core.designsystem.components.AgreementStatusChip
import `in`.emiguard.core.designsystem.components.BannerTone
import `in`.emiguard.core.designsystem.components.EmiInstallmentCard
import `in`.emiguard.core.designsystem.components.EmptyStateView
import `in`.emiguard.core.designsystem.components.InlineBanner
import `in`.emiguard.core.designsystem.components.RepaymentProgressBar
import `in`.emiguard.core.designsystem.components.SectionHeader
import `in`.emiguard.core.designsystem.components.StatusChip
import `in`.emiguard.core.designsystem.theme.EmiGuardColors
import `in`.emiguard.core.designsystem.theme.EmiGuardSpacing
import `in`.emiguard.core.designsystem.theme.LocalEmiGuardIsDark
import `in`.emiguard.core.model.Agreement
import `in`.emiguard.core.model.AgreementStatus
import `in`.emiguard.core.model.AuditLogEntry
import `in`.emiguard.core.model.Customer
import `in`.emiguard.core.model.DeviceItem
import `in`.emiguard.core.model.Installment
import `in`.emiguard.core.model.ProviderStatusInfo

/**
 * Explicit lifecycle states separating account linking from authorized device financing enrollment.
 */
enum class DeviceLifecycleState(val label: String) {
    REGISTERED("Registered"),
    ACCOUNT_LINKING_PENDING("Account linking pending"),
    ACCOUNT_LINKED("Account linked"),
    FINANCING_AUTH_REQUIRED("Financing authorization required"),
    FINANCING_ENROLLMENT_PENDING("Financing enrollment pending"),
    AUTHORIZED_ENROLLMENT_VERIFIED("Authorized enrollment verified"),
    DEVICE_STATUS_UNAVAILABLE("Device status unavailable"),
    FINANCING_RELEASED("Financing released")
}

private fun deriveAccountLinkingState(agreement: Agreement): DeviceLifecycleState =
    if (!agreement.linkedUserId.isNullOrBlank()) {
        DeviceLifecycleState.ACCOUNT_LINKED
    } else {
        DeviceLifecycleState.ACCOUNT_LINKING_PENDING
    }

private fun deriveFinancingEnrollmentState(
    agreement: Agreement,
    providerStatus: ProviderStatusInfo?
): DeviceLifecycleState = when {
    agreement.status == AgreementStatus.COMPLETED && agreement.outstandingPaise == 0L ->
        DeviceLifecycleState.FINANCING_RELEASED
    providerStatus == null ->
        DeviceLifecycleState.DEVICE_STATUS_UNAVAILABLE
    providerStatus.enrollmentStatus == "RELEASED" ->
        DeviceLifecycleState.FINANCING_RELEASED
    providerStatus.mode == "SIMULATED_ONLY" || !providerStatus.realRestrictionsEnabled ->
        DeviceLifecycleState.FINANCING_AUTH_REQUIRED
    providerStatus.enrollmentStatus == "CONSENT_PENDING" || providerStatus.enrollmentStatus == "PENDING" ->
        DeviceLifecycleState.FINANCING_ENROLLMENT_PENDING
    providerStatus.enrollmentStatus == "ENROLLED" || providerStatus.enrollmentStatus == "ACTIVE" ->
        DeviceLifecycleState.AUTHORIZED_ENROLLMENT_VERIFIED
    else -> DeviceLifecycleState.DEVICE_STATUS_UNAVAILABLE
}

@Composable
fun AgreementsListScreen(
    agreements: List<Agreement>,
    onSelectAgreement: (Agreement) -> Unit
) {
    val isDark = LocalEmiGuardIsDark.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = EmiGuardSpacing.Lg)
    ) {
        Spacer(modifier = Modifier.height(EmiGuardSpacing.Md))
        SectionHeader(title = "EMI Agreements", countLabel = agreements.size.toString())
        Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))

        if (agreements.isEmpty()) {
            EmptyStateView(
                title = "No agreements yet",
                description = "Active, overdue, disputed, and completed EMI agreements appear here."
            )
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Sm)) {
                items(agreements, key = { it.agreementId }) { agr ->
                    val linked = !agr.linkedUserId.isNullOrBlank()
                    val (linkBg, linkFg) = if (linked) EmiGuardColors.successPair(isDark) else EmiGuardColors.warningPair(isDark)
                    Card(
                        onClick = { onSelectAgreement(agr) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Column(modifier = Modifier.padding(EmiGuardSpacing.Md), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(agr.agreementNumber, style = MaterialTheme.typography.titleMedium)
                                AgreementStatusChip(status = agr.status.name)
                            }
                            Text("${agr.customerName} • ${agr.productLabel}", style = MaterialTheme.typography.bodyMedium)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                StatusChip(
                                    label = if (linked) "Account Linked" else "Link Pending",
                                    containerColor = linkBg,
                                    contentColor = linkFg
                                )
                            }
                            Spacer(modifier = Modifier.height(2.dp))
                            RepaymentProgressBar(paidPaise = agr.totalPaidPaise, totalPaise = agr.totalRepaymentPaise)
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Outstanding", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(
                                    InrFormatter.formatPaise(agr.outstandingPaise),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AgreementDetailScreen(
    agreement: Agreement,
    installments: List<Installment>,
    isAdmin: Boolean,
    onCollectPayment: (() -> Unit)? = null,
    onGenerateInviteQr: (() -> Unit)? = null,
    onDownloadPdf: () -> Unit,
    device: DeviceItem? = null,
    customer: Customer? = null,
    providerStatus: ProviderStatusInfo? = null,
    auditLogs: List<AuditLogEntry> = emptyList(),
    onRefreshStatus: (() -> Unit)? = null
) {
    val isDark = LocalEmiGuardIsDark.current
    val linkState = deriveAccountLinkingState(agreement)
    val financingState = deriveFinancingEnrollmentState(agreement, providerStatus)
    val (linkBg, linkFg) = if (linkState == DeviceLifecycleState.ACCOUNT_LINKED) {
        EmiGuardColors.successPair(isDark)
    } else {
        EmiGuardColors.warningPair(isDark)
    }
    val (finBg, finFg) = when (financingState) {
        DeviceLifecycleState.FINANCING_RELEASED,
        DeviceLifecycleState.AUTHORIZED_ENROLLMENT_VERIFIED -> EmiGuardColors.successPair(isDark)
        DeviceLifecycleState.FINANCING_AUTH_REQUIRED,
        DeviceLifecycleState.FINANCING_ENROLLMENT_PENDING -> EmiGuardColors.warningPair(isDark)
        else -> EmiGuardColors.infoPair(isDark)
    }

    val realControlsAuthorized =
        providerStatus != null &&
            providerStatus.mode != "SIMULATED_ONLY" &&
            providerStatus.realRestrictionsEnabled &&
            financingState == DeviceLifecycleState.AUTHORIZED_ENROLLMENT_VERIFIED

    val relatedLogs = auditLogs.filter {
        it.entityId == agreement.agreementId ||
            it.entityId == agreement.deviceId ||
            it.summary.contains(agreement.agreementNumber, ignoreCase = true)
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = EmiGuardSpacing.Lg),
        verticalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Sm)
    ) {
        item {
            Spacer(modifier = Modifier.height(EmiGuardSpacing.Md))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(agreement.agreementNumber, style = MaterialTheme.typography.headlineMedium)
                    Text("${agreement.customerName} • ${agreement.productLabel}", style = MaterialTheme.typography.bodyMedium)
                }
                AgreementStatusChip(status = agreement.status.name)
            }
            Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(modifier = Modifier.padding(EmiGuardSpacing.Md), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Outstanding: ${InrFormatter.formatPaise(agreement.outstandingPaise)}", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
                    Text("Paid: ${InrFormatter.formatPaise(agreement.totalPaidPaise)} of ${InrFormatter.formatPaise(agreement.totalRepaymentPaise)}")
                    Text("Rate: ${InrFormatter.formatBasisPoints(agreement.annualRateBps)} p.a. (${agreement.method.name.replace('_', ' ')}) • ${agreement.tenureMonths} mo")
                    RepaymentProgressBar(paidPaise = agreement.totalPaidPaise, totalPaise = agreement.totalRepaymentPaise)
                }
            }

            if (isAdmin) {
                Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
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
                            Text("Device & Financing Lifecycle", style = MaterialTheme.typography.titleMedium)
                            if (onRefreshStatus != null) {
                                OutlinedButton(onClick = onRefreshStatus) { Text("Refresh") }
                            }
                        }
                        DetailRow("Customer", "${agreement.customerName}" + (customer?.phone?.let { " ($it)" } ?: ""))
                        DetailRow("Device", agreement.productLabel)
                        DetailRow("IMEI / Serial", device?.imei1 ?: agreement.imei1 ?: device?.serialNumber ?: "—")
                        DetailRow("Device Inventory State", DeviceLifecycleState.REGISTERED.label + (device?.let { " (${it.status.name})" } ?: ""))
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Account Linking", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            StatusChip(label = linkState.label, containerColor = linkBg, contentColor = linkFg)
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Financing Enrollment", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            StatusChip(label = financingState.label, containerColor = finBg, contentColor = finFg)
                        }
                        DetailRow("Provider", providerStatus?.providerId ?: "Not reported")
                        DetailRow("Provider Mode", providerStatus?.mode ?: "UNAVAILABLE")
                        DetailRow("Provider-Confirmed Status", providerStatus?.deviceStatusLabel ?: "Device status unavailable")
                        DetailRow(
                            "Last Verified Sync",
                            providerStatus?.lastSyncedAt?.take(19)?.replace('T', ' ')?.ifBlank { "Never" } ?: "Never"
                        )
                        DetailRow(
                            "Management Capabilities",
                            if (realControlsAuthorized) {
                                "Authorized provider actions available (emergency calls preserved)."
                            } else {
                                "Read-only monitoring. Remote lock/restore/release disabled until authorized provider onboarding."
                            }
                        )
                        if (!realControlsAuthorized) {
                            InlineBanner(
                                message = "A Firebase status update is not proof of real smartphone restriction or release. Authorized provider access (e.g., Globetek / Trustonic) is required.",
                                tone = BannerTone.INFO
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (isAdmin && onCollectPayment != null && agreement.outstandingPaise > 0) {
                    Button(onClick = onCollectPayment, modifier = Modifier.weight(1f)) { Text("Collect Payment") }
                }
                if (isAdmin && onGenerateInviteQr != null) {
                    OutlinedButton(onClick = onGenerateInviteQr, modifier = Modifier.weight(1f)) {
                        Text(if (linkState == DeviceLifecycleState.ACCOUNT_LINKED) "Re-issue Invite QR" else "Invite QR")
                    }
                }
            }
            OutlinedButton(onClick = onDownloadPdf, modifier = Modifier.fillMaxWidth()) {
                Text("Generate Authoritative PDF")
            }
            Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
            SectionHeader(title = "Installment Schedule", countLabel = installments.size.toString())
        }

        items(installments, key = { it.installmentId }) { inst ->
            EmiInstallmentCard(
                title = "Installment #${inst.installmentNumber}",
                dueDateLabel = "Due: ${inst.dueDate}",
                amountDueText = InrFormatter.formatPaise(inst.amountDuePaise),
                paidBreakdownText = if (inst.amountPaidPaise > 0L) {
                    "Paid: ${InrFormatter.formatPaise(inst.amountPaidPaise)}"
                } else null,
                status = inst.status.name
            )
        }

        if (isAdmin && relatedLogs.isNotEmpty()) {
            item {
                Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
                SectionHeader(title = "Administrative History", countLabel = relatedLogs.size.toString())
            }
            itemsIndexed(relatedLogs, key = { _, log -> log.logId }) { idx, log ->
                ActivityTimelineRow(
                    title = log.action.replace('_', ' '),
                    subtitle = log.summary,
                    meta = "${log.timestamp.take(19).replace('T', ' ')} • actor: ${log.actorUid}",
                    showConnector = idx < relatedLogs.lastIndex
                )
            }
        }
        item {
            Spacer(modifier = Modifier.height(EmiGuardSpacing.Lg))
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(0.45f))
        Text(value, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(0.55f))
    }
}
