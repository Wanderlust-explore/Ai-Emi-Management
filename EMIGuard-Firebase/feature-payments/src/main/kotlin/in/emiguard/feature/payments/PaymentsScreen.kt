package `in`.emiguard.feature.payments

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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import `in`.emiguard.core.common.InrFormatter
import `in`.emiguard.core.designsystem.components.AgreementStatusChip
import `in`.emiguard.core.designsystem.components.EmptyStateView
import `in`.emiguard.core.designsystem.theme.EmiGuardSpacing
import `in`.emiguard.core.model.PaymentMethod
import `in`.emiguard.core.model.PaymentRecord
import `in`.emiguard.core.model.PaymentStatus
import java.util.UUID

@Composable
fun PaymentsHistoryScreen(
    payments: List<PaymentRecord>,
    isAdmin: Boolean,
    canReverse: Boolean,
    onRecordPayment: ((agreementId: String, amountPaise: Long, method: PaymentMethod, ref: String, idempKey: String) -> Unit)? = null,
    onReversePayment: ((paymentId: String, reason: String) -> Unit)? = null
) {
    var showCollectDialog by remember { mutableStateOf(false) }
    var reverseTarget by remember { mutableStateOf<PaymentRecord?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = EmiGuardSpacing.Lg)
    ) {
        Spacer(modifier = Modifier.height(EmiGuardSpacing.Md))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Payments", style = MaterialTheme.typography.headlineMedium)
            if (isAdmin && onRecordPayment != null) {
                Button(onClick = { showCollectDialog = true }) { Text("Collect") }
            }
        }
        Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))

        if (payments.isEmpty()) {
            EmptyStateView(
                title = "No payments recorded",
                description = "Verified payments, pending checks, and reversals are tracked immutably here."
            )
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Sm)) {
                items(payments, key = { it.paymentId }) { pay ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Column(modifier = Modifier.padding(EmiGuardSpacing.Md)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    InrFormatter.formatPaise(pay.amountPaise),
                                    style = MaterialTheme.typography.titleMedium
                                )
                                AgreementStatusChip(status = pay.status.name)
                            }
                            Text(
                                "${pay.method.name.replace('_', ' ')} • ${pay.recordedAt.take(10)}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (pay.referenceNumber.isNotBlank()) {
                                Text("Ref: ${pay.referenceNumber}", style = MaterialTheme.typography.labelSmall)
                            }
                            if (isAdmin && canReverse && onReversePayment != null && pay.status == PaymentStatus.VERIFIED) {
                                Spacer(modifier = Modifier.height(6.dp))
                                OutlinedButton(onClick = { reverseTarget = pay }) {
                                    Text("Reverse Payment")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCollectDialog && onRecordPayment != null) {
        var agrId by remember { mutableStateOf("") }
        var amountRupees by remember { mutableStateOf("100") }
        var ref by remember { mutableStateOf("") }
        var method by remember { mutableStateOf(PaymentMethod.CASH) }
        val idempKey = remember { "pay_${UUID.randomUUID().toString().replace("-", "").take(16)}" }

        AlertDialog(
            onDismissRequest = { showCollectDialog = false },
            title = { Text("Record Verified Payment") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = agrId, onValueChange = { agrId = it }, label = { Text("Agreement ID") }, singleLine = true)
                    OutlinedTextField(value = amountRupees, onValueChange = { amountRupees = it }, label = { Text("Amount (₹)") }, singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(selected = method == PaymentMethod.CASH, onClick = { method = PaymentMethod.CASH }, label = { Text("Cash") })
                        FilterChip(selected = method == PaymentMethod.BANK_TRANSFER, onClick = { method = PaymentMethod.BANK_TRANSFER }, label = { Text("Bank") })
                    }
                    OutlinedTextField(value = ref, onValueChange = { ref = it }, label = { Text("Reference / Receipt Note") }, singleLine = true)
                    Text(
                        "Online UPI payments require backend provider verification before being marked VERIFIED.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = agrId.isNotBlank() && (amountRupees.toLongOrNull() ?: 0L) > 0L,
                    onClick = {
                        onRecordPayment(agrId.trim(), (amountRupees.toLongOrNull() ?: 0L) * 100L, method, ref.trim(), idempKey)
                        showCollectDialog = false
                    }
                ) { Text("Post Payment") }
            },
            dismissButton = { TextButton(onClick = { showCollectDialog = false }) { Text("Cancel") } }
        )
    }

    reverseTarget?.let { target ->
        var reason by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { reverseTarget = null },
            title = { Text("Reverse Payment") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Reverse ${InrFormatter.formatPaise(target.amountPaise)}? Original record remains in audit history.")
                    OutlinedTextField(
                        value = reason,
                        onValueChange = { reason = it },
                        label = { Text("Mandatory reason (min 5 chars)") }
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = reason.trim().length >= 5,
                    onClick = {
                        onReversePayment?.invoke(target.paymentId, reason.trim())
                        reverseTarget = null
                    }
                ) { Text("Confirm Reversal") }
            },
            dismissButton = { TextButton(onClick = { reverseTarget = null }) { Text("Cancel") } }
        )
    }
}
