package `in`.emiguard.feature.inventory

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
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import `in`.emiguard.core.designsystem.components.AgreementStatusChip
import `in`.emiguard.core.designsystem.components.EmptyStateView
import `in`.emiguard.core.designsystem.theme.EmiGuardSpacing
import `in`.emiguard.core.model.DeviceItem

@Composable
fun InventoryScreen(
    devices: List<DeviceItem>,
    onRegisterDevice: (brand: String, model: String, imei1: String, priceRupees: Long) -> Unit
) {
    var showAdd by remember { mutableStateOf(false) }

    Scaffold(
        floatingActionButton = {
            FloatingActionButton(onClick = { showAdd = true }) {
                Icon(Icons.Outlined.Add, contentDescription = "Add Device")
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
            Text("Product & IMEI Inventory", style = MaterialTheme.typography.headlineMedium)
            Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))

            if (devices.isEmpty()) {
                EmptyStateView(
                    title = "No inventory registered",
                    description = "Add serialized devices with unique 15-digit IMEI or serial number locks.",
                    actionLabel = "Add Device",
                    onAction = { showAdd = true }
                )
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Sm)) {
                    items(devices, key = { it.deviceId }) { dev ->
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                        ) {
                            Row(
                                modifier = Modifier.padding(EmiGuardSpacing.Md).fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(dev.productId, style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        "IMEI: ${dev.imei1 ?: dev.serialNumber ?: "—"}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        "Branch: ${dev.branchId}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                AgreementStatusChip(status = dev.status.name)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAdd) {
        var brand by remember { mutableStateOf("") }
        var model by remember { mutableStateOf("") }
        var imei by remember { mutableStateOf("") }
        var price by remember { mutableStateOf("20000") }

        AlertDialog(
            onDismissRequest = { showAdd = false },
            title = { Text("Register Serialized Device") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Sm)) {
                    OutlinedTextField(value = brand, onValueChange = { brand = it }, label = { Text("Brand") }, singleLine = true)
                    OutlinedTextField(value = model, onValueChange = { model = it }, label = { Text("Model") }, singleLine = true)
                    OutlinedTextField(value = imei, onValueChange = { imei = it }, label = { Text("15-digit IMEI 1") }, singleLine = true)
                    OutlinedTextField(value = price, onValueChange = { price = it }, label = { Text("Selling Price (₹)") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(
                    enabled = brand.isNotBlank() && model.isNotBlank() && imei.length == 15,
                    onClick = {
                        onRegisterDevice(brand, model, imei, price.toLongOrNull() ?: 0L)
                        showAdd = false
                    }
                ) { Text("Register") }
            },
            dismissButton = {
                TextButton(onClick = { showAdd = false }) { Text("Cancel") }
            }
        )
    }
}
