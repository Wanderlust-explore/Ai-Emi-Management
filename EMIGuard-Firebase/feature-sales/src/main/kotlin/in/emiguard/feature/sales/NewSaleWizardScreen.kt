package `in`.emiguard.feature.sales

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import `in`.emiguard.core.designsystem.components.BannerTone
import `in`.emiguard.core.designsystem.components.InlineBanner
import `in`.emiguard.core.designsystem.components.SearchBarField
import `in`.emiguard.core.designsystem.components.SectionHeader
import `in`.emiguard.core.designsystem.theme.EmiGuardSpacing
import `in`.emiguard.core.model.Customer
import `in`.emiguard.core.model.DeviceItem
import `in`.emiguard.core.model.DeviceStatus
import `in`.emiguard.core.model.EmiCalculationRequest
import `in`.emiguard.core.model.EmiCalculator
import `in`.emiguard.core.model.InterestMethod
import `in`.emiguard.core.model.Product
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
    productPricesById: Map<String, Long> = emptyMap(),
    products: List<Product> = emptyList()
) {
    val productsById = remember(products) { products.associateBy { it.productId } }
    var step by remember { mutableIntStateOf(1) }
    var customerSearch by remember { mutableStateOf("") }
    var selectedCustomer by remember { mutableStateOf(customers.firstOrNull()) }
    var selectedDevice by remember { mutableStateOf(devices.firstOrNull { it.status == DeviceStatus.AVAILABLE }) }
    val selectedProduct = selectedDevice?.let { productsById[it.productId] }
    val catalogPricePaise = selectedDevice?.let {
        productPricesById[it.productId] ?: productsById[it.productId]?.sellingPricePaise
    }
    val priceDisplay = remember(catalogPricePaise) {
        catalogPricePaise?.let { InrFormatter.formatPaise(it) } ?: "Unavailable — refresh catalog"
    }
    var downPaymentRupees by remember { mutableStateOf("5000") }
    var annualRatePercent by remember { mutableStateOf("12") }
    var tenureMonths by remember { mutableStateOf("6") }
    var processingFeeRupees by remember { mutableStateOf("0") }
    var firstDueDateText by remember { mutableStateOf(LocalDate.now().plusMonths(1).toString()) }
    var method by remember { mutableStateOf(InterestMethod.FLAT_RATE) }
    var agreementNumber by remember {
        mutableStateOf("SE-${LocalDate.now().year}-${UUID.randomUUID().toString().replace("-", "").take(6).uppercase()}")
    }
    var showSchedulePreview by remember { mutableStateOf(false) }
    var consentAccepted by remember { mutableStateOf(false) }
    var kfsAccepted by remember { mutableStateOf(false) }
    val idempotencyKey = remember { "sale_${UUID.randomUUID().toString().replace("-", "").take(16)}" }

    val parsedFirstDueDate = remember(firstDueDateText) {
        runCatching { LocalDate.parse(firstDueDateText.trim()) }.getOrNull()
    }
    val feePaise = (processingFeeRupees.toLongOrNull() ?: -1L) * 100L

    val preview = remember(
        catalogPricePaise,
        downPaymentRupees,
        annualRatePercent,
        tenureMonths,
        processingFeeRupees,
        firstDueDateText,
        method
    ) {
        val price = catalogPricePaise ?: return@remember null
        val down = (downPaymentRupees.toLongOrNull() ?: -1L) * 100L
        val rateBps = ((annualRatePercent.toDoubleOrNull() ?: -1.0) * 100.0).toInt()
        val tenure = tenureMonths.toIntOrNull() ?: 0
        val due = parsedFirstDueDate ?: return@remember null
        if (price <= 0L || down < 0L || down >= price || rateBps < 0 || rateBps > 6000 || tenure !in 1..60 || feePaise < 0L) {
            null
        } else {
            runCatching {
                EmiCalculator.calculateSchedule(
                    EmiCalculationRequest(
                        productPricePaise = price,
                        downPaymentPaise = down,
                        annualRateBps = if (method == InterestMethod.ZERO_INTEREST) 0 else rateBps,
                        tenureMonths = tenure,
                        processingFeePaise = feePaise,
                        method = method,
                        firstDueDate = due,
                        roundToRupee = true
                    )
                )
            }.getOrNull()
        }
    }

    val filteredCustomers = remember(customers, customerSearch) {
        val q = customerSearch.trim().lowercase()
        if (q.isEmpty()) customers
        else customers.filter {
            it.fullName.lowercase().contains(q) ||
                it.phone.lowercase().contains(q) ||
                it.email.lowercase().contains(q)
        }
    }

    val canAdvance = when (step) {
        1 -> selectedCustomer != null
        2 -> selectedDevice != null && catalogPricePaise != null && catalogPricePaise > 0L
        3 -> preview != null
        else -> selectedCustomer != null &&
            selectedDevice != null &&
            catalogPricePaise != null &&
            preview != null &&
            agreementNumber.trim().length >= 4 &&
            consentAccepted &&
            kfsAccepted
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(EmiGuardSpacing.Lg),
        verticalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Sm)
    ) {
        Text("New EMI Sale Wizard", style = MaterialTheme.typography.headlineMedium)
        Text(
            "Step $step of 4 — " + when (step) {
                1 -> "Customer Details"
                2 -> "Smartphone & IMEI"
                3 -> "EMI Configuration"
                else -> "Review & Atomic Save"
            },
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        LinearProgressIndicator(progress = { step / 4f }, modifier = Modifier.fillMaxWidth())
        Spacer(modifier = Modifier.height(EmiGuardSpacing.Xs))

        when (step) {
            1 -> {
                SectionHeader(title = "1. Select Registered Customer", countLabel = customers.size.toString())
                InlineBanner(
                    message = "Upload customer photo, KYC ID, signature, and guarantor details in Customer Details after creating the customer record.",
                    tone = BannerTone.INFO
                )
                if (customers.size > 3) {
                    SearchBarField(
                        value = customerSearch,
                        onValueChange = { customerSearch = it },
                        placeholder = "Search customer by name, phone, or email"
                    )
                }
                if (customers.isEmpty()) {
                    InlineBanner(
                        message = "Register a customer first before starting an EMI sale.",
                        tone = BannerTone.DANGER
                    )
                }
                filteredCustomers.forEach { cust ->
                    val isSelected = selectedCustomer?.customerId == cust.customerId
                    Card(
                        onClick = { selectedCustomer = cust },
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.large,
                        border = BorderStroke(
                            if (isSelected) 2.dp else 1.dp,
                            if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                        ),
                        colors = CardDefaults.cardColors(
                            containerColor = if (isSelected) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                            } else {
                                MaterialTheme.colorScheme.surface
                            }
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(EmiGuardSpacing.Md),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(cust.fullName, style = MaterialTheme.typography.titleMedium)
                            Text(cust.phone, style = MaterialTheme.typography.bodyMedium)
                            if (cust.email.isNotBlank()) {
                                Text(cust.email, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (cust.address.isNotBlank()) {
                                Text(cust.address, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }

            2 -> {
                val available = devices.filter { it.status == DeviceStatus.AVAILABLE }
                SectionHeader(title = "2. Select Available Smartphone", countLabel = available.size.toString())
                InlineBanner(
                    message = "Device-financing OS controls stay hard-disabled pending official provider authorization. Account linking & financing enrollment remain separate states.",
                    tone = BannerTone.WARNING
                )
                if (available.isEmpty()) {
                    InlineBanner(
                        message = "No available stock items found. Add a serialized device under Stock first.",
                        tone = BannerTone.DANGER
                    )
                }
                available.forEach { dev ->
                    val prod = productsById[dev.productId]
                    val devLabel = if (prod != null) "${prod.brand} ${prod.modelName}" else dev.productId
                    val devPrice = productPricesById[dev.productId] ?: prod?.sellingPricePaise
                    val isSelected = selectedDevice?.deviceId == dev.deviceId
                    Card(
                        onClick = { selectedDevice = dev },
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.large,
                        border = BorderStroke(
                            if (isSelected) 2.dp else 1.dp,
                            if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                        ),
                        colors = CardDefaults.cardColors(
                            containerColor = if (isSelected) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                            } else {
                                MaterialTheme.colorScheme.surface
                            }
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(EmiGuardSpacing.Md),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(devLabel, style = MaterialTheme.typography.titleMedium)
                            Text(
                                "IMEI 1: ${dev.imei1 ?: "—"}" + (dev.imei2?.let { " • IMEI 2: $it" } ?: ""),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                "Serial: ${dev.serialNumber ?: "—"} • Branch: ${dev.branchId}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                devPrice?.let { "Catalog price: ${InrFormatter.formatPaise(it)}" }
                                    ?: "Catalog price missing — refresh catalog",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (devPrice != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }

            3 -> {
                SectionHeader(title = "3. Financing Terms & Schedule Preview")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = method == InterestMethod.FLAT_RATE, onClick = { method = InterestMethod.FLAT_RATE }, label = { Text("Flat") })
                    FilterChip(selected = method == InterestMethod.REDUCING_BALANCE, onClick = { method = InterestMethod.REDUCING_BALANCE }, label = { Text("Reducing") })
                    FilterChip(selected = method == InterestMethod.ZERO_INTEREST, onClick = { method = InterestMethod.ZERO_INTEREST }, label = { Text("0% Promo") })
                }
                OutlinedTextField(
                    value = priceDisplay,
                    onValueChange = {},
                    readOnly = true,
                    enabled = false,
                    label = { Text("Authoritative Product Price (Locked to Catalog)") },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Sm)) {
                    OutlinedTextField(
                        value = downPaymentRupees,
                        onValueChange = { downPaymentRupees = it.filter { ch -> ch.isDigit() } },
                        label = { Text("Down Payment (₹)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = processingFeeRupees,
                        onValueChange = { processingFeeRupees = it.filter { ch -> ch.isDigit() } },
                        label = { Text("Processing Fee (₹)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Sm)) {
                    OutlinedTextField(
                        value = if (method == InterestMethod.ZERO_INTEREST) "0" else annualRatePercent,
                        onValueChange = { if (method != InterestMethod.ZERO_INTEREST) annualRatePercent = it },
                        enabled = method != InterestMethod.ZERO_INTEREST,
                        label = { Text("Annual Rate (%)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = tenureMonths,
                        onValueChange = { tenureMonths = it.filter { ch -> ch.isDigit() } },
                        label = { Text("Tenure (1–60 mo)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedTextField(
                    value = firstDueDateText,
                    onValueChange = { firstDueDateText = it },
                    label = { Text("First Due Date (YYYY-MM-DD)") },
                    isError = parsedFirstDueDate == null,
                    supportingText = {
                        if (parsedFirstDueDate == null) Text("Enter a valid ISO date, e.g. ${LocalDate.now().plusMonths(1)}")
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (preview == null) {
                    InlineBanner(
                        message = "Enter a valid down payment less than catalog price, rate between 0% and 60%, tenure 1–60 months, non-negative fee, and valid first due date.",
                        tone = BannerTone.DANGER
                    )
                } else {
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
                            SummaryLine("Principal Financed", InrFormatter.formatPaise(preview.principalPaise))
                            SummaryLine("Total Interest", InrFormatter.formatPaise(preview.totalInterestPaise))
                            SummaryLine("Processing Fee", InrFormatter.formatPaise(preview.processingFeePaise))
                            SummaryLine("Total Financed Repayment", InrFormatter.formatPaise(preview.totalRepaymentPaise), emphasize = true)
                            SummaryLine("Monthly EMI", InrFormatter.formatPaise(preview.regularInstallmentPaise), emphasize = true)
                            if (preview.finalInstallmentPaise != preview.regularInstallmentPaise) {
                                SummaryLine("Final Installment", InrFormatter.formatPaise(preview.finalInstallmentPaise))
                            }
                            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp), color = MaterialTheme.colorScheme.outlineVariant)
                            SummaryLine("Total Cost (Incl. Down + Fee)", InrFormatter.formatPaise(preview.totalCostOfPurchasePaise), emphasize = true)
                            Text(
                                "Final payable amounts are calculated authoritatively on Firebase Cloud Functions.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { showSchedulePreview = !showSchedulePreview }
                                    .padding(EmiGuardSpacing.Md),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Preview Repayment Schedule (${preview.installments.size})", style = MaterialTheme.typography.titleMedium)
                                Icon(
                                    imageVector = if (showSchedulePreview) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                    contentDescription = if (showSchedulePreview) "Collapse" else "Expand"
                                )
                            }
                            AnimatedVisibility(visible = showSchedulePreview) {
                                Column(
                                    modifier = Modifier.padding(horizontal = EmiGuardSpacing.Md, vertical = EmiGuardSpacing.Xs),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    preview.installments.forEach { inst ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text("#${inst.installmentNumber} • ${inst.dueDate}", style = MaterialTheme.typography.bodySmall)
                                            Text(InrFormatter.formatPaise(inst.amountDuePaise), style = MaterialTheme.typography.labelLarge)
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
                                }
                            }
                        }
                    }
                }
            }

            4 -> {
                SectionHeader(title = "4. Agreement Review & Consent")
                OutlinedTextField(
                    value = agreementNumber,
                    onValueChange = { agreementNumber = it },
                    label = { Text("Agreement Reference Number (min 4 chars)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                preview?.let { p ->
                    val cust = selectedCustomer
                    val dev = selectedDevice
                    val prodLabel = if (selectedProduct != null) {
                        "${selectedProduct.brand} ${selectedProduct.modelName}"
                    } else dev?.productId ?: "—"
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
                            Text("Agreement Summary", style = MaterialTheme.typography.titleMedium)
                            SummaryLine("Customer", "${cust?.fullName ?: "—"} (${cust?.phone ?: "—"})")
                            SummaryLine("Smartphone", prodLabel)
                            SummaryLine("IMEI 1", dev?.imei1 ?: dev?.serialNumber ?: "—")
                            SummaryLine("Method / Tenure", "${method.name.replace('_', ' ')} • ${p.tenureMonths} mo")
                            SummaryLine("First Due Date", firstDueDateText.trim())
                            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp), color = MaterialTheme.colorScheme.outlineVariant)
                            SummaryLine("Selling Price", priceDisplay)
                            SummaryLine("Down Payment", InrFormatter.formatPaise(p.downPaymentPaise))
                            SummaryLine("Financed Principal", InrFormatter.formatPaise(p.principalPaise))
                            SummaryLine("Total Interest", InrFormatter.formatPaise(p.totalInterestPaise))
                            SummaryLine("Processing Fee", InrFormatter.formatPaise(p.processingFeePaise))
                            SummaryLine("Monthly EMI", InrFormatter.formatPaise(p.regularInstallmentPaise), emphasize = true)
                            SummaryLine("Total Financed Repayment", InrFormatter.formatPaise(p.totalRepaymentPaise), emphasize = true)
                            SummaryLine("Total Customer Cost", InrFormatter.formatPaise(p.totalCostOfPurchasePaise), emphasize = true)
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = kfsAccepted, onCheckedChange = { kfsAccepted = it })
                    Text("Customer reviewed Key Facts Statement (KFS)", style = MaterialTheme.typography.labelLarge)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = consentAccepted, onCheckedChange = { consentAccepted = it })
                    Text("Explicit customer financing & privacy consent captured", style = MaterialTheme.typography.labelLarge)
                }
                InlineBanner(
                    message = "Customer invitation QR codes are generated only after the backend atomically saves the agreement and reserves the IMEI.",
                    tone = BannerTone.INFO
                )
            }
        }

        Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Sm)) {
            if (step > 1) {
                OutlinedButton(onClick = { step -= 1 }, modifier = Modifier.weight(1f)) { Text("Back") }
            }
            Button(
                onClick = {
                    if (step < 4) {
                        step += 1
                    } else if (selectedCustomer != null && selectedDevice != null && parsedFirstDueDate != null && consentAccepted && kfsAccepted) {
                        onSubmitSale(
                            NewSaleSubmission(
                                customerId = selectedCustomer!!.customerId,
                                deviceId = selectedDevice!!.deviceId,
                                agreementNumber = agreementNumber.trim(),
                                downPaymentPaise = (downPaymentRupees.toLongOrNull() ?: 0L) * 100L,
                                annualRateBps = if (method == InterestMethod.ZERO_INTEREST) 0 else ((annualRatePercent.toDoubleOrNull() ?: 0.0) * 100.0).toInt(),
                                tenureMonths = (tenureMonths.toIntOrNull() ?: 6).coerceIn(1, 60),
                                processingFeePaise = feePaise.coerceAtLeast(0L),
                                method = method,
                                firstDueDate = parsedFirstDueDate.toString(),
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

@Composable
private fun SummaryLine(label: String, value: String, emphasize: Boolean = false) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = if (emphasize) MaterialTheme.typography.labelLarge else MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            value,
            style = if (emphasize) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodySmall,
            color = if (emphasize) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
