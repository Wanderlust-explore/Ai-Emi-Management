package `in`.emiguard.feature.support

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import `in`.emiguard.core.designsystem.components.AgreementStatusChip
import `in`.emiguard.core.designsystem.components.BannerTone
import `in`.emiguard.core.designsystem.components.ConfirmActionDialog
import `in`.emiguard.core.designsystem.components.InlineBanner
import `in`.emiguard.core.designsystem.components.SectionHeader
import `in`.emiguard.core.designsystem.theme.EmiGuardSizes
import `in`.emiguard.core.designsystem.theme.EmiGuardSpacing
import `in`.emiguard.core.model.DisputeRecord

private data class SupportFaqItem(val question: String, val answer: String)

private val DEFAULT_FAQS = listOf(
    SupportFaqItem(
        question = "How are payments verified and reflected?",
        answer = "Payments are only posted after server verification with a unique reference. Reversed payments remain visible in your audit history and are excluded from paid totals."
    ),
    SupportFaqItem(
        question = "What happens when I open a dispute?",
        answer = "Opening a protected dispute logs your request directly to the store administrator and pauses reminder escalation while the balance or receipt is reviewed."
    ),
    SupportFaqItem(
        question = "Are emergency calls and privacy protected?",
        answer = "Yes. Emergency calling and essential device access are always preserved. Lock-screen safe notifications hide rupee amounts and account details by default."
    ),
    SupportFaqItem(
        question = "How do I request data export or account deletion?",
        answer = "Use the Privacy & Data Request action below. Your request is recorded as a tracked ticket with the store so active financial records can be reconciled legally."
    )
)

private const val MAX_DISPUTE_CHARS = 500

@Composable
fun SupportAndDisputeScreen(
    shopName: String,
    supportPhone: String,
    supportEmail: String,
    onSubmitDispute: (reason: String) -> Unit,
    disputes: List<DisputeRecord> = emptyList()
) {
    val context = LocalContext.current
    var reason by remember { mutableStateOf("") }
    var actionFeedback by remember { mutableStateOf<String?>(null) }
    var expandedFaqIndex by remember { mutableStateOf<Int?>(null) }
    var showPrivacyConfirm by remember { mutableStateOf(false) }

    val trimmedLen = reason.trim().length
    val dialablePhone = remember(supportPhone) {
        supportPhone.filter { it.isDigit() || it == '+' }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(EmiGuardSpacing.Lg),
        verticalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Md)
    ) {
        Text("Support & Disputes", style = MaterialTheme.typography.headlineMedium)

        actionFeedback?.let { feedback ->
            InlineBanner(message = feedback, tone = BannerTone.INFO)
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(
                modifier = Modifier.padding(EmiGuardSpacing.Md),
                verticalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Sm)
            ) {
                Text(shopName, style = MaterialTheme.typography.titleMedium)
                Text("Support Phone: $supportPhone", style = MaterialTheme.typography.bodyMedium)
                Text("Support Email: $supportEmail", style = MaterialTheme.typography.bodyMedium)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Sm)
                ) {
                    OutlinedButton(
                        onClick = {
                            val ok = dialablePhone.length >= 6 && runCatching {
                                context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$dialablePhone")))
                            }.isSuccess
                            if (!ok) {
                                actionFeedback = "Unable to open dialer for this support number."
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Outlined.Call, contentDescription = null, modifier = Modifier.size(EmiGuardSizes.IconSm))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Call")
                    }
                    OutlinedButton(
                        onClick = {
                            val ok = supportEmail.contains("@") && runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$supportEmail")).apply {
                                        putExtra(Intent.EXTRA_SUBJECT, "EMIGuard Support — $shopName")
                                    }
                                )
                            }.isSuccess
                            if (!ok) {
                                actionFeedback = "No email app available to contact $supportEmail."
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Outlined.Email, contentDescription = null, modifier = Modifier.size(EmiGuardSizes.IconSm))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Email")
                    }
                }
                Text(
                    "Emergency calling and essential device access are always preserved.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(
                modifier = Modifier.padding(EmiGuardSpacing.Md),
                verticalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Sm)
            ) {
                Text("Submit Payment or Balance Dispute", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(
                    value = reason,
                    onValueChange = { if (it.length <= MAX_DISPUTE_CHARS) reason = it },
                    label = { Text("Describe the issue clearly") },
                    supportingText = {
                        Text(
                            if (trimmedLen in 1..4) "Enter at least 5 characters ($trimmedLen/$MAX_DISPUTE_CHARS)"
                            else "$trimmedLen/$MAX_DISPUTE_CHARS characters"
                        )
                    },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = {
                        onSubmitDispute(reason.trim())
                        reason = ""
                    },
                    enabled = trimmedLen >= 5,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Open Protected Dispute")
                }
            }
        }

        SectionHeader(
            title = "Dispute History",
            countLabel = disputes.size.toString()
        )
        if (disputes.isEmpty()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Text(
                    "No disputes filed for this account yet.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(EmiGuardSpacing.Md)
                )
            }
        } else {
            disputes.forEach { dispute ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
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
                            Text(
                                dispute.createdAt.take(10).ifBlank { "Recorded" },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            AgreementStatusChip(status = dispute.status)
                        }
                        Text(dispute.reason, style = MaterialTheme.typography.bodyMedium)
                        dispute.resolutionNote?.takeIf { it.isNotBlank() }?.let { note ->
                            Text(
                                "Resolution: $note",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }

        SectionHeader(title = "Frequently Asked Questions")
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                DEFAULT_FAQS.forEachIndexed { idx, faq ->
                    val expanded = expandedFaqIndex == idx
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { expandedFaqIndex = if (expanded) null else idx }
                            .padding(EmiGuardSpacing.Md)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                faq.question,
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(
                                imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                contentDescription = if (expanded) "Collapse" else "Expand",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        AnimatedVisibility(visible = expanded) {
                            Text(
                                faq.answer,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = EmiGuardSpacing.Sm)
                            )
                        }
                    }
                    if (idx < DEFAULT_FAQS.lastIndex) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(
                modifier = Modifier.padding(EmiGuardSpacing.Md),
                verticalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Sm)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Sm)
                ) {
                    Icon(
                        Icons.Outlined.PrivacyTip,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(EmiGuardSizes.IconMd)
                    )
                    Text("Privacy & Data Rights", style = MaterialTheme.typography.titleMedium)
                }
                Text(
                    "Request a copy of your account records or review for account deletion after active balances are settled.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedButton(
                    onClick = { showPrivacyConfirm = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Submit Privacy / Deletion Request")
                }
            }
        }

        Spacer(modifier = Modifier.height(EmiGuardSpacing.Md))
    }

    if (showPrivacyConfirm) {
        ConfirmActionDialog(
            title = "Submit Privacy Request",
            message = "This will log a protected privacy / account deletion review request with $shopName.",
            confirmLabel = "Submit Request",
            onConfirm = {
                showPrivacyConfirm = false
                onSubmitDispute("PRIVACY_DATA_REQUEST: Customer requested account data export or deletion review.")
            },
            onDismiss = { showPrivacyConfirm = false }
        )
    }
}
