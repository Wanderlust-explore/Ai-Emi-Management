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
    val REAL_RESTRICTIONS_ENABLED: Boolean =
        GeneratedRestrictionConfig.REAL_DEVICE_RESTRICTIONS_ENABLED &&
            BuildConfig.REAL_DEVICE_RESTRICTIONS_ENABLED
    val REQUIRE_DOCUMENTED_PLATFORM_AUTHORIZATION: Boolean =
        GeneratedRestrictionConfig.REQUIRE_DOCUMENTED_PLATFORM_AUTHORIZATION &&
            BuildConfig.REQUIRE_DOCUMENTED_PLATFORM_AUTHORIZATION
    val REQUIRE_EXPLICIT_CUSTOMER_CONSENT: Boolean =
        GeneratedRestrictionConfig.REQUIRE_EXPLICIT_CUSTOMER_CONSENT &&
            BuildConfig.REQUIRE_EXPLICIT_CUSTOMER_CONSENT
    val EMERGENCY_ACCESS_ALWAYS_ALLOWED: Boolean =
        GeneratedRestrictionConfig.EMERGENCY_ACCESS_ALWAYS_ALLOWED &&
            BuildConfig.EMERGENCY_ACCESS_ALWAYS_ALLOWED
    val PROVIDER_MODE: String =
        if (REAL_RESTRICTIONS_ENABLED) GeneratedRestrictionConfig.PROVIDER_MODE else "SIMULATED_ONLY"

    fun isFeatureEnabled(flag: FinancingFeatureFlag): Boolean {
        val buildFlag = when (flag) {
            FinancingFeatureFlag.LOCK -> BuildConfig.FLAG_LOCK
            FinancingFeatureFlag.LOCATION -> BuildConfig.FLAG_LOCATION
            FinancingFeatureFlag.RELOCATION_ALERT -> BuildConfig.FLAG_RELOCATION_ALERT
            FinancingFeatureFlag.RING -> BuildConfig.FLAG_RING
            FinancingFeatureFlag.FACTORY_RESET_BLOCK -> BuildConfig.FLAG_FACTORY_RESET_BLOCK
            FinancingFeatureFlag.REMINDERS -> BuildConfig.FLAG_REMINDERS
        }
        return REAL_RESTRICTIONS_ENABLED &&
            GeneratedRestrictionConfig.featureDefault(flag) &&
            buildFlag
    }

    /**
     * Safety invariant: UNLOCK, STOP_RING, RELEASE, STOP_LOCATION, and
     * CLEAR_FACTORY_RESET_BLOCK are NEVER blocked by feature flags.
     */
    fun isActionPermittedByFlags(action: String): Boolean = when (action) {
        "UNLOCK", "STOP_RING", "RELEASE", "STOP_LOCATION", "CLEAR_FACTORY_RESET_BLOCK" -> true
        "REMIND", "NOTICE" -> isFeatureEnabled(FinancingFeatureFlag.REMINDERS)
        "RESTRICT_PARTIAL", "RESTRICT_FULL" -> isFeatureEnabled(FinancingFeatureFlag.LOCK)
        "ENABLE_LOCATION" -> isFeatureEnabled(FinancingFeatureFlag.LOCATION)
        "RELOCATION_ALERT" -> isFeatureEnabled(FinancingFeatureFlag.RELOCATION_ALERT)
        "RING" -> isFeatureEnabled(FinancingFeatureFlag.RING)
        "BLOCK_FACTORY_RESET" -> isFeatureEnabled(FinancingFeatureFlag.FACTORY_RESET_BLOCK)
        else -> false
    }

    fun computeRequiredLiftActions(
        activeRestrictions: Collection<String>,
        flagLookup: (FinancingFeatureFlag) -> Boolean = ::isFeatureEnabled
    ): List<String> = buildList {
        if (
            (activeRestrictions.contains("PARTIAL_LOCK") || activeRestrictions.contains("FULL_LOCK")) &&
            !flagLookup(FinancingFeatureFlag.LOCK)
        ) {
            add("UNLOCK")
        }
        if (activeRestrictions.contains("LOCATION_TRACKING") && !flagLookup(FinancingFeatureFlag.LOCATION)) {
            add("STOP_LOCATION")
        }
        if (activeRestrictions.contains("RINGING") && !flagLookup(FinancingFeatureFlag.RING)) {
            add("STOP_RING")
        }
        if (activeRestrictions.contains("FACTORY_RESET_BLOCK") && !flagLookup(FinancingFeatureFlag.FACTORY_RESET_BLOCK)) {
            add("CLEAR_FACTORY_RESET_BLOCK")
        }
    }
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
