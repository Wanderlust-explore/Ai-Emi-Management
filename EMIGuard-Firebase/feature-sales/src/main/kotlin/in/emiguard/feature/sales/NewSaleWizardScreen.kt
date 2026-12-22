package `in`.emiguard.feature.sales

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import `in`.emiguard.core.common.InrFormatter
import `in`.emiguard.core.designsystem.theme.EmiGuardSpacing
import `in`.emiguard.core.model.Customer
import `in`.emiguard.core.model.DeviceItem
import `in`.emiguard.core.model.DeviceStatus
import `in`.emiguard.core.model.EmiCalculationRequest
import `in`.emiguard.core.model.EmiCalculator
import `in`.emiguard.core.model.InterestMethod
import java.time.LocalDate
import java.util.UUID

data class NewSaleSubmission(
    val customerId: String,
    val deviceId: String,
    val agreementNumber: String,
    val downPaymentPaise: Long,
    val annualRateBps: Int,
    val tenureMonths: Int,
    val processingFeePaise: Long,
    val method: InterestMethod,
    val firstDueDate: String,
    val idempotencyKey: String,
    val consentAccepted: Boolean,
    val kfsAccepted: Boolean
)

@Composable
fun NewSaleWizardScreen(
    customers: List<Customer>,
    devices: List<DeviceItem>,
    onSubmitSale: (NewSaleSubmission) -> Unit,
    productPricesById: Map<String, Long> = emptyMap()
) {
    var step by remember { mutableIntStateOf(1) }
    var selectedCustomer by remember { mutableStateOf(customers.firstOrNull()) }
    var selectedDevice by remember { mutableStateOf(devices.firstOrNull { it.status == DeviceStatus.AVAILABLE }) }
    val catalogPricePaise = selectedDevice?.let { productPricesById[it.productId] }
    val priceDisplay = remember(catalogPricePaise) {
        catalogPricePaise?.let { InrFormatter.formatPaise(it) } ?: "Unavailable — refresh catalog"
    }
    var downPaymentRupees by remember { mutableStateOf("5000") }
    var annualRatePercent by remember { mutableStateOf("12") }
    var tenureMonths by remember { mutableStateOf("6") }
    var method by remember { mutableStateOf(InterestMethod.FLAT_RATE) }
    var agreementNumber by remember { mutableStateOf("SE-2027-0001") }
    var consentAccepted by remember { mutableStateOf(false) }
    var kfsAccepted by remember { mutableStateOf(false) }
    val idempotencyKey = remember { "sale_${UUID.randomUUID().toString().replace("-", "").take(16)}" }

    val preview = remember(catalogPricePaise, downPaymentRupees, annualRatePercent, tenureMonths, method) {
        val price = catalogPricePaise ?: return@remember null
        val down = (downPaymentRupees.toLongOrNull() ?: -1L) * 100L
        val rateBps = ((annualRatePercent.toDoubleOrNull() ?: -1.0) * 100.0).toInt()
        val tenure = tenureMonths.toIntOrNull() ?: 0
        if (price <= 0L || down < 0L || down >= price || rateBps < 0 || tenure !in 1..60) {
            null
        } else {
            runCatching {
                EmiCalculator.calculateSchedule(
                    EmiCalculationRequest(
                        productPricePaise = price,
                        downPaymentPaise = down,
                        annualRateBps = if (method == InterestMethod.ZERO_INTEREST) 0 else rateBps,
                        tenureMonths = tenure,
                        processingFeePaise = 0L,
                        method = method,
                        firstDueDate = LocalDate.now().plusMonths(1),
                        roundToRupee = true
                    )
                )
            }.getOrNull()
        }
    }

    val canAdvance = when (step) {
        1 -> selectedCustomer != null
        2 -> selectedDevice != null && catalogPricePaise != null && catalogPricePaise > 0L
        3 -> preview != null
        else -> selectedCustomer != null && selectedDevice != null && catalogPricePaise != null && agreementNumber.isNotBlank() && consentAccepted && kfsAccepted
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(EmiGuardSpacing.Lg)
    ) {
        Text("New EMI Sale Wizard", style = MaterialTheme.typography.headlineMedium)
        Text("Step $step of 4", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
        LinearProgressIndicator(progress = { step / 4f }, modifier = Modifier.fillMaxWidth())
        Spacer(modifier = Modifier.height(EmiGuardSpacing.Lg))

        when (step) {
            1 -> {
                Text("1. Select Customer & Consent", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
                if (customers.isEmpty()) {
                    Text(
                        "Register a customer first before starting an EMI sale.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                customers.forEach { cust ->
                    Card(
                        onClick = { selectedCustomer = cust },
                        modifier = Modifier.fillMaxWidth().padding(vertical = EmiGuardSpacing.Xs),
                        colors = CardDefaults.cardColors(
                            containerColor = if (selectedCustomer?.customerId == cust.customerId)
                                MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface
                        )
                    ) {
                        Column(modifier = Modifier.padding(EmiGuardSpacing.Md)) {
                            Text(cust.fullName, style = MaterialTheme.typography.titleMedium)
                            Text(cust.phone, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
            2 -> {
                Text("2. Select Available Inventory", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
                val available = devices.filter { it.status == DeviceStatus.AVAILABLE }
                if (available.isEmpty()) {
                    Text(
                        "No available stock items found. Add a device under Stock first.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                available.forEach { dev ->
                    Card(
                        onClick = { selectedDevice = dev },
                        modifier = Modifier.fillMaxWidth().padding(vertical = EmiGuardSpacing.Xs),
                        colors = CardDefaults.cardColors(
                            containerColor = if (selectedDevice?.deviceId == dev.deviceId)
                                MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface
                        )
                    ) {
                        Column(modifier = Modifier.padding(EmiGuardSpacing.Md)) {
                            Text(dev.productId, style = MaterialTheme.typography.titleMedium)
                            val devPrice = productPricesById[dev.productId]
                            Text(
                                "IMEI: ${dev.imei1 ?: dev.serialNumber ?: "—"} • ${devPrice?.let { InrFormatter.formatPaise(it) } ?: "Catalog price missing"}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (devPrice != null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
                if (selectedDevice != null && catalogPricePaise == null) {
                    Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
                    Text(
                        "Cannot proceed: authoritative catalog selling price is missing for ${selectedDevice?.productId}. Refresh stock & catalog first.",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
            3 -> {
                Text("3. Financing Terms & Estimate Preview", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = method == InterestMethod.FLAT_RATE, onClick = { method = InterestMethod.FLAT_RATE }, label = { Text("Flat") })
                    FilterChip(selected = method == InterestMethod.REDUCING_BALANCE, onClick = { method = InterestMethod.REDUCING_BALANCE }, label = { Text("Reducing") })
                    FilterChip(selected = method == InterestMethod.ZERO_INTEREST, onClick = { method = InterestMethod.ZERO_INTEREST }, label = { Text("0% Promo") })
                }
                Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
                OutlinedTextField(
                    value = priceDisplay,
                    onValueChange = {},
                    readOnly = true,
                    enabled = false,
                    label = { Text("Authoritative Product Price (Locked to Catalog)") },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
                OutlinedTextField(
                    value = downPaymentRupees,
                    onValueChange = { downPaymentRupees = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Down Payment (₹)") },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
                OutlinedTextField(
                    value = if (method == InterestMethod.ZERO_INTEREST) "0" else annualRatePercent,
                    onValueChange = { if (method != InterestMethod.ZERO_INTEREST) annualRatePercent = it },
                    enabled = method != InterestMethod.ZERO_INTEREST,
                    label = { Text("Annual Interest Rate (%)") },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
                OutlinedTextField(
                    value = tenureMonths,
                    onValueChange = { tenureMonths = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Tenure (1–60 Months)") },
                    modifier = Modifier.fillMaxWidth()
                )

                if (preview == null) {
                    Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
                    Text(
                        "Enter a valid price, down payment less than price, non-negative rate, and tenure between 1 and 60 months.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                } else {
                    Spacer(modifier = Modifier.height(EmiGuardSpacing.Md))
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Column(modifier = Modifier.padding(EmiGuardSpacing.Md)) {
                            Text("Principal: ${InrFormatter.formatPaise(preview.principalPaise)}")
                            Text("Total Interest: ${InrFormatter.formatPaise(preview.totalInterestPaise)}")
                            Text("Total Repayment: ${InrFormatter.formatPaise(preview.totalRepaymentPaise)}", style = MaterialTheme.typography.titleMedium)
                            Text("Monthly EMI: ${InrFormatter.formatPaise(preview.regularInstallmentPaise)}")
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                "Final payable amounts are calculated authoritatively on the server from the catalog product price.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
            4 -> {
                Text("4. Key Facts Statement & Acceptance", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
                OutlinedTextField(
                    value = agreementNumber,
                    onValueChange = { agreementNumber = it },
                    label = { Text("Agreement Reference Number") },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = kfsAccepted, onCheckedChange = { kfsAccepted = it })
                    Text("Customer reviewed Key Facts Statement (KFS)", style = MaterialTheme.typography.labelLarge)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = consentAccepted, onCheckedChange = { consentAccepted = it })
                    Text("Explicit customer financing & privacy consent captured", style = MaterialTheme.typography.labelLarge)
                }
                Text(
                    "Authoritative schedule totals and IMEI reservation locks will be computed atomically on Firebase Cloud Functions.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Spacer(modifier = Modifier.height(EmiGuardSpacing.Lg))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Sm)) {
            if (step > 1) {
                OutlinedButton(onClick = { step -= 1 }, modifier = Modifier.weight(1f)) { Text("Back") }
            }
            Button(
                onClick = {
                    if (step < 4) {
                        step += 1
                    } else if (selectedCustomer != null && selectedDevice != null && consentAccepted && kfsAccepted) {
                        onSubmitSale(
                            NewSaleSubmission(
                                customerId = selectedCustomer!!.customerId,
                                deviceId = selectedDevice!!.deviceId,
                                agreementNumber = agreementNumber.trim(),
                                downPaymentPaise = (downPaymentRupees.toLongOrNull() ?: 0L) * 100L,
                                annualRateBps = if (method == InterestMethod.ZERO_INTEREST) 0 else ((annualRatePercent.toDoubleOrNull() ?: 0.0) * 100.0).toInt(),
                                tenureMonths = (tenureMonths.toIntOrNull() ?: 6).coerceIn(1, 60),
                                processingFeePaise = 0L,
                                method = method,
                                firstDueDate = LocalDate.now().plusMonths(1).toString(),
                                idempotencyKey = idempotencyKey,
                                consentAccepted = consentAccepted,
                                kfsAccepted = kfsAccepted
                            )
                        )
                    }
                },
                enabled = canAdvance,
                modifier = Modifier.weight(1f)
            ) {
                Text(if (step < 4) "Next" else "Create Atomic Sale")
            }
        }
    }
}

