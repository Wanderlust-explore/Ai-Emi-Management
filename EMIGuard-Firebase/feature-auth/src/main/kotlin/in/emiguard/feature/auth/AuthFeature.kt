package `in`.emiguard.feature.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.firebase.auth.PhoneAuthCredential
import com.google.firebase.auth.PhoneAuthOptions
import com.google.firebase.auth.PhoneAuthProvider
import dagger.hilt.android.lifecycle.HiltViewModel
import `in`.emiguard.core.common.AppResult
import `in`.emiguard.core.database.OfflineCacheDao
import `in`.emiguard.core.designsystem.theme.EmiGuardSpacing
import `in`.emiguard.core.firebase.EmiGuardFirebaseGateway
import `in`.emiguard.core.model.StaffMembership
import `in`.emiguard.core.model.StaffRole
import `in`.emiguard.core.security.QrInviteParser
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import javax.inject.Inject

enum class SessionVerificationStatus {
    IDLE,
    VERIFYING,
    AUTHORIZED,
    REVOKED_OR_DENIED,
    OFFLINE_LIMITED
}

data class AuthUiState(
    val isLoading: Boolean = false,
    val isSignedIn: Boolean = false,
    val userUid: String? = null,
    val userEmail: String? = null,
    val userPhone: String? = null,
    val membership: StaffMembership? = null,
    val activeOrgId: String = "shivam-electronics",
    val verificationStatus: SessionVerificationStatus = SessionVerificationStatus.IDLE,
    val pendingInviteOrgId: String? = null,
    val pendingInviteCode: String? = null,
    val otpVerificationId: String? = null,
    val errorMessage: String? = null,
    val infoMessage: String? = null,
    val inviteLinkedAgreementId: String? = null
)

@HiltViewModel
class AuthViewModel @Inject constructor(
    private val gateway: EmiGuardFirebaseGateway,
    private val offlineCacheDao: OfflineCacheDao
) : ViewModel() {
    private val _state = MutableStateFlow(AuthUiState())
    val state: StateFlow<AuthUiState> = _state.asStateFlow()

    init {
        val current = gateway.auth.currentUser
        if (current != null) {
            _state.update {
                it.copy(
                    isSignedIn = true,
                    userUid = current.uid,
                    userEmail = current.email,
                    userPhone = current.phoneNumber,
                    verificationStatus = SessionVerificationStatus.IDLE
                )
            }
        }
    }

    /**
     * Authoritatively validates the current signed-in session on warm start.
     * For Admin staff consoles, immediately signs out and clears local cache
     * if the server reports the staff membership was revoked or unauthorized.
     */
    fun verifyCurrentSession(requireStaffRole: Boolean, orgId: String = _state.value.activeOrgId) {
        val user = gateway.auth.currentUser
        if (user == null) {
            _state.update { it.copy(isSignedIn = false, verificationStatus = SessionVerificationStatus.IDLE) }
            return
        }
        viewModelScope.launch {
            _state.update {
                it.copy(
                    isLoading = true,
                    verificationStatus = SessionVerificationStatus.VERIFYING,
                    activeOrgId = orgId,
                    errorMessage = null
                )
            }
            if (!user.isEmailVerified && user.phoneNumber.isNullOrBlank()) {
                offlineCacheDao.clearAllForAccountChange()
                gateway.auth.signOut()
                _state.value = AuthUiState(
                    verificationStatus = SessionVerificationStatus.REVOKED_OR_DENIED,
                    errorMessage = "Please verify your email or mobile number before continuing."
                )
                return@launch
            }
            if (requireStaffRole) {
                when (val res = gateway.callValidateStaffSession(orgId)) {
                    is AppResult.Success -> {
                        val authorized = (res.data["authorized"] as? Boolean) ?: false
                        val roleStr = res.data["role"] as? String ?: "AUDITOR"
                        val role = runCatching { StaffRole.valueOf(roleStr) }.getOrDefault(StaffRole.AUDITOR)
                        val branchIds = (res.data["branchIds"] as? List<*>)?.filterIsInstance<String>() ?: emptyList()
                        val displayName = res.data["displayName"] as? String ?: (user.displayName ?: user.email ?: user.uid)
                        if (!authorized) {
                            offlineCacheDao.clearAllForAccountChange()
                            gateway.auth.signOut()
                            _state.value = AuthUiState(
                                verificationStatus = SessionVerificationStatus.REVOKED_OR_DENIED,
                                errorMessage = "Staff access was revoked for this organization."
                            )
                        } else {
                            _state.update {
                                it.copy(
                                    isLoading = false,
                                    isSignedIn = true,
                                    userUid = user.uid,
                                    userEmail = user.email,
                                    userPhone = user.phoneNumber,
                                    activeOrgId = orgId,
                                    verificationStatus = SessionVerificationStatus.AUTHORIZED,
                                    membership = StaffMembership(
                                        uid = user.uid,
                                        organizationId = orgId,
                                        role = role,
                                        branchIds = branchIds,
                                        status = "ACTIVE",
                                        displayName = displayName
                                    )
                                )
                            }
                        }
                    }
                    is AppResult.Error -> {
                        val lower = res.message.lowercase()
                        val isAuthDenied = lower.contains("permission") ||
                            lower.contains("denied") ||
                            lower.contains("revoked") ||
                            lower.contains("unauthenticated") ||
                            lower.contains("inactive") ||
                            lower.contains("not active")
                        if (isAuthDenied) {
                            offlineCacheDao.clearAllForAccountChange()
                            gateway.auth.signOut()
                            _state.value = AuthUiState(
                                verificationStatus = SessionVerificationStatus.REVOKED_OR_DENIED,
                                errorMessage = "Access denied: your staff membership is inactive or revoked."
                            )
                        } else {
                            // Transient network failure: stay read-only/limited without granting privileged actions.
                            _state.update {
                                it.copy(
                                    isLoading = false,
                                    verificationStatus = SessionVerificationStatus.OFFLINE_LIMITED,
                                    membership = null,
                                    infoMessage = "Offline mode: privileged actions are paused until session is verified."
                                )
                            }
                        }
                    }
                }
            } else {
                _state.update {
                    it.copy(
                        isLoading = false,
                        isSignedIn = true,
                        userUid = user.uid,
                        userEmail = user.email,
                        userPhone = user.phoneNumber,
                        activeOrgId = orgId,
                        verificationStatus = SessionVerificationStatus.AUTHORIZED
                    )
                }
            }
        }
    }

    fun switchOrganization(orgId: String, requireStaffRole: Boolean) {
        val clean = orgId.trim().lowercase()
        if (clean.isBlank()) {
            _state.update { it.copy(errorMessage = "Enter a valid organization ID.") }
            return
        }
        _state.update { it.copy(activeOrgId = clean) }
        verifyCurrentSession(requireStaffRole = requireStaffRole, orgId = clean)
    }

    /**
     * Parses incoming emiguard://invite deep-link URIs safely via QrInviteParser.
     * Never grants device-control permissions or redeems without explicit consent and authentication.
     */
    fun handleDeepLinkUri(rawUri: String?) {
        if (rawUri.isNullOrBlank()) return
        val parsed = QrInviteParser.parse(rawUri)
        if (parsed == null) {
            _state.update {
                it.copy(errorMessage = "Rejected invalid or unsupported QR invitation link.")
            }
            return
        }
        _state.update {
            it.copy(
                activeOrgId = parsed.organizationId,
                pendingInviteOrgId = parsed.organizationId,
                pendingInviteCode = parsed.inviteCode,
                infoMessage = "Invite detected for ${parsed.organizationId}. Sign in and accept terms to link."
            )
        }
    }

    fun clearPendingInvite() {
        _state.update { it.copy(pendingInviteOrgId = null, pendingInviteCode = null) }
    }

    fun signInWithEmail(email: String, password: String, requireStaffRole: Boolean) {
        if (email.isBlank() || password.length < 6) {
            _state.update { it.copy(errorMessage = "Enter a valid email and password (min 6 characters).") }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(isLoading = true, errorMessage = null, infoMessage = null) }
            runCatching {
                val res = gateway.auth.signInWithEmailAndPassword(email.trim(), password).await()
                val user = res.user ?: error("No user returned")
                if (!user.isEmailVerified) {
                    user.sendEmailVerification().await()
                    gateway.auth.signOut()
                    error("Please verify your email address. A verification link was sent.")
                }
                if (requireStaffRole) {
                    when (val mem = gateway.fetchStaffMembership(_state.value.activeOrgId, user.uid)) {
                        is AppResult.Error -> error(mem.message)
                        is AppResult.Success -> {
                            val activeMem = mem.data
                            if (activeMem == null || activeMem.status != "ACTIVE") {
                                gateway.auth.signOut()
                                offlineCacheDao.clearAllForAccountChange()
                                error("Access denied: no active staff role found for this organization.")
                            }
                            _state.update {
                                it.copy(
                                    isLoading = false,
                                    isSignedIn = true,
                                    userUid = user.uid,
                                    userEmail = user.email,
                                    userPhone = user.phoneNumber,
                                    membership = activeMem,
                                    verificationStatus = SessionVerificationStatus.AUTHORIZED
                                )
                            }
                        }
                    }
                } else {
                    _state.update {
                        it.copy(
                            isLoading = false,
                            isSignedIn = true,
                            userUid = user.uid,
                            userEmail = user.email,
                            userPhone = user.phoneNumber,
                            verificationStatus = SessionVerificationStatus.AUTHORIZED
                        )
                    }
                }
            }.onFailure { err ->
                _state.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = err.message ?: "Sign-in failed"
                    )
                }
            }
        }
    }

    fun onOtpCodeSent(verificationId: String) {
        _state.update {
            it.copy(
                isLoading = false,
                otpVerificationId = verificationId,
                infoMessage = "Verification code sent via SMS.",
                errorMessage = null
            )
        }
    }

    fun onOtpError(message: String) {
        _state.update { it.copy(isLoading = false, errorMessage = message) }
    }

    fun setOtpSending() {
        _state.update { it.copy(isLoading = true, errorMessage = null, infoMessage = null) }
    }

    fun signInWithPhoneCredential(credential: PhoneAuthCredential, requireStaffRole: Boolean) {
        viewModelScope.launch {
            _state.update { it.copy(isLoading = true, errorMessage = null, infoMessage = null) }
            runCatching {
                val res = gateway.auth.signInWithCredential(credential).await()
                val user = res.user ?: error("Phone verification failed.")
                _state.update {
                    it.copy(
                        isLoading = false,
                        isSignedIn = true,
                        userUid = user.uid,
                        userEmail = user.email,
                        userPhone = user.phoneNumber,
                        otpVerificationId = null
                    )
                }
                if (requireStaffRole) {
                    verifyCurrentSession(requireStaffRole = true, orgId = _state.value.activeOrgId)
                } else {
                    _state.update { it.copy(verificationStatus = SessionVerificationStatus.AUTHORIZED) }
                }
            }.onFailure { err ->
                _state.update { it.copy(isLoading = false, errorMessage = err.message ?: "Invalid OTP code.") }
            }
        }
    }

    fun verifyOtpCode(otpCode: String, requireStaffRole: Boolean) {
        val verId = _state.value.otpVerificationId
        if (verId.isNullOrBlank() || otpCode.trim().length < 6) {
            _state.update { it.copy(errorMessage = "Enter the 6-digit SMS verification code.") }
            return
        }
        val cred = PhoneAuthProvider.getCredential(verId, otpCode.trim())
        signInWithPhoneCredential(cred, requireStaffRole)
    }

    fun createPhoneAuthOptions(
        phoneNumberE164: String,
        activity: android.app.Activity,
        callbacks: PhoneAuthProvider.OnVerificationStateChangedCallbacks
    ): PhoneAuthOptions = PhoneAuthOptions.newBuilder(gateway.auth)
        .setPhoneNumber(phoneNumberE164.trim())
        .setTimeout(60L, java.util.concurrent.TimeUnit.SECONDS)
        .setActivity(activity)
        .setCallbacks(callbacks)
        .build()

    fun sendPasswordReset(email: String) {
        if (email.isBlank()) {
            _state.update { it.copy(errorMessage = "Enter your email address first.") }
            return
        }
        viewModelScope.launch {
            runCatching { gateway.auth.sendPasswordResetEmail(email.trim()).await() }
                .onSuccess { _state.update { it.copy(infoMessage = "Password reset link sent.", errorMessage = null) } }
                .onFailure { err -> _state.update { it.copy(errorMessage = err.message ?: "Unable to send reset email") } }
        }
    }

    fun redeemCustomerInvite(rawQrOrCode: String, orgIdInput: String, acceptedConsent: Boolean) {
        if (gateway.auth.currentUser == null) {
            _state.update {
                it.copy(errorMessage = "Please sign in with verified email or mobile OTP before linking your invitation.")
            }
            return
        }
        if (!acceptedConsent) {
            _state.update { it.copy(errorMessage = "Please accept the agreement and privacy notice to continue.") }
            return
        }
        val trimmed = rawQrOrCode.trim()
        val parsed = if (trimmed.startsWith("emiguard://", ignoreCase = true)) {
            QrInviteParser.parse(trimmed) ?: run {
                _state.update { it.copy(errorMessage = "Invalid or unsafe QR invitation payload.") }
                return
            }
        } else {
            QrInviteParser.parse(trimmed)
        }
        val orgId = parsed?.organizationId ?: orgIdInput.trim().lowercase()
        val code = parsed?.inviteCode ?: trimmed.uppercase()
        if (orgId.isBlank() || !QrInviteParser.isValidManualCode(code)) {
            _state.update { it.copy(errorMessage = "Enter a valid organization ID and invite code (format: EG-...).") }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(isLoading = true, errorMessage = null) }
            val payloadToSend = parsed?.let { "emiguard://invite?org=${it.organizationId}&code=${it.inviteCode}" } ?: code
            when (val res = gateway.callRedeemCustomerInvitation(orgId, payloadToSend, acceptedConsent)) {
                is AppResult.Error -> _state.update { it.copy(isLoading = false, errorMessage = res.message) }
                is AppResult.Success -> {
                    val agrId = res.data["agreementId"] as? String
                    _state.update {
                        it.copy(
                            isLoading = false,
                            activeOrgId = orgId,
                            pendingInviteOrgId = null,
                            pendingInviteCode = null,
                            inviteLinkedAgreementId = agrId,
                            infoMessage = "Agreement linked securely."
                        )
                    }
                }
            }
        }
    }

    fun signOut() {
        viewModelScope.launch {
            offlineCacheDao.clearAllForAccountChange()
            gateway.auth.signOut()
            _state.value = AuthUiState()
        }
    }
}

@Composable
fun SignInScreen(
    appTitle: String,
    subtitle: String,
    uiState: AuthUiState,
    showCustomerOnboarding: Boolean,
    onEmailSignIn: (String, String) -> Unit,
    onForgotPassword: (String) -> Unit,
    onRedeemInvite: (String, String, Boolean) -> Unit,
    onSendPhoneOtp: ((String) -> Unit)? = null,
    onVerifyPhoneOtp: ((String) -> Unit)? = null
) {
    var mode by remember { mutableStateOf(0) } // 0 = Email, 1 = Phone OTP, 2 = Invite QR
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("+91") }
    var otpCode by remember { mutableStateOf("") }
    var orgId by remember { mutableStateOf(uiState.pendingInviteOrgId ?: uiState.activeOrgId) }
    var inviteCode by remember { mutableStateOf(uiState.pendingInviteCode ?: "") }
    var acceptedPrivacy by remember { mutableStateOf(false) }
    var showQrScanner by remember { mutableStateOf(false) }

    LaunchedEffect(uiState.pendingInviteCode, uiState.pendingInviteOrgId) {
        if (!uiState.pendingInviteCode.isNullOrBlank()) {
            inviteCode = uiState.pendingInviteCode
            if (!uiState.pendingInviteOrgId.isNullOrBlank()) {
                orgId = uiState.pendingInviteOrgId
            }
            if (showCustomerOnboarding) mode = 2
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(EmiGuardSpacing.Xl),
        verticalArrangement = Arrangement.Center
    ) {
        Text(text = appTitle, style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.primary)
        Spacer(modifier = Modifier.height(4.dp))
        Text(text = subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(modifier = Modifier.height(EmiGuardSpacing.Lg))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = mode == 0, onClick = { mode = 0 }, label = { Text("Email") })
            if (onSendPhoneOtp != null && onVerifyPhoneOtp != null) {
                FilterChip(selected = mode == 1, onClick = { mode = 1 }, label = { Text("Phone OTP") })
            }
            if (showCustomerOnboarding) {
                FilterChip(selected = mode == 2, onClick = { mode = 2 }, label = { Text("QR / Invite") })
            }
        }
        Spacer(modifier = Modifier.height(EmiGuardSpacing.Md))

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(modifier = Modifier.padding(EmiGuardSpacing.Lg)) {
                when (mode) {
                    0 -> {
                        OutlinedTextField(
                            value = email,
                            onValueChange = { email = it },
                            label = { Text("Verified email address") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(EmiGuardSpacing.Md))
                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it },
                            label = { Text("Password") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
                        TextButton(onClick = { onForgotPassword(email) }) {
                            Text("Forgot password?")
                        }
                        Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
                        Button(
                            onClick = { onEmailSignIn(email, password) },
                            enabled = !uiState.isLoading,
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        ) {
                            if (uiState.isLoading) CircularProgressIndicator(modifier = Modifier.height(20.dp), strokeWidth = 2.dp)
                            else Text("Sign in securely")
                        }
                    }
                    1 -> {
                        Text(
                            text = "Sign in using your registered mobile number via SMS one-time password.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(EmiGuardSpacing.Md))
                        OutlinedTextField(
                            value = phone,
                            onValueChange = { phone = it },
                            label = { Text("Mobile Number (+91...)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
                        if (uiState.otpVerificationId == null) {
                            Button(
                                onClick = { onSendPhoneOtp?.invoke(phone.trim()) },
                                enabled = !uiState.isLoading && phone.trim().length >= 12,
                                modifier = Modifier.fillMaxWidth().height(48.dp)
                            ) {
                                Text("Send SMS Code")
                            }
                        } else {
                            OutlinedTextField(
                                value = otpCode,
                                onValueChange = { otpCode = it.filter { ch -> ch.isDigit() }.take(6) },
                                label = { Text("6-digit OTP Code") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
                            Button(
                                onClick = { onVerifyPhoneOtp?.invoke(otpCode.trim()) },
                                enabled = !uiState.isLoading && otpCode.length == 6,
                                modifier = Modifier.fillMaxWidth().height(48.dp)
                            ) {
                                Text("Verify & Sign In")
                            }
                        }
                    }
                    else -> {
                        Text(
                            text = "Link your EMI agreement using a single-use invitation code or QR. This associates your customer account only — it never enables device-control permissions.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (!uiState.isSignedIn) {
                            Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
                            Text(
                                text = "Step 1: Sign in with Email or Phone OTP first, then return here to complete linking.",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Spacer(modifier = Modifier.height(EmiGuardSpacing.Md))
                        if (showQrScanner) {
                            QrInviteScannerCard(
                                onInviteScanned = { parsed ->
                                    orgId = parsed.organizationId
                                    inviteCode = "emiguard://invite?org=${parsed.organizationId}&code=${parsed.inviteCode}"
                                    showQrScanner = false
                                },
                                onManualFallback = { showQrScanner = false }
                            )
                            Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
                        } else {
                            Button(
                                onClick = { showQrScanner = true },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Outlined.QrCodeScanner, contentDescription = null)
                                Spacer(modifier = Modifier.padding(4.dp))
                                Text("Scan Invite QR with Camera")
                            }
                            Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
                        }
                        OutlinedTextField(
                            value = orgId,
                            onValueChange = { orgId = it },
                            label = { Text("Shop / Organization ID") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
                        OutlinedTextField(
                            value = inviteCode,
                            onValueChange = { inviteCode = it },
                            label = { Text("Invite code or emiguard://invite URI") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
                        OutlinedButton(
                            onClick = {
                                val parsed = QrInviteParser.parse(inviteCode)
                                if (parsed != null) {
                                    orgId = parsed.organizationId
                                    inviteCode = "emiguard://invite?org=${parsed.organizationId}&code=${parsed.inviteCode}"
                                } else if (QrInviteParser.isValidManualCode(inviteCode.trim().uppercase())) {
                                    inviteCode = "emiguard://invite?org=${orgId.trim().lowercase()}&code=${inviteCode.trim().uppercase()}"
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Verify QR Payload Format")
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = acceptedPrivacy, onCheckedChange = { acceptedPrivacy = it })
                            Text(
                                "I reviewed the agreement terms and privacy notice.",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                        Button(
                            onClick = { onRedeemInvite(inviteCode, orgId, acceptedPrivacy) },
                            enabled = !uiState.isLoading && acceptedPrivacy,
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        ) {
                            Text("Link Agreement")
                        }
                    }
                }

                uiState.errorMessage?.let {
                    Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
                    Text(text = it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelLarge)
                }
                uiState.infoMessage?.let {
                    Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
                    Text(text = it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}
