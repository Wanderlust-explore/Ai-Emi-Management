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
import dagger.hilt.android.lifecycle.HiltViewModel
import `in`.emiguard.core.common.AppResult
import `in`.emiguard.core.database.OfflineCacheDao
import `in`.emiguard.core.designsystem.theme.EmiGuardSpacing
import `in`.emiguard.core.firebase.EmiGuardFirebaseGateway
import `in`.emiguard.core.model.StaffMembership
import `in`.emiguard.core.security.QrInviteParser
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import javax.inject.Inject

data class AuthUiState(
    val isLoading: Boolean = false,
    val isSignedIn: Boolean = false,
    val userUid: String? = null,
    val userEmail: String? = null,
    val membership: StaffMembership? = null,
    val activeOrgId: String = "shivam-electronics",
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
            _state.update { it.copy(isSignedIn = true, userUid = current.uid, userEmail = current.email) }
        }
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
                                    membership = activeMem
                                )
                            }
                        }
                    }
                } else {
                    _state.update {
                        it.copy(isLoading = false, isSignedIn = true, userUid = user.uid, userEmail = user.email)
                    }
                }
            }.onFailure { err ->
                _state.update { it.copy(isLoading = false, errorMessage = err.message ?: "Sign-in failed") }
            }
        }
    }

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
        if (!acceptedConsent) {
            _state.update { it.copy(errorMessage = "Please accept the agreement and privacy notice to continue.") }
            return
        }
        val parsed = QrInviteParser.parse(rawQrOrCode)
        val orgId = parsed?.organizationId ?: orgIdInput.trim()
        val code = parsed?.inviteCode ?: rawQrOrCode.trim().uppercase()
        if (orgId.isBlank() || code.isBlank()) {
            _state.update { it.copy(errorMessage = "Enter a valid organization ID and invite code (or scan QR).") }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(isLoading = true, errorMessage = null) }
            when (val res = gateway.callRedeemCustomerInvitation(orgId, code, acceptedConsent)) {
                is AppResult.Error -> _state.update { it.copy(isLoading = false, errorMessage = res.message) }
                is AppResult.Success -> {
                    val agrId = res.data["agreementId"] as? String
                    _state.update {
                        it.copy(
                            isLoading = false,
                            activeOrgId = orgId,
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
    onRedeemInvite: (String, String, Boolean) -> Unit
) {
    var mode by remember { mutableStateOf(0) } // 0 = Email, 1 = Phone OTP notice, 2 = Invite QR
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var orgId by remember { mutableStateOf("shivam-electronics") }
    var inviteCode by remember { mutableStateOf("") }
    var acceptedPrivacy by remember { mutableStateOf(false) }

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
            if (showCustomerOnboarding) {
                FilterChip(selected = mode == 2, onClick = { mode = 2 }, label = { Text("QR / Invite Code") })
            }
        }
        Spacer(modifier = Modifier.height(EmiGuardSpacing.Md))

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(modifier = Modifier.padding(EmiGuardSpacing.Lg)) {
                if (mode == 0) {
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
                } else {
                    Text(
                        text = "Link your Shivam Electronics EMI agreement using your single-use invitation code or QR. This only links your customer account — it does NOT grant device-control access.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(EmiGuardSpacing.Md))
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
                        label = { Text("Invite code (e.g. EG-A1B2C3D4)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
                    OutlinedButton(
                        onClick = { inviteCode = "emiguard://invite?org=$orgId&code=$inviteCode" },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Outlined.QrCodeScanner, contentDescription = null)
                        Spacer(modifier = Modifier.padding(4.dp))
                        Text("Validate QR Payload Format")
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
                        enabled = !uiState.isLoading,
                        modifier = Modifier.fillMaxWidth().height(48.dp)
                    ) {
                        Text("Link Agreement")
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
