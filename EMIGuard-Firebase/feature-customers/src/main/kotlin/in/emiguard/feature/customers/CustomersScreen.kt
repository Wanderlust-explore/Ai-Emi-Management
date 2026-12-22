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
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.unit.dp
import `in`.emiguard.core.common.InrFormatter
import `in`.emiguard.core.designsystem.components.AgreementStatusChip
import `in`.emiguard.core.designsystem.components.EmptyStateView
import `in`.emiguard.core.designsystem.components.StatusChip
import `in`.emiguard.core.designsystem.theme.EmiGuardColors
import `in`.emiguard.core.designsystem.theme.EmiGuardSpacing
import `in`.emiguard.core.model.Agreement
import `in`.emiguard.core.model.Customer
import `in`.emiguard.core.model.CustomerDocumentRecord
import `in`.emiguard.core.model.Guarantor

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

@Composable
fun CustomerDetailScreen(
    customer: Customer,
    agreements: List<Agreement>,
    guarantors: List<Guarantor>,
    documents: List<CustomerDocumentRecord>,
    onBack: () -> Unit,
    onSelectAgreement: (Agreement) -> Unit,
    onAddGuarantor: (fullName: String, phone: String, relationship: String, consentCaptured: Boolean) -> Unit,
    onRegisterDocument: (kind: String, fileName: String, storagePath: String) -> Unit
) {
    var showGuarantorDialog by remember { mutableStateOf(false) }
    var showDocumentDialog by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = EmiGuardSpacing.Lg),
        verticalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Sm)
    ) {
        item {
            Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                }
                Column {
                    Text(customer.fullName, style = MaterialTheme.typography.headlineSmall)
                    Text(
                        "${customer.phone} • ${if (customer.linkedUserId != null) "App Linked" else "Not Linked"}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (customer.address.isNotBlank()) {
                Text(
                    customer.address,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.height(EmiGuardSpacing.Xs))
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Row(
                    modifier = Modifier.padding(EmiGuardSpacing.Md).fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text("Outstanding", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(InrFormatter.formatPaise(customer.totalOutstandingPaise), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text("Active Agreements", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(customer.activeAgreementCount.toString(), style = MaterialTheme.typography.titleLarge)
                    }
                }
            }
        }

        item {
            Text("Agreements", style = MaterialTheme.typography.titleMedium)
        }
        if (agreements.isEmpty()) {
            item {
                Text("No agreements linked to this customer yet.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            items(agreements, key = { it.agreementId }) { agr ->
                Card(
                    onClick = { onSelectAgreement(agr) },
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Row(
                        modifier = Modifier.padding(EmiGuardSpacing.Md).fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(agr.agreementNumber, style = MaterialTheme.typography.titleMedium)
                            Text(agr.productLabel, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(InrFormatter.formatPaise(agr.outstandingPaise), style = MaterialTheme.typography.titleMedium)
                            AgreementStatusChip(status = agr.status.name)
                        }
                    }
                }
            }
        }

        item {
            Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Guarantors", style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = { showGuarantorDialog = true }) { Text("Add Guarantor") }
            }
        }
        if (guarantors.isEmpty()) {
            item {
                Text("No guarantor recorded.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            items(guarantors, key = { it.guarantorId }) { g ->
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
                            Text(g.fullName, style = MaterialTheme.typography.titleMedium)
                            Text("${g.relationship} • ${g.phone}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        StatusChip(
                            label = if (g.consentCaptured) "CONSENT OK" else "PENDING",
                            containerColor = if (g.consentCaptured) EmiGuardColors.StatusSuccessContainer else EmiGuardColors.StatusWarningContainer,
                            contentColor = if (g.consentCaptured) EmiGuardColors.StatusSuccess else EmiGuardColors.StatusWarning
                        )
                    }
                }
            }
        }

        item {
            Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("KYC & Documents", style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = { showDocumentDialog = true }) { Text("Register Metadata") }
            }
        }
        if (documents.isEmpty()) {
            item {
                Text("No KYC documents registered yet.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            items(documents, key = { it.documentId }) { doc ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Row(
                        modifier = Modifier.padding(EmiGuardSpacing.Md).fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Outlined.Description, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Column {
                            Text(doc.fileName, style = MaterialTheme.typography.titleMedium)
                            Text("${doc.kind} • ${doc.uploadedAt.take(10)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(EmiGuardSpacing.Lg)) }
    }

    if (showGuarantorDialog) {
        var gName by remember { mutableStateOf("") }
        var gPhone by remember { mutableStateOf("+91") }
        var gRelation by remember { mutableStateOf("Family") }
        var gConsent by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { showGuarantorDialog = false },
            title = { Text("Add Guarantor") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = gName, onValueChange = { gName = it }, label = { Text("Full Name") }, singleLine = true)
                    OutlinedTextField(value = gPhone, onValueChange = { gPhone = it }, label = { Text("Mobile (+91...)") }, singleLine = true)
                    OutlinedTextField(value = gRelation, onValueChange = { gRelation = it }, label = { Text("Relationship") }, singleLine = true)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = gConsent, onCheckedChange = { gConsent = it })
                        Text("Guarantor consent captured", style = MaterialTheme.typography.labelLarge)
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = gName.isNotBlank() && gPhone.length >= 10 && gRelation.isNotBlank() && gConsent,
                    onClick = {
                        onAddGuarantor(gName.trim(), gPhone.trim(), gRelation.trim(), gConsent)
                        showGuarantorDialog = false
                    }
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showGuarantorDialog = false }) { Text("Cancel") } }
        )
    }

    if (showDocumentDialog) {
        var docKind by remember { mutableStateOf("ID_PROOF") }
        var fileName by remember { mutableStateOf("kyc_document.pdf") }
        val suggestedPath = "organizations/${customer.organizationId}/customers/${customer.customerId}/kyc/${fileName.trim()}"
        AlertDialog(
            onDismissRequest = { showDocumentDialog = false },
            title = { Text("Register KYC Document Metadata") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = docKind, onValueChange = { docKind = it }, label = { Text("Document Type") }, singleLine = true)
                    OutlinedTextField(value = fileName, onValueChange = { fileName = it }, label = { Text("File Name (PDF/JPG/PNG)") }, singleLine = true)
                    Text(
                        "Stored privately under your organization path. Never stores public URLs or unencrypted local copies.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(onClick = { docKind = "ADDRESS_PROOF" }, modifier = Modifier.fillMaxWidth()) {
                        Text("Mark as Address Proof")
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = docKind.isNotBlank() && fileName.isNotBlank() && !fileName.contains(".."),
                    onClick = {
                        onRegisterDocument(docKind.trim(), fileName.trim(), suggestedPath)
                        showDocumentDialog = false
                    }
                ) { Text("Register") }
            },
            dismissButton = { TextButton(onClick = { showDocumentDialog = false }) { Text("Cancel") } }
        )
    }
}

