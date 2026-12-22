package `in`.emiguard.admin

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Assessment
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import `in`.emiguard.core.common.InrFormatter
import `in`.emiguard.core.designsystem.components.AgreementStatusChip
import `in`.emiguard.core.designsystem.components.CollectionTrendChart
import `in`.emiguard.core.designsystem.components.MetricCard
import `in`.emiguard.core.designsystem.components.QrCodeBitmapView
import `in`.emiguard.core.designsystem.components.RepaymentProgressBar
import `in`.emiguard.core.designsystem.components.StatusChip
import `in`.emiguard.core.designsystem.theme.EmiGuardColors
import `in`.emiguard.core.designsystem.theme.EmiGuardSpacing
import `in`.emiguard.core.designsystem.theme.EmiGuardTheme
import `in`.emiguard.core.model.Agreement
import `in`.emiguard.core.model.AgreementStatus
import `in`.emiguard.core.model.Branch
import `in`.emiguard.core.model.Customer
import `in`.emiguard.core.model.DeviceItem
import `in`.emiguard.core.model.DeviceStatus
import `in`.emiguard.core.model.EmiCalculationRequest
import `in`.emiguard.core.model.EmiCalculator
import `in`.emiguard.core.model.Installment
import `in`.emiguard.core.model.InstallmentStatus
import `in`.emiguard.core.model.InterestMethod
import `in`.emiguard.core.model.PaymentMethod
import `in`.emiguard.core.model.PaymentRecord
import `in`.emiguard.core.model.PaymentStatus
import `in`.emiguard.core.model.Product
import `in`.emiguard.core.model.StaffMembership
import `in`.emiguard.core.model.StaffRole
import `in`.emiguard.core.model.ThemeMode
import `in`.emiguard.core.security.DeviceRestrictionPolicy
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

private const val DEMO_ORG_ID = "shivam-electronics-demo"
private const val DEMO_SHOP_NAME = "Shivam Electronics — Test Environment"
private const val DEMO_INVITE_CODE = "EG-DEMO2027ABCD"
private const val DEMO_QR_PAYLOAD = "emiguard://invite?org=$DEMO_ORG_ID&code=$DEMO_INVITE_CODE"

private enum class DemoSimulatedStatus(val label: String) {
    ACTIVE("Account active"),
    PAYMENT_DUE("Payment due"),
    PAYMENT_OVERDUE("Payment overdue"),
    DISPUTE_PENDING("Dispute pending"),
    PAYMENT_VERIFIED("Payment verified"),
    ACCOUNT_RESTORED("Account restored"),
    AGREEMENT_COMPLETED("Agreement completed")
}

private data class AdminDemoState(
    val shopName: String = DEMO_SHOP_NAME,
    val branches: List<Branch>,
    val staff: List<StaffMembership>,
    val customers: List<Customer>,
    val products: List<Product>,
    val devices: List<DeviceItem>,
    val agreements: List<Agreement>,
    val installmentsByAgreement: Map<String, List<Installment>>,
    val payments: List<PaymentRecord>,
    val kycNotesByCustomer: Map<String, String>,
    val simulatedStatus: DemoSimulatedStatus = DemoSimulatedStatus.ACTIVE,
    val inviteQrCode: String = DEMO_INVITE_CODE,
    val inviteQrPayload: String = DEMO_QR_PAYLOAD
)

private fun buildInitialAdminDemoState(): AdminDemoState {
    val firstDue = LocalDate.now().plusMonths(1)
    val calc = EmiCalculator.calculateSchedule(
        EmiCalculationRequest(
            productPricePaise = 2_000_000L, // ₹20,000
            downPaymentPaise = 500_000L,    // ₹5,000
            annualRateBps = 1200,           // 12% flat p.a.
            tenureMonths = 6,               // 6 months -> ₹2,650/mo, ₹15,900 total
            processingFeePaise = 0L,
            method = InterestMethod.FLAT_RATE,
            firstDueDate = firstDue,
            roundToRupee = true
        )
    )
    val branch = Branch(
        branchId = "demo-main",
        organizationId = DEMO_ORG_ID,
        name = "Main Showroom (Demo)",
        code = "DEMO-01",
        address = "MG Road, Surat, Gujarat"
    )
    val staffList = listOf(
        StaffMembership("demo-owner", DEMO_ORG_ID, StaffRole.OWNER, listOf("demo-main"), "ACTIVE", "Shivam Owner (Demo)"),
        StaffMembership("demo-sales", DEMO_ORG_ID, StaffRole.SALES_EXECUTIVE, listOf("demo-main"), "ACTIVE", "Priya Sales (Demo)")
    )
    val customer = Customer(
        customerId = "cust-rahul-demo",
        organizationId = DEMO_ORG_ID,
        branchId = "demo-main",
        fullName = "Rahul Demo",
        phone = "+91 98765 00001",
        email = "rahul.demo@example.invalid",
        address = "Varachha Road, Surat",
        linkedUserId = null,
        totalOutstandingPaise = calc.totalRepaymentPaise,
        activeAgreementCount = 1
    )
    val product = Product(
        productId = "prod-samsung-demo",
        organizationId = DEMO_ORG_ID,
        category = "SMARTPHONE",
        brand = "Samsung",
        modelName = "Samsung Demo Smartphone",
        purchasePricePaise = 1_750_000L,
        sellingPricePaise = 2_000_000L
    )
    val device = DeviceItem(
        deviceId = "dev-samsung-demo-1",
        organizationId = DEMO_ORG_ID,
        branchId = "demo-main",
        productId = product.productId,
        imei1 = "356789012345678",
        status = DeviceStatus.SOLD
    )
    val spareDevice = DeviceItem(
        deviceId = "dev-samsung-demo-2",
        organizationId = DEMO_ORG_ID,
        branchId = "demo-main",
        productId = product.productId,
        imei1 = "356789012345679",
        status = DeviceStatus.AVAILABLE
    )
    val agreement = Agreement(
        agreementId = "agr-demo-0001",
        agreementNumber = "SE-DEMO-0001",
        organizationId = DEMO_ORG_ID,
        branchId = "demo-main",
        customerId = customer.customerId,
        customerName = customer.fullName,
        productId = product.productId,
        productLabel = product.modelName,
        deviceId = device.deviceId,
        imei1 = device.imei1,
        status = AgreementStatus.ACTIVE,
        method = InterestMethod.FLAT_RATE,
        annualRateBps = 1200,
        tenureMonths = 6,
        productPricePaise = 2_000_000L,
        downPaymentPaise = 500_000L,
        principalPaise = calc.principalPaise,
        interestPaise = calc.totalInterestPaise,
        processingFeePaise = 0L,
        totalRepaymentPaise = calc.totalRepaymentPaise,
        totalPaidPaise = 0L,
        outstandingPaise = calc.totalRepaymentPaise,
        regularInstallmentPaise = calc.regularInstallmentPaise,
        finalInstallmentPaise = calc.finalInstallmentPaise,
        nextDueDate = calc.installments.first().dueDate.toString(),
        nextInstallmentPaise = calc.installments.first().amountDuePaise
    )
    val installments = calc.installments.map { item ->
        Installment(
            installmentId = "inst-demo-${item.installmentNumber}",
            organizationId = DEMO_ORG_ID,
            agreementId = agreement.agreementId,
            installmentNumber = item.installmentNumber,
            dueDate = item.dueDate.toString(),
            amountDuePaise = item.amountDuePaise,
            principalComponentPaise = item.principalComponentPaise,
            interestComponentPaise = item.interestComponentPaise,
            amountPaidPaise = 0L,
            status = InstallmentStatus.PENDING
        )
    }
    return AdminDemoState(
        branches = listOf(branch),
        staff = staffList,
        customers = listOf(customer),
        products = listOf(product),
        devices = listOf(device, spareDevice),
        agreements = listOf(agreement),
        installmentsByAgreement = mapOf(agreement.agreementId to installments),
        payments = emptyList(),
        kycNotesByCustomer = mapOf(customer.customerId to "Demo KYC verified (fictional ID)")
    )
}

private enum class AdminDemoTab(val label: String) {
    DASHBOARD("Home"),
    CUSTOMERS("Customers"),
    AGREEMENTS("Agreements"),
    PAYMENTS("Payments"),
    MORE("More")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminDemoEntry() {
    var themeMode by remember { mutableStateOf(ThemeMode.SYSTEM) }
    var state by remember { mutableStateOf(buildInitialAdminDemoState()) }
    var activeTab by remember { mutableStateOf(AdminDemoTab.DASHBOARD) }
    var showQrDialog by remember { mutableStateOf(false) }
    var showNewSaleDialog by remember { mutableStateOf(false) }
    var showCollectDialog by remember { mutableStateOf(false) }
    var showAddCustomerDialog by remember { mutableStateOf(false) }
    var showAddDeviceDialog by remember { mutableStateOf(false) }
    var showAddBranchDialog by remember { mutableStateOf(false) }
    var showAddStaffDialog by remember { mutableStateOf(false) }
    var reverseTarget by remember { mutableStateOf<PaymentRecord?>(null) }
    var moreSection by remember { mutableStateOf("STOCK") } // STOCK | REPORTS | SETTINGS
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    fun notify(msg: String) {
        scope.launch { snackbarHostState.showSnackbar(msg) }
    }

    fun applyPayment(agreementId: String, amountPaise: Long, method: PaymentMethod, ref: String) {
        val agr = state.agreements.firstOrNull { it.agreementId == agreementId } ?: return
        val safeAmount = amountPaise.coerceAtMost(agr.outstandingPaise)
        if (safeAmount <= 0L) {
            notify("Agreement is already fully paid.")
            return
        }
        val currentInsts = state.installmentsByAgreement[agreementId].orEmpty()
        var remaining = safeAmount
        val updatedInsts = currentInsts.map { inst ->
            if (remaining <= 0L || inst.status == InstallmentStatus.PAID) {
                inst
            } else {
                val owed = (inst.amountDuePaise - inst.amountPaidPaise).coerceAtLeast(0L)
                val alloc = remaining.coerceAtMost(owed)
                remaining -= alloc
                val newPaid = inst.amountPaidPaise + alloc
                val newStatus = if (newPaid >= inst.amountDuePaise) InstallmentStatus.PAID else InstallmentStatus.PARTIAL
                inst.copy(amountPaidPaise = newPaid, status = newStatus)
            }
        }
        val newTotalPaid = agr.totalPaidPaise + safeAmount
        val newOutstanding = (agr.totalRepaymentPaise - newTotalPaid).coerceAtLeast(0L)
        val completed = newOutstanding == 0L
        val nextUnpaid = updatedInsts.firstOrNull { it.status != InstallmentStatus.PAID }
        val updatedAgr = agr.copy(
            totalPaidPaise = newTotalPaid,
            outstandingPaise = newOutstanding,
            status = if (completed) AgreementStatus.COMPLETED else AgreementStatus.ACTIVE,
            nextDueDate = nextUnpaid?.dueDate,
            nextInstallmentPaise = nextUnpaid?.let { it.amountDuePaise - it.amountPaidPaise } ?: 0L
        )
        val pay = PaymentRecord(
            paymentId = "pay-demo-${UUID.randomUUID().toString().take(8)}",
            organizationId = DEMO_ORG_ID,
            agreementId = agreementId,
            customerId = agr.customerId,
            amountPaise = safeAmount,
            method = method,
            referenceNumber = ref.ifBlank { "DEMO-${state.payments.size + 1}" },
            status = PaymentStatus.VERIFIED,
            recordedAt = Instant.now().toString()
        )
        val updatedCustomers = state.customers.map { c ->
            if (c.customerId == agr.customerId) {
                c.copy(
                    totalOutstandingPaise = (c.totalOutstandingPaise - safeAmount).coerceAtLeast(0L),
                    activeAgreementCount = if (completed) (c.activeAgreementCount - 1).coerceAtLeast(0) else c.activeAgreementCount
                )
            } else c
        }
        state = state.copy(
            agreements = state.agreements.map { if (it.agreementId == agreementId) updatedAgr else it },
            installmentsByAgreement = state.installmentsByAgreement + (agreementId to updatedInsts),
            payments = listOf(pay) + state.payments,
            customers = updatedCustomers,
            simulatedStatus = if (completed) DemoSimulatedStatus.AGREEMENT_COMPLETED else DemoSimulatedStatus.PAYMENT_VERIFIED
        )
        notify(
            if (completed) "Payment posted — Agreement ${agr.agreementNumber} COMPLETED!"
            else "Demo payment ${InrFormatter.formatPaise(safeAmount)} recorded."
        )
    }

    fun reversePayment(payment: PaymentRecord, reason: String) {
        if (payment.status != PaymentStatus.VERIFIED) return
        val agr = state.agreements.firstOrNull { it.agreementId == payment.agreementId } ?: return
        val currentInsts = state.installmentsByAgreement[agr.agreementId].orEmpty()
        var toReverse = payment.amountPaise
        val reversedInsts = currentInsts.reversed().map { inst ->
            if (toReverse <= 0L || inst.amountPaidPaise <= 0L) inst
            else {
                val deduct = toReverse.coerceAtMost(inst.amountPaidPaise)
                toReverse -= deduct
                val newPaid = inst.amountPaidPaise - deduct
                val newStatus = when {
                    newPaid == 0L -> InstallmentStatus.PENDING
                    newPaid >= inst.amountDuePaise -> InstallmentStatus.PAID
                    else -> InstallmentStatus.PARTIAL
                }
                inst.copy(amountPaidPaise = newPaid, status = newStatus)
            }
        }.reversed()
        val newTotalPaid = (agr.totalPaidPaise - payment.amountPaise).coerceAtLeast(0L)
        val newOutstanding = agr.totalRepaymentPaise - newTotalPaid
        val wasCompleted = agr.status == AgreementStatus.COMPLETED
        val nextUnpaid = reversedInsts.firstOrNull { it.status != InstallmentStatus.PAID }
        val updatedAgr = agr.copy(
            totalPaidPaise = newTotalPaid,
            outstandingPaise = newOutstanding,
            status = AgreementStatus.ACTIVE,
            nextDueDate = nextUnpaid?.dueDate,
            nextInstallmentPaise = nextUnpaid?.let { it.amountDuePaise - it.amountPaidPaise } ?: 0L
        )
        val revId = "rev-demo-${UUID.randomUUID().toString().take(6)}"
        val updatedCustomers = state.customers.map { c ->
            if (c.customerId == agr.customerId) {
                c.copy(
                    totalOutstandingPaise = c.totalOutstandingPaise + payment.amountPaise,
                    activeAgreementCount = if (wasCompleted) c.activeAgreementCount + 1 else c.activeAgreementCount
                )
            } else c
        }
        state = state.copy(
            agreements = state.agreements.map { if (it.agreementId == agr.agreementId) updatedAgr else it },
            installmentsByAgreement = state.installmentsByAgreement + (agr.agreementId to reversedInsts),
            payments = state.payments.map {
                if (it.paymentId == payment.paymentId) it.copy(status = PaymentStatus.REVERSED, reversalId = revId, referenceNumber = "${it.referenceNumber} [REV: $reason]")
                else it
            },
            customers = updatedCustomers,
            simulatedStatus = DemoSimulatedStatus.PAYMENT_DUE
        )
        notify("Demo payment reversed; original row preserved in audit ledger.")
    }

    EmiGuardTheme(themeMode = themeMode) {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                Column {
                    Surface(color = Color(0xFFFFF3CD), modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "DEMO MODE • NO FIREBASE • FICTIONAL DATA ONLY",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = Color(0xFF664D03)
                            )
                            TextButton(onClick = {
                                state = buildInitialAdminDemoState()
                                activeTab = AdminDemoTab.DASHBOARD
                                notify("Demo reset to Shivam Electronics / Rahul Demo scenario.")
                            }) {
                                Icon(Icons.Outlined.Refresh, contentDescription = "Reset Demo", tint = Color(0xFF664D03))
                                Spacer(modifier = Modifier.padding(2.dp))
                                Text("Reset", color = Color(0xFF664D03), style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            },
            bottomBar = {
                NavigationBar {
                    listOf(
                        AdminDemoTab.DASHBOARD to Icons.Outlined.Dashboard,
                        AdminDemoTab.CUSTOMERS to Icons.Outlined.People,
                        AdminDemoTab.AGREEMENTS to Icons.Outlined.Description,
                        AdminDemoTab.PAYMENTS to Icons.Outlined.Payments,
                        AdminDemoTab.MORE to Icons.Outlined.MoreHoriz
                    ).forEach { (tab, icon) ->
                        NavigationBarItem(
                            selected = activeTab == tab,
                            onClick = { activeTab = tab },
                            icon = { Icon(icon, contentDescription = tab.label) },
                            label = { Text(tab.label, maxLines = 1) }
                        )
                    }
                }
            }
        ) { padding ->
            Box(modifier = Modifier.fillMaxSize().padding(padding)) {
                when (activeTab) {
                    AdminDemoTab.DASHBOARD -> {
                        val totalFinanced = state.agreements.sumOf { it.totalRepaymentPaise }
                        val totalOutstanding = state.agreements.sumOf { it.outstandingPaise }
                        val totalCollected = state.payments.filter { it.status == PaymentStatus.VERIFIED }.sumOf { it.amountPaise }
                        val activeCount = state.agreements.count { it.status == AgreementStatus.ACTIVE }
                        val completedCount = state.agreements.count { it.status == AgreementStatus.COMPLETED }
                        LazyColumn(
                            modifier = Modifier.fillMaxSize().padding(horizontal = EmiGuardSpacing.Lg),
                            verticalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Sm)
                        ) {
                            item {
                                Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
                                Text(state.shopName, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                                Text("Admin Demo Console", style = MaterialTheme.typography.headlineMedium)
                                Spacer(modifier = Modifier.height(6.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    MetricCard("Total Financed", InrFormatter.formatPaise(totalFinanced), "6 mo flat @ 12%", Modifier.weight(1f))
                                    MetricCard("Outstanding", InrFormatter.formatPaise(totalOutstanding), "$activeCount active, $completedCount done", Modifier.weight(1f))
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    MetricCard("Verified Paid", InrFormatter.formatPaise(totalCollected), "Reversed excluded", Modifier.weight(1f))
                                    MetricCard("Monthly EMI", InrFormatter.formatPaise(265_000L), "₹20k − ₹5k down", Modifier.weight(1f))
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    Button(onClick = { showNewSaleDialog = true }, modifier = Modifier.weight(1f)) { Text("New Sale") }
                                    OutlinedButton(onClick = { showCollectDialog = true }, modifier = Modifier.weight(1f)) { Text("Collect EMI") }
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                OutlinedButton(onClick = { showQrDialog = true }, modifier = Modifier.fillMaxWidth()) {
                                    Icon(Icons.Outlined.QrCode2, contentDescription = null)
                                    Spacer(modifier = Modifier.padding(4.dp))
                                    Text("Show Customer Account-Linking QR")
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                CollectionTrendChart(
                                    labels = listOf("M1", "M2", "M3", "M4", "M5", "M6"),
                                    valuesPaise = state.installmentsByAgreement.values.firstOrNull()
                                        ?.map { it.amountPaidPaise.coerceAtLeast(1000L) }
                                        ?: listOf(0L)
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Card(
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                                ) {
                                    Column(modifier = Modifier.padding(EmiGuardSpacing.Md), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text("Simulated Device Status Testing Panel", style = MaterialTheme.typography.titleMedium)
                                        Text(
                                            "REAL_RESTRICTIONS_ENABLED = ${DeviceRestrictionPolicy.REAL_RESTRICTIONS_ENABLED}. No real OS device locks are executed.",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            DemoSimulatedStatus.entries.forEach { st ->
                                                FilterChip(
                                                    selected = state.simulatedStatus == st,
                                                    onClick = {
                                                        state = state.copy(simulatedStatus = st)
                                                        notify("Simulated status set to: ${st.label}")
                                                    },
                                                    label = { Text(st.label) }
                                                )
                                            }
                                        }
                                        StatusChip(
                                            label = "SIMULATED: ${state.simulatedStatus.label.uppercase()}",
                                            containerColor = EmiGuardColors.StatusInfoContainer,
                                            contentColor = EmiGuardColors.StatusInfo
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(EmiGuardSpacing.Md))
                            }
                        }
                    }

                    AdminDemoTab.CUSTOMERS -> {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize().padding(horizontal = EmiGuardSpacing.Lg),
                            verticalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Sm)
                        ) {
                            item {
                                Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text("Customers (${state.customers.size})", style = MaterialTheme.typography.headlineMedium)
                                    Button(onClick = { showAddCustomerDialog = true }) { Text("Add") }
                                }
                            }
                            items(state.customers, key = { it.customerId }) { c ->
                                Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                                    Column(modifier = Modifier.padding(EmiGuardSpacing.Md), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(c.fullName, style = MaterialTheme.typography.titleMedium)
                                        Text("${c.phone} • ${c.address}", style = MaterialTheme.typography.bodySmall)
                                        Text("KYC: ${state.kycNotesByCustomer[c.customerId] ?: "Pending demo verification"}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                        Text("Outstanding: ${InrFormatter.formatPaise(c.totalOutstandingPaise)} • ${c.activeAgreementCount} active", style = MaterialTheme.typography.labelLarge)
                                    }
                                }
                            }
                        }
                    }

                    AdminDemoTab.AGREEMENTS -> {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize().padding(horizontal = EmiGuardSpacing.Lg),
                            verticalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Sm)
                        ) {
                            item {
                                Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
                                Text("EMI Agreements & Schedule", style = MaterialTheme.typography.headlineMedium)
                            }
                            items(state.agreements, key = { it.agreementId }) { agr ->
                                Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                                    Column(modifier = Modifier.padding(EmiGuardSpacing.Md), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                            Text("${agr.agreementNumber} • ${agr.customerName}", style = MaterialTheme.typography.titleMedium)
                                            AgreementStatusChip(agr.status.name)
                                        }
                                        Text("${agr.productLabel} • IMEI ${agr.imei1 ?: "N/A"}", style = MaterialTheme.typography.bodySmall)
                                        Text("Price ${InrFormatter.formatPaise(agr.productPricePaise)} | Down ${InrFormatter.formatPaise(agr.downPaymentPaise)} | Principal ${InrFormatter.formatPaise(agr.principalPaise)}", style = MaterialTheme.typography.labelSmall)
                                        Text("Total ${InrFormatter.formatPaise(agr.totalRepaymentPaise)} | Paid ${InrFormatter.formatPaise(agr.totalPaidPaise)} | Due ${InrFormatter.formatPaise(agr.outstandingPaise)}", style = MaterialTheme.typography.labelLarge)
                                        RepaymentProgressBar(agr.totalPaidPaise, agr.totalRepaymentPaise)
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Button(onClick = { showCollectDialog = true }, enabled = agr.outstandingPaise > 0L, modifier = Modifier.weight(1f)) {
                                                Text(if (agr.outstandingPaise == 0L) "Completed" else "Collect")
                                            }
                                            OutlinedButton(onClick = { showQrDialog = true }, modifier = Modifier.weight(1f)) { Text("Invite QR") }
                                        }
                                        val insts = state.installmentsByAgreement[agr.agreementId].orEmpty()
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text("Schedule (${insts.size} months):", style = MaterialTheme.typography.labelLarge)
                                        insts.forEach { i ->
                                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                                Text("#${i.installmentNumber} • ${i.dueDate}", style = MaterialTheme.typography.labelSmall)
                                                Text("${InrFormatter.formatPaise(i.amountPaidPaise)} / ${InrFormatter.formatPaise(i.amountDuePaise)} (${i.status.name})", style = MaterialTheme.typography.labelSmall)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    AdminDemoTab.PAYMENTS -> {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize().padding(horizontal = EmiGuardSpacing.Lg),
                            verticalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Sm)
                        ) {
                            item {
                                Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text("Demo Payments", style = MaterialTheme.typography.headlineMedium)
                                    Button(onClick = { showCollectDialog = true }) { Text("Collect") }
                                }
                                Text("Manual cash/bank demo ledger with immutable reversals.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (state.payments.isEmpty()) {
                                item {
                                    Card(modifier = Modifier.fillMaxWidth()) {
                                        Text("No demo payments yet. Tap Collect to test full (₹2,650) or partial payments.", modifier = Modifier.padding(EmiGuardSpacing.Md))
                                    }
                                }
                            } else {
                                items(state.payments, key = { it.paymentId }) { pay ->
                                    Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                                        Column(modifier = Modifier.padding(EmiGuardSpacing.Md), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                                Text(InrFormatter.formatPaise(pay.amountPaise), style = MaterialTheme.typography.titleMedium)
                                                AgreementStatusChip(pay.status.name)
                                            }
                                            Text("${pay.method.name} • Ref: ${pay.referenceNumber}", style = MaterialTheme.typography.bodySmall)
                                            if (pay.status == PaymentStatus.VERIFIED) {
                                                OutlinedButton(onClick = { reverseTarget = pay }) { Text("Reverse Payment") }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    AdminDemoTab.MORE -> {
                        Column(
                            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(EmiGuardSpacing.Lg),
                            verticalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Sm)
                        ) {
                            Text("Demo Management", style = MaterialTheme.typography.headlineMedium)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(selected = moreSection == "STOCK", onClick = { moreSection = "STOCK" }, label = { Text("Stock") })
                                FilterChip(selected = moreSection == "REPORTS", onClick = { moreSection = "REPORTS" }, label = { Text("Reports") })
                                FilterChip(selected = moreSection == "SETTINGS", onClick = { moreSection = "SETTINGS" }, label = { Text("Shop & Staff") })
                            }
                            when (moreSection) {
                                "STOCK" -> {
                                    Button(onClick = { showAddDeviceDialog = true }, modifier = Modifier.fillMaxWidth()) {
                                        Icon(Icons.Outlined.Inventory2, contentDescription = null)
                                        Spacer(modifier = Modifier.padding(4.dp))
                                        Text("Add Smartphone to Demo Stock")
                                    }
                                    state.devices.forEach { dev ->
                                        val prod = state.products.firstOrNull { it.productId == dev.productId }
                                        Card(modifier = Modifier.fillMaxWidth()) {
                                            Row(modifier = Modifier.padding(EmiGuardSpacing.Md).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                                Column {
                                                    Text(prod?.modelName ?: dev.productId, style = MaterialTheme.typography.titleMedium)
                                                    Text("IMEI: ${dev.imei1 ?: "N/A"}", style = MaterialTheme.typography.labelSmall)
                                                }
                                                AgreementStatusChip(dev.status.name)
                                            }
                                        }
                                    }
                                }
                                "REPORTS" -> {
                                    val netVerified = state.payments.filter { it.status == PaymentStatus.VERIFIED }.sumOf { it.amountPaise }
                                    val reversed = state.payments.filter { it.status == PaymentStatus.REVERSED }.sumOf { it.amountPaise }
                                    Card(modifier = Modifier.fillMaxWidth()) {
                                        Column(modifier = Modifier.padding(EmiGuardSpacing.Md), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Icon(Icons.Outlined.Assessment, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                            Text("Demo Financial Summary", style = MaterialTheme.typography.titleMedium)
                                            Text("Net Verified Collections: ${InrFormatter.formatPaise(netVerified)}")
                                            Text("Total Reversed: ${InrFormatter.formatPaise(reversed)}")
                                            Text("Active Agreements: ${state.agreements.count { it.status == AgreementStatus.ACTIVE }}")
                                            Text("Completed Agreements: ${state.agreements.count { it.status == AgreementStatus.COMPLETED }}")
                                        }
                                    }
                                }
                                else -> {
                                    Card(modifier = Modifier.fillMaxWidth()) {
                                        Column(modifier = Modifier.padding(EmiGuardSpacing.Md), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text("Shop Configuration (Demo)", style = MaterialTheme.typography.titleMedium)
                                            Text(state.shopName)
                                            Text("Branches (${state.branches.size}): ${state.branches.joinToString { it.name }}", style = MaterialTheme.typography.bodySmall)
                                            OutlinedButton(onClick = { showAddBranchDialog = true }) { Text("Add Branch") }
                                            Text("Staff (${state.staff.size}): ${state.staff.joinToString { "${it.displayName} (${it.role.name})" }}", style = MaterialTheme.typography.bodySmall)
                                            OutlinedButton(onClick = { showAddStaffDialog = true }) { Text("Add Staff") }
                                        }
                                    }
                                    Card(modifier = Modifier.fillMaxWidth()) {
                                        Column(modifier = Modifier.padding(EmiGuardSpacing.Md), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text("Appearance & Theme", style = MaterialTheme.typography.titleMedium)
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                ThemeMode.entries.forEach { m ->
                                                    FilterChip(selected = themeMode == m, onClick = { themeMode = m }, label = { Text(m.name) })
                                                }
                                            }
                                            OutlinedButton(onClick = {
                                                state = buildInitialAdminDemoState()
                                                notify("Demo environment reset.")
                                            }, modifier = Modifier.fillMaxWidth()) { Text("Reset Demo Environment") }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showQrDialog) {
        AlertDialog(
            onDismissRequest = { showQrDialog = false },
            title = { Text("Customer Account-Linking QR (Demo)") },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    QrCodeBitmapView(content = state.inviteQrPayload, sizeDp = 210.dp)
                    Text("Code: ${state.inviteQrCode}", style = MaterialTheme.typography.titleMedium)
                    Text(state.inviteQrPayload, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        "Scan this QR with EMIGuard Customer (Demo). Account-linking only — zero OS management authority.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = { TextButton(onClick = { showQrDialog = false }) { Text("Done") } }
        )
    }

    if (showCollectDialog) {
        val targetAgr = state.agreements.firstOrNull { it.outstandingPaise > 0L }
        var amtText by remember { mutableStateOf(((targetAgr?.regularInstallmentPaise ?: 265_000L) / 100L).toString()) }
        var method by remember { mutableStateOf(PaymentMethod.CASH) }
        var ref by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCollectDialog = false },
            title = { Text("Collect Demo Payment") },
            text = {
                if (targetAgr == null) {
                    Text("All demo agreements are already completed!")
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("${targetAgr.agreementNumber} • Due: ${InrFormatter.formatPaise(targetAgr.outstandingPaise)}")
                        OutlinedTextField(value = amtText, onValueChange = { amtText = it.filter { ch -> ch.isDigit() } }, label = { Text("Amount (₹) — Full or Partial") }, singleLine = true)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(selected = method == PaymentMethod.CASH, onClick = { method = PaymentMethod.CASH }, label = { Text("Cash") })
                            FilterChip(selected = method == PaymentMethod.BANK_TRANSFER, onClick = { method = PaymentMethod.BANK_TRANSFER }, label = { Text("Bank") })
                        }
                        OutlinedTextField(value = ref, onValueChange = { ref = it }, label = { Text("Reference Note") }, singleLine = true)
                    }
                }
            },
            confirmButton = {
                Button(enabled = targetAgr != null && (amtText.toLongOrNull() ?: 0L) > 0L, onClick = {
                    if (targetAgr != null) {
                        applyPayment(targetAgr.agreementId, (amtText.toLongOrNull() ?: 0L) * 100L, method, ref.trim())
                    }
                    showCollectDialog = false
                }) { Text("Post Payment") }
            },
            dismissButton = { TextButton(onClick = { showCollectDialog = false }) { Text("Cancel") } }
        )
    }

    reverseTarget?.let { target ->
        var reason by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { reverseTarget = null },
            title = { Text("Reverse Demo Payment") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Reverse ${InrFormatter.formatPaise(target.amountPaise)}?")
                    OutlinedTextField(value = reason, onValueChange = { reason = it }, label = { Text("Reason (min 5 chars)") })
                }
            },
            confirmButton = {
                Button(enabled = reason.trim().length >= 5, onClick = {
                    reversePayment(target, reason.trim())
                    reverseTarget = null
                }) { Text("Confirm") }
            },
            dismissButton = { TextButton(onClick = { reverseTarget = null }) { Text("Cancel") } }
        )
    }

    if (showNewSaleDialog) {
        val avail = state.devices.firstOrNull { it.status == DeviceStatus.AVAILABLE }
        var downText by remember { mutableStateOf("5000") }
        var rateText by remember { mutableStateOf("12") }
        var tenureText by remember { mutableStateOf("6") }
        AlertDialog(
            onDismissRequest = { showNewSaleDialog = false },
            title = { Text("Create Demo EMI Sale") },
            text = {
                if (avail == null) {
                    Text("Add an available smartphone under More → Stock first.")
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Customer: ${state.customers.first().fullName} • Device: IMEI ${avail.imei1}")
                        Text("Selling Price: ₹20,000 (Demo Catalog)")
                        OutlinedTextField(value = downText, onValueChange = { downText = it.filter { ch -> ch.isDigit() } }, label = { Text("Down Payment (₹)") }, singleLine = true)
                        OutlinedTextField(value = rateText, onValueChange = { rateText = it.filter { ch -> ch.isDigit() } }, label = { Text("Annual Flat Rate (%)") }, singleLine = true)
                        OutlinedTextField(value = tenureText, onValueChange = { tenureText = it.filter { ch -> ch.isDigit() } }, label = { Text("Tenure (Months)") }, singleLine = true)
                    }
                }
            },
            confirmButton = {
                Button(enabled = avail != null, onClick = {
                    val downPaise = (downText.toLongOrNull() ?: 5000L).coerceIn(0L, 19_999L) * 100L
                    val rateBps = ((rateText.toIntOrNull() ?: 12).coerceIn(0, 60)) * 100
                    val tenure = (tenureText.toIntOrNull() ?: 6).coerceIn(1, 60)
                    val calc = EmiCalculator.calculateSchedule(
                        EmiCalculationRequest(2_000_000L, downPaise, rateBps, tenure, 0L, InterestMethod.FLAT_RATE, LocalDate.now().plusMonths(1), true)
                    )
                    val newId = "agr-demo-${state.agreements.size + 1}"
                    val cust = state.customers.first()
                    val newAgr = Agreement(
                        agreementId = newId,
                        agreementNumber = "SE-DEMO-000${state.agreements.size + 1}",
                        organizationId = DEMO_ORG_ID,
                        branchId = "demo-main",
                        customerId = cust.customerId,
                        customerName = cust.fullName,
                        productId = avail!!.productId,
                        productLabel = "Samsung Demo Smartphone",
                        deviceId = avail.deviceId,
                        imei1 = avail.imei1,
                        status = AgreementStatus.ACTIVE,
                        method = InterestMethod.FLAT_RATE,
                        annualRateBps = rateBps,
                        tenureMonths = tenure,
                        productPricePaise = 2_000_000L,
                        downPaymentPaise = downPaise,
                        principalPaise = calc.principalPaise,
                        interestPaise = calc.totalInterestPaise,
                        processingFeePaise = 0L,
                        totalRepaymentPaise = calc.totalRepaymentPaise,
                        totalPaidPaise = 0L,
                        outstandingPaise = calc.totalRepaymentPaise,
                        regularInstallmentPaise = calc.regularInstallmentPaise,
                        finalInstallmentPaise = calc.finalInstallmentPaise,
                        nextDueDate = calc.installments.first().dueDate.toString(),
                        nextInstallmentPaise = calc.installments.first().amountDuePaise
                    )
                    val newInsts = calc.installments.map { item ->
                        Installment("$newId-i${item.installmentNumber}", DEMO_ORG_ID, newId, item.installmentNumber, item.dueDate.toString(), item.amountDuePaise, item.principalComponentPaise, item.interestComponentPaise, 0L, InstallmentStatus.PENDING)
                    }
                    state = state.copy(
                        agreements = listOf(newAgr) + state.agreements,
                        installmentsByAgreement = state.installmentsByAgreement + (newId to newInsts),
                        devices = state.devices.map { if (it.deviceId == avail.deviceId) it.copy(status = DeviceStatus.SOLD) else it },
                        customers = state.customers.mapIndexed { idx, c -> if (idx == 0) c.copy(totalOutstandingPaise = c.totalOutstandingPaise + calc.totalRepaymentPaise, activeAgreementCount = c.activeAgreementCount + 1) else c }
                    )
                    showNewSaleDialog = false
                    notify("Created ${newAgr.agreementNumber} (${InrFormatter.formatPaise(calc.regularInstallmentPaise)}/mo).")
                }) { Text("Create Sale") }
            },
            dismissButton = { TextButton(onClick = { showNewSaleDialog = false }) { Text("Cancel") } }
        )
    }

    if (showAddCustomerDialog) {
        var name by remember { mutableStateOf("") }
        var phone by remember { mutableStateOf("+91 ") }
        AlertDialog(
            onDismissRequest = { showAddCustomerDialog = false },
            title = { Text("Add Fictional Demo Customer") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Customer Name") }, singleLine = true)
                    OutlinedTextField(value = phone, onValueChange = { phone = it }, label = { Text("Mobile") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(enabled = name.isNotBlank(), onClick = {
                    val id = "cust-demo-${state.customers.size + 1}"
                    state = state.copy(
                        customers = state.customers + Customer(id, DEMO_ORG_ID, "demo-main", name.trim(), phone.trim(), address = "Surat (Demo)"),
                        kycNotesByCustomer = state.kycNotesByCustomer + (id to "Fictional demo KYC registered")
                    )
                    showAddCustomerDialog = false
                    notify("Demo customer added.")
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showAddCustomerDialog = false }) { Text("Cancel") } }
        )
    }

    if (showAddDeviceDialog) {
        var model by remember { mutableStateOf("Samsung Demo Smartphone") }
        var imei by remember { mutableStateOf("35678901234568${state.devices.size}") }
        AlertDialog(
            onDismissRequest = { showAddDeviceDialog = false },
            title = { Text("Add Demo Smartphone") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = model, onValueChange = { model = it }, label = { Text("Model") }, singleLine = true)
                    OutlinedTextField(value = imei, onValueChange = { imei = it }, label = { Text("IMEI") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(enabled = model.isNotBlank() && imei.isNotBlank(), onClick = {
                    state = state.copy(devices = state.devices + DeviceItem("dev-demo-${state.devices.size + 1}", DEMO_ORG_ID, "demo-main", "prod-samsung-demo", imei1 = imei.trim(), status = DeviceStatus.AVAILABLE))
                    showAddDeviceDialog = false
                    notify("Demo device added to stock.")
                }) { Text("Add") }
            },
            dismissButton = { TextButton(onClick = { showAddDeviceDialog = false }) { Text("Cancel") } }
        )
    }

    if (showAddBranchDialog) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddBranchDialog = false },
            title = { Text("Add Demo Branch") },
            text = { OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Branch Name") }, singleLine = true) },
            confirmButton = {
                Button(enabled = name.isNotBlank(), onClick = {
                    state = state.copy(branches = state.branches + Branch("demo-b-${state.branches.size + 1}", DEMO_ORG_ID, name.trim(), "DEMO-0${state.branches.size + 1}", "Surat (Demo)"))
                    showAddBranchDialog = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showAddBranchDialog = false }) { Text("Cancel") } }
        )
    }

    if (showAddStaffDialog) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddStaffDialog = false },
            title = { Text("Add Demo Staff") },
            text = { OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Staff Name") }, singleLine = true) },
            confirmButton = {
                Button(enabled = name.isNotBlank(), onClick = {
                    state = state.copy(staff = state.staff + StaffMembership("demo-staff-${state.staff.size + 1}", DEMO_ORG_ID, StaffRole.COLLECTION_EXECUTIVE, listOf("demo-main"), "ACTIVE", name.trim()))
                    showAddStaffDialog = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showAddStaffDialog = false }) { Text("Cancel") } }
        )
    }
}
