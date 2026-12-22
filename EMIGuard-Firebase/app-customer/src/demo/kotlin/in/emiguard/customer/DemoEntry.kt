package `in`.emiguard.customer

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
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SupportAgent
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import `in`.emiguard.core.designsystem.components.RepaymentProgressBar
import `in`.emiguard.core.designsystem.components.StatusChip
import `in`.emiguard.core.designsystem.theme.EmiGuardColors
import `in`.emiguard.core.designsystem.theme.EmiGuardSpacing
import `in`.emiguard.core.designsystem.theme.EmiGuardTheme
import `in`.emiguard.core.model.AgreementStatus
import `in`.emiguard.core.model.AppLanguage
import `in`.emiguard.core.model.EmiCalculationRequest
import `in`.emiguard.core.model.EmiCalculator
import `in`.emiguard.core.model.Installment
import `in`.emiguard.core.model.InstallmentStatus
import `in`.emiguard.core.model.InterestMethod
import `in`.emiguard.core.model.PaymentMethod
import `in`.emiguard.core.model.PaymentRecord
import `in`.emiguard.core.model.PaymentStatus
import `in`.emiguard.core.model.ThemeMode
import `in`.emiguard.core.security.DeviceRestrictionPolicy
import `in`.emiguard.core.security.QrInviteParser
import `in`.emiguard.feature.auth.QrInviteScannerCard
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

private const val DEMO_ORG_ID = "shivam-electronics-demo"
private const val DEMO_SHOP_NAME = "Shivam Electronics — Test Environment"
private const val DEMO_INVITE_CODE = "EG-DEMO2027ABCD"

private data class CustomerDemoState(
    val signedIn: Boolean = false,
    val linked: Boolean = false,
    val totalRepaymentPaise: Long = 1_590_000L,
    val totalPaidPaise: Long = 0L,
    val outstandingPaise: Long = 1_590_000L,
    val status: AgreementStatus = AgreementStatus.ACTIVE,
    val installments: List<Installment> = emptyList(),
    val payments: List<PaymentRecord> = emptyList(),
    val disputeNote: String? = null,
    val simulatedDeviceLabel: String = "Account active",
    val remindersEnabled: Boolean = true,
    val lockScreenSafe: Boolean = true
)

private fun buildInitialCustomerDemoState(): CustomerDemoState {
    val calc = EmiCalculator.calculateSchedule(
        EmiCalculationRequest(
            productPricePaise = 2_000_000L, // ₹20,000
            downPaymentPaise = 500_000L,    // ₹5,000
            annualRateBps = 1200,           // 12% flat p.a.
            tenureMonths = 6,               // 6 months -> ₹2,650/mo, ₹15,900 total
            processingFeePaise = 0L,
            method = InterestMethod.FLAT_RATE,
            firstDueDate = LocalDate.now().plusMonths(1),
            roundToRupee = true
        )
    )
    val insts = calc.installments.map { item ->
        Installment(
            installmentId = "cust-demo-i${item.installmentNumber}",
            organizationId = DEMO_ORG_ID,
            agreementId = "agr-demo-0001",
            installmentNumber = item.installmentNumber,
            dueDate = item.dueDate.toString(),
            amountDuePaise = item.amountDuePaise,
            principalComponentPaise = item.principalComponentPaise,
            interestComponentPaise = item.interestComponentPaise,
            amountPaidPaise = 0L,
            status = InstallmentStatus.PENDING
        )
    }
    return CustomerDemoState(
        totalRepaymentPaise = calc.totalRepaymentPaise,
        outstandingPaise = calc.totalRepaymentPaise,
        installments = insts
    )
}

private enum class CustomerDemoTab(val label: String) {
    HOME("Home"),
    SCHEDULE("EMI"),
    PAYMENTS("Payments"),
    SUPPORT("Support"),
    PROFILE("Profile")
}

@Composable
fun CustomerDemoEntry() {
    var themeMode by remember { mutableStateOf(ThemeMode.SYSTEM) }
    var appLanguage by remember { mutableStateOf(AppLanguage.ENGLISH) }
    var state by remember { mutableStateOf(buildInitialCustomerDemoState()) }
    var activeTab by remember { mutableStateOf(CustomerDemoTab.HOME) }
    var showScanner by remember { mutableStateOf(false) }
    var codeInput by remember { mutableStateOf(DEMO_INVITE_CODE) }
    var disputeDraft by remember { mutableStateOf("") }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    fun notify(msg: String) {
        scope.launch { snackbarHostState.showSnackbar(msg) }
    }

    fun tryLink(rawOrCode: String) {
        val trimmed = rawOrCode.trim()
        val parsed = QrInviteParser.parse(trimmed)
        val validCode = when {
            parsed != null -> parsed.inviteCode
            QrInviteParser.isValidManualCode(trimmed) -> trimmed.uppercase()
            else -> null
        }
        if (validCode == null) {
            notify("Rejected invalid QR/code. Expected emiguard://invite?... or EG-... format.")
            return
        }
        state = state.copy(signedIn = true, linked = true)
        showScanner = false
        notify("Demo account linked to $DEMO_SHOP_NAME ($validCode).")
    }

    fun simulatePayment(amountPaise: Long) {
        val safeAmt = amountPaise.coerceAtMost(state.outstandingPaise)
        if (safeAmt <= 0L) {
            notify("Agreement is already fully paid.")
            return
        }
        var remaining = safeAmt
        val updated = state.installments.map { inst ->
            if (remaining <= 0L || inst.status == InstallmentStatus.PAID) inst
            else {
                val owed = (inst.amountDuePaise - inst.amountPaidPaise).coerceAtLeast(0L)
                val alloc = remaining.coerceAtMost(owed)
                remaining -= alloc
                val paid = inst.amountPaidPaise + alloc
                inst.copy(amountPaidPaise = paid, status = if (paid >= inst.amountDuePaise) InstallmentStatus.PAID else InstallmentStatus.PARTIAL)
            }
        }
        val newPaid = state.totalPaidPaise + safeAmt
        val newOutstanding = (state.totalRepaymentPaise - newPaid).coerceAtLeast(0L)
        val completed = newOutstanding == 0L
        val pay = PaymentRecord(
            paymentId = "cust-pay-${UUID.randomUUID().toString().take(8)}",
            organizationId = DEMO_ORG_ID,
            agreementId = "agr-demo-0001",
            customerId = "cust-rahul-demo",
            amountPaise = safeAmt,
            method = PaymentMethod.CASH,
            referenceNumber = "DEMO-SIM-${state.payments.size + 1}",
            status = PaymentStatus.VERIFIED,
            recordedAt = Instant.now().toString()
        )
        state = state.copy(
            totalPaidPaise = newPaid,
            outstandingPaise = newOutstanding,
            status = if (completed) AgreementStatus.COMPLETED else AgreementStatus.ACTIVE,
            installments = updated,
            payments = listOf(pay) + state.payments,
            simulatedDeviceLabel = if (completed) "Agreement completed" else "Payment verified"
        )
        notify(if (completed) "Demo agreement completed! All 6 EMIs paid." else "Simulated ₹2,650 payment recorded.")
    }

    EmiGuardTheme(themeMode = themeMode) {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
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
                            state = buildInitialCustomerDemoState()
                            showScanner = false
                            activeTab = CustomerDemoTab.HOME
                            notify("Demo reset to Rahul Demo initial state.")
                        }) {
                            Icon(Icons.Outlined.Refresh, contentDescription = "Reset Demo", tint = Color(0xFF664D03))
                            Spacer(modifier = Modifier.padding(2.dp))
                            Text("Reset", color = Color(0xFF664D03), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            },
            bottomBar = {
                if (state.signedIn && state.linked) {
                    NavigationBar {
                        listOf(
                            CustomerDemoTab.HOME to Icons.Outlined.Home,
                            CustomerDemoTab.SCHEDULE to Icons.Outlined.CalendarMonth,
                            CustomerDemoTab.PAYMENTS to Icons.Outlined.Payments,
                            CustomerDemoTab.SUPPORT to Icons.Outlined.SupportAgent,
                            CustomerDemoTab.PROFILE to Icons.Outlined.Person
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
            }
        ) { padding ->
            Box(modifier = Modifier.fillMaxSize().padding(padding)) {
                if (!state.signedIn || !state.linked) {
                    Column(
                        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(EmiGuardSpacing.Lg),
                        verticalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Md)
                    ) {
                        Text("EMIGuard Customer (Demo)", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
                        Text(DEMO_SHOP_NAME, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Button(
                            onClick = {
                                state = state.copy(signedIn = true, linked = true)
                                notify("Signed in as Rahul Demo.")
                            },
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        ) {
                            Text("Quick Demo Sign-In (Rahul Demo)")
                        }
                        Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                            Column(modifier = Modifier.padding(EmiGuardSpacing.Md), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Or Test Live QR Account Linking", style = MaterialTheme.typography.titleMedium)
                                if (showScanner) {
                                    QrInviteScannerCard(
                                        onInviteScanned = { parsed ->
                                            tryLink("emiguard://invite?org=${parsed.organizationId}&code=${parsed.inviteCode}")
                                        },
                                        onManualFallback = { showScanner = false }
                                    )
                                } else {
                                    OutlinedButton(onClick = { showScanner = true }, modifier = Modifier.fillMaxWidth()) {
                                        Icon(Icons.Outlined.QrCodeScanner, contentDescription = null)
                                        Spacer(modifier = Modifier.padding(4.dp))
                                        Text("Scan Admin Invite QR with Camera")
                                    }
                                }
                                OutlinedTextField(
                                    value = codeInput,
                                    onValueChange = { codeInput = it },
                                    label = { Text("Manual Invite Code (EG-...)") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Button(onClick = { tryLink(codeInput) }, modifier = Modifier.fillMaxWidth()) {
                                    Text("Validate & Link Demo Agreement")
                                }
                            }
                        }
                    }
                } else {
                    when (activeTab) {
                        CustomerDemoTab.HOME -> {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize().padding(EmiGuardSpacing.Lg),
                                verticalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Md)
                            ) {
                                item {
                                    Text(DEMO_SHOP_NAME, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                                    Text("Rahul Demo", style = MaterialTheme.typography.headlineMedium)
                                    Text("Samsung Demo Smartphone • SE-DEMO-0001", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                                        Column(modifier = Modifier.padding(EmiGuardSpacing.Lg), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                                Text("Outstanding Balance", style = MaterialTheme.typography.labelLarge)
                                                AgreementStatusChip(state.status.name)
                                            }
                                            Text(InrFormatter.formatPaise(state.outstandingPaise), style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.primary)
                                            RepaymentProgressBar(state.totalPaidPaise, state.totalRepaymentPaise)
                                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                                Text("Paid: ${InrFormatter.formatPaise(state.totalPaidPaise)}", style = MaterialTheme.typography.labelLarge)
                                                Text("EMI: ₹2,650 / mo", style = MaterialTheme.typography.labelLarge)
                                            }
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Button(
                                        onClick = { simulatePayment(265_000L) },
                                        enabled = state.outstandingPaise > 0L,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(if (state.outstandingPaise == 0L) "Agreement Completed" else "Simulate 1 EMI Payment (₹2,650)")
                                    }
                                    Spacer(modifier = Modifier.height(8.dp))
                                    StatusChip(
                                        label = "SIMULATED: ${state.simulatedDeviceLabel.uppercase()}",
                                        containerColor = EmiGuardColors.StatusInfoContainer,
                                        contentColor = EmiGuardColors.StatusInfo
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        "REAL_RESTRICTIONS_ENABLED = ${DeviceRestrictionPolicy.REAL_RESTRICTIONS_ENABLED}. No real device locks apply in Demo or Dev mode.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        CustomerDemoTab.SCHEDULE -> {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize().padding(EmiGuardSpacing.Lg),
                                verticalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Sm)
                            ) {
                                item { Text("Installment Schedule (6 Months @ 12% Flat)", style = MaterialTheme.typography.headlineSmall) }
                                items(state.installments, key = { it.installmentId }) { i ->
                                    Card(modifier = Modifier.fillMaxWidth()) {
                                        Row(modifier = Modifier.padding(EmiGuardSpacing.Md).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                            Column {
                                                Text("Installment #${i.installmentNumber}", style = MaterialTheme.typography.titleMedium)
                                                Text("Due: ${i.dueDate}", style = MaterialTheme.typography.labelSmall)
                                            }
                                            Column(horizontalAlignment = Alignment.End) {
                                                Text(InrFormatter.formatPaise(i.amountDuePaise), style = MaterialTheme.typography.titleMedium)
                                                AgreementStatusChip(i.status.name)
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        CustomerDemoTab.PAYMENTS -> {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize().padding(EmiGuardSpacing.Lg),
                                verticalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Sm)
                            ) {
                                item {
                                    Text("Payment History & Instructions", style = MaterialTheme.typography.headlineSmall)
                                    Card(modifier = Modifier.fillMaxWidth()) {
                                        Text(
                                            "Demo Mode: Tap 'Simulate 1 EMI Payment' on Home to test repayment progress. In Staging/Prod, authorized staff verify Cash/Bank payments.",
                                            modifier = Modifier.padding(EmiGuardSpacing.Md),
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }
                                }
                                items(state.payments, key = { it.paymentId }) { p ->
                                    Card(modifier = Modifier.fillMaxWidth()) {
                                        Row(modifier = Modifier.padding(EmiGuardSpacing.Md).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Column {
                                                Text(InrFormatter.formatPaise(p.amountPaise), style = MaterialTheme.typography.titleMedium)
                                                Text("${p.method.name} • ${p.referenceNumber}", style = MaterialTheme.typography.labelSmall)
                                            }
                                            AgreementStatusChip(p.status.name)
                                        }
                                    }
                                }
                            }
                        }

                        CustomerDemoTab.SUPPORT -> {
                            Column(
                                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(EmiGuardSpacing.Lg),
                                verticalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Md)
                            ) {
                                Text("Shop Support & Disputes", style = MaterialTheme.typography.headlineSmall)
                                Card(modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.padding(EmiGuardSpacing.Md), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(DEMO_SHOP_NAME, style = MaterialTheme.typography.titleMedium)
                                        Text("Device: Samsung Demo Smartphone (IMEI 356789012345678)", style = MaterialTheme.typography.bodySmall)
                                        Text("Demo Support: support@shivamelectronics.invalid", style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                                OutlinedTextField(
                                    value = disputeDraft,
                                    onValueChange = { disputeDraft = it },
                                    label = { Text("Raise a simulated dispute (min 5 chars)") },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Button(
                                    enabled = disputeDraft.trim().length >= 5,
                                    onClick = {
                                        state = state.copy(
                                            disputeNote = disputeDraft.trim(),
                                            simulatedDeviceLabel = "Dispute pending"
                                        )
                                        disputeDraft = ""
                                        notify("Demo dispute submitted — simulated escalation paused.")
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) { Text("Submit Demo Dispute") }
                                state.disputeNote?.let {
                                    Text("Active demo dispute: $it", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelLarge)
                                }
                            }
                        }

                        CustomerDemoTab.PROFILE -> {
                            Column(
                                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(EmiGuardSpacing.Lg),
                                verticalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Md)
                            ) {
                                Text("Demo Profile & Preferences", style = MaterialTheme.typography.headlineSmall)
                                Card(modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.padding(EmiGuardSpacing.Md), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text("Language Preview", style = MaterialTheme.typography.titleMedium)
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            AppLanguage.entries.forEach { l ->
                                                FilterChip(selected = appLanguage == l, onClick = { appLanguage = l }, label = { Text(l.displayLabel) })
                                            }
                                        }
                                        Text("Theme", style = MaterialTheme.typography.titleMedium)
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            ThemeMode.entries.forEach { m ->
                                                FilterChip(selected = themeMode == m, onClick = { themeMode = m }, label = { Text(m.name) })
                                            }
                                        }
                                    }
                                }
                                Card(modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.padding(EmiGuardSpacing.Md), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                            Text("Upcoming EMI reminders")
                                            Switch(checked = state.remindersEnabled, onCheckedChange = { state = state.copy(remindersEnabled = it) })
                                        }
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                            Text("Hide amounts on lock screen")
                                            Switch(checked = state.lockScreenSafe, onCheckedChange = { state = state.copy(lockScreenSafe = it) })
                                        }
                                    }
                                }
                                OutlinedButton(onClick = {
                                    state = buildInitialCustomerDemoState()
                                    notify("Demo signed out and reset.")
                                }, modifier = Modifier.fillMaxWidth()) {
                                    Text("Unlink / Reset Demo")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
