package `in`.emiguard.admin

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Assessment
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import `in`.emiguard.core.common.AppResult
import `in`.emiguard.core.common.InrFormatter
import `in`.emiguard.core.database.UserPreferencesRepository
import `in`.emiguard.core.designsystem.components.CollectionTrendChart
import `in`.emiguard.core.designsystem.components.MetricCard
import `in`.emiguard.core.designsystem.components.OfflineStatusBanner
import `in`.emiguard.core.designsystem.components.QrCodeBitmapView
import `in`.emiguard.core.designsystem.theme.EmiGuardSpacing
import `in`.emiguard.core.designsystem.theme.EmiGuardTheme
import `in`.emiguard.core.firebase.EmiGuardFirebaseGateway
import `in`.emiguard.core.model.Agreement
import `in`.emiguard.core.model.AgreementStatus
import `in`.emiguard.core.model.AuditLogEntry
import `in`.emiguard.core.model.Customer
import `in`.emiguard.core.model.CustomerInvitationResult
import `in`.emiguard.core.model.DailyCollectionSummary
import `in`.emiguard.core.model.DashboardMetrics
import `in`.emiguard.core.model.DeviceItem
import `in`.emiguard.core.model.DocumentKind
import `in`.emiguard.core.model.Installment
import `in`.emiguard.core.model.PaymentMethod
import `in`.emiguard.core.model.PaymentRecord
import `in`.emiguard.core.model.ThemeMode
import `in`.emiguard.core.network.NetworkMonitor
import `in`.emiguard.core.model.CompatibilityRegistryEntry
import `in`.emiguard.core.model.DeviceCapabilitySnapshot
import `in`.emiguard.core.security.DeviceCompatibilityEngine
import `in`.emiguard.core.security.DeviceRestrictionPolicy
import `in`.emiguard.feature.agreements.AgreementDetailScreen
import `in`.emiguard.feature.agreements.AgreementsListScreen
import `in`.emiguard.feature.auth.AuthViewModel
import `in`.emiguard.feature.auth.SignInScreen
import `in`.emiguard.feature.compatibility.CompatibilityDashboardScreen
import `in`.emiguard.feature.customers.CustomersListScreen
import `in`.emiguard.feature.inventory.InventoryScreen
import `in`.emiguard.feature.payments.PaymentsHistoryScreen
import `in`.emiguard.feature.reports.ReportsAndAuditScreen
import `in`.emiguard.feature.sales.NewSaleSubmission
import `in`.emiguard.feature.sales.NewSaleWizardScreen
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class AdminTab(val label: String, val icon: ImageVector) {
    DASHBOARD("Dashboard", Icons.Outlined.Dashboard),
    CUSTOMERS("Customers", Icons.Outlined.People),
    INVENTORY("Stock", Icons.Outlined.Inventory2),
    AGREEMENTS("Agreements", Icons.Outlined.Description),
    PAYMENTS("Payments", Icons.Outlined.Payments),
    COMPATIBILITY("Devices", Icons.Outlined.Devices),
    REPORTS("Reports", Icons.Outlined.Assessment),
    SETTINGS("Settings", Icons.Outlined.Settings)
}

data class AdminDashboardState(
    val orgId: String = "shivam-electronics",
    val branchId: String = "shivam-electronics-main",
    val customers: List<Customer> = emptyList(),
    val devices: List<DeviceItem> = emptyList(),
    val agreements: List<Agreement> = emptyList(),
    val payments: List<PaymentRecord> = emptyList(),
    val auditLogs: List<AuditLogEntry> = emptyList(),
    val compatibilityEntries: List<CompatibilityRegistryEntry> = emptyList(),
    val localDeviceSnapshot: DeviceCapabilitySnapshot? = null,
    val selectedAgreement: Agreement? = null,
    val selectedInstallments: List<Installment> = emptyList(),
    val inviteResult: CustomerInvitationResult? = null,
    val statusMessage: String? = null,
    val showSaleWizard: Boolean = false
) {
    val metrics: DashboardMetrics
        get() = DashboardMetrics(
            totalFinancedPaise = agreements.sumOf { it.totalRepaymentPaise },
            totalOutstandingPaise = agreements.sumOf { it.outstandingPaise },
            todayCollectionsPaise = payments.sumOf { it.amountPaise },
            monthlyCollectionsPaise = payments.sumOf { it.amountPaise },
            activeAgreements = agreements.count { it.status == AgreementStatus.ACTIVE },
            overdueAgreements = agreements.count { it.status == AgreementStatus.OVERDUE },
            completedAgreements = agreements.count { it.status == AgreementStatus.COMPLETED }
        )
}

@HiltViewModel
class AdminMainViewModel @Inject constructor(
    private val gateway: EmiGuardFirebaseGateway,
    private val compatibilityEngine: DeviceCompatibilityEngine,
    val prefs: UserPreferencesRepository,
    val networkMonitor: NetworkMonitor
) : ViewModel() {
    private val _state = MutableStateFlow(AdminDashboardState())
    val state: StateFlow<AdminDashboardState> = _state.asStateFlow()

    fun runLocalCompatibilityCheck() {
        val snap = compatibilityEngine.detectCapabilities(
            appVersion = BuildConfig.VERSION_NAME,
            officialFinancingAuthorized = false,
            oemProviderAuthorized = false
        )
        _state.update { it.copy(localDeviceSnapshot = snap) }
    }

    fun refreshAll() {
        val orgId = _state.value.orgId
        runLocalCompatibilityCheck()
        viewModelScope.launch {
            val cust = (gateway.listCustomers(orgId) as? AppResult.Success)?.data ?: emptyList()
            val devs = (gateway.listDevices(orgId) as? AppResult.Success)?.data ?: emptyList()
            val agrs = (gateway.listAgreements(orgId) as? AppResult.Success)?.data ?: emptyList()
            val pays = (gateway.listPayments(orgId) as? AppResult.Success)?.data ?: emptyList()
            val logs = (gateway.listAuditLogs(orgId) as? AppResult.Success)?.data ?: emptyList()
            val compat = (gateway.listCompatibilityRegistry(orgId) as? AppResult.Success)?.data ?: emptyList()
            _state.update {
                it.copy(
                    customers = cust,
                    devices = devs,
                    agreements = agrs,
                    payments = pays,
                    auditLogs = logs,
                    compatibilityEntries = compat
                )
            }
        }
    }

    fun selectAgreement(agreement: Agreement?) {
        _state.update { it.copy(selectedAgreement = agreement, selectedInstallments = emptyList()) }
        if (agreement != null) {
            viewModelScope.launch {
                val res = gateway.listInstallments(_state.value.orgId, agreement.agreementId)
                if (res is AppResult.Success) {
                    _state.update { it.copy(selectedInstallments = res.data) }
                }
            }
        }
    }

    fun addCustomer(fullName: String, phone: String, address: String, consent: Boolean) {
        viewModelScope.launch {
            val res = gateway.callCreateCustomer(
                hashMapOf(
                    "organizationId" to _state.value.orgId,
                    "branchId" to _state.value.branchId,
                    "fullName" to fullName,
                    "phone" to phone,
                    "address" to address,
                    "consentGiven" to consent
                )
            )
            _state.update {
                it.copy(statusMessage = if (res is AppResult.Success) "Customer registered." else (res as AppResult.Error).message)
            }
            refreshAll()
        }
    }

    fun registerDevice(brand: String, model: String, imei1: String, priceRupees: Long) {
        viewModelScope.launch {
            val slug = "${brand.trim()}-${model.trim()}"
                .lowercase()
                .replace(Regex("[^a-z0-9]+"), "-")
                .trim('-')
                .take(48)
                .ifBlank { "device-model" }
            val pricePaise = priceRupees.coerceAtLeast(1L) * 100L
            val res = gateway.callRegisterProductAndDevice(
                hashMapOf(
                    "organizationId" to _state.value.orgId,
                    "branchId" to _state.value.branchId,
                    "productId" to "prod-$slug",
                    "category" to "SMARTPHONE",
                    "brand" to brand.trim(),
                    "modelName" to model.trim(),
                    "purchasePricePaise" to pricePaise,
                    "sellingPricePaise" to pricePaise,
                    "imei1" to imei1.trim()
                )
            )
            _state.update {
                it.copy(
                    statusMessage = if (res is AppResult.Success) {
                        "Device registered with unique IMEI lock."
                    } else {
                        (res as AppResult.Error).message
                    }
                )
            }
            refreshAll()
        }
    }

    fun createSale(sub: NewSaleSubmission) {
        viewModelScope.launch {
            val res = gateway.callCreateSaleAtomic(
                hashMapOf(
                    "organizationId" to _state.value.orgId,
                    "branchId" to _state.value.branchId,
                    "customerId" to sub.customerId,
                    "deviceId" to sub.deviceId,
                    "agreementNumber" to sub.agreementNumber,
                    "downPaymentPaise" to sub.downPaymentPaise,
                    "annualRateBps" to sub.annualRateBps,
                    "tenureMonths" to sub.tenureMonths,
                    "processingFeePaise" to sub.processingFeePaise,
                    "method" to sub.method.name,
                    "firstDueDate" to sub.firstDueDate,
                    "idempotencyKey" to sub.idempotencyKey,
                    "customerConsentAccepted" to sub.consentAccepted,
                    "kfsAccepted" to sub.kfsAccepted
                )
            )
            _state.update {
                it.copy(
                    showSaleWizard = false,
                    statusMessage = if (res is AppResult.Success) "EMI sale created atomically." else (res as AppResult.Error).message
                )
            }
            refreshAll()
        }
    }

    fun recordPayment(agreementId: String, amountPaise: Long, method: PaymentMethod, ref: String, idempKey: String) {
        viewModelScope.launch {
            val res = gateway.callRecordPayment(
                orgId = _state.value.orgId,
                agreementId = agreementId,
                amountPaise = amountPaise,
                method = method,
                referenceNumber = ref,
                idempotencyKey = idempKey,
                providerVerified = method == PaymentMethod.CASH || method == PaymentMethod.BANK_TRANSFER
            )
            _state.update {
                it.copy(statusMessage = if (res is AppResult.Success) "Verified payment posted." else (res as AppResult.Error).message)
            }
            refreshAll()
        }
    }

    fun reversePayment(paymentId: String, reason: String) {
        viewModelScope.launch {
            val res = gateway.callReversePayment(_state.value.orgId, paymentId, reason)
            _state.update {
                it.copy(statusMessage = if (res is AppResult.Success) "Payment reversed & logged." else (res as AppResult.Error).message)
            }
            refreshAll()
        }
    }

    fun generateInviteQr(agreement: Agreement) {
        viewModelScope.launch {
            val res = gateway.callCreateCustomerInvitation(_state.value.orgId, agreement.customerId, agreement.agreementId)
            when (res) {
                is AppResult.Success -> _state.update { it.copy(inviteResult = res.data) }
                is AppResult.Error -> _state.update { it.copy(statusMessage = res.message) }
            }
        }
    }

    fun dismissInviteQr() { _state.update { it.copy(inviteResult = null) } }
    fun clearMessage() { _state.update { it.copy(statusMessage = null) } }
    fun toggleSaleWizard(show: Boolean) { _state.update { it.copy(showSaleWizard = show) } }
    fun setTheme(mode: ThemeMode) { viewModelScope.launch { prefs.setThemeMode(mode) } }

    fun generatePdf(agreement: Agreement) {
        viewModelScope.launch {
            val res = gateway.callGenerateDocument(_state.value.orgId, agreement.agreementId, DocumentKind.EMI_AGREEMENT)
            _state.update {
                it.copy(statusMessage = if (res is AppResult.Success) "PDF generated in private Storage." else (res as AppResult.Error).message)
            }
        }
    }
}

@AndroidEntryPoint
class AdminMainActivity : ComponentActivity() {
    @OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val authVm: AuthViewModel = hiltViewModel()
            val adminVm: AdminMainViewModel = hiltViewModel()
            val authState by authVm.state.collectAsState()
            val uiState by adminVm.state.collectAsState()
            val themeMode by adminVm.prefs.themeMode.collectAsState(initial = ThemeMode.SYSTEM)
            val isOnline by adminVm.networkMonitor.observeIsOnline().collectAsState(initial = true)
            val lastSync by adminVm.prefs.lastSyncIso.collectAsState(initial = "Never")
            val widthSizeClass = calculateWindowSizeClass(this).widthSizeClass

            EmiGuardTheme(themeMode = themeMode) {
                if (!authState.isSignedIn) {
                    SignInScreen(
                        appTitle = "EMIGuard Admin",
                        subtitle = "Shivam Electronics • Authorized Staff Console",
                        uiState = authState,
                        showCustomerOnboarding = false,
                        onEmailSignIn = { e, p -> authVm.signInWithEmail(e, p, requireStaffRole = true) },
                        onForgotPassword = authVm::sendPasswordReset,
                        onRedeemInvite = { _, _, _ -> }
                    )
                } else {
                    LaunchedEffect(authState.userUid) { adminVm.refreshAll() }
                    AdminShell(
                        isExpanded = widthSizeClass != WindowWidthSizeClass.Compact,
                        isOnline = isOnline,
                        lastSync = lastSync,
                        uiState = uiState,
                        canReverse = authState.membership?.role?.canReversePayment() == true,
                        themeMode = themeMode,
                        onThemeChange = adminVm::setTheme,
                        onSignOut = authVm::signOut,
                        adminVm = adminVm
                    )
                }
            }
        }
    }
}

@Composable
private fun AdminShell(
    isExpanded: Boolean,
    isOnline: Boolean,
    lastSync: String,
    uiState: AdminDashboardState,
    canReverse: Boolean,
    themeMode: ThemeMode,
    onThemeChange: (ThemeMode) -> Unit,
    onSignOut: () -> Unit,
    adminVm: AdminMainViewModel
) {
    var activeTab by remember { mutableStateOf(AdminTab.DASHBOARD) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.statusMessage) {
        uiState.statusMessage?.let {
            snackbarHostState.showSnackbar(it)
            adminVm.clearMessage()
        }
    }

    val content: @Composable () -> Unit = {
        Column(modifier = Modifier.fillMaxSize()) {
            OfflineStatusBanner(isOnline = isOnline, lastSyncLabel = lastSync)
            Box(modifier = Modifier.weight(1f)) {
                if (uiState.showSaleWizard) {
                    NewSaleWizardScreen(
                        customers = uiState.customers,
                        devices = uiState.devices,
                        onSubmitSale = adminVm::createSale
                    )
                } else if (uiState.selectedAgreement != null) {
                    AgreementDetailScreen(
                        agreement = uiState.selectedAgreement,
                        installments = uiState.selectedInstallments,
                        isAdmin = true,
                        onCollectPayment = {
                            adminVm.selectAgreement(null)
                            activeTab = AdminTab.PAYMENTS
                        },
                        onGenerateInviteQr = { adminVm.generateInviteQr(uiState.selectedAgreement) },
                        onDownloadPdf = { adminVm.generatePdf(uiState.selectedAgreement) }
                    )
                } else {
                    when (activeTab) {
                        AdminTab.DASHBOARD -> AdminDashboardContent(
                            uiState = uiState,
                            onNewSale = { adminVm.toggleSaleWizard(true) },
                            onGoPayments = { activeTab = AdminTab.PAYMENTS }
                        )
                        AdminTab.CUSTOMERS -> CustomersListScreen(
                            customers = uiState.customers,
                            onAddCustomer = adminVm::addCustomer,
                            onSelectCustomer = {}
                        )
                        AdminTab.INVENTORY -> InventoryScreen(
                            devices = uiState.devices,
                            onRegisterDevice = adminVm::registerDevice
                        )
                        AdminTab.AGREEMENTS -> AgreementsListScreen(
                            agreements = uiState.agreements,
                            onSelectAgreement = adminVm::selectAgreement
                        )
                        AdminTab.PAYMENTS -> PaymentsHistoryScreen(
                            payments = uiState.payments,
                            isAdmin = true,
                            canReverse = canReverse,
                            onRecordPayment = adminVm::recordPayment,
                            onReversePayment = adminVm::reversePayment
                        )
                        AdminTab.COMPATIBILITY -> CompatibilityDashboardScreen(
                            localDeviceSnapshot = uiState.localDeviceSnapshot,
                            registryEntries = uiState.compatibilityEntries,
                            onRefreshRegistry = adminVm::refreshAll,
                            onRunLocalSelfCheck = adminVm::runLocalCompatibilityCheck
                        )
                        AdminTab.REPORTS -> ReportsAndAuditScreen(
                            metrics = uiState.metrics,
                            summaries = listOf(
                                DailyCollectionSummary("Today", uiState.orgId, uiState.metrics.todayCollectionsPaise, uiState.payments.size, 0L)
                            ),
                            auditLogs = uiState.auditLogs
                        )
                        AdminTab.SETTINGS -> AdminSettingsScreen(
                            themeMode = themeMode,
                            onThemeChange = onThemeChange,
                            onOpenCompatibility = { activeTab = AdminTab.COMPATIBILITY },
                            onSignOut = onSignOut
                        )
                    }
                }
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            if (!isExpanded) {
                NavigationBar {
                    listOf(AdminTab.DASHBOARD, AdminTab.CUSTOMERS, AdminTab.AGREEMENTS, AdminTab.PAYMENTS, AdminTab.SETTINGS).forEach { tab ->
                        NavigationBarItem(
                            selected = activeTab == tab && !uiState.showSaleWizard && uiState.selectedAgreement == null,
                            onClick = {
                                adminVm.toggleSaleWizard(false)
                                adminVm.selectAgreement(null)
                                activeTab = tab
                            },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = { Text(tab.label, maxLines = 1) }
                        )
                    }
                }
            }
        }
    ) { padding ->
        if (isExpanded) {
            Row(modifier = Modifier.fillMaxSize().padding(padding)) {
                NavigationRail {
                    AdminTab.entries.forEach { tab ->
                        NavigationRailItem(
                            selected = activeTab == tab && !uiState.showSaleWizard && uiState.selectedAgreement == null,
                            onClick = {
                                adminVm.toggleSaleWizard(false)
                                adminVm.selectAgreement(null)
                                activeTab = tab
                            },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = { Text(tab.label) }
                        )
                    }
                }
                Box(modifier = Modifier.weight(1f)) { content() }
            }
        } else {
            Box(modifier = Modifier.fillMaxSize().padding(padding)) { content() }
        }
    }

    uiState.inviteResult?.let { inv ->
        AlertDialog(
            onDismissRequest = adminVm::dismissInviteQr,
            title = { Text("Customer Account Invite QR") },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    QrCodeBitmapView(content = inv.qrPayload, sizeDp = 180.dp)
                    Text("Code: ${inv.inviteCode}", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Single-use link for customer account association only (no PII stored in QR, no OS management authority).",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = { TextButton(onClick = adminVm::dismissInviteQr) { Text("Done") } }
        )
    }
}

@Composable
private fun AdminDashboardContent(
    uiState: AdminDashboardState,
    onNewSale: () -> Unit,
    onGoPayments: () -> Unit
) {
    val m = uiState.metrics
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = EmiGuardSpacing.Lg),
        verticalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Sm)
    ) {
        item {
            Spacer(modifier = Modifier.height(EmiGuardSpacing.Md))
            Text("Shivam Electronics", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Text("Admin Dashboard", style = MaterialTheme.typography.headlineMedium)
            Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Sm)) {
                MetricCard("Total Financed", InrFormatter.formatPaise(m.totalFinancedPaise), modifier = Modifier.weight(1f))
                MetricCard("Outstanding", InrFormatter.formatPaise(m.totalOutstandingPaise), modifier = Modifier.weight(1f))
            }
            Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Sm)) {
                MetricCard("Active", m.activeAgreements.toString(), "${m.completedAgreements} completed", modifier = Modifier.weight(1f))
                MetricCard("Overdue", m.overdueAgreements.toString(), "Requires follow-up", modifier = Modifier.weight(1f))
            }
            Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Sm)) {
                Button(onClick = onNewSale, modifier = Modifier.weight(1f)) { Text("New EMI Sale") }
                OutlinedButton(onClick = onGoPayments, modifier = Modifier.weight(1f)) { Text("Collect EMI") }
            }
            Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
            CollectionTrendChart(
                labels = listOf("W1", "W2", "W3", "W4"),
                valuesPaise = listOf(m.todayCollectionsPaise / 4, m.todayCollectionsPaise / 2, m.todayCollectionsPaise / 3, m.todayCollectionsPaise)
            )
            Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
        }
    }
}

@Composable
private fun AdminSettingsScreen(
    themeMode: ThemeMode,
    onThemeChange: (ThemeMode) -> Unit,
    onOpenCompatibility: () -> Unit,
    onSignOut: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(EmiGuardSpacing.Lg),
        verticalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Md)
    ) {
        Text("Settings & Security", style = MaterialTheme.typography.headlineMedium)
        Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Column(modifier = Modifier.padding(EmiGuardSpacing.Md), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Appearance", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThemeMode.entries.forEach { mode ->
                        FilterChip(selected = themeMode == mode, onClick = { onThemeChange(mode) }, label = { Text(mode.name) })
                    }
                }
            }
        }
        Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Column(modifier = Modifier.padding(EmiGuardSpacing.Md), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Financing Provider Status", style = MaterialTheme.typography.titleMedium)
                Text("Mode: SIMULATED_ONLY (dev/staging)", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "Real OS restrictions enabled: ${DeviceRestrictionPolicy.REAL_RESTRICTIONS_ENABLED} (hard-disabled pending formal authorization & legal review).",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedButton(onClick = onOpenCompatibility, modifier = Modifier.fillMaxWidth()) {
                    Text("Open Device Compatibility & Safety")
                }
            }
        }
        OutlinedButton(onClick = onSignOut, modifier = Modifier.fillMaxWidth()) {
            Text("Sign Out & Clear Local Cache")
        }
    }
}
