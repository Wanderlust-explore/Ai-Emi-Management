package `in`.emiguard.core.security

import `in`.emiguard.core.model.ProviderStatusInfo
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Modular device-financing provider boundary.
 * REAL OS-level device restrictions remain strictly DISABLED until official Android/Google/OEM
 * financing authorization, independent legal review, explicit customer consent, and physical
 * safety testing are documented and approved.
 */
interface FinancingProviderAdapter {
    val providerId: String
    val isSimulated: Boolean

    fun evaluateStatus(
        agreementId: String,
        consentCaptured: Boolean,
        hasOpenDispute: Boolean,
        outstandingPaise: Long
    ): ProviderStatusInfo
}

object DeviceRestrictionPolicy {
    const val REAL_RESTRICTIONS_ENABLED: Boolean = false
    const val REQUIRE_DOCUMENTED_PLATFORM_AUTHORIZATION: Boolean = true
    const val REQUIRE_EXPLICIT_CUSTOMER_CONSENT: Boolean = true
    const val EMERGENCY_ACCESS_ALWAYS_ALLOWED: Boolean = true
}

@Singleton
class SimulatedFinancingProvider @Inject constructor() : FinancingProviderAdapter {
    override val providerId: String = "emiguard-dev-simulator-v1"
    override val isSimulated: Boolean = true

    override fun evaluateStatus(
        agreementId: String,
        consentCaptured: Boolean,
        hasOpenDispute: Boolean,
        outstandingPaise: Long
    ): ProviderStatusInfo {
        check(!DeviceRestrictionPolicy.REAL_RESTRICTIONS_ENABLED) {
            "Real device restrictions are hard-disabled in this build."
        }
        val (status, label, note) = when {
            !consentCaptured -> Triple(
                "CONSENT_PENDING",
                "Simulated: Consent Required",
                "No simulated enrollment until customer consent is recorded."
            )
            outstandingPaise <= 0L -> Triple(
                "RELEASED",
                "Simulated: Released (Paid in Full)",
                "Agreement complete. Permanently released."
            )
            hasOpenDispute -> Triple(
                "DISPUTE_PAUSED",
                "Simulated: Protected (Open Dispute)",
                "Dispute active — reminder escalation paused."
            )
            else -> Triple(
                "SIMULATED_ENROLLED",
                "Simulated: Active (No OS Control)",
                "SIMULATED_ONLY — not real device management."
            )
        }
        return ProviderStatusInfo(
            recordId = "prov_$agreementId",
            agreementId = agreementId,
            providerId = providerId,
            mode = "SIMULATED_ONLY",
            realRestrictionsEnabled = false,
            consentCaptured = consentCaptured,
            enrollmentStatus = status,
            deviceStatusLabel = label,
            lastSyncedAt = Instant.now().toString(),
            note = note
        )
    }
}

/**
 * Validates customer QR invitation URIs strictly for account-linking format.
 * Rejects QR codes containing sensitive PII or OS-management provisioning commands.
 * Matches backend parseAndValidateQrInvitePayload() rules exactly.
 */
object QrInviteParser {
    data class ParsedInvite(val organizationId: String, val inviteCode: String)

    private val forbiddenTokens = listOf(
        "provisioning",
        "dpc",
        "admin_component",
        "phone=",
        "email=",
        "aadhaar",
        "pan=",
        "amount="
    )

    fun parse(rawPayload: String): ParsedInvite? {
        val trimmed = rawPayload.trim()
        if (!trimmed.startsWith("emiguard://invite?")) return null
        val lower = trimmed.lowercase()
        if (forbiddenTokens.any { lower.contains(it) }) return null

        val query = trimmed.substringAfter("invite?")
        val params = mutableMapOf<String, String>()
        for (part in query.split("&")) {
            val idx = part.indexOf('=')
            if (idx <= 0) continue
            val key = part.substring(0, idx)
            val value = part.substring(idx + 1)
            if (key != "org" && key != "code") return null
            params[key] = value
        }
        val org = params["org"]?.takeIf { it.matches(Regex("^[a-zA-Z0-9_\\-]{1,128}$")) } ?: return null
        val code = params["code"]?.uppercase()?.takeIf { it.matches(Regex("^EG-[A-Z0-9]{8,40}$")) } ?: return null
        return ParsedInvite(organizationId = org, inviteCode = code)
    }

    fun isValidManualCode(rawCode: String): Boolean =
        rawCode.trim().uppercase().matches(Regex("^EG-[A-Z0-9]{8,40}$"))
}
