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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.text.input.KeyboardType
import `in`.emiguard.core.common.ImeiValidator
import `in`.emiguard.core.designsystem.components.AgreementStatusChip
import `in`.emiguard.core.designsystem.components.EmptyStateView
import `in`.emiguard.core.designsystem.theme.EmiGuardColors
import `in`.emiguard.core.designsystem.theme.EmiGuardSpacing
import `in`.emiguard.core.model.DeviceItem

@Composable
fun InventoryScreen(
    devices: List<DeviceItem>,
    onRegisterDevice: (
        brand: String,
        model: String,
        imei1: String,
        priceRupees: Long,
        imei2: String?,
        serialNumber: String?
    ) -> Unit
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
                    description = "Scan or enter serialized devices with unique 15-digit IMEI or serial number locks.",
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
                                        "IMEI: ${dev.imei1 ?: dev.serialNumber ?: "—"}" +
                                            (dev.imei2?.let { " • IMEI 2: $it" } ?: ""),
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
        var imei2 by remember { mutableStateOf("") }
        var serialNumber by remember { mutableStateOf("") }
        var price by remember { mutableStateOf("20000") }
        var activeScanTarget by remember { mutableStateOf<String?>(null) }

        val imei1ValidFormat = imei.isEmpty() || ImeiValidator.isFifteenDigits(imei)
        val imei1LuhnOk = ImeiValidator.isValidLuhn(imei)
        val imei2ValidFormat = imei2.isEmpty() || ImeiValidator.isFifteenDigits(imei2)
        val imei2LuhnOk = ImeiValidator.isValidLuhn(imei2)
        val hasValidIdentifier = ImeiValidator.isFifteenDigits(imei) || serialNumber.trim().length >= 4
        val distinctDualImei = imei.isEmpty() || imei2.isEmpty() || imei != imei2
        val priceRupees = price.toLongOrNull() ?: 0L

        AlertDialog(
            onDismissRequest = { showAdd = false },
            title = { Text("Register Serialized Device") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Sm)
                ) {
                    if (activeScanTarget != null) {
                        val target = activeScanTarget ?: "IMEI 1"
                        ImeiBarcodeScannerCard(
                            targetLabel = target,
                            onImeiScanned = { scanned, _ ->
                                if (target == "IMEI 1") {
                                    imei = scanned
                                } else {
                                    imei2 = scanned
                                }
                                activeScanTarget = null
                            },
                            onClose = { activeScanTarget = null }
                        )
                    }

                    OutlinedTextField(
                        value = brand,
                        onValueChange = { brand = it },
                        label = { Text("Brand") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = model,
                        onValueChange = { model = it },
                        label = { Text("Model") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = imei,
                        onValueChange = { imei = ImeiValidator.digitsOnly(it) },
                        label = { Text("15-digit IMEI 1") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        trailingIcon = {
                            IconButton(onClick = { activeScanTarget = "IMEI 1" }) {
                                Icon(Icons.Outlined.QrCodeScanner, contentDescription = "Scan IMEI 1 Barcode")
                            }
                        },
                        isError = imei.isNotEmpty() && !imei1ValidFormat,
                        supportingText = {
                            when {
                                imei.isEmpty() -> Text("Tap the scan icon or enter 15 digits.")
                                !imei1ValidFormat -> Text("${imei.length}/15 digits entered.")
                                imei1LuhnOk -> Text("Valid 15-digit IMEI (Luhn verified).", color = EmiGuardColors.StatusSuccess)
                                else -> Text("15 digits entered — Luhn check digit mismatch. Double-check box label.", color = EmiGuardColors.StatusWarning)
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = imei2,
                        onValueChange = { imei2 = ImeiValidator.digitsOnly(it) },
                        label = { Text("IMEI 2 (optional)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        trailingIcon = {
                            IconButton(onClick = { activeScanTarget = "IMEI 2" }) {
                                Icon(Icons.Outlined.QrCodeScanner, contentDescription = "Scan IMEI 2 Barcode")
                            }
                        },
                        isError = (imei2.isNotEmpty() && !imei2ValidFormat) || !distinctDualImei,
                        supportingText = {
                            when {
                                !distinctDualImei -> Text("IMEI 2 must differ from IMEI 1.")
                                imei2.isNotEmpty() && !imei2ValidFormat -> Text("${imei2.length}/15 digits entered.")
                                imei2.isNotEmpty() && imei2LuhnOk -> Text("Valid IMEI 2 (Luhn verified).", color = EmiGuardColors.StatusSuccess)
                                imei2.isNotEmpty() -> Text("15 digits entered — verify Luhn check digit.", color = EmiGuardColors.StatusWarning)
                                else -> Text("Optional for dual-SIM devices.")
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = serialNumber,
                        onValueChange = { serialNumber = it.trim().take(40) },
                        label = { Text("Serial Number (fallback if no IMEI)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = price,
                        onValueChange = { price = it.filter { ch -> ch.isDigit() } },
                        label = { Text("Selling Price (₹)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = brand.isNotBlank() &&
                        model.isNotBlank() &&
                        hasValidIdentifier &&
                        imei1ValidFormat &&
                        imei2ValidFormat &&
                        distinctDualImei &&
                        priceRupees > 0L,
                    onClick = {
                        onRegisterDevice(
                            brand.trim(),
                            model.trim(),
                            imei.trim(),
                            priceRupees,
                            imei2.trim().ifBlank { null },
                            serialNumber.trim().ifBlank { null }
                        )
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
