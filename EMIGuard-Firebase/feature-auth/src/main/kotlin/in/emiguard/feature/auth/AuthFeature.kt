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
import androidx.compose.material.icons.outlined.MarkEmailUnread
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseAuthWeakPasswordException
import com.google.firebase.auth.PhoneAuthCredential
import com.google.firebase.auth.PhoneAuthOptions
import com.google.firebase.auth.PhoneAuthProvider
import com.google.firebase.auth.UserProfileChangeRequest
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
    EMAIL_VERIFICATION_REQUIRED,
    ONBOARDING_REQUIRED,
    AUTHORIZED,
    REVOKED_OR_DENIED,
    OFFLINE_LIMITED
}

data class AuthUiState(
    val isLoading: Boolean = false,
    val isSignedIn: Boolean = false,
    val userUid: String? = null,
    val userEmail: String? = null,
    val userDisplayName: String? = null,
    val userPhone: String? = null,
    val isEmailVerified: Boolean = false,
    val membership: StaffMembership? = null,
    val activeOrgId: String = "shivam-electronics",
    val revokedOrgIds: List<String> = emptyList(),
    val verificationStatus: SessionVerificationStatus = SessionVerificationStatus.IDLE,
    val pendingInviteOrgId: String? = null,
    val pendingInviteCode: String? = null,
    val otpVerificationId: String? = null,
    val errorMessage: String? = null,
    val infoMessage: String? = null,
    val inviteLinkedAgreementId: String? = null
)

fun mapAuthError(err: Throwable): String {
    return when (err) {
        is FirebaseAuthUserCollisionException -> "An account with this email already exists. Please sign in or reset your password."
        is FirebaseAuthWeakPasswordException -> "Password is too weak. Use at least 8 characters with letters and numbers."
        is FirebaseAuthInvalidCredentialsException -> "Invalid email, password, or OTP code. Please check and try again."
        is FirebaseAuthInvalidUserException -> when (err.errorCode) {
            "ERROR_USER_DISABLED" -> "This account has been disabled. Contact support for assistance."
            else -> "No account found for this email. Create an account to get started."
        }
        is FirebaseNetworkException -> "Network error. Check your internet connection and try again."
        is FirebaseAuthException -> when (err.errorCode) {
            "ERROR_SESSION_EXPIRED" -> "Your verification code expired. Request a new SMS OTP."
            "ERROR_TOO_MANY_REQUESTS" -> "Too many attempts. Please wait a few minutes before trying again."
            "ERROR_OPERATION_NOT_ALLOWED" -> "This sign-in method is not enabled in Firebase Console yet."
            else -> err.localizedMessage ?: "Authentication failed (${err.errorCode})."
        }
        else -> err.message ?: "Authentication failed. Please try again."
    }
}

private fun isValidEmail(email: String): Boolean {
    val clean = email.trim()
    return clean.contains("@") && clean.contains(".") && !clean.contains(" ") && clean.length >= 6
}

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
            val verified = current.isEmailVerified || !current.phoneNumber.isNullOrBlank()
            _state.update {
                it.copy(
                    isSignedIn = true,
                    userUid = current.uid,
                    userEmail = current.email,
                    userDisplayName = current.displayName,
                    userPhone = current.phoneNumber,
                    isEmailVerified = current.isEmailVerified,
                    verificationStatus = if (verified) {
                        SessionVerificationStatus.IDLE
                    } else {
                        SessionVerificationStatus.EMAIL_VERIFICATION_REQUIRED
                    }
                )
            }
        }
    }

    /**
     * Authoritatively validates the current signed-in session.
     * - Unverified email users without phone auth are held in EMAIL_VERIFICATION_REQUIRED.
     * - Verified Admin users without an active staff membership enter ONBOARDING_REQUIRED
     *   (zero access to protected admin data) so new shop owners can register their shop or
     *   accept a staff invitation instead of hitting a login deadlock.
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
                _state.update {
                    it.copy(
                        isLoading = false,
                        isSignedIn = true,
                        userUid = user.uid,
                        userEmail = user.email,
                        userDisplayName = user.displayName,
                        isEmailVerified = false,
                        membership = null,
                        verificationStatus = SessionVerificationStatus.EMAIL_VERIFICATION_REQUIRED,
                        infoMessage = "Please verify your email address before continuing."
                    )
                }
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
                        if (authorized) {
                            _state.update {
                                it.copy(
                                    isLoading = false,
                                    isSignedIn = true,
                                    userUid = user.uid,
                                    userEmail = user.email,
                                    userDisplayName = user.displayName,
                                    userPhone = user.phoneNumber,
                                    isEmailVerified = user.isEmailVerified,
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
                            return@launch
                        }
                        checkOnboardingEligibility(user.uid, user.email, user.displayName, user.phoneNumber, user.isEmailVerified)
                    }
                    is AppResult.Error -> {
                        val lower = res.message.lowercase()
                        val isAuthDenied = lower.contains("permission") ||
                            lower.contains("denied") ||
                            lower.contains("revoked") ||
                            lower.contains("inactive") ||
                            lower.contains("not active") ||
                            lower.contains("not found")
                        if (isAuthDenied) {
                            checkOnboardingEligibility(user.uid, user.email, user.displayName, user.phoneNumber, user.isEmailVerified)
                        } else {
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
                        userDisplayName = user.displayName,
                        userPhone = user.phoneNumber,
                        isEmailVerified = user.isEmailVerified,
                        activeOrgId = orgId,
                        verificationStatus = SessionVerificationStatus.AUTHORIZED
                    )
                }
            }
        }
    }

    private suspend fun checkOnboardingEligibility(
        uid: String,
        email: String?,
        displayName: String?,
        phone: String?,
        emailVerified: Boolean
    ) {
        when (val statusRes = gateway.callGetOnboardingStatus()) {
            is AppResult.Success -> {
                @Suppress("UNCHECKED_CAST")
                val activeOrgs = (statusRes.data["activeOrganizations"] as? List<Map<String, Any?>>).orEmpty()
                val revokedIds = (statusRes.data["revokedOrganizationIds"] as? List<*>)?.filterIsInstance<String>().orEmpty()
                if (activeOrgs.isNotEmpty()) {
                    val first = activeOrgs.first()
                    val firstOrgId = first["organizationId"] as? String ?: _state.value.activeOrgId
                    val roleStr = first["role"] as? String ?: "AUDITOR"
                    val role = runCatching { StaffRole.valueOf(roleStr) }.getOrDefault(StaffRole.AUDITOR)
                    val branches = (first["branchIds"] as? List<*>)?.filterIsInstance<String>().orEmpty()
                    val name = first["displayName"] as? String ?: (displayName ?: email ?: uid)
                    _state.update {
                        it.copy(
                            isLoading = false,
                            isSignedIn = true,
                            userUid = uid,
                            userEmail = email,
                            userDisplayName = displayName,
                            userPhone = phone,
                            isEmailVerified = emailVerified,
                            activeOrgId = firstOrgId,
                            revokedOrgIds = revokedIds,
                            verificationStatus = SessionVerificationStatus.AUTHORIZED,
                            membership = StaffMembership(uid, firstOrgId, role, branches, "ACTIVE", name)
                        )
                    }
                } else {
                    offlineCacheDao.clearAllForAccountChange()
                    _state.update {
                        it.copy(
                            isLoading = false,
                            isSignedIn = true,
                            userUid = uid,
                            userEmail = email,
                            userDisplayName = displayName,
                            userPhone = phone,
                            isEmailVerified = emailVerified,
                            membership = null,
                            revokedOrgIds = revokedIds,
                            verificationStatus = SessionVerificationStatus.ONBOARDING_REQUIRED,
                            infoMessage = if (revokedIds.isNotEmpty()) {
                                "Your previous shop membership was revoked. Set up a new shop or accept a new invitation."
                            } else {
                                "Account verified. Complete shop setup or accept a staff invitation to access the console."
                            }
                        )
                    }
                }
            }
            is AppResult.Error -> {
                _state.update {
                    it.copy(
                        isLoading = false,
                        isSignedIn = true,
                        userUid = uid,
                        userEmail = email,
                        userDisplayName = displayName,
                        userPhone = phone,
                        isEmailVerified = emailVerified,
                        membership = null,
                        verificationStatus = SessionVerificationStatus.OFFLINE_LIMITED,
                        errorMessage = statusRes.message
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

    fun handleDeepLinkUri(rawUri: String?) {
        if (rawUri.isNullOrBlank()) return
        val parsed = QrInviteParser.parse(rawUri)
        if (parsed == null) {
            _state.update { it.copy(errorMessage = "Rejected invalid or unsupported QR invitation link.") }
            return
        }
        _state.update {
            it.copy(
                activeOrgId = parsed.organizationId,
                pendingInviteOrgId = parsed.organizationId,
                pendingInviteCode = parsed.inviteCode,
                infoMessage = "Invite detected for ${parsed.organizationId}. Sign in or create an account to link."
            )
        }
    }

    fun savePendingInvite(orgId: String, inviteCode: String) {
        _state.update {
            it.copy(
                activeOrgId = orgId.trim().lowercase(),
                pendingInviteOrgId = orgId.trim().lowercase(),
                pendingInviteCode = inviteCode.trim()
            )
        }
    }

    fun clearPendingInvite() {
        _state.update { it.copy(pendingInviteOrgId = null, pendingInviteCode = null) }
    }

    fun registerWithEmail(
        fullName: String,
        email: String,
        password: String,
        confirmPassword: String,
        requireStaffRole: Boolean
    ) {
        val cleanName = fullName.trim()
        val cleanEmail = email.trim()
        when {
            cleanName.length < 2 -> {
                _state.update { it.copy(errorMessage = "Enter your full name (at least 2 characters).") }
                return
            }
            !isValidEmail(cleanEmail) -> {
                _state.update { it.copy(errorMessage = "Enter a valid email address.") }
                return
            }
            password.length < 8 -> {
                _state.update { it.copy(errorMessage = "Password must be at least 8 characters.") }
                return
            }
            password != confirmPassword -> {
                _state.update { it.copy(errorMessage = "Passwords do not match.") }
                return
            }
        }
        viewModelScope.launch {
            _state.update { it.copy(isLoading = true, errorMessage = null, infoMessage = null) }
            runCatching {
                val res = gateway.auth.createUserWithEmailAndPassword(cleanEmail, password).await()
                val user = res.user ?: error("Account creation failed.")
                user.updateProfile(
                    UserProfileChangeRequest.Builder().setDisplayName(cleanName).build()
                ).await()
                user.sendEmailVerification().await()
                // Registration NEVER assigns administrative permissions.
                _state.update {
                    it.copy(
                        isLoading = false,
                        isSignedIn = true,
                        userUid = user.uid,
                        userEmail = user.email,
                        userDisplayName = cleanName,
                        isEmailVerified = false,
                        membership = null,
                        verificationStatus = SessionVerificationStatus.EMAIL_VERIFICATION_REQUIRED,
                        infoMessage = "Account created! Check $cleanEmail and click the verification link, then tap 'I Have Verified My Email'."
                    )
                }
            }.onFailure { err ->
                _state.update { it.copy(isLoading = false, errorMessage = mapAuthError(err)) }
            }
        }
    }

    fun resendVerificationEmail() {
        val user = gateway.auth.currentUser
        if (user == null) {
            _state.update { it.copy(errorMessage = "Sign in first to resend your verification email.") }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(isLoading = true, errorMessage = null, infoMessage = null) }
            runCatching { user.sendEmailVerification().await() }
                .onSuccess {
                    _state.update {
                        it.copy(
                            isLoading = false,
                            infoMessage = "Verification link sent to ${user.email ?: "your email"}."
                        )
                    }
                }
                .onFailure { err ->
                    _state.update { it.copy(isLoading = false, errorMessage = mapAuthError(err)) }
                }
        }
    }

    fun checkEmailVerifiedAndProceed(requireStaffRole: Boolean) {
        val user = gateway.auth.currentUser
        if (user == null) {
            _state.update { it.copy(isSignedIn = false, verificationStatus = SessionVerificationStatus.IDLE) }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(isLoading = true, errorMessage = null, infoMessage = null) }
            runCatching { user.reload().await() }
                .onSuccess {
                    if (user.isEmailVerified) {
                        _state.update { it.copy(isEmailVerified = true) }
                        verifyCurrentSession(requireStaffRole = requireStaffRole, orgId = _state.value.activeOrgId)
                    } else {
                        _state.update {
                            it.copy(
                                isLoading = false,
                                verificationStatus = SessionVerificationStatus.EMAIL_VERIFICATION_REQUIRED,
                                errorMessage = "Email is still unverified. Click the link in your inbox (or spam folder) and try again."
                            )
                        }
                    }
                }
                .onFailure { err ->
                    _state.update { it.copy(isLoading = false, errorMessage = mapAuthError(err)) }
                }
        }
    }

    fun signInWithEmail(email: String, password: String, requireStaffRole: Boolean) {
        if (!isValidEmail(email) || password.length < 6) {
            _state.update { it.copy(errorMessage = "Enter a valid email and password (min 6 characters).") }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(isLoading = true, errorMessage = null, infoMessage = null) }
            runCatching {
                val res = gateway.auth.signInWithEmailAndPassword(email.trim(), password).await()
                val user = res.user ?: error("No user returned")
                if (!user.isEmailVerified) {
                    _state.update {
                        it.copy(
                            isLoading = false,
                            isSignedIn = true,
                            userUid = user.uid,
                            userEmail = user.email,
                            userDisplayName = user.displayName,
                            isEmailVerified = false,
                            membership = null,
                            verificationStatus = SessionVerificationStatus.EMAIL_VERIFICATION_REQUIRED,
                            infoMessage = "Please verify your email address to continue."
                        )
                    }
                    return@launch
                }
                _state.update {
                    it.copy(
                        isSignedIn = true,
                        userUid = user.uid,
                        userEmail = user.email,
                        userDisplayName = user.displayName,
                        userPhone = user.phoneNumber,
                        isEmailVerified = true
                    )
                }
                verifyCurrentSession(requireStaffRole = requireStaffRole, orgId = _state.value.activeOrgId)
            }.onFailure { err ->
                _state.update { it.copy(isLoading = false, errorMessage = mapAuthError(err)) }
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
                        isSignedIn = true,
                        userUid = user.uid,
                        userEmail = user.email,
                        userDisplayName = user.displayName,
                        userPhone = user.phoneNumber,
                        otpVerificationId = null
                    )
                }
                verifyCurrentSession(requireStaffRole = requireStaffRole, orgId = _state.value.activeOrgId)
            }.onFailure { err ->
                _state.update { it.copy(isLoading = false, errorMessage = mapAuthError(err)) }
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
        if (!isValidEmail(email)) {
            _state.update { it.copy(errorMessage = "Enter a valid email address first.") }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(isLoading = true, errorMessage = null, infoMessage = null) }
            runCatching { gateway.auth.sendPasswordResetEmail(email.trim()).await() }
                .onSuccess {
                    _state.update {
                        it.copy(
                            isLoading = false,
                            infoMessage = "Password reset link sent to ${email.trim()}.",
                            errorMessage = null
                        )
                    }
                }
                .onFailure { err ->
                    _state.update { it.copy(isLoading = false, errorMessage = mapAuthError(err)) }
                }
        }
    }

    fun acceptStaffInvitation(orgIdInput: String, rawCodeOrUri: String, onSuccessOrg: (String, String) -> Unit) {
        val orgId = orgIdInput.trim().lowercase()
        val code = rawCodeOrUri.trim()
        if (orgId.isBlank() || code.isBlank()) {
            _state.update { it.copy(errorMessage = "Enter both the Shop / Organization ID and staff invitation code (ST-...).") }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(isLoading = true, errorMessage = null, infoMessage = null) }
            when (val res = gateway.callAcceptStaffInvitation(orgId, code)) {
                is AppResult.Error -> _state.update { it.copy(isLoading = false, errorMessage = res.message) }
                is AppResult.Success -> {
                    val acceptedOrg = res.data["organizationId"] as? String ?: orgId
                    val branches = (res.data["branchIds"] as? List<*>)?.filterIsInstance<String>().orEmpty()
                    val firstBranch = branches.firstOrNull() ?: "$acceptedOrg-main"
                    onSuccessOrg(acceptedOrg, firstBranch)
                    verifyCurrentSession(requireStaffRole = true, orgId = acceptedOrg)
                }
            }
        }
    }

    fun redeemCustomerInvite(rawQrOrCode: String, orgIdInput: String, acceptedConsent: Boolean) {
        if (gateway.auth.currentUser == null) {
            savePendingInvite(orgIdInput, rawQrOrCode)
            _state.update {
                it.copy(errorMessage = "Please sign in or create an account first. Your invite is saved and ready to link.")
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
                            infoMessage = "Agreement linked securely. Note: this links your account only and does not enable OS device locks."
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
fun EmailVerificationScreen(
    email: String?,
    isLoading: Boolean,
    errorMessage: String?,
    infoMessage: String?,
    onCheckVerified: () -> Unit,
    onResendEmail: () -> Unit,
    onSignOut: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(EmiGuardSpacing.Xl),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = Icons.Outlined.MarkEmailUnread,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary
        )
        Spacer(modifier = Modifier.height(EmiGuardSpacing.Md))
        Text("Verify Your Email", style = MaterialTheme.typography.headlineMedium)
        Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
        Text(
            text = "We sent a verification link to ${email ?: "your email address"}. Open the link to verify your identity before accessing EMIGuard.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(EmiGuardSpacing.Lg))
        Button(
            onClick = onCheckVerified,
            enabled = !isLoading,
            modifier = Modifier.fillMaxWidth().height(48.dp)
        ) {
            if (isLoading) CircularProgressIndicator(modifier = Modifier.height(20.dp), strokeWidth = 2.dp)
            else Text("I Have Verified My Email")
        }
        Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
        OutlinedButton(
            onClick = onResendEmail,
            enabled = !isLoading,
            modifier = Modifier.fillMaxWidth().height(48.dp)
        ) {
            Text("Resend Verification Email")
        }
        Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
        TextButton(onClick = onSignOut) {
            Text("Use a different account")
        }
        errorMessage?.let {
            Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
            Text(text = it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelLarge)
        }
        infoMessage?.let {
            Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
            Text(text = it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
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
    onVerifyPhoneOtp: ((String) -> Unit)? = null,
    onEmailRegister: ((String, String, String, String) -> Unit)? = null
) {
    // 0 = Sign In, 1 = Create Account, 2 = Phone OTP, 3 = Forgot Password, 4 = QR / Invite
    var mode by remember { mutableStateOf(0) }
    var fullName by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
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
            if (showCustomerOnboarding) mode = 4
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

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(selected = mode == 0, onClick = { mode = 0 }, label = { Text("Sign In") })
            if (onEmailRegister != null) {
                FilterChip(selected = mode == 1, onClick = { mode = 1 }, label = { Text("Create") })
            }
            if (onSendPhoneOtp != null && onVerifyPhoneOtp != null) {
                FilterChip(selected = mode == 2, onClick = { mode = 2 }, label = { Text("OTP") })
            }
            if (showCustomerOnboarding) {
                FilterChip(selected = mode == 4, onClick = { mode = 4 }, label = { Text("QR") })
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
                        Text("Sign in to your account", style = MaterialTheme.typography.titleMedium)
                        Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
                        OutlinedTextField(
                            value = email,
                            onValueChange = { email = it },
                            label = { Text("Email address") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(EmiGuardSpacing.Md))
                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it },
                            label = { Text("Password") },
                            visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { passwordVisible = !passwordVisible }) {
                                    Icon(
                                        imageVector = if (passwordVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                        contentDescription = if (passwordVisible) "Hide password" else "Show password"
                                    )
                                }
                            },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            TextButton(onClick = { mode = 3 }) { Text("Forgot password?") }
                            if (onEmailRegister != null) {
                                TextButton(onClick = { mode = 1 }) { Text("Create account") }
                            }
                        }
                        Spacer(modifier = Modifier.height(EmiGuardSpacing.Xs))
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
                        Text("Create a new account", style = MaterialTheme.typography.titleMedium)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = if (showCustomerOnboarding) {
                                "Register to view and link your EMI agreement after verifying your email."
                            } else {
                                "Register with email to verify your identity, then set up your shop or accept a staff invitation. New accounts do not receive admin rights automatically."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(EmiGuardSpacing.Md))
                        OutlinedTextField(
                            value = fullName,
                            onValueChange = { fullName = it },
                            label = { Text("Full Name") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
                        OutlinedTextField(
                            value = email,
                            onValueChange = { email = it },
                            label = { Text("Email address") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it },
                            label = { Text("Password (min 8 chars)") },
                            visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { passwordVisible = !passwordVisible }) {
                                    Icon(
                                        imageVector = if (passwordVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                        contentDescription = if (passwordVisible) "Hide password" else "Show password"
                                    )
                                }
                            },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
                        OutlinedTextField(
                            value = confirmPassword,
                            onValueChange = { confirmPassword = it },
                            label = { Text("Confirm Password") },
                            visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(EmiGuardSpacing.Md))
                        Button(
                            onClick = { onEmailRegister?.invoke(fullName, email, password, confirmPassword) },
                            enabled = !uiState.isLoading,
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        ) {
                            if (uiState.isLoading) CircularProgressIndicator(modifier = Modifier.height(20.dp), strokeWidth = 2.dp)
                            else Text("Create Account & Verify Email")
                        }
                    }
                    2 -> {
                        Text("Sign in with Phone OTP", style = MaterialTheme.typography.titleMedium)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Enter your mobile number in E.164 format (+91...) to receive a one-time SMS verification code.",
                            style = MaterialTheme.typography.bodySmall,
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
                            TextButton(onClick = { onSendPhoneOtp?.invoke(phone.trim()) }) {
                                Text("Resend SMS code")
                            }
                        }
                    }
                    3 -> {
                        Text("Reset your password", style = MaterialTheme.typography.titleMedium)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Enter your registered email address and we will send a secure password reset link.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(EmiGuardSpacing.Md))
                        OutlinedTextField(
                            value = email,
                            onValueChange = { email = it },
                            label = { Text("Registered email address") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(EmiGuardSpacing.Md))
                        Button(
                            onClick = { onForgotPassword(email) },
                            enabled = !uiState.isLoading,
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        ) {
                            Text("Send Reset Link")
                        }
                        TextButton(onClick = { mode = 0 }) {
                            Text("Back to Sign In")
                        }
                    }
                    else -> {
                        Text(
                            text = "Link your EMI agreement using a single-use invitation code or QR. Account linking associates your profile with your agreement only — it never enables device-control permissions.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (!uiState.isSignedIn) {
                            Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
                            Text(
                                text = "Step 1: Sign in or create an account first. Scanned invites are retained automatically.",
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
