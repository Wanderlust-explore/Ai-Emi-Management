package `in`.emiguard.customer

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
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.SupportAgent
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
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import `in`.emiguard.core.common.AppResult
import `in`.emiguard.core.common.InrFormatter
import `in`.emiguard.core.database.CachedAgreementEntity
import `in`.emiguard.core.database.OfflineCacheDao
import `in`.emiguard.core.database.UserPreferencesRepository
import `in`.emiguard.core.designsystem.components.AgreementStatusChip
import `in`.emiguard.core.designsystem.components.EmptyStateView
import `in`.emiguard.core.designsystem.components.OfflineStatusBanner
import `in`.emiguard.core.designsystem.components.RepaymentProgressBar
import `in`.emiguard.core.designsystem.theme.EmiGuardSpacing
import `in`.emiguard.core.designsystem.theme.EmiGuardTheme
import `in`.emiguard.core.firebase.EmiGuardFirebaseGateway
import `in`.emiguard.core.model.Agreement
import `in`.emiguard.core.model.AppLanguage
import `in`.emiguard.core.model.DocumentKind
import `in`.emiguard.core.model.Installment
import `in`.emiguard.core.model.PaymentRecord
import `in`.emiguard.core.model.ThemeMode
import `in`.emiguard.core.network.NetworkMonitor
import `in`.emiguard.core.security.DeviceRestrictionPolicy
import `in`.emiguard.feature.auth.AuthViewModel
import `in`.emiguard.feature.auth.SignInScreen
import `in`.emiguard.feature.notifications.NotificationPreferencesCard
import `in`.emiguard.feature.payments.PaymentsHistoryScreen
import `in`.emiguard.feature.support.SupportAndDisputeScreen
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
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
    val agreements: List<Agreement> = emptyList(),
    val installments: List<Installment> = emptyList(),
    val payments: List<PaymentRecord> = emptyList(),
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

    fun loadForUser(uid: String, orgId: String) {
        viewModelScope.launch {
            val agrs = (gateway.listAgreements(orgId, onlyForUserUid = uid) as? AppResult.Success)?.data ?: emptyList()
            val primary = agrs.firstOrNull()
            val insts = if (primary != null) {
                (gateway.listInstallments(orgId, primary.agreementId) as? AppResult.Success)?.data ?: emptyList()
            } else emptyList()
            val pays = (gateway.listPayments(orgId, onlyForUserUid = uid) as? AppResult.Success)?.data ?: emptyList()

            val nowIso = Instant.now().toString()
            if (agrs.isNotEmpty()) {
                offlineCacheDao.upsertAgreements(
                    agrs.map {
                        CachedAgreementEntity(
                            agreementId = it.agreementId,
                            ownerUid = uid,
                            organizationId = orgId,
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
                prefs.updateLastSync(nowIso.take(16).replace('T', ' '))
            }

            _state.update { it.copy(orgId = orgId, agreements = agrs, installments = insts, payments = pays) }
        }
    }

    fun requestDocument(agreementId: String, kind: DocumentKind) {
        viewModelScope.launch {
            val res = gateway.callGenerateDocument(_state.value.orgId, agreementId, kind)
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

    fun clearMessage() { _state.update { it.copy(message = null) } }
    fun setTheme(mode: ThemeMode) { viewModelScope.launch { prefs.setThemeMode(mode) } }
    fun setLanguage(lang: AppLanguage) { viewModelScope.launch { prefs.setLanguage(lang) } }
    fun setLockScreenSafe(enabled: Boolean) { viewModelScope.launch { prefs.setLockScreenSafeNotifications(enabled) } }
}

@AndroidEntryPoint
class CustomerMainActivity : ComponentActivity() {
    @OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val authVm: AuthViewModel = hiltViewModel()
            val vm: CustomerMainViewModel = hiltViewModel()
            val authState by authVm.state.collectAsState()
            val uiState by vm.state.collectAsState()
            val themeMode by vm.prefs.themeMode.collectAsState(initial = ThemeMode.SYSTEM)
            val appLang by vm.prefs.appLanguage.collectAsState(initial = AppLanguage.ENGLISH)
            val lockSafe by vm.prefs.lockScreenSafeNotifications.collectAsState(initial = true)
            val isOnline by vm.networkMonitor.observeIsOnline().collectAsState(initial = true)
            val lastSync by vm.prefs.lastSyncIso.collectAsState(initial = "Never")
            val snackbarHostState = remember { SnackbarHostState() }
            val isExpanded = calculateWindowSizeClass(this).widthSizeClass != WindowWidthSizeClass.Compact

            LaunchedEffect(uiState.message) {
                uiState.message?.let {
                    snackbarHostState.showSnackbar(it)
                    vm.clearMessage()
                }
            }

            EmiGuardTheme(themeMode = themeMode) {
                if (!authState.isSignedIn) {
                    SignInScreen(
                        appTitle = "EMIGuard",
                        subtitle = "Shivam Electronics • Customer EMI Account",
                        uiState = authState,
                        showCustomerOnboarding = true,
                        onEmailSignIn = { e, p -> authVm.signInWithEmail(e, p, requireStaffRole = false) },
                        onForgotPassword = authVm::sendPasswordReset,
                        onRedeemInvite = authVm::redeemCustomerInvite
                    )
                } else {
                    LaunchedEffect(authState.userUid, authState.activeOrgId) {
                        authState.userUid?.let { vm.loadForUser(it, authState.activeOrgId) }
                    }
                    var activeTab by remember { mutableStateOf(CustomerTab.HOME) }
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
                            OfflineStatusBanner(isOnline = isOnline, lastSyncLabel = lastSync)
                            Box(modifier = Modifier.weight(1f)) {
                                when (activeTab) {
                                    CustomerTab.HOME -> CustomerHomeContent(
                                        agreements = uiState.agreements,
                                        onRequestStatement = { agrId -> vm.requestDocument(agrId, DocumentKind.ACCOUNT_STATEMENT) }
                                    )
                                    CustomerTab.INSTALLMENTS -> CustomerInstallmentsContent(uiState.installments)
                                    CustomerTab.PAYMENTS -> PaymentsHistoryScreen(
                                        payments = uiState.payments,
                                        isAdmin = false,
                                        canReverse = false
                                    )
                                    CustomerTab.SUPPORT -> SupportAndDisputeScreen(
                                        shopName = "Shivam Electronics",
                                        supportPhone = "Contact store support",
                                        supportEmail = "support@shivamelectronics.in",
                                        onSubmitDispute = vm::submitDispute
                                    )
                                    CustomerTab.PROFILE -> CustomerProfileContent(
                                        themeMode = themeMode,
                                        language = appLang,
                                        lockScreenSafe = lockSafe,
                                        onThemeChange = vm::setTheme,
                                        onLanguageChange = vm::setLanguage,
                                        onToggleLockSafe = vm::setLockScreenSafe,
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

@Composable
private fun CustomerHomeContent(
    agreements: List<Agreement>,
    onRequestStatement: (String) -> Unit
) {
    val primary = agreements.firstOrNull()
    if (primary == null) {
        EmptyStateView(
            title = "No linked EMI agreement",
            description = "Use your Shivam Electronics invitation code or QR to securely view your live agreement."
        )
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(EmiGuardSpacing.Lg),
        verticalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Md)
    ) {
        item {
            Text("Shivam Electronics", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Text(primary.customerName, style = MaterialTheme.typography.headlineMedium)
            Text("${primary.productLabel} • ${primary.agreementNumber}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
            ) {
                Column(modifier = Modifier.padding(EmiGuardSpacing.Lg), verticalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Sm)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.outstanding_balance), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        AgreementStatusChip(status = primary.status.name)
                    }
                    Text(
                        InrFormatter.formatPaise(primary.outstandingPaise),
                        style = MaterialTheme.typography.displaySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    RepaymentProgressBar(paidPaise = primary.totalPaidPaise, totalPaise = primary.totalRepaymentPaise)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("${stringResource(R.string.total_paid)}: ${InrFormatter.formatPaise(primary.totalPaidPaise)}", style = MaterialTheme.typography.labelLarge)
                        Text("EMI: ${InrFormatter.formatPaise(primary.regularInstallmentPaise)}", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
        item {
            OutlinedButton(
                onClick = { onRequestStatement(primary.agreementId) },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Download Account Statement (PDF)") }
            Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
            Text(
                "Financing provider status mode: SIMULATED_ONLY. Real OS restrictions are disabled (${DeviceRestrictionPolicy.REAL_RESTRICTIONS_ENABLED}).",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun CustomerInstallmentsContent(installments: List<Installment>) {
    if (installments.isEmpty()) {
        EmptyStateView(title = "No installments yet", description = "Your full EMI schedule appears here once linked.")
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(EmiGuardSpacing.Lg),
        verticalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Sm)
    ) {
        items(installments, key = { it.installmentId }) { inst ->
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
                        Text("Installment #${inst.installmentNumber}", style = MaterialTheme.typography.titleMedium)
                        Text("Due: ${inst.dueDate}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(InrFormatter.formatPaise(inst.amountDuePaise), style = MaterialTheme.typography.titleMedium)
                        AgreementStatusChip(status = inst.status.name)
                    }
                }
            }
        }
    }
}

@Composable
private fun CustomerProfileContent(
    themeMode: ThemeMode,
    language: AppLanguage,
    lockScreenSafe: Boolean,
    onThemeChange: (ThemeMode) -> Unit,
    onLanguageChange: (AppLanguage) -> Unit,
    onToggleLockSafe: (Boolean) -> Unit,
    onSignOut: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(EmiGuardSpacing.Lg),
        verticalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Md)
    ) {
        Text("Profile & Preferences", style = MaterialTheme.typography.headlineMedium)
        Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Column(modifier = Modifier.padding(EmiGuardSpacing.Md), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Language", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppLanguage.entries.forEach { lang ->
                        FilterChip(selected = language == lang, onClick = { onLanguageChange(lang) }, label = { Text(lang.displayLabel) })
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text("Theme", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThemeMode.entries.forEach { mode ->
                        FilterChip(selected = themeMode == mode, onClick = { onThemeChange(mode) }, label = { Text(mode.name) })
                    }
                }
            }
        }
        NotificationPreferencesCard(
            lockScreenSafe = lockScreenSafe,
            upcomingEnabled = true,
            onToggleLockScreenSafe = onToggleLockSafe,
            onToggleUpcoming = {}
        )
        OutlinedButton(onClick = onSignOut, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.sign_out_wipe))
        }
    }
}
