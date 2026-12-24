package `in`.emiguard.admin

import android.net.Uri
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Assessment
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import com.google.firebase.FirebaseException
import com.google.firebase.auth.PhoneAuthCredential
import com.google.firebase.auth.PhoneAuthProvider
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import `in`.emiguard.core.common.AppResult
import `in`.emiguard.core.common.InrFormatter
import `in`.emiguard.core.database.UserPreferencesRepository
import `in`.emiguard.core.designsystem.components.BannerTone
import `in`.emiguard.core.designsystem.components.CollectionTrendChart
import `in`.emiguard.core.designsystem.components.InlineBanner
import `in`.emiguard.core.designsystem.components.MetricCard
import `in`.emiguard.core.designsystem.components.OfflineStatusBanner
import `in`.emiguard.core.designsystem.components.QrCodeBitmapView
import `in`.emiguard.core.designsystem.components.SectionHeader
import `in`.emiguard.core.designsystem.components.SkeletonList
import `in`.emiguard.core.designsystem.theme.EmiGuardSpacing
import `in`.emiguard.core.designsystem.theme.EmiGuardTheme
import `in`.emiguard.core.firebase.EmiGuardFirebaseGateway
import `in`.emiguard.core.firebase.PrivateUploadHandle
import `in`.emiguard.core.firebase.PrivateUploadState
import `in`.emiguard.core.model.Agreement
import `in`.emiguard.core.model.AgreementStatus
import `in`.emiguard.core.model.AuditLogEntry
import `in`.emiguard.core.model.Branch
import `in`.emiguard.core.model.CompatibilityRegistryEntry
import `in`.emiguard.core.model.Customer
import `in`.emiguard.core.model.CustomerDocumentRecord
import `in`.emiguard.core.model.CustomerInvitationResult
import `in`.emiguard.core.model.DailyCollectionSummary
import `in`.emiguard.core.model.DashboardMetrics
import `in`.emiguard.core.model.DeviceCapabilitySnapshot
import `in`.emiguard.core.model.DeviceItem
import `in`.emiguard.core.model.DisputeRecord
import `in`.emiguard.core.model.DocumentKind
import `in`.emiguard.core.model.Guarantor
import `in`.emiguard.core.model.Installment
import `in`.emiguard.core.model.PaymentMethod
import `in`.emiguard.core.model.PaymentRecord
import `in`.emiguard.core.model.PaymentStatus
import `in`.emiguard.core.model.Product
import `in`.emiguard.core.model.ProviderStatusInfo
import `in`.emiguard.core.model.StaffMembership
import `in`.emiguard.core.model.StaffRole
import `in`.emiguard.core.model.ThemeMode
import `in`.emiguard.core.network.NetworkMonitor
import `in`.emiguard.core.security.DeviceCompatibilityEngine
import `in`.emiguard.core.security.DeviceRestrictionPolicy
import `in`.emiguard.feature.agreements.AgreementDetailScreen
import `in`.emiguard.feature.agreements.AgreementsListScreen
import `in`.emiguard.feature.auth.AuthViewModel
import `in`.emiguard.feature.auth.EmailVerificationScreen
import `in`.emiguard.feature.auth.SessionVerificationStatus
import `in`.emiguard.feature.auth.SignInScreen
import `in`.emiguard.feature.compatibility.AdminDeviceHealthConsole
import `in`.emiguard.feature.compatibility.CompatibilityDashboardScreen
import `in`.emiguard.feature.customers.CustomerDetailScreen
import `in`.emiguard.feature.customers.CustomersListScreen
import `in`.emiguard.feature.inventory.InventoryScreen
import `in`.emiguard.feature.payments.PaymentsHistoryScreen
import `in`.emiguard.feature.reports.ReportsAndAuditScreen
import `in`.emiguard.feature.sales.NewSaleSubmission
import `in`.emiguard.feature.sales.NewSaleWizardScreen
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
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
    val products: List<Product> = emptyList(),
    val devices: List<DeviceItem> = emptyList(),
    val agreements: List<Agreement> = emptyList(),
    val payments: List<PaymentRecord> = emptyList(),
    val paymentsLimit: Long = 50L,
    val hasMorePayments: Boolean = false,
    val auditLogs: List<AuditLogEntry> = emptyList(),
    val dailySummaries: List<DailyCollectionSummary> = emptyList(),
    val branches: List<Branch> = emptyList(),
    val staffMembers: List<StaffMembership> = emptyList(),
    val disputes: List<DisputeRecord> = emptyList(),
    val compatibilityEntries: List<CompatibilityRegistryEntry> = emptyList(),
    val localDeviceSnapshot: DeviceCapabilitySnapshot? = null,
    val selectedCustomer: Customer? = null,
    val selectedCustomerGuarantors: List<Guarantor> = emptyList(),
    val selectedCustomerDocuments: List<CustomerDocumentRecord> = emptyList(),
    val uploadState: PrivateUploadState = PrivateUploadState.Idle,
    val selectedAgreement: Agreement? = null,
    val selectedInstallments: List<Installment> = emptyList(),
    val selectedProviderStatus: ProviderStatusInfo? = null,
    val inviteResult: CustomerInvitationResult? = null,
    val staffInviteCode: String? = null,
    val staffInviteExpiresAt: String? = null,
    val isCreatingOrg: Boolean = false,
    val statusMessage: String? = null,
    val showSaleWizard: Boolean = false,
    val isLoading: Boolean = false,
    val loadError: String? = null
) {
    val metrics: DashboardMetrics
        get() {
            val todayKey = LocalDate.now().toString()
            val monthPrefix = todayKey.take(7)
            val verifiedPayments = payments.filter { it.status == PaymentStatus.VERIFIED }
            val todayFromSummaries = dailySummaries.firstOrNull { it.dateKey == todayKey }?.totalCollectedPaise
            val monthFromSummaries = dailySummaries
                .filter { it.dateKey.startsWith(monthPrefix) }
                .sumOf { it.totalCollectedPaise }
            val todayPaise = todayFromSummaries
                ?: verifiedPayments.filter { it.recordedAt.startsWith(todayKey) }.sumOf { it.amountPaise }
            val monthPaise = if (dailySummaries.any { it.dateKey.startsWith(monthPrefix) }) {
                monthFromSummaries
            } else {
                verifiedPayments.filter { it.recordedAt.startsWith(monthPrefix) }.sumOf { it.amountPaise }
            }
            return DashboardMetrics(
                totalFinancedPaise = agreements.sumOf { it.totalRepaymentPaise },
                totalOutstandingPaise = agreements.sumOf { it.outstandingPaise },
                todayCollectionsPaise = todayPaise,
                monthlyCollectionsPaise = monthPaise,
                activeAgreements = agreements.count { it.status == AgreementStatus.ACTIVE },
                overdueAgreements = agreements.count { it.status == AgreementStatus.OVERDUE },
                completedAgreements = agreements.count { it.status == AgreementStatus.COMPLETED }
            )
        }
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
    private var activeUploadHandle: PrivateUploadHandle? = null
    private var lastUploadRetryAction: (() -> Unit)? = null

    fun setActiveTenant(orgId: String, branchId: String? = null) {
        val cleanOrg = orgId.trim().lowercase().ifBlank { return }
        val cleanBranch = branchId?.trim()?.ifBlank { null } ?: "$cleanOrg-main"
        _state.update { it.copy(orgId = cleanOrg, branchId = cleanBranch, selectedCustomer = null, selectedAgreement = null, paymentsLimit = 50L) }
        viewModelScope.launch { prefs.setActiveTenant(cleanOrg, cleanBranch) }
        refreshAll()
    }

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
        val payLimit = _state.value.paymentsLimit
        runLocalCompatibilityCheck()
        _state.update { it.copy(isLoading = true, loadError = null) }
        viewModelScope.launch {
            val prev = _state.value
            val errors = mutableListOf<String>()

            val (custRes, prodsRes, devsRes, agrsRes, paysRes, logsRes, summariesRes, branchesRes, staffRes, disputesRes, compatRes) =
                coroutineScope {
                    val custD = async { gateway.listCustomers(orgId) }
                    val prodsD = async { gateway.listProducts(orgId) }
                    val devsD = async { gateway.listDevices(orgId) }
                    val agrsD = async { gateway.listAgreements(orgId) }
                    val paysD = async { gateway.listPayments(orgId, limitCount = payLimit) }
                    val logsD = async { gateway.listAuditLogs(orgId) }
                    val summariesD = async { gateway.listDailyCollectionSummaries(orgId) }
                    val branchesD = async { gateway.listBranches(orgId) }
                    val staffD = async { gateway.listStaffMembers(orgId) }
                    val disputesD = async { gateway.listDisputes(orgId) }
                    val compatD = async { gateway.listCompatibilityRegistry(orgId) }
                    AdminRefreshBundle(
                        custD.await(), prodsD.await(), devsD.await(), agrsD.await(),
                        paysD.await(), logsD.await(), summariesD.await(), branchesD.await(),
                        staffD.await(), disputesD.await(), compatD.await()
                    )
                }

            fun <T> unwrap(name: String, res: AppResult<List<T>>, fallback: List<T>): List<T> =
                when (res) {
                    is AppResult.Success -> res.data
                    is AppResult.Error -> {
                        errors.add("$name: ${res.message}")
                        fallback
                    }
                }

            val cust = unwrap("customers", custRes, prev.customers)
            val prods = unwrap("products", prodsRes, prev.products)
            val devs = unwrap("devices", devsRes, prev.devices)
            val agrs = unwrap("agreements", agrsRes, prev.agreements)
            val pays = unwrap("payments", paysRes, prev.payments)
            val logs = unwrap("audit logs", logsRes, prev.auditLogs)
            val summaries = unwrap("summaries", summariesRes, prev.dailySummaries)
            val branches = unwrap("branches", branchesRes, prev.branches)
            val staff = unwrap("staff", staffRes, prev.staffMembers)
            val disputes = unwrap("disputes", disputesRes, prev.disputes)
            val compat = unwrap("compatibility", compatRes, prev.compatibilityEntries)

            if (errors.isEmpty() && (cust.isNotEmpty() || agrs.isNotEmpty() || pays.isNotEmpty())) {
                prefs.updateLastSync(Instant.now().toString().take(16).replace('T', ' '))
            }
            val loadErrorMsg = when {
                errors.isEmpty() -> null
                errors.size == 1 -> "Sync warning — ${errors.first()}"
                else -> "Sync warning — ${errors.size} data sources failed (${errors.first()})"
            }
            _state.update {
                it.copy(
                    customers = cust,
                    products = prods,
                    devices = devs,
                    agreements = agrs,
                    payments = pays,
                    hasMorePayments = pays.size.toLong() >= payLimit,
                    auditLogs = logs,
                    dailySummaries = summaries,
                    branches = branches,
                    staffMembers = staff,
                    disputes = disputes,
                    compatibilityEntries = compat,
                    isLoading = false,
                    loadError = loadErrorMsg
                )
            }
        }
    }

    private data class AdminRefreshBundle(
        val cust: AppResult<List<Customer>>,
        val prods: AppResult<List<Product>>,
        val devs: AppResult<List<DeviceItem>>,
        val agrs: AppResult<List<Agreement>>,
        val pays: AppResult<List<PaymentRecord>>,
        val logs: AppResult<List<AuditLogEntry>>,
        val summaries: AppResult<List<DailyCollectionSummary>>,
        val branches: AppResult<List<Branch>>,
        val staff: AppResult<List<StaffMembership>>,
        val disputes: AppResult<List<DisputeRecord>>,
        val compat: AppResult<List<CompatibilityRegistryEntry>>
    )

    fun loadMorePayments() {
        val nextLimit = (_state.value.paymentsLimit + 50L).coerceAtMost(500L)
        _state.update { it.copy(paymentsLimit = nextLimit) }
        refreshAll()
    }

    fun selectCustomer(customer: Customer?) {
        _state.update {
            it.copy(
                selectedCustomer = customer,
                selectedCustomerGuarantors = emptyList(),
                selectedCustomerDocuments = emptyList()
            )
        }
        if (customer != null) {
            viewModelScope.launch {
                val guarantors = (gateway.listGuarantors(_state.value.orgId, customer.customerId) as? AppResult.Success)?.data ?: emptyList()
                val docs = (gateway.listCustomerDocuments(_state.value.orgId, customer.customerId) as? AppResult.Success)?.data ?: emptyList()
                _state.update { it.copy(selectedCustomerGuarantors = guarantors, selectedCustomerDocuments = docs) }
            }
        }
    }

    fun addGuarantor(fullName: String, phone: String, relationship: String, consentCaptured: Boolean) {
        val customer = _state.value.selectedCustomer ?: return
        viewModelScope.launch {
            val res = gateway.callAddGuarantor(
                orgId = _state.value.orgId,
                customerId = customer.customerId,
                fullName = fullName,
                phone = phone,
                relationship = relationship,
                consentCaptured = consentCaptured
            )
            _state.update {
                it.copy(statusMessage = if (res is AppResult.Success) "Guarantor saved." else (res as AppResult.Error).message)
            }
            if (res is AppResult.Success) selectCustomer(customer)
        }
    }

    fun registerCustomerDocument(kind: String, fileName: String, storagePath: String, mimeType: String = "application/pdf") {
        val customer = _state.value.selectedCustomer ?: return
        viewModelScope.launch {
            val res = gateway.callRegisterCustomerDocument(
                orgId = _state.value.orgId,
                customerId = customer.customerId,
                kind = kind,
                fileName = fileName,
                storagePath = storagePath,
                mimeType = mimeType
            )
            _state.update {
                it.copy(
                    statusMessage = if (res is AppResult.Success) "Document uploaded & registered privately." else (res as AppResult.Error).message
                )
            }
            if (res is AppResult.Success) selectCustomer(customer)
        }
    }

    fun uploadCustomerDocumentUri(
        docKind: String,
        folder: String,
        fileName: String,
        mimeType: String,
        sizeBytes: Long,
        uri: Uri
    ) {
        val customer = _state.value.selectedCustomer ?: return
        lastUploadRetryAction = {
            uploadCustomerDocumentUri(docKind, folder, fileName, mimeType, sizeBytes, uri)
        }
        activeUploadHandle = gateway.uploadPrivateCustomerFile(
            orgId = _state.value.orgId,
            customerId = customer.customerId,
            folder = folder,
            fileName = fileName,
            contentType = mimeType,
            fileSizeBytes = sizeBytes,
            sourceUri = uri,
            onStateChange = { newState ->
                _state.update { it.copy(uploadState = newState) }
                if (newState is PrivateUploadState.Completed) {
                    activeUploadHandle = null
                    registerCustomerDocument(docKind, newState.fileName, newState.storagePath, newState.contentType)
                } else if (newState is PrivateUploadState.Failed || newState is PrivateUploadState.Cancelled) {
                    activeUploadHandle = null
                }
            }
        )
    }

    fun uploadCustomerSignatureBytes(fileName: String, pngBytes: ByteArray) {
        uploadCustomerImageBytes("SIGNATURE", "signatures", fileName, "image/png", pngBytes)
    }

    fun uploadCustomerImageBytes(
        docKind: String,
        folder: String,
        fileName: String,
        contentType: String,
        imageBytes: ByteArray
    ) {
        val customer = _state.value.selectedCustomer ?: return
        lastUploadRetryAction = {
            uploadCustomerImageBytes(docKind, folder, fileName, contentType, imageBytes)
        }
        activeUploadHandle = gateway.uploadPrivateCustomerFile(
            orgId = _state.value.orgId,
            customerId = customer.customerId,
            folder = folder,
            fileName = fileName,
            contentType = contentType,
            fileSizeBytes = imageBytes.size.toLong(),
            sourceBytes = imageBytes,
            onStateChange = { newState ->
                _state.update { it.copy(uploadState = newState) }
                if (newState is PrivateUploadState.Completed) {
                    activeUploadHandle = null
                    registerCustomerDocument(docKind, newState.fileName, newState.storagePath, contentType)
                } else if (newState is PrivateUploadState.Failed || newState is PrivateUploadState.Cancelled) {
                    activeUploadHandle = null
                }
            }
        )
    }

    fun cancelCustomerUpload() {
        activeUploadHandle?.cancel()
        activeUploadHandle = null
    }

    fun retryCustomerUpload() {
        lastUploadRetryAction?.invoke()
    }

    fun selectAgreement(agreement: Agreement?) {
        _state.update {
            it.copy(
                selectedAgreement = agreement,
                selectedInstallments = emptyList(),
                selectedProviderStatus = null
            )
        }
        if (agreement != null) {
            viewModelScope.launch {
                val (instRes, provRes) = coroutineScope {
                    val iD = async { gateway.listInstallments(_state.value.orgId, agreement.agreementId) }
                    val pD = async { gateway.getFinancingProviderRecord(_state.value.orgId, agreement.agreementId) }
                    iD.await() to pD.await()
                }
                _state.update {
                    it.copy(
                        selectedInstallments = (instRes as? AppResult.Success)?.data ?: emptyList(),
                        selectedProviderStatus = (provRes as? AppResult.Success)?.data
                    )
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

    fun registerDevice(
        brand: String,
        model: String,
        imei1: String,
        priceRupees: Long,
        imei2: String? = null,
        serialNumber: String? = null
    ) {
        viewModelScope.launch {
            val slug = "${brand.trim()}-${model.trim()}"
                .lowercase()
                .replace(Regex("[^a-z0-9]+"), "-")
                .trim('-')
                .take(48)
                .ifBlank { "device-model" }
            val pricePaise = priceRupees.coerceAtLeast(1L) * 100L
            val payload = hashMapOf<String, Any>(
                "organizationId" to _state.value.orgId,
                "branchId" to _state.value.branchId,
                "productId" to "prod-$slug",
                "category" to "SMARTPHONE",
                "brand" to brand.trim(),
                "modelName" to model.trim(),
                "purchasePricePaise" to pricePaise,
                "sellingPricePaise" to pricePaise
            )
            if (imei1.isNotBlank()) payload["imei1"] = imei1.trim()
            if (!imei2.isNullOrBlank()) payload["imei2"] = imei2.trim()
            if (!serialNumber.isNullOrBlank()) payload["serialNumber"] = serialNumber.trim()
            val res = gateway.callRegisterProductAndDevice(payload)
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

    fun reversePaymentWithKey(paymentId: String, reason: String, idempotencyKey: String) {
        viewModelScope.launch {
            val res = gateway.callReversePayment(_state.value.orgId, paymentId, reason, idempotencyKey)
            _state.update {
                it.copy(statusMessage = if (res is AppResult.Success) "Payment reversed & logged." else (res as AppResult.Error).message)
            }
            refreshAll()
        }
    }

    fun reversePayment(paymentId: String, reason: String) {
        reversePaymentWithKey(paymentId, reason, "rev_${UUID.randomUUID().toString().replace("-", "").take(16)}")
    }

    fun resolveDispute(dispute: DisputeRecord, resolutionNote: String) {
        viewModelScope.launch {
            val res = gateway.callResolveDispute(_state.value.orgId, dispute.agreementId, dispute.disputeId, resolutionNote)
            _state.update {
                it.copy(statusMessage = if (res is AppResult.Success) "Dispute resolved and logged." else (res as AppResult.Error).message)
            }
            refreshAll()
        }
    }

    fun saveOnboardingDraft(json: String) {
        viewModelScope.launch { prefs.setOnboardingDraftJson(json) }
    }

    fun createOrganization(orgId: String, name: String, gstin: String) {
        viewModelScope.launch {
            val cleanOrg = orgId.trim().lowercase()
            val res = gateway.callCreateOrganization(
                organizationId = cleanOrg,
                name = name.trim(),
                gstin = gstin.trim(),
                mainBranchName = "${name.trim()} — Main Branch",
                mainBranchCode = "MAIN",
                address = "Main Showroom"
            )
            _state.update {
                it.copy(statusMessage = if (res is AppResult.Success) "Organization created." else (res as AppResult.Error).message)
            }
            if (res is AppResult.Success) setActiveTenant(cleanOrg)
        }
    }

    fun createOrganizationFromWizard(
        draft: ShopOnboardingDraft,
        onCreated: (String, String) -> Unit
    ) {
        viewModelScope.launch {
            _state.update { it.copy(isCreatingOrg = true, statusMessage = null) }
            val cleanOrg = draft.orgSlug.trim().lowercase()
            val res = gateway.callCreateOrganization(
                organizationId = cleanOrg,
                name = draft.shopName.trim(),
                ownerName = draft.ownerName.trim(),
                gstin = draft.gstin.trim(),
                supportPhone = draft.mobile.trim(),
                supportEmail = draft.email.trim(),
                mainBranchName = draft.branchName.trim(),
                mainBranchCode = draft.branchCode.trim().uppercase(),
                address = draft.address.trim(),
                city = draft.city.trim(),
                state = draft.state.trim(),
                pinCode = draft.pinCode.trim(),
                upiId = draft.upiId.trim(),
                shopLogoUrl = draft.shopLogoUrl.trim(),
                idempotencyKey = draft.idempotencyKey
            )
            when (res) {
                is AppResult.Error -> {
                    _state.update { it.copy(isCreatingOrg = false, statusMessage = res.message) }
                }
                is AppResult.Success -> {
                    val createdBranch = res.data["branchId"] as? String ?: "$cleanOrg-main"
                    prefs.clearOnboardingDraft()
                    setActiveTenant(cleanOrg, createdBranch)
                    _state.update {
                        it.copy(
                            isCreatingOrg = false,
                            statusMessage = "Shop registered and OWNER access verified."
                        )
                    }
                    onCreated(cleanOrg, createdBranch)
                }
            }
        }
    }

    fun createBranch(branchId: String, name: String, code: String, address: String) {
        viewModelScope.launch {
            val res = gateway.callCreateBranch(_state.value.orgId, branchId.trim(), name.trim(), code.trim(), address.trim())
            _state.update {
                it.copy(statusMessage = if (res is AppResult.Success) "Branch created." else (res as AppResult.Error).message)
            }
            refreshAll()
        }
    }

    fun inviteOrUpdateStaff(targetUid: String, displayName: String, role: StaffRole, status: String) {
        viewModelScope.launch {
            val res = gateway.callInviteOrUpdateStaff(
                orgId = _state.value.orgId,
                targetUid = targetUid.trim(),
                role = role,
                status = status,
                displayName = displayName.trim().ifBlank { targetUid.trim() },
                branchIds = listOf(_state.value.branchId)
            )
            _state.update {
                it.copy(statusMessage = if (res is AppResult.Success) "Staff membership updated." else (res as AppResult.Error).message)
            }
            refreshAll()
        }
    }

    fun createStaffInvitation(role: StaffRole, intendedEmail: String, displayName: String, ttlHours: Int) {
        viewModelScope.launch {
            val res = gateway.callCreateStaffInvitation(
                orgId = _state.value.orgId,
                role = role,
                branchIds = listOf(_state.value.branchId),
                intendedEmail = intendedEmail,
                displayName = displayName,
                ttlHours = ttlHours
            )
            when (res) {
                is AppResult.Error -> _state.update { it.copy(statusMessage = res.message) }
                is AppResult.Success -> _state.update {
                    it.copy(
                        staffInviteCode = res.data["inviteCode"] as? String,
                        staffInviteExpiresAt = res.data["expiresAt"] as? String,
                        statusMessage = "One-time staff invite generated. Share securely."
                    )
                }
            }
        }
    }

    fun dismissStaffInvite() {
        _state.update { it.copy(staffInviteCode = null, staffInviteExpiresAt = null) }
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

    fun generateReceiptPdf(payment: PaymentRecord) {
        viewModelScope.launch {
            val res = gateway.callGenerateDocument(
                _state.value.orgId,
                payment.agreementId,
                DocumentKind.PAYMENT_RECEIPT,
                paymentId = payment.paymentId
            )
            _state.update {
                it.copy(statusMessage = if (res is AppResult.Success) "Receipt PDF generated in private Storage." else (res as AppResult.Error).message)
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
            if (BuildConfig.IS_DEMO_MODE) {
                AdminDemoEntry()
                return@setContent
            }
            val authVm: AuthViewModel = hiltViewModel()
            val adminVm: AdminMainViewModel = hiltViewModel()
            val authState by authVm.state.collectAsState()
            val uiState by adminVm.state.collectAsState()
            val themeMode by adminVm.prefs.themeMode.collectAsState(initial = ThemeMode.SYSTEM)
            val savedOrgId by adminVm.prefs.activeOrgId.collectAsState(initial = "shivam-electronics")
            val savedBranchId by adminVm.prefs.activeBranchId.collectAsState(initial = "shivam-electronics-main")
            val isOnline by adminVm.networkMonitor.observeIsOnline().collectAsState(initial = true)
            val lastSync by adminVm.prefs.lastSyncIso.collectAsState(initial = "Never")
            val widthSizeClass = calculateWindowSizeClass(this).widthSizeClass

            val sendPhoneOtp: (String) -> Unit = { phone ->
                authVm.setOtpSending()
                val options = authVm.createPhoneAuthOptions(
                    phoneNumberE164 = phone,
                    activity = this,
                    callbacks = object : PhoneAuthProvider.OnVerificationStateChangedCallbacks() {
                        override fun onVerificationCompleted(credential: PhoneAuthCredential) {
                            authVm.signInWithPhoneCredential(credential, requireStaffRole = true)
                        }

                        override fun onVerificationFailed(e: FirebaseException) {
                            authVm.onOtpError(e.message ?: "Phone verification failed.")
                        }

                        override fun onCodeSent(verificationId: String, token: PhoneAuthProvider.ForceResendingToken) {
                            authVm.onOtpCodeSent(verificationId)
                        }
                    }
                )
                PhoneAuthProvider.verifyPhoneNumber(options)
            }

            val onboardingDraftJson by adminVm.prefs.onboardingDraftJson.collectAsState(initial = "")

            EmiGuardTheme(themeMode = themeMode) {
                when {
                    !authState.isSignedIn -> {
                        SignInScreen(
                            appTitle = "EMIGuard Admin",
                            subtitle = "Retailer Staff & Owner Console",
                            uiState = authState,
                            showCustomerOnboarding = false,
                            onEmailSignIn = { e, p -> authVm.signInWithEmail(e, p, requireStaffRole = true) },
                            onEmailRegister = { n, e, p, c ->
                                authVm.registerWithEmail(n, e, p, c, requireStaffRole = true)
                            },
                            onForgotPassword = authVm::sendPasswordReset,
                            onRedeemInvite = { _, _, _ -> },
                            onSendPhoneOtp = sendPhoneOtp,
                            onVerifyPhoneOtp = { code -> authVm.verifyOtpCode(code, requireStaffRole = true) }
                        )
                    }
                    authState.verificationStatus == SessionVerificationStatus.EMAIL_VERIFICATION_REQUIRED -> {
                        EmailVerificationScreen(
                            email = authState.userEmail,
                            isLoading = authState.isLoading,
                            errorMessage = authState.errorMessage,
                            infoMessage = authState.infoMessage,
                            onCheckVerified = { authVm.checkEmailVerifiedAndProceed(requireStaffRole = true) },
                            onResendEmail = authVm::resendVerificationEmail,
                            onSignOut = authVm::signOut
                        )
                    }
                    authState.verificationStatus == SessionVerificationStatus.ONBOARDING_REQUIRED -> {
                        ShopOnboardingScreen(
                            authState = authState,
                            savedDraftJson = onboardingDraftJson,
                            isSubmitting = uiState.isCreatingOrg,
                            statusMessage = uiState.statusMessage,
                            onSaveDraft = adminVm::saveOnboardingDraft,
                            onSubmitOrganization = { draft ->
                                adminVm.createOrganizationFromWizard(draft) { createdOrg, _ ->
                                    authVm.verifyCurrentSession(requireStaffRole = true, orgId = createdOrg)
                                }
                            },
                            onAcceptStaffInvite = { orgId, code ->
                                authVm.acceptStaffInvitation(orgId, code) { acceptedOrg, branch ->
                                    adminVm.setActiveTenant(acceptedOrg, branch)
                                }
                            },
                            onSignOut = authVm::signOut
                        )
                    }
                    else -> {
                        LaunchedEffect(authState.userUid, savedOrgId, savedBranchId) {
                            adminVm.setActiveTenant(savedOrgId, savedBranchId)
                            authVm.verifyCurrentSession(requireStaffRole = true, orgId = savedOrgId)
                        }
                        val isSessionAuthorized = authState.verificationStatus == SessionVerificationStatus.AUTHORIZED
                        val role = authState.membership?.role
                        AdminShell(
                            isExpanded = widthSizeClass != WindowWidthSizeClass.Compact,
                            currentStaffUid = authState.userUid ?: "",
                            isOnline = isOnline,
                            lastSync = lastSync,
                            uiState = uiState,
                            isSessionAuthorized = isSessionAuthorized,
                            canReverse = isSessionAuthorized && role?.canReversePayment() == true,
                            canManageStaff = isSessionAuthorized && role?.canManageStaff() == true,
                            canManageDisputes = isSessionAuthorized && role?.canManageDisputes() == true,
                            themeMode = themeMode,
                            onThemeChange = adminVm::setTheme,
                            onSwitchOrg = { newOrg ->
                                adminVm.setActiveTenant(newOrg)
                                authVm.switchOrganization(newOrg, requireStaffRole = true)
                            },
                            onSignOut = authVm::signOut,
                            adminVm = adminVm
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AdminShell(
    isExpanded: Boolean,
    currentStaffUid: String,
    isOnline: Boolean,
    lastSync: String,
    uiState: AdminDashboardState,
    isSessionAuthorized: Boolean,
    canReverse: Boolean,
    canManageStaff: Boolean,
    canManageDisputes: Boolean,
    themeMode: ThemeMode,
    onThemeChange: (ThemeMode) -> Unit,
    onSwitchOrg: (String) -> Unit,
    onSignOut: () -> Unit,
    adminVm: AdminMainViewModel
) {
    var activeTab by remember { mutableStateOf(AdminTab.DASHBOARD) }
    var showMoreSheet by remember { mutableStateOf(false) }
    var showHealthConsole by remember { mutableStateOf(false) }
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
            uiState.loadError?.let { err ->
                InlineBanner(
                    message = err,
                    tone = BannerTone.DANGER,
                    actionLabel = "Retry",
                    onAction = adminVm::refreshAll,
                    modifier = Modifier.padding(horizontal = EmiGuardSpacing.Lg, vertical = 4.dp)
                )
            }
            if (!isSessionAuthorized) {
                InlineBanner(
                    message = "Session verification pending/limited. Privileged actions stay paused until authorized.",
                    tone = BannerTone.WARNING,
                    modifier = Modifier.padding(horizontal = EmiGuardSpacing.Lg, vertical = 4.dp)
                )
            }
            Box(modifier = Modifier.weight(1f)) {
                if (uiState.showSaleWizard) {
                    NewSaleWizardScreen(
                        customers = uiState.customers,
                        devices = uiState.devices,
                        onSubmitSale = adminVm::createSale,
                        productPricesById = uiState.products.associate { it.productId to it.sellingPricePaise },
                        products = uiState.products
                    )
                } else if (uiState.selectedAgreement != null) {
                    val selAgr = uiState.selectedAgreement
                    AgreementDetailScreen(
                        agreement = selAgr,
                        installments = uiState.selectedInstallments,
                        isAdmin = true,
                        onCollectPayment = {
                            adminVm.selectAgreement(null)
                            activeTab = AdminTab.PAYMENTS
                        },
                        onGenerateInviteQr = { adminVm.generateInviteQr(selAgr) },
                        onDownloadPdf = { adminVm.generatePdf(selAgr) },
                        device = uiState.devices.firstOrNull { it.deviceId == selAgr.deviceId },
                        customer = uiState.customers.firstOrNull { it.customerId == selAgr.customerId },
                        providerStatus = uiState.selectedProviderStatus,
                        auditLogs = uiState.auditLogs,
                        onRefreshStatus = { adminVm.selectAgreement(selAgr) }
                    )
                } else if (uiState.selectedCustomer != null) {
                    val cust = uiState.selectedCustomer
                    CustomerDetailScreen(
                        customer = cust,
                        agreements = uiState.agreements.filter { it.customerId == cust.customerId },
                        guarantors = uiState.selectedCustomerGuarantors,
                        documents = uiState.selectedCustomerDocuments,
                        onBack = { adminVm.selectCustomer(null) },
                        onSelectAgreement = { agr ->
                            adminVm.selectCustomer(null)
                            adminVm.selectAgreement(agr)
                        },
                        onAddGuarantor = adminVm::addGuarantor,
                        onRegisterDocument = { kind, fileName, path -> adminVm.registerCustomerDocument(kind, fileName, path) },
                        uploadState = uiState.uploadState,
                        onUploadDocumentUri = adminVm::uploadCustomerDocumentUri,
                        onUploadSignatureBytes = adminVm::uploadCustomerSignatureBytes,
                        onUploadImageBytes = adminVm::uploadCustomerImageBytes,
                        onCancelUpload = adminVm::cancelCustomerUpload,
                        onRetryUpload = adminVm::retryCustomerUpload
                    )
                } else {
                    when (activeTab) {
                        AdminTab.DASHBOARD -> AdminDashboardContent(
                            uiState = uiState,
                            canManageDisputes = canManageDisputes,
                            onNewSale = { adminVm.toggleSaleWizard(true) },
                            onGoPayments = { activeTab = AdminTab.PAYMENTS },
                            onOpenInventory = { activeTab = AdminTab.INVENTORY },
                            onResolveDispute = adminVm::resolveDispute
                        )
                        AdminTab.CUSTOMERS -> CustomersListScreen(
                            customers = uiState.customers,
                            onAddCustomer = adminVm::addCustomer,
                            onSelectCustomer = adminVm::selectCustomer
                        )
                        AdminTab.INVENTORY -> InventoryScreen(
                            devices = uiState.devices,
                            onRegisterDevice = { brand, model, imei1, price, imei2, serial ->
                                adminVm.registerDevice(brand, model, imei1, price, imei2, serial)
                            }
                        )
                        AdminTab.AGREEMENTS -> AgreementsListScreen(
                            agreements = uiState.agreements,
                            onSelectAgreement = adminVm::selectAgreement
                        )
                        AdminTab.PAYMENTS -> PaymentsHistoryScreen(
                            payments = uiState.payments,
                            isAdmin = isSessionAuthorized,
                            canReverse = canReverse,
                            onRecordPayment = adminVm::recordPayment,
                            onReversePayment = adminVm::reversePayment,
                            agreements = uiState.agreements,
                            onReversePaymentWithKey = adminVm::reversePaymentWithKey,
                            onDownloadReceipt = adminVm::generateReceiptPdf,
                            hasMorePayments = uiState.hasMorePayments,
                            onLoadMore = adminVm::loadMorePayments
                        )
                        AdminTab.COMPATIBILITY -> Column(modifier = Modifier.fillMaxSize()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = EmiGuardSpacing.Lg, vertical = EmiGuardSpacing.Sm),
                                horizontalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Sm)
                            ) {
                                FilterChip(
                                    selected = !showHealthConsole,
                                    onClick = { showHealthConsole = false },
                                    label = { Text("Compatibility") }
                                )
                                FilterChip(
                                    selected = showHealthConsole,
                                    onClick = { showHealthConsole = true },
                                    label = { Text("Health & Controls") }
                                )
                            }
                            if (showHealthConsole) {
                                AdminDeviceHealthConsole(
                                    currentStaffUid = currentStaffUid,
                                    healthSnapshots = emptyList(),
                                    pendingApprovals = emptyList(),
                                    notices = emptyList(),
                                    alerts = emptyList(),
                                    restoreSlaCountdownMinutes = null,
                                    onRequestFullRestriction = { _, _ -> },
                                    onApproveFullRestriction = { _ -> },
                                    onRejectFullRestriction = { _ -> },
                                    onUnlockDevice = { _ -> },
                                    onReleaseDevice = { _ -> }
                                )
                            } else {
                                CompatibilityDashboardScreen(
                                    localDeviceSnapshot = uiState.localDeviceSnapshot,
                                    registryEntries = uiState.compatibilityEntries,
                                    onRefreshRegistry = adminVm::refreshAll,
                                    onRunLocalSelfCheck = adminVm::runLocalCompatibilityCheck
                                )
                            }
                        }
                        AdminTab.REPORTS -> ReportsAndAuditScreen(
                            metrics = uiState.metrics,
                            summaries = uiState.dailySummaries.ifEmpty {
                                listOf(
                                    DailyCollectionSummary(
                                        dateKey = LocalDate.now().toString(),
                                        organizationId = uiState.orgId,
                                        totalCollectedPaise = uiState.metrics.todayCollectionsPaise,
                                        paymentCount = uiState.payments.count { it.status == PaymentStatus.VERIFIED },
                                        reversalPaise = uiState.payments.filter { it.status == PaymentStatus.REVERSED }.sumOf { it.amountPaise }
                                    )
                                )
                            },
                            auditLogs = uiState.auditLogs
                        )
                        AdminTab.SETTINGS -> AdminSettingsScreen(
                            uiState = uiState,
                            canManageStaff = canManageStaff,
                            themeMode = themeMode,
                            onThemeChange = onThemeChange,
                            onOpenCompatibility = { activeTab = AdminTab.COMPATIBILITY },
                            onSwitchOrg = onSwitchOrg,
                            onCreateOrganization = adminVm::createOrganization,
                            onCreateBranch = adminVm::createBranch,
                            onInviteOrUpdateStaff = adminVm::inviteOrUpdateStaff,
                            onCreateStaffInvite = adminVm::createStaffInvitation,
                            onDismissStaffInvite = adminVm::dismissStaffInvite,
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
                    listOf(AdminTab.DASHBOARD, AdminTab.CUSTOMERS, AdminTab.AGREEMENTS, AdminTab.PAYMENTS).forEach { tab ->
                        NavigationBarItem(
                            selected = activeTab == tab && !uiState.showSaleWizard && uiState.selectedAgreement == null && uiState.selectedCustomer == null,
                            onClick = {
                                adminVm.toggleSaleWizard(false)
                                adminVm.selectAgreement(null)
                                adminVm.selectCustomer(null)
                                activeTab = tab
                            },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = { Text(tab.label, maxLines = 1) }
                        )
                    }
                    val moreSelected = activeTab in setOf(AdminTab.INVENTORY, AdminTab.REPORTS, AdminTab.COMPATIBILITY, AdminTab.SETTINGS)
                    NavigationBarItem(
                        selected = moreSelected,
                        onClick = { showMoreSheet = true },
                        icon = { Icon(Icons.Outlined.MoreHoriz, contentDescription = "More") },
                        label = { Text("More", maxLines = 1) }
                    )
                }
            }
        }
    ) { padding ->
        if (isExpanded) {
            Row(modifier = Modifier.fillMaxSize().padding(padding)) {
                NavigationRail {
                    AdminTab.entries.forEach { tab ->
                        NavigationRailItem(
                            selected = activeTab == tab && !uiState.showSaleWizard && uiState.selectedAgreement == null && uiState.selectedCustomer == null,
                            onClick = {
                                adminVm.toggleSaleWizard(false)
                                adminVm.selectAgreement(null)
                                adminVm.selectCustomer(null)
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

    if (showMoreSheet) {
        ModalBottomSheet(onDismissRequest = { showMoreSheet = false }) {
            Column(modifier = Modifier.padding(bottom = EmiGuardSpacing.Lg)) {
                listOf(AdminTab.INVENTORY, AdminTab.REPORTS, AdminTab.COMPATIBILITY, AdminTab.SETTINGS).forEach { tab ->
                    androidx.compose.material3.Surface(
                        onClick = {
                            adminVm.toggleSaleWizard(false)
                            adminVm.selectAgreement(null)
                            adminVm.selectCustomer(null)
                            activeTab = tab
                            showMoreSheet = false
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        ListItem(
                            headlineContent = { Text(tab.label) },
                            leadingContent = { Icon(tab.icon, contentDescription = tab.label) }
                        )
                    }
                }
            }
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
    canManageDisputes: Boolean,
    onNewSale: () -> Unit,
    onGoPayments: () -> Unit,
    onOpenInventory: () -> Unit,
    onResolveDispute: (DisputeRecord, String) -> Unit
) {
    val m = uiState.metrics
    val openDisputes = remember(uiState.disputes) { uiState.disputes.filter { it.status == "OPEN" } }
    var resolveTarget by remember { mutableStateOf<DisputeRecord?>(null) }

    val chartLabels = remember(uiState.dailySummaries) {
        if (uiState.dailySummaries.isNotEmpty()) {
            uiState.dailySummaries.takeLast(7).map { it.dateKey.takeLast(5) }
        } else {
            listOf(LocalDate.now().toString().takeLast(5))
        }
    }
    val chartValues = remember(uiState.dailySummaries, m.todayCollectionsPaise) {
        if (uiState.dailySummaries.isNotEmpty()) {
            uiState.dailySummaries.takeLast(7).map { it.totalCollectedPaise }
        } else {
            listOf(m.todayCollectionsPaise)
        }
    }

    if (uiState.isLoading && uiState.agreements.isEmpty() && uiState.customers.isEmpty()) {
        SkeletonList(count = 5)
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = EmiGuardSpacing.Lg),
        verticalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Sm)
    ) {
        item {
            Spacer(modifier = Modifier.height(EmiGuardSpacing.Md))
            Text("${uiState.orgId} • ${uiState.branchId}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Text("Admin Dashboard", style = MaterialTheme.typography.headlineMedium)
            Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
            SectionHeader(title = "Portfolio Overview")
            Spacer(modifier = Modifier.height(EmiGuardSpacing.Xs))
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
                MetricCard("Today", InrFormatter.formatPaise(m.todayCollectionsPaise), "Net verified", modifier = Modifier.weight(1f))
                MetricCard("This Month", InrFormatter.formatPaise(m.monthlyCollectionsPaise), "Net verified", modifier = Modifier.weight(1f))
            }
            Spacer(modifier = Modifier.height(EmiGuardSpacing.Md))
            SectionHeader(title = "Quick Actions")
            Spacer(modifier = Modifier.height(EmiGuardSpacing.Xs))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Sm)) {
                Button(onClick = onNewSale, modifier = Modifier.weight(1f)) { Text("New EMI Sale") }
                OutlinedButton(onClick = onGoPayments, modifier = Modifier.weight(1f)) { Text("Collect EMI") }
            }
            Spacer(modifier = Modifier.height(EmiGuardSpacing.Xs))
            OutlinedButton(onClick = onOpenInventory, modifier = Modifier.fillMaxWidth()) {
                Text("Manage Stock & IMEI Inventory")
            }
            Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
            CollectionTrendChart(
                labels = chartLabels,
                valuesPaise = chartValues
            )
            if (openDisputes.isNotEmpty()) {
                Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
                ) {
                    Column(modifier = Modifier.padding(EmiGuardSpacing.Md), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Open Disputes (${openDisputes.size})", style = MaterialTheme.typography.titleMedium)
                        openDisputes.take(5).forEach { dispute ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(dispute.reason, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                                if (canManageDisputes) {
                                    TextButton(onClick = { resolveTarget = dispute }) { Text("Resolve") }
                                }
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(EmiGuardSpacing.Md))
        }
    }

    resolveTarget?.let { target ->
        var note by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { resolveTarget = null },
            title = { Text("Resolve Dispute") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(target.reason, style = MaterialTheme.typography.bodyMedium)
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it },
                        label = { Text("Resolution note (min 5 chars)") }
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = note.trim().length >= 5,
                    onClick = {
                        onResolveDispute(target, note.trim())
                        resolveTarget = null
                    }
                ) { Text("Mark Resolved") }
            },
            dismissButton = { TextButton(onClick = { resolveTarget = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun AdminSettingsScreen(
    uiState: AdminDashboardState,
    canManageStaff: Boolean,
    themeMode: ThemeMode,
    onThemeChange: (ThemeMode) -> Unit,
    onOpenCompatibility: () -> Unit,
    onSwitchOrg: (String) -> Unit,
    onCreateOrganization: (String, String, String) -> Unit,
    onCreateBranch: (String, String, String, String) -> Unit,
    onInviteOrUpdateStaff: (String, String, StaffRole, String) -> Unit,
    onCreateStaffInvite: (StaffRole, String, String, Int) -> Unit,
    onDismissStaffInvite: () -> Unit,
    onSignOut: () -> Unit
) {
    var showOrgDialog by remember { mutableStateOf(false) }
    var showBranchDialog by remember { mutableStateOf(false) }
    var showStaffDialog by remember { mutableStateOf(false) }
    var showStaffInviteDialog by remember { mutableStateOf(false) }
    var orgSwitchInput by remember(uiState.orgId) { mutableStateOf(uiState.orgId) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(EmiGuardSpacing.Lg),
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
            Column(modifier = Modifier.padding(EmiGuardSpacing.Md), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Organization & Branches", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(
                    value = orgSwitchInput,
                    onValueChange = { orgSwitchInput = it },
                    label = { Text("Active Organization ID") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { onSwitchOrg(orgSwitchInput) }, modifier = Modifier.weight(1f)) {
                        Text("Switch Org")
                    }
                    if (canManageStaff) {
                        Button(onClick = { showOrgDialog = true }, modifier = Modifier.weight(1f)) {
                            Text("New Org")
                        }
                    }
                }
                Text("Branches (${uiState.branches.size})", style = MaterialTheme.typography.labelLarge)
                uiState.branches.forEach { b ->
                    Text("${b.name} (${b.code}) — ${b.address}", style = MaterialTheme.typography.bodySmall)
                }
                if (canManageStaff) {
                    OutlinedButton(onClick = { showBranchDialog = true }, modifier = Modifier.fillMaxWidth()) {
                        Text("Add Branch")
                    }
                }
            }
        }
        if (canManageStaff) {
            Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(EmiGuardSpacing.Md), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Staff Access (${uiState.staffMembers.size})", style = MaterialTheme.typography.titleMedium)
                    uiState.staffMembers.forEach { member ->
                        Text("${member.displayName} • ${member.role.name} (${member.status})", style = MaterialTheme.typography.bodySmall)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { showStaffInviteDialog = true }, modifier = Modifier.weight(1f)) {
                            Text("Create Invite")
                        }
                        OutlinedButton(onClick = { showStaffDialog = true }, modifier = Modifier.weight(1f)) {
                            Text("Update / Revoke")
                        }
                    }
                    uiState.staffInviteCode?.let { code ->
                        Spacer(modifier = Modifier.height(6.dp))
                        Text("One-time invite code: $code", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        Text("Org ID: ${uiState.orgId} • Expires: ${uiState.staffInviteExpiresAt ?: "48h"}", style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = onDismissStaffInvite) { Text("Dismiss") }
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

    if (showOrgDialog) {
        var newId by remember { mutableStateOf("") }
        var newName by remember { mutableStateOf("") }
        var newGstin by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showOrgDialog = false },
            title = { Text("Create Retailer Organization") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = newId, onValueChange = { newId = it }, label = { Text("Org Slug ID") }, singleLine = true)
                    OutlinedTextField(value = newName, onValueChange = { newName = it }, label = { Text("Shop Name") }, singleLine = true)
                    OutlinedTextField(value = newGstin, onValueChange = { newGstin = it }, label = { Text("GSTIN (optional)") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(enabled = newId.isNotBlank() && newName.isNotBlank(), onClick = {
                    onCreateOrganization(newId, newName, newGstin)
                    showOrgDialog = false
                }) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { showOrgDialog = false }) { Text("Cancel") } }
        )
    }

    if (showBranchDialog) {
        var bId by remember { mutableStateOf("") }
        var bName by remember { mutableStateOf("") }
        var bCode by remember { mutableStateOf("") }
        var bAddress by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showBranchDialog = false },
            title = { Text("Add Branch") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = bId, onValueChange = { bId = it }, label = { Text("Branch ID") }, singleLine = true)
                    OutlinedTextField(value = bName, onValueChange = { bName = it }, label = { Text("Branch Name") }, singleLine = true)
                    OutlinedTextField(value = bCode, onValueChange = { bCode = it }, label = { Text("Code (e.g. MAIN)") }, singleLine = true)
                    OutlinedTextField(value = bAddress, onValueChange = { bAddress = it }, label = { Text("Address") })
                }
            },
            confirmButton = {
                Button(enabled = bId.isNotBlank() && bName.isNotBlank() && bCode.isNotBlank(), onClick = {
                    onCreateBranch(bId, bName, bCode, bAddress)
                    showBranchDialog = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showBranchDialog = false }) { Text("Cancel") } }
        )
    }

    if (showStaffDialog) {
        var targetUid by remember { mutableStateOf("") }
        var displayName by remember { mutableStateOf("") }
        var selectedRole by remember { mutableStateOf(StaffRole.SALES_EXECUTIVE) }
        var selectedStatus by remember { mutableStateOf("ACTIVE") }
        AlertDialog(
            onDismissRequest = { showStaffDialog = false },
            title = { Text("Add / Update Staff") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = targetUid, onValueChange = { targetUid = it }, label = { Text("Firebase User UID") }, singleLine = true)
                    OutlinedTextField(value = displayName, onValueChange = { displayName = it }, label = { Text("Display Name") }, singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(StaffRole.BRANCH_MANAGER, StaffRole.SALES_EXECUTIVE, StaffRole.ACCOUNTANT).forEach { r ->
                            FilterChip(selected = selectedRole == r, onClick = { selectedRole = r }, label = { Text(r.name.take(5)) })
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("ACTIVE", "REVOKED").forEach { st ->
                            FilterChip(selected = selectedStatus == st, onClick = { selectedStatus = st }, label = { Text(st) })
                        }
                    }
                }
            },
            confirmButton = {
                Button(enabled = targetUid.isNotBlank(), onClick = {
                    onInviteOrUpdateStaff(targetUid, displayName, selectedRole, selectedStatus)
                    showStaffDialog = false
                }) { Text("Apply") }
            },
            dismissButton = { TextButton(onClick = { showStaffDialog = false }) { Text("Cancel") } }
        )
    }

    if (showStaffInviteDialog) {
        var inviteEmail by remember { mutableStateOf("") }
        var inviteName by remember { mutableStateOf("") }
        var selectedRole by remember { mutableStateOf(StaffRole.SALES_EXECUTIVE) }
        AlertDialog(
            onDismissRequest = { showStaffInviteDialog = false },
            title = { Text("Invite Staff Member") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = inviteName, onValueChange = { inviteName = it }, label = { Text("Staff Name") }, singleLine = true)
                    OutlinedTextField(value = inviteEmail, onValueChange = { inviteEmail = it }, label = { Text("Restrict to Email (recommended)") }, singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(StaffRole.BRANCH_MANAGER, StaffRole.SALES_EXECUTIVE, StaffRole.ACCOUNTANT).forEach { r ->
                            FilterChip(selected = selectedRole == r, onClick = { selectedRole = r }, label = { Text(r.name.take(5)) })
                        }
                    }
                    Text("Generates a single-use expiring code (48h TTL). The staff member must verify their identity before joining.", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                Button(onClick = {
                    onCreateStaffInvite(selectedRole, inviteEmail, inviteName, 48)
                    showStaffInviteDialog = false
                }) { Text("Generate Code") }
            },
            dismissButton = { TextButton(onClick = { showStaffInviteDialog = false }) { Text("Cancel") } }
        )
    }
}
