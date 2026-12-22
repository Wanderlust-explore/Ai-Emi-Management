package `in`.emiguard.feature.agreements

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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import `in`.emiguard.core.common.InrFormatter
import `in`.emiguard.core.designsystem.components.AgreementStatusChip
import `in`.emiguard.core.designsystem.components.EmptyStateView
import `in`.emiguard.core.designsystem.components.RepaymentProgressBar
import `in`.emiguard.core.designsystem.theme.EmiGuardSpacing
import `in`.emiguard.core.model.Agreement
import `in`.emiguard.core.model.Installment

@Composable
fun AgreementsListScreen(
    agreements: List<Agreement>,
    onSelectAgreement: (Agreement) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = EmiGuardSpacing.Lg)
    ) {
        Spacer(modifier = Modifier.height(EmiGuardSpacing.Md))
        Text("EMI Agreements", style = MaterialTheme.typography.headlineMedium)
        Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))

        if (agreements.isEmpty()) {
            EmptyStateView(
                title = "No agreements yet",
                description = "Active, overdue, disputed, and completed EMI agreements appear here."
            )
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Sm)) {
                items(agreements, key = { it.agreementId }) { agr ->
                    Card(
                        onClick = { onSelectAgreement(agr) },
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Column(modifier = Modifier.padding(EmiGuardSpacing.Md)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(agr.agreementNumber, style = MaterialTheme.typography.titleMedium)
                                AgreementStatusChip(status = agr.status.name)
                            }
                            Text("${agr.customerName} • ${agr.productLabel}", style = MaterialTheme.typography.bodyMedium)
                            Spacer(modifier = Modifier.height(6.dp))
                            RepaymentProgressBar(paidPaise = agr.totalPaidPaise, totalPaise = agr.totalRepaymentPaise)
                            Spacer(modifier = Modifier.height(4.dp))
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
    onDownloadPdf: () -> Unit
) {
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
                Column {
                    Text(agreement.agreementNumber, style = MaterialTheme.typography.headlineMedium)
                    Text(agreement.productLabel, style = MaterialTheme.typography.bodyMedium)
                }
                AgreementStatusChip(status = agreement.status.name)
            }
            Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(EmiGuardSpacing.Md), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Outstanding: ${InrFormatter.formatPaise(agreement.outstandingPaise)}", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
                    Text("Paid: ${InrFormatter.formatPaise(agreement.totalPaidPaise)} of ${InrFormatter.formatPaise(agreement.totalRepaymentPaise)}")
                    Text("Rate: ${InrFormatter.formatBasisPoints(agreement.annualRateBps)} p.a. (${agreement.method.name.replace('_', ' ')})")
                    RepaymentProgressBar(paidPaise = agreement.totalPaidPaise, totalPaise = agreement.totalRepaymentPaise)
                }
            }
            Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (isAdmin && onCollectPayment != null && agreement.outstandingPaise > 0) {
                    Button(onClick = onCollectPayment, modifier = Modifier.weight(1f)) { Text("Collect Payment") }
                }
                if (isAdmin && onGenerateInviteQr != null) {
                    OutlinedButton(onClick = onGenerateInviteQr, modifier = Modifier.weight(1f)) { Text("Invite QR") }
                }
            }
            OutlinedButton(onClick = onDownloadPdf, modifier = Modifier.fillMaxWidth()) {
                Text("Generate Authoritative PDF")
            }
            Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
            Text("Installment Schedule", style = MaterialTheme.typography.titleMedium)
        }

        items(installments, key = { it.installmentId }) { inst ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Row(
                    modifier = Modifier.padding(EmiGuardSpacing.Md).fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("Installment #${inst.installmentNumber}", style = MaterialTheme.typography.titleMedium)
                        Text("Due: ${inst.dueDate}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(InrFormatter.formatPaise(inst.amountDuePaise), style = MaterialTheme.typography.titleMedium)
                        AgreementStatusChip(status = inst.status.name)
                    }
                }
            }
        }
    }
}
