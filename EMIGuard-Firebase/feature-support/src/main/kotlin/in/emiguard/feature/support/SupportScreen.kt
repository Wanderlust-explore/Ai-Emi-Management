package `in`.emiguard.feature.support

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import `in`.emiguard.core.designsystem.theme.EmiGuardSpacing

@Composable
fun SupportAndDisputeScreen(
    shopName: String,
    supportPhone: String,
    supportEmail: String,
    onSubmitDispute: (reason: String) -> Unit
) {
    var reason by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(EmiGuardSpacing.Lg),
        verticalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Md)
    ) {
        Text("Support & Disputes", style = MaterialTheme.typography.headlineMedium)

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(modifier = Modifier.padding(EmiGuardSpacing.Md), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(shopName, style = MaterialTheme.typography.titleMedium)
                Text("Support Phone: $supportPhone", style = MaterialTheme.typography.bodyMedium)
                Text("Support Email: $supportEmail", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "Emergency calling and essential device access are always preserved.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(modifier = Modifier.padding(EmiGuardSpacing.Md), verticalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Sm)) {
                Text("Submit Payment or Balance Dispute", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(
                    value = reason,
                    onValueChange = { reason = it },
                    label = { Text("Describe the issue clearly") },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = {
                        onSubmitDispute(reason.trim())
                        reason = ""
                    },
                    enabled = reason.trim().length >= 5,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Open Protected Dispute")
                }
            }
        }
        Spacer(modifier = Modifier.height(EmiGuardSpacing.Md))
    }
}
