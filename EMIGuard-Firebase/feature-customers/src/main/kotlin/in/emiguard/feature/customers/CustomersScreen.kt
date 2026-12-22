package `in`.emiguard.feature.customers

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import `in`.emiguard.core.common.InrFormatter
import `in`.emiguard.core.designsystem.components.EmptyStateView
import `in`.emiguard.core.designsystem.components.StatusChip
import `in`.emiguard.core.designsystem.theme.EmiGuardColors
import `in`.emiguard.core.designsystem.theme.EmiGuardSpacing
import `in`.emiguard.core.model.Customer

@Composable
fun CustomersListScreen(
    customers: List<Customer>,
    onAddCustomer: (fullName: String, phone: String, address: String, consent: Boolean) -> Unit,
    onSelectCustomer: (Customer) -> Unit
) {
    var search by remember { mutableStateOf("") }
    var showAddDialog by remember { mutableStateOf(false) }

    val filtered = remember(customers, search) {
        if (search.isBlank()) customers
        else customers.filter {
            it.fullName.contains(search, ignoreCase = true) ||
                it.phone.contains(search, ignoreCase = true)
        }
    }

    Scaffold(
        floatingActionButton = {
            FloatingActionButton(onClick = { showAddDialog = true }) {
                Icon(Icons.Outlined.PersonAdd, contentDescription = "Add Customer")
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = EmiGuardSpacing.Lg)
        ) {
            Spacer(modifier = Modifier.height(EmiGuardSpacing.Md))
            Text("Customers", style = MaterialTheme.typography.headlineMedium)
            Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                placeholder = { Text("Search by name or mobile number") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(EmiGuardSpacing.Md))

            if (filtered.isEmpty()) {
                EmptyStateView(
                    title = "No customers found",
                    description = "Register a financing customer with explicit consent to start an EMI sale.",
                    actionLabel = "Add Customer",
                    onAction = { showAddDialog = true }
                )
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Sm)) {
                    items(filtered, key = { it.customerId }) { customer ->
                        Card(
                            onClick = { onSelectCustomer(customer) },
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                        ) {
                            Row(
                                modifier = Modifier.padding(EmiGuardSpacing.Md).fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(customer.fullName, style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        customer.phone,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        "${customer.activeAgreementCount} active agreement(s)",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        InrFormatter.formatPaise(customer.totalOutstandingPaise),
                                        style = MaterialTheme.typography.titleMedium,
                                        color = if (customer.totalOutstandingPaise > 0) MaterialTheme.colorScheme.primary
                                        else EmiGuardColors.StatusSuccess
                                    )
                                    StatusChip(
                                        label = if (customer.linkedUserId != null) "LINKED" else "UNLINKED",
                                        containerColor = if (customer.linkedUserId != null)
                                            EmiGuardColors.StatusSuccessContainer else EmiGuardColors.StatusWarningContainer,
                                        contentColor = if (customer.linkedUserId != null)
                                            EmiGuardColors.StatusSuccess else EmiGuardColors.StatusWarning
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        var name by remember { mutableStateOf("") }
        var phone by remember { mutableStateOf("+91") }
        var address by remember { mutableStateOf("") }
        var consent by remember { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            title = { Text("Register Customer") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Sm)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Full Name") }, singleLine = true)
                    OutlinedTextField(value = phone, onValueChange = { phone = it }, label = { Text("Mobile (+91...)") }, singleLine = true)
                    OutlinedTextField(value = address, onValueChange = { address = it }, label = { Text("Address") })
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = consent, onCheckedChange = { consent = it })
                        Text("Customer provided financing & privacy consent", style = MaterialTheme.typography.labelLarge)
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = name.isNotBlank() && phone.length >= 10 && consent,
                    onClick = {
                        onAddCustomer(name, phone, address, consent)
                        showAddDialog = false
                    }
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) { Text("Cancel") }
            }
        )
    }
}
