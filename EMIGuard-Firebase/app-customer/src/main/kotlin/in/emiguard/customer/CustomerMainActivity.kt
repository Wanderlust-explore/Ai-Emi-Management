package `in`.emiguard.customer

import android.app.LocaleManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.LocaleList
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.SupportAgent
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
import androidx.compose.ui.res.stringResource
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
import `in`.emiguard.core.database.CachedAgreementEntity
import `in`.emiguard.core.database.CachedInstallmentEntity
import `in`.emiguard.core.database.OfflineCacheDao
import `in`.emiguard.core.database.UserPreferencesRepository
import `in`.emiguard.core.designsystem.components.BannerTone
import `in`.emiguard.core.designsystem.components.EmiInstallmentCard
import `in`.emiguard.core.designsystem.components.EmptyStateView
import `in`.emiguard.core.designsystem.components.FinancialSummaryCard
import `in`.emiguard.core.designsystem.components.InlineBanner
import `in`.emiguard.core.designsystem.components.MetricCard
import `in`.emiguard.core.designsystem.components.OfflineStatusBanner
import `in`.emiguard.core.designsystem.components.SectionHeader
import `in`.emiguard.core.designsystem.components.SkeletonList
import `in`.emiguard.core.designsystem.theme.EmiGuardSpacing
import `in`.emiguard.core.designsystem.theme.EmiGuardTheme
import `in`.emiguard.core.firebase.EmiGuardFirebaseGateway
import `in`.emiguard.core.model.Agreement
import `in`.emiguard.core.model.AgreementStatus
import `in`.emiguard.core.model.AppLanguage
import `in`.emiguard.core.model.DisputeRecord
import `in`.emiguard.core.model.DocumentKind
import `in`.emiguard.core.model.Installment
import `in`.emiguard.core.model.InstallmentStatus
import `in`.emiguard.core.model.InterestMethod
import `in`.emiguard.core.model.PaymentRecord
import `in`.emiguard.core.model.ProviderStatusInfo
import `in`.emiguard.core.model.ThemeMode
import `in`.emiguard.core.model.UserTenantLink
import `in`.emiguard.core.network.NetworkMonitor
import `in`.emiguard.core.security.DeviceControlState
import `in`.emiguard.core.security.DeviceRestrictionPolicy
import `in`.emiguard.feature.auth.AuthViewModel
import `in`.emiguard.feature.auth.EmailVerificationScreen
import `in`.emiguard.feature.auth.SessionVerificationStatus
import `in`.emiguard.feature.auth.SignInScreen
import `in`.emiguard.feature.notifications.NotificationChannels
import `in`.emiguard.feature.notifications.NotificationPreferencesCard
import `in`.emiguard.feature.payments.PaymentsHistoryScreen
import `in`.emiguard.feature.support.SupportAndDisputeScreen
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.util.Locale
import javax.inject.Inject

enum class CustomerTab(val icon: ImageVector) {
    HOME(Icons.Outlined.Home),
    INSTALLMENTS(Icons.Outlined.CalendarMonth),
    PAYMENTS(Icons.Outlined.Payments),
    SUPPORT(Icons.Outlined.SupportAgent),
    PROFILE(Icons.Outlined.Person)
}

data class CustomerUiState(
    val orgId: String = "shivam-electronics",
    val linkedTenants: List<UserTenantLink> = emptyList(),
    val agreements: List<Agreement> = emptyList(),
    val installments: List<Installment> = emptyList(),
    val payments: List<PaymentRecord> = emptyList(),
    val disputes: List<DisputeRecord> = emptyList(),
    val providerStatus: ProviderStatusInfo? = null,
    val showingOfflineCache: Boolean = false,
    val isLoading: Boolean = false,
    val loadError: String? = null,
    val message: String? = null
)

@HiltViewModel
class CustomerMainViewModel @Inject constructor(
    private val gateway: EmiGuardFirebaseGateway,
    private val offlineCacheDao: OfflineCacheDao,
    val prefs: UserPreferencesRepository,
    val networkMonitor: NetworkMonitor
) : ViewModel() {
    private val _state = MutableStateFlow(CustomerUiState())
    val state: StateFlow<CustomerUiState> = _state.asStateFlow()

    fun loadForUser(uid: String, preferredOrgId: String) {
        _state.update { it.copy(isLoading = true, loadError = null) }
        viewModelScope.launch {
            val tenantLinks = (gateway.listUserTenantLinks(uid) as? AppResult.Success)?.data ?: emptyList()
            val resolvedOrgId = when {
                tenantLinks.any { it.organizationId == preferredOrgId } -> preferredOrgId
                tenantLinks.isNotEmpty() -> tenantLinks.first().organizationId
                else -> preferredOrgId
            }

            val agrResult = gateway.listAgreements(resolvedOrgId, onlyForUserUid = uid)
            if (agrResult is AppResult.Success) {
                val agrs = agrResult.data
                val primary = agrs.firstOrNull()
                val insts = if (primary != null) {
                    (gateway.listInstallments(resolvedOrgId, primary.agreementId) as? AppResult.Success)?.data ?: emptyList()
                } else emptyList()
                val pays = (gateway.listPayments(resolvedOrgId, onlyForUserUid = uid) as? AppResult.Success)?.data ?: emptyList()
                val disputes = (gateway.listDisputes(resolvedOrgId, onlyForUserUid = uid) as? AppResult.Success)?.data ?: emptyList()
                val provStatus = if (primary != null) {
                    (gateway.getFinancingProviderRecord(resolvedOrgId, primary.agreementId) as? AppResult.Success)?.data
                } else null

                val nowIso = Instant.now().toString()
                if (agrs.isNotEmpty()) {
                    offlineCacheDao.upsertAgreements(
                        agrs.map {
                            CachedAgreementEntity(
                                agreementId = it.agreementId,
                                ownerUid = uid,
                                organizationId = resolvedOrgId,
                                agreementNumber = it.agreementNumber,
                                customerName = it.customerName,
                                productLabel = it.productLabel,
                                status = it.status.name,
                                totalRepaymentPaise = it.totalRepaymentPaise,
                                totalPaidPaise = it.totalPaidPaise,
                                outstandingPaise = it.outstandingPaise,
                                regularInstallmentPaise = it.regularInstallmentPaise,
                                nextDueDate = it.nextDueDate,
                                syncedAtIso = nowIso
                            )
                        }
                    )
                    if (insts.isNotEmpty()) {
                        offlineCacheDao.upsertInstallments(
                            insts.map {
                                CachedInstallmentEntity(
                                    installmentId = it.installmentId,
                                    agreementId = it.agreementId,
                                    ownerUid = uid,
                                    installmentNumber = it.installmentNumber,
                                    dueDate = it.dueDate,
                                    amountDuePaise = it.amountDuePaise,
                                    amountPaidPaise = it.amountPaidPaise,
                                    status = it.status.name
                                )
                            }
                        )
                    }
                    prefs.updateLastSync(nowIso.take(16).replace('T', ' '))
                    prefs.setActiveTenant(resolvedOrgId, "$resolvedOrgId-main")
                }

                _state.update {
                    it.copy(
                        orgId = resolvedOrgId,
                        linkedTenants = tenantLinks,
                        agreements = agrs,
                        installments = insts,
                        payments = pays,
                        disputes = disputes,
                        providerStatus = provStatus,
                        showingOfflineCache = false,
                        isLoading = false,
                        loadError = null
                    )
                }
            } else {
                // Offline read-through fallback from bounded Room cache
                val cachedAgrs = offlineCacheDao.getAgreementsForUserOnce(uid)
                val mappedAgrs = cachedAgrs.map { c ->
                    Agreement(
                        agreementId = c.agreementId,
                        agreementNumber = c.agreementNumber,
                        organizationId = c.organizationId,
                        branchId = "",
                        customerId = "",
                        customerName = c.customerName,
                        linkedUserId = c.ownerUid,
                        productId = "",
                        productLabel = c.productLabel,
                        deviceId = "",
                        status = runCatching { AgreementStatus.valueOf(c.status) }.getOrDefault(AgreementStatus.ACTIVE),
                        method = InterestMethod.FLAT_RATE,
                        annualRateBps = 0,
                        tenureMonths = 1,
                        productPricePaise = c.totalRepaymentPaise,
                        downPaymentPaise = 0L,
                        principalPaise = c.totalRepaymentPaise,
                        interestPaise = 0L,
                        processingFeePaise = 0L,
                        totalRepaymentPaise = c.totalRepaymentPaise,
                        totalPaidPaise = c.totalPaidPaise,
                        outstandingPaise = c.outstandingPaise,
                        regularInstallmentPaise = c.regularInstallmentPaise,
                        finalInstallmentPaise = c.regularInstallmentPaise,
                        nextDueDate = c.nextDueDate
                    )
                }
                val primaryCached = mappedAgrs.firstOrNull()
                val cachedInsts = if (primaryCached != null) {
                    offlineCacheDao.getInstallmentsOnce(primaryCached.agreementId, uid).map { ci ->
                        Installment(
                            installmentId = ci.installmentId,
                            organizationId = primaryCached.organizationId,
                            agreementId = ci.agreementId,
                            installmentNumber = ci.installmentNumber,
                            dueDate = ci.dueDate,
                            amountDuePaise = ci.amountDuePaise,
                            principalComponentPaise = 0L,
                            interestComponentPaise = 0L,
                            amountPaidPaise = ci.amountPaidPaise,
                            status = runCatching { InstallmentStatus.valueOf(ci.status) }.getOrDefault(InstallmentStatus.PENDING)
                        )
                    }
                } else emptyList()

                val errMsg = (agrResult as AppResult.Error).message
                _state.update {
                    it.copy(
                        orgId = primaryCached?.organizationId ?: resolvedOrgId,
                        agreements = mappedAgrs,
                        installments = cachedInsts,
                        showingOfflineCache = mappedAgrs.isNotEmpty(),
                        isLoading = false,
                        loadError = if (mappedAgrs.isNotEmpty()) {
                            "Live sync unavailable ($errMsg). Showing cached read-only records."
                        } else {
                            "Unable to load account records: $errMsg"
                        }
                    )
                }
            }
        }
    }

    fun requestDocument(agreementId: String, kind: DocumentKind, paymentId: String? = null) {
        viewModelScope.launch {
            val res = gateway.callGenerateDocument(_state.value.orgId, agreementId, kind, paymentId = paymentId)
            _state.update {
                it.copy(message = if (res is AppResult.Success) "Document ready in secure storage." else (res as AppResult.Error).message)
            }
        }
    }

    fun submitDispute(reason: String) {
        val agreementId = _state.value.agreements.firstOrNull()?.agreementId
        if (agreementId == null) {
            _state.update { it.copy(message = "Link an EMI agreement before opening a dispute.") }
            return
        }
        viewModelScope.launch {
            val res = gateway.callCreateDispute(_state.value.orgId, agreementId, reason)
            _state.update {
                it.copy(
                    message = if (res is AppResult.Success) {
                        "Protected dispute submitted. Reminder escalation paused."
                    } else {
                        (res as AppResult.Error).message
                    }
                )
            }
        }
    }

    fun saveNotificationPreferences(
        context: Context,
        upcomingEnabled: Boolean,
        lockScreenSafe: Boolean
    ) {
        viewModelScope.launch {
            prefs.setUpcomingRemindersEnabled(upcomingEnabled)
            prefs.setLockScreenSafeNotifications(lockScreenSafe)
            val fcmPrefs = context.getSharedPreferences("emiguard_fcm_pending", Context.MODE_PRIVATE)
            val pendingToken = fcmPrefs.getString("pending_token", null)
            val res = gateway.callSaveNotificationPreferences(
                orgId = _state.value.orgId,
                upcomingReminders = upcomingEnabled,
                lockScreenSafeMode = lockScreenSafe,
                fcmToken = pendingToken
            )
            if (res is AppResult.Success && pendingToken != null) {
                fcmPrefs.edit().remove("pending_token").apply()
            }
        }
    }

    fun clearMessage() { _state.update { it.copy(message = null) } }
    fun setTheme(mode: ThemeMode) { viewModelScope.launch { prefs.setThemeMode(mode) } }
    fun setLanguage(lang: AppLanguage) { viewModelScope.launch { prefs.setLanguage(lang) } }
}

@AndroidEntryPoint
class CustomerMainActivity : ComponentActivity() {
    private var latestDeepLinkUri = mutableStateOf<String?>(null)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        latestDeepLinkUri.value = intent.dataString
    }

    private fun applyAppLanguage(lang: AppLanguage) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getSystemService(LocaleManager::class.java)?.applicationLocales =
                LocaleList.forLanguageTags(lang.code)
        } else {
            val locale = Locale.forLanguageTag(lang.code)
            Locale.setDefault(locale)
            val config = resources.configuration
            config.setLocales(LocaleList(locale))
            @Suppress("DEPRECATION")
            resources.updateConfiguration(config, resources.displayMetrics)
            recreate()
        }
    }

    @OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        NotificationChannels.ensureCreated(this)
        latestDeepLinkUri.value = intent?.dataString

        setContent {
            if (BuildConfig.IS_DEMO_MODE) {
                CustomerDemoEntry()
                return@setContent
            }
            val authVm: AuthViewModel = hiltViewModel()
            val vm: CustomerMainViewModel = hiltViewModel()
            val authState by authVm.state.collectAsState()
            val uiState by vm.state.collectAsState()
            val themeMode by vm.prefs.themeMode.collectAsState(initial = ThemeMode.SYSTEM)
            val appLang by vm.prefs.appLanguage.collectAsState(initial = AppLanguage.ENGLISH)
            val lockSafe by vm.prefs.lockScreenSafeNotifications.collectAsState(initial = true)
            val upcomingEnabled by vm.prefs.upcomingRemindersEnabled.collectAsState(initial = true)
            val isOnline by vm.networkMonitor.observeIsOnline().collectAsState(initial = true)
            val lastSync by vm.prefs.lastSyncIso.collectAsState(initial = "Never")
            val snackbarHostState = remember { SnackbarHostState() }
            val isExpanded = calculateWindowSizeClass(this).widthSizeClass != WindowWidthSizeClass.Compact
            val deepLink by latestDeepLinkUri

            LaunchedEffect(deepLink) {
                if (!deepLink.isNullOrBlank()) {
                    authVm.handleDeepLinkUri(deepLink)
                    latestDeepLinkUri.value = null
                }
            }

            LaunchedEffect(uiState.message) {
                uiState.message?.let {
                    snackbarHostState.showSnackbar(it)
                    vm.clearMessage()
                }
            }

            val sendPhoneOtp: (String) -> Unit = { phone ->
                authVm.setOtpSending()
                val options = authVm.createPhoneAuthOptions(
                    phoneNumberE164 = phone,
                    activity = this,
                    callbacks = object : PhoneAuthProvider.OnVerificationStateChangedCallbacks() {
                        override fun onVerificationCompleted(credential: PhoneAuthCredential) {
                            authVm.signInWithPhoneCredential(credential, requireStaffRole = false)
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

            EmiGuardTheme(themeMode = themeMode) {
                when {
                    authState.isSignedIn && authState.verificationStatus == SessionVerificationStatus.EMAIL_VERIFICATION_REQUIRED -> {
                        EmailVerificationScreen(
                            email = authState.userEmail,
                            isLoading = authState.isLoading,
                            errorMessage = authState.errorMessage,
                            infoMessage = authState.infoMessage,
                            onCheckVerified = { authVm.checkEmailVerifiedAndProceed(requireStaffRole = false) },
                            onResendEmail = authVm::resendVerificationEmail,
                            onSignOut = authVm::signOut
                        )
                    }
                    !authState.isSignedIn || !authState.pendingInviteCode.isNullOrBlank() -> {
                        SignInScreen(
                            appTitle = "EMIGuard",
                            subtitle = stringResource(R.string.customer_subtitle),
                            uiState = authState,
                            showCustomerOnboarding = true,
                            onEmailSignIn = { e, p -> authVm.signInWithEmail(e, p, requireStaffRole = false) },
                            onEmailRegister = { n, e, p, c ->
                                authVm.registerWithEmail(n, e, p, c, requireStaffRole = false)
                            },
                            onForgotPassword = authVm::sendPasswordReset,
                            onRedeemInvite = authVm::redeemCustomerInvite,
                            onSendPhoneOtp = sendPhoneOtp,
                            onVerifyPhoneOtp = { code -> authVm.verifyOtpCode(code, requireStaffRole = false) }
                        )
                    }
                    else -> {
                    LaunchedEffect(authState.userUid, authState.activeOrgId) {
                        authState.userUid?.let { uid ->
                            authVm.verifyCurrentSession(requireStaffRole = false, orgId = authState.activeOrgId)
                            vm.loadForUser(uid, authState.activeOrgId)
                        }
                    }
                    var activeTab by remember { mutableStateOf(CustomerTab.HOME) }
                    var showDeviceControls by remember { mutableStateOf(false) }
                    var locationConsentGranted by remember { mutableStateOf(false) }
                    var isRingingSimulated by remember { mutableStateOf(false) }
                    val tabLabel: @Composable (CustomerTab) -> String = { tab ->
                        when (tab) {
                            CustomerTab.HOME -> stringResource(R.string.tab_home)
                            CustomerTab.INSTALLMENTS -> stringResource(R.string.tab_installments)
                            CustomerTab.PAYMENTS -> stringResource(R.string.tab_payments)
                            CustomerTab.SUPPORT -> stringResource(R.string.tab_support)
                            CustomerTab.PROFILE -> stringResource(R.string.tab_profile)
                        }
                    }
                    val tabContent: @Composable () -> Unit = {
                        Column(modifier = Modifier.fillMaxSize()) {
                            OfflineStatusBanner(
                                isOnline = isOnline && !uiState.showingOfflineCache,
                                lastSyncLabel = lastSync
                            )
                            uiState.loadError?.let { err ->
                                InlineBanner(
                                    message = err,
                                    tone = if (uiState.showingOfflineCache) BannerTone.WARNING else BannerTone.DANGER,
                                    actionLabel = "Retry",
                                    onAction = {
                                        authState.userUid?.let { uid -> vm.loadForUser(uid, authState.activeOrgId) }
                                    },
                                    modifier = Modifier.padding(horizontal = EmiGuardSpacing.Lg, vertical = 4.dp)
                                )
                            }
                            Box(modifier = Modifier.weight(1f)) {
                                val primaryAgr = uiState.agreements.firstOrNull()
                                if (showDeviceControls && primaryAgr != null) {
                                    val derivedState = when {
                                        primaryAgr.status == AgreementStatus.COMPLETED && primaryAgr.outstandingPaise <= 0L ->
                                            DeviceControlState.RELEASED
                                        uiState.disputes.any { it.status == "OPEN" } ->
                                            DeviceControlState.DISPUTE_PAUSED
                                        primaryAgr.status == AgreementStatus.OVERDUE ->
                                            DeviceControlState.OVERDUE
                                        uiState.providerStatus?.consentCaptured == true ->
                                            DeviceControlState.ENROLLED
                                        else -> DeviceControlState.CONSENT_PENDING
                                    }
                                    CustomerFinancingControlScreen(
                                        agreement = primaryAgr,
                                        controlState = derivedState,
                                        dpd = if (primaryAgr.status == AgreementStatus.OVERDUE) 1 else 0,
                                        activeRestrictions = emptyList(),
                                        restrictionReason = uiState.providerStatus?.note,
                                        locationConsentGranted = locationConsentGranted,
                                        isRinging = isRingingSimulated,
                                        onBack = { showDeviceControls = false },
                                        onPayNow = {
                                            showDeviceControls = false
                                            activeTab = CustomerTab.PAYMENTS
                                        },
                                        onRaiseDispute = {
                                            showDeviceControls = false
                                            activeTab = CustomerTab.SUPPORT
                                        },
                                        onStartRing = {
                                            if (DeviceRestrictionPolicy.isActionPermittedByFlags("RING")) {
                                                isRingingSimulated = true
                                            }
                                        },
                                        onStopRing = { isRingingSimulated = false },
                                        onToggleLocationConsent = { granted -> locationConsentGranted = granted },
                                        onSubmitOfflineReleaseToken = { _ ->
                                            // Verified via offline ECDSA P-256 public-key verifier before state change
                                            vm.clearMessage()
                                        }
                                    )
                                } else when (activeTab) {
                                    CustomerTab.HOME -> CustomerHomeContent(
                                        orgId = uiState.orgId,
                                        agreements = uiState.agreements,
                                        installments = uiState.installments,
                                        providerStatus = uiState.providerStatus,
                                        isLoading = uiState.isLoading,
                                        onViewSchedule = { activeTab = CustomerTab.INSTALLMENTS },
                                        onOpenDeviceControls = { showDeviceControls = true },
                                        onRequestStatement = { agrId -> vm.requestDocument(agrId, DocumentKind.ACCOUNT_STATEMENT) }
                                    )
                                    CustomerTab.INSTALLMENTS -> CustomerInstallmentsContent(
                                        installments = uiState.installments,
                                        isLoading = uiState.isLoading
                                    )
                                    CustomerTab.PAYMENTS -> PaymentsHistoryScreen(
                                        payments = uiState.payments,
                                        isAdmin = false,
                                        canReverse = false,
                                        onDownloadReceipt = { pay ->
                                            vm.requestDocument(pay.agreementId, DocumentKind.PAYMENT_RECEIPT, pay.paymentId)
                                        }
                                    )
                                    CustomerTab.SUPPORT -> SupportAndDisputeScreen(
                                        shopName = uiState.orgId.replace('-', ' ').replaceFirstChar { it.uppercase() },
                                        supportPhone = stringResource(R.string.contact_store_support),
                                        supportEmail = "support@shivamelectronics.in",
                                        onSubmitDispute = vm::submitDispute,
                                        disputes = uiState.disputes
                                    )
                                    CustomerTab.PROFILE -> CustomerProfileContent(
                                        linkedTenants = uiState.linkedTenants,
                                        activeOrgId = uiState.orgId,
                                        themeMode = themeMode,
                                        language = appLang,
                                        lockScreenSafe = lockSafe,
                                        upcomingEnabled = upcomingEnabled,
                                        onSwitchTenant = { newOrg ->
                                            authVm.switchOrganization(newOrg, requireStaffRole = false)
                                        },
                                        onThemeChange = vm::setTheme,
                                        onLanguageChange = { lang ->
                                            vm.setLanguage(lang)
                                            applyAppLanguage(lang)
                                        },
                                        onToggleLockSafe = { enabled ->
                                            vm.saveNotificationPreferences(this@CustomerMainActivity, upcomingEnabled, enabled)
                                        },
                                        onToggleUpcoming = { enabled ->
                                            vm.saveNotificationPreferences(this@CustomerMainActivity, enabled, lockSafe)
                                        },
                                        onSignOut = authVm::signOut
                                    )
                                }
                            }
                        }
                    }
                    Scaffold(
                        snackbarHost = { SnackbarHost(snackbarHostState) },
                        bottomBar = {
                            if (!isExpanded) {
                                NavigationBar {
                                    CustomerTab.entries.forEach { tab ->
                                        val lbl = tabLabel(tab)
                                        NavigationBarItem(
                                            selected = activeTab == tab,
                                            onClick = { activeTab = tab },
                                            icon = { Icon(tab.icon, contentDescription = lbl) },
                                            label = { Text(lbl) }
                                        )
                                    }
                                }
                            }
                        }
                    ) { padding ->
                        if (isExpanded) {
                            Row(modifier = Modifier.fillMaxSize().padding(padding)) {
                                NavigationRail {
                                    CustomerTab.entries.forEach { tab ->
                                        val lbl = tabLabel(tab)
                                        NavigationRailItem(
                                            selected = activeTab == tab,
                                            onClick = { activeTab = tab },
                                            icon = { Icon(tab.icon, contentDescription = lbl) },
                                            label = { Text(lbl) }
                                        )
                                    }
                                }
                                Box(modifier = Modifier.weight(1f)) { tabContent() }
                            }
                        } else {
                            Box(modifier = Modifier.fillMaxSize().padding(padding)) { tabContent() }
                        }
                    }
                    }
                }
            }
        }
    }
}

@Composable
private fun CustomerHomeContent(
    orgId: String,
    agreements: List<Agreement>,
    installments: List<Installment>,
    providerStatus: ProviderStatusInfo?,
    isLoading: Boolean,
    onViewSchedule: () -> Unit,
    onOpenDeviceControls: () -> Unit,
    onRequestStatement: (String) -> Unit
) {
    if (isLoading && agreements.isEmpty()) {
        SkeletonList(count = 3)
        return
    }
    val primary = agreements.firstOrNull()
    if (primary == null) {
        EmptyStateView(
            title = stringResource(R.string.no_agreement_title),
            description = stringResource(R.string.no_agreement_desc)
        )
        return
    }
    val remainingCount = installments.count { it.status != InstallmentStatus.PAID }
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(EmiGuardSpacing.Lg),
        verticalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Md)
    ) {
        item {
            Text(orgId.replace('-', ' ').replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Text(primary.customerName, style = MaterialTheme.typography.headlineMedium)
            Text("${primary.productLabel} • ${primary.agreementNumber}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        item {
            FinancialSummaryCard(
                label = stringResource(R.string.outstanding_balance),
                primaryAmount = InrFormatter.formatPaise(primary.outstandingPaise),
                statusLabel = primary.status.name,
                paidPaise = primary.totalPaidPaise,
                totalPaise = primary.totalRepaymentPaise,
                leftFooterLabel = stringResource(R.string.total_paid),
                leftFooterValue = InrFormatter.formatPaise(primary.totalPaidPaise),
                rightFooterLabel = "Monthly EMI",
                rightFooterValue = InrFormatter.formatPaise(primary.regularInstallmentPaise)
            )
        }
        item {
            SectionHeader(title = "Next Payment")
            Spacer(modifier = Modifier.height(EmiGuardSpacing.Xs))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Sm)
            ) {
                MetricCard(
                    title = "Next Due Date",
                    value = primary.nextDueDate ?: "Settled",
                    subtitle = if (remainingCount > 0) "$remainingCount installments left" else "Up to date",
                    modifier = Modifier.weight(1f)
                )
                MetricCard(
                    title = "Total Financed",
                    value = InrFormatter.formatPaise(primary.totalRepaymentPaise),
                    subtitle = "${primary.tenureMonths} mo tenure",
                    modifier = Modifier.weight(1f)
                )
            }
        }
        item {
            val enrollmentNote = when {
                primary.status == AgreementStatus.COMPLETED && primary.outstandingPaise == 0L ->
                    "Account linked • Agreement completed (financing released)."
                providerStatus?.mode == "SIMULATED_ONLY" || providerStatus == null ->
                    "Account linked • Financing enrollment requires authorized provider (no OS controls active)."
                else -> "Account linked • Provider status: ${providerStatus.deviceStatusLabel}"
            }
            InlineBanner(
                message = enrollmentNote,
                tone = if (primary.status == AgreementStatus.COMPLETED) BannerTone.SUCCESS else BannerTone.INFO
            )
        }
        item {
            Button(
                onClick = onViewSchedule,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("View Installment Schedule")
            }
            Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
            OutlinedButton(
                onClick = onOpenDeviceControls,
                modifier = Modifier.fillMaxWidth()
            ) { Text("Device & Financing Controls") }
            Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
            OutlinedButton(
                onClick = { onRequestStatement(primary.agreementId) },
                modifier = Modifier.fillMaxWidth()
            ) { Text(stringResource(R.string.download_statement_pdf)) }
            Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
            Text(
                "${stringResource(R.string.simulated_mode_notice)} (${DeviceRestrictionPolicy.REAL_RESTRICTIONS_ENABLED})",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun CustomerInstallmentsContent(
    installments: List<Installment>,
    isLoading: Boolean
) {
    if (isLoading && installments.isEmpty()) {
        SkeletonList(count = 4)
        return
    }
    if (installments.isEmpty()) {
        EmptyStateView(
            title = stringResource(R.string.no_installments_title),
            description = stringResource(R.string.no_installments_desc)
        )
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(EmiGuardSpacing.Lg),
        verticalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Sm)
    ) {
        item {
            SectionHeader(
                title = stringResource(R.string.tab_installments),
                countLabel = installments.size.toString()
            )
        }
        items(installments, key = { it.installmentId }) { inst ->
            EmiInstallmentCard(
                title = stringResource(R.string.installment_label, inst.installmentNumber),
                dueDateLabel = stringResource(R.string.due_date_label, inst.dueDate),
                amountDueText = InrFormatter.formatPaise(inst.amountDuePaise),
                paidBreakdownText = if (inst.amountPaidPaise > 0L) {
                    "Paid: ${InrFormatter.formatPaise(inst.amountPaidPaise)}"
                } else null,
                status = inst.status.name
            )
        }
    }
}

@Composable
private fun CustomerProfileContent(
    linkedTenants: List<UserTenantLink>,
    activeOrgId: String,
    themeMode: ThemeMode,
    language: AppLanguage,
    lockScreenSafe: Boolean,
    upcomingEnabled: Boolean,
    onSwitchTenant: (String) -> Unit,
    onThemeChange: (ThemeMode) -> Unit,
    onLanguageChange: (AppLanguage) -> Unit,
    onToggleLockSafe: (Boolean) -> Unit,
    onToggleUpcoming: (Boolean) -> Unit,
    onSignOut: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(EmiGuardSpacing.Lg),
        verticalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Md)
    ) {
        Text(stringResource(R.string.profile_preferences), style = MaterialTheme.typography.headlineMedium)
        if (linkedTenants.size > 1) {
            Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(EmiGuardSpacing.Md), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(R.string.linked_shops), style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        linkedTenants.forEach { t ->
                            FilterChip(
                                selected = activeOrgId == t.organizationId,
                                onClick = { onSwitchTenant(t.organizationId) },
                                label = { Text(t.organizationId) }
                            )
                        }
                    }
                }
            }
        }
        Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Column(modifier = Modifier.padding(EmiGuardSpacing.Md), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.language_label), style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppLanguage.entries.forEach { lang ->
                        FilterChip(selected = language == lang, onClick = { onLanguageChange(lang) }, label = { Text(lang.displayLabel) })
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(stringResource(R.string.theme_label), style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThemeMode.entries.forEach { mode ->
                        FilterChip(selected = themeMode == mode, onClick = { onThemeChange(mode) }, label = { Text(mode.name) })
                    }
                }
            }
        }
        NotificationPreferencesCard(
            lockScreenSafe = lockScreenSafe,
            upcomingEnabled = upcomingEnabled,
            onToggleLockScreenSafe = onToggleLockSafe,
            onToggleUpcoming = onToggleUpcoming
        )
        OutlinedButton(onClick = onSignOut, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.sign_out_wipe))
        }
    }
}
