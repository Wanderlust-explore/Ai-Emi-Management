package `in`.emiguard.admin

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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import `in`.emiguard.core.designsystem.theme.EmiGuardSpacing
import `in`.emiguard.feature.auth.AuthUiState
import org.json.JSONObject
import java.util.UUID

data class ShopOnboardingDraft(
    val step: Int = 1,
    val orgSlug: String = "",
    val shopName: String = "",
    val ownerName: String = "",
    val mobile: String = "",
    val email: String = "",
    val address: String = "",
    val city: String = "",
    val state: String = "",
    val pinCode: String = "",
    val gstin: String = "",
    val shopLogoUrl: String = "",
    val branchName: String = "Main Showroom",
    val branchCode: String = "MAIN",
    val upiId: String = "",
    val idempotencyKey: String = UUID.randomUUID().toString()
) {
    fun toJson(): String = JSONObject().apply {
        put("step", step)
        put("orgSlug", orgSlug)
        put("shopName", shopName)
        put("ownerName", ownerName)
        put("mobile", mobile)
        put("email", email)
        put("address", address)
        put("city", city)
        put("state", state)
        put("pinCode", pinCode)
        put("gstin", gstin)
        put("shopLogoUrl", shopLogoUrl)
        put("branchName", branchName)
        put("branchCode", branchCode)
        put("upiId", upiId)
        put("idempotencyKey", idempotencyKey)
    }.toString()

    companion object {
        fun fromJson(raw: String): ShopOnboardingDraft? = runCatching {
            if (raw.isBlank()) return null
            val j = JSONObject(raw)
            ShopOnboardingDraft(
                step = j.optInt("step", 1).coerceIn(1, 5),
                orgSlug = j.optString("orgSlug", ""),
                shopName = j.optString("shopName", ""),
                ownerName = j.optString("ownerName", ""),
                mobile = j.optString("mobile", ""),
                email = j.optString("email", ""),
                address = j.optString("address", ""),
                city = j.optString("city", ""),
                state = j.optString("state", ""),
                pinCode = j.optString("pinCode", ""),
                gstin = j.optString("gstin", ""),
                shopLogoUrl = j.optString("shopLogoUrl", ""),
                branchName = j.optString("branchName", "Main Showroom"),
                branchCode = j.optString("branchCode", "MAIN"),
                upiId = j.optString("upiId", ""),
                idempotencyKey = j.optString("idempotencyKey", UUID.randomUUID().toString())
            )
        }.getOrNull()
    }
}

@Composable
fun ShopOnboardingScreen(
    authState: AuthUiState,
    savedDraftJson: String,
    isSubmitting: Boolean,
    statusMessage: String?,
    onSaveDraft: (String) -> Unit,
    onSubmitOrganization: (ShopOnboardingDraft) -> Unit,
    onAcceptStaffInvite: (String, String) -> Unit,
    onSignOut: () -> Unit
) {
    var mode by remember { mutableStateOf(0) } // 0 = New Shop Setup Wizard, 1 = Join via Staff Invite
    var draft by remember {
        mutableStateOf(
            ShopOnboardingDraft.fromJson(savedDraftJson) ?: ShopOnboardingDraft(
                ownerName = authState.userDisplayName ?: "",
                email = authState.userEmail ?: "",
                mobile = authState.userPhone ?: ""
            )
        )
    }
    var validationError by remember { mutableStateOf<String?>(null) }
    var inviteOrgId by remember { mutableStateOf("") }
    var inviteCode by remember { mutableStateOf("") }

    // Persist incomplete onboarding progress across restarts
    LaunchedEffect(draft) {
        onSaveDraft(draft.toJson())
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(EmiGuardSpacing.Xl),
        verticalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Md)
    ) {
        Text("Set Up EMIGuard Admin", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
        Text(
            text = "Signed in as ${authState.userEmail ?: authState.userPhone ?: authState.userUid}. No active shop membership was found for this account yet.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (authState.revokedOrgIds.isNotEmpty()) {
            Text(
                text = "Previous membership revoked for: ${authState.revokedOrgIds.joinToString(", ")}.",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.error
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = mode == 0, onClick = { mode = 0 }, label = { Text("Create New Shop") })
            FilterChip(selected = mode == 1, onClick = { mode = 1 }, label = { Text("Join With Invite") })
        }

        if (mode == 1) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(EmiGuardSpacing.Lg), verticalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Sm)) {
                    Text("Accept Staff Invitation", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "Enter the organization ID and one-time staff invite code (ST-...) provided by your shop owner.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = inviteOrgId,
                        onValueChange = { inviteOrgId = it },
                        label = { Text("Shop / Organization ID") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = inviteCode,
                        onValueChange = { inviteCode = it },
                        label = { Text("Staff Invite Code (ST-...) or URI") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = { onAcceptStaffInvite(inviteOrgId, inviteCode) },
                        enabled = !authState.isLoading && inviteOrgId.isNotBlank() && inviteCode.isNotBlank(),
                        modifier = Modifier.fillMaxWidth().height(48.dp)
                    ) {
                        if (authState.isLoading) CircularProgressIndicator(modifier = Modifier.height(20.dp), strokeWidth = 2.dp)
                        else Text("Accept Invitation & Open Console")
                    }
                }
            }
        } else {
            val totalSteps = 5
            LinearProgressIndicator(
                progress = { draft.step / totalSteps.toFloat() },
                modifier = Modifier.fillMaxWidth()
            )
            Text("Step ${draft.step} of $totalSteps", style = MaterialTheme.typography.labelLarge)

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(EmiGuardSpacing.Lg), verticalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Sm)) {
                    when (draft.step) {
                        1 -> {
                            Text("Account Verified", style = MaterialTheme.typography.titleMedium)
                            Text("UID: ${authState.userUid ?: "—"}", style = MaterialTheme.typography.bodySmall)
                            Text("Email: ${authState.userEmail ?: "Phone OTP user"}", style = MaterialTheme.typography.bodySmall)
                            Text("Phone: ${authState.userPhone ?: "Not linked"}", style = MaterialTheme.typography.bodySmall)
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                "Completing this wizard creates a new shop organization where you become the initial OWNER scoped strictly to that shop.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        2 -> {
                            Text("Shop Details", style = MaterialTheme.typography.titleMedium)
                            OutlinedTextField(
                                value = draft.shopName,
                                onValueChange = { name ->
                                    val autoSlug = name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')
                                    draft = draft.copy(
                                        shopName = name,
                                        orgSlug = if (draft.orgSlug.isBlank()) autoSlug else draft.orgSlug
                                    )
                                },
                                label = { Text("Shop Name *") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = draft.orgSlug,
                                onValueChange = { draft = draft.copy(orgSlug = it.lowercase().replace(Regex("[^a-z0-9-]"), "")) },
                                label = { Text("Unique Shop ID Slug (e.g. shivam-electronics) *") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = draft.ownerName,
                                onValueChange = { draft = draft.copy(ownerName = it) },
                                label = { Text("Owner Full Name *") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = draft.address,
                                onValueChange = { draft = draft.copy(address = it) },
                                label = { Text("Business Address *") },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = draft.city,
                                    onValueChange = { draft = draft.copy(city = it) },
                                    label = { Text("City *") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = draft.state,
                                    onValueChange = { draft = draft.copy(state = it) },
                                    label = { Text("State *") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = draft.pinCode,
                                    onValueChange = { draft = draft.copy(pinCode = it.filter(Char::isDigit).take(6)) },
                                    label = { Text("PIN Code (6 digits)") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = draft.gstin,
                                    onValueChange = { draft = draft.copy(gstin = it.uppercase().take(15)) },
                                    label = { Text("GSTIN (optional)") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            OutlinedTextField(
                                value = draft.shopLogoUrl,
                                onValueChange = { draft = draft.copy(shopLogoUrl = it) },
                                label = { Text("Shop Logo HTTPS URL (optional)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        3 -> {
                            Text("Primary Branch Details", style = MaterialTheme.typography.titleMedium)
                            OutlinedTextField(
                                value = draft.branchName,
                                onValueChange = { draft = draft.copy(branchName = it) },
                                label = { Text("Main Branch Name *") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = draft.branchCode,
                                onValueChange = { draft = draft.copy(branchCode = it.uppercase().take(12)) },
                                label = { Text("Branch Code (e.g. MAIN) *") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        4 -> {
                            Text("Support & Payment Information", style = MaterialTheme.typography.titleMedium)
                            OutlinedTextField(
                                value = draft.mobile,
                                onValueChange = { draft = draft.copy(mobile = it) },
                                label = { Text("Support Mobile Number (+91...) *") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = draft.email,
                                onValueChange = { draft = draft.copy(email = it) },
                                label = { Text("Support Email *") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = draft.upiId,
                                onValueChange = { draft = draft.copy(upiId = it) },
                                label = { Text("Business UPI ID (optional)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        else -> {
                            Text("Review & Confirm", style = MaterialTheme.typography.titleMedium)
                            Text("Shop: ${draft.shopName} (${draft.orgSlug})", style = MaterialTheme.typography.bodyMedium)
                            Text("Owner: ${draft.ownerName}", style = MaterialTheme.typography.bodySmall)
                            Text("Branch: ${draft.branchName} (${draft.branchCode})", style = MaterialTheme.typography.bodySmall)
                            Text("Address: ${draft.address}, ${draft.city}, ${draft.state} ${draft.pinCode}", style = MaterialTheme.typography.bodySmall)
                            Text("Support: ${draft.mobile} • ${draft.email}", style = MaterialTheme.typography.bodySmall)
                            if (draft.upiId.isNotBlank()) {
                                Text("UPI: ${draft.upiId}", style = MaterialTheme.typography.bodySmall)
                            }
                            if (draft.gstin.isNotBlank()) {
                                Text("GSTIN: ${draft.gstin}", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }

                    validationError?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelLarge)
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (draft.step > 1) {
                            OutlinedButton(
                                onClick = {
                                    validationError = null
                                    draft = draft.copy(step = draft.step - 1)
                                },
                                modifier = Modifier.weight(1f)
                            ) { Text("Back") }
                        }
                        if (draft.step < totalSteps) {
                            Button(
                                onClick = {
                                    val err = when (draft.step) {
                                        2 -> when {
                                            draft.shopName.trim().length < 2 -> "Enter your shop name."
                                            draft.orgSlug.length < 3 -> "Shop ID slug must be at least 3 characters."
                                            draft.ownerName.trim().length < 2 -> "Enter the owner name."
                                            draft.address.trim().length < 4 -> "Enter your business address."
                                            draft.city.isBlank() || draft.state.isBlank() -> "Enter city and state."
                                            draft.pinCode.isNotBlank() && draft.pinCode.length != 6 -> "PIN code must be 6 digits."
                                            draft.shopLogoUrl.isNotBlank() && !draft.shopLogoUrl.startsWith("https://") -> "Logo URL must use https://."
                                            else -> null
                                        }
                                        3 -> when {
                                            draft.branchName.isBlank() || draft.branchCode.isBlank() -> "Enter main branch name and code."
                                            else -> null
                                        }
                                        4 -> when {
                                            draft.mobile.trim().length < 10 -> "Enter a valid support mobile number."
                                            !draft.email.contains("@") -> "Enter a valid support email address."
                                            else -> null
                                        }
                                        else -> null
                                    }
                                    if (err != null) validationError = err
                                    else {
                                        validationError = null
                                        draft = draft.copy(step = draft.step + 1)
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            ) { Text("Continue") }
                        } else {
                            Button(
                                onClick = { onSubmitOrganization(draft) },
                                enabled = !isSubmitting,
                                modifier = Modifier.weight(1f)
                            ) {
                                if (isSubmitting) CircularProgressIndicator(modifier = Modifier.height(20.dp), strokeWidth = 2.dp)
                                else Text("Create Shop & Finish")
                            }
                        }
                    }
                }
            }
        }

        statusMessage?.let {
            Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
        }
        authState.errorMessage?.let {
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelLarge)
        }
        authState.infoMessage?.let {
            Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
        }

        TextButton(onClick = onSignOut) {
            Text("Sign Out")
        }
    }
}
