package `in`.emiguard.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class TargetManufacturer(val displayName: String) {
    SAMSUNG("Samsung"),
    GOOGLE_PIXEL("Google Pixel"),
    MOTOROLA("Motorola"),
    ONEPLUS("OnePlus"),
    OPPO("Oppo"),
    REALME("Realme"),
    VIVO("Vivo"),
    IQOO("iQOO"),
    NOTHING("Nothing"),
    XIAOMI("Xiaomi"),
    REDMI("Redmi"),
    POCO("POCO"),
    INFINIX("Infinix"),
    TECNO("Tecno"),
    OTHER("Other");

    companion object {
        fun fromBuild(manufacturer: String, brand: String): TargetManufacturer {
            val m = manufacturer.trim().lowercase()
            val b = brand.trim().lowercase()
            return when {
                b.contains("poco") -> POCO
                b.contains("redmi") -> REDMI
                b.contains("iqoo") -> IQOO
                b.contains("realme") || m.contains("realme") -> REALME
                m.contains("samsung") -> SAMSUNG
                m.contains("google") && b.contains("pixel") -> GOOGLE_PIXEL
                m.contains("google") -> GOOGLE_PIXEL
                m.contains("motorola") || b.contains("moto") -> MOTOROLA
                m.contains("oneplus") -> ONEPLUS
                m.contains("oppo") -> OPPO
                m.contains("vivo") -> VIVO
                m.contains("nothing") -> NOTHING
                m.contains("xiaomi") || b.contains("xiaomi") -> XIAOMI
                m.contains("infinix") || b.contains("infinix") -> INFINIX
                m.contains("tecno") || b.contains("tecno") -> TECNO
                else -> OTHER
            }
        }
    }
}

@Serializable
enum class CompatibilityStatus(val label: String) {
    UNTESTED("Untested"),
    TESTING_IN_PROGRESS("Testing in progress"),
    COMPATIBLE_ORDINARY_MANAGEMENT("Compatible for ordinary management"),
    AUTHORIZED_FINANCING_COMPATIBLE("Authorized financing compatible"),
    PARTIALLY_SUPPORTED("Partially supported"),
    UNSUPPORTED("Unsupported"),
    REGRESSION_DETECTED("Regression detected");

    fun allowsAuthorizedFinancingWorkflow(authorizationVerified: Boolean): Boolean =
        this == AUTHORIZED_FINANCING_COMPATIBLE && authorizationVerified
}

@Serializable
enum class TestOutcome {
    UNTESTED,
    PASS,
    FAIL,
    PARTIAL,
    BLOCKED
}

@Serializable
enum class ProviderKind(val label: String) {
    COMPANY_OWNED_MANAGED_TEST("Company-Owned Managed Test"),
    AUTHORIZED_DEVICE_LOCK_MANAGER("Authorized DeviceLockManager (API 34+)"),
    AUTHORIZED_OEM_FINANCING("Authorized OEM Financing Provider"),
    SIMULATED_DEV("Simulated Development Provider"),
    UNSUPPORTED_DEVICE("Unsupported Device Handler")
}

@Serializable
enum class OfficialDlcPartner(val displayName: String) {
    GLOBETEK("Globetek"),
    TRUSTONIC("Trustonic"),
    UNSPECIFIED("Unspecified (Pending Partner Contract)")
}

@Serializable
enum class SafetyFailureKind {
    NETWORK_INTERRUPTION,
    SERVER_DOWNTIME,
    APP_CRASH_RECOVERY,
    EXPIRED_AUTH,
    DEVICE_RESTART,
    INVALID_RESPONSE,
    DUPLICATE_REQUEST,
    FIRMWARE_CHANGED,
    OPEN_DISPUTE,
    REPAYMENT_UNVERIFIED,
    AUTHORIZATION_MISSING
}

@Serializable
data class DeviceCapabilitySnapshot(
    val manufacturer: String,
    val brand: String,
    val normalizedManufacturer: TargetManufacturer,
    val model: String,
    val sdkInt: Int,
    val androidRelease: String,
    val firmwareVersion: String,
    val buildFingerprintHash: String,
    val supportsDeviceAdminFeature: Boolean,
    val supportsManagedUsersFeature: Boolean,
    val supportsOfficialDeviceLockApi: Boolean,
    val deviceLockServicePresent: Boolean,
    val isDeviceOwnerApp: Boolean,
    val isProfileOwnerApp: Boolean,
    val officialFinancingAuthorized: Boolean,
    val oemProviderAuthorized: Boolean,
    val appVersion: String,
    val isOnline: Boolean,
    val supportedEnrollmentCapabilities: List<String>,
    val detectedAtIso: String
)

@Serializable
data class CompatibilityRegistryEntry(
    val entryId: String,
    val organizationId: String,
    val manufacturer: TargetManufacturer,
    val model: String,
    val androidVersion: String,
    val sdkInt: Int,
    val firmwareVersion: String,
    val supportedFeatures: List<String> = emptyList(),
    val enrollmentTest: TestOutcome = TestOutcome.UNTESTED,
    val emergencyAccessTest: TestOutcome = TestOutcome.UNTESTED,
    val restorationTest: TestOutcome = TestOutcome.UNTESTED,
    val offlineRecoveryTest: TestOutcome = TestOutcome.UNTESTED,
    val permanentReleaseTest: TestOutcome = TestOutcome.UNTESTED,
    val compatibilityStatus: CompatibilityStatus = CompatibilityStatus.UNTESTED,
    val authorizationVerified: Boolean = false,
    val authorizationSource: String = "NONE",
    val recommendedProvider: ProviderKind = ProviderKind.UNSUPPORTED_DEVICE,
    val lastTestedDate: String? = null,
    val appVersion: String = "1.0.0",
    val evidenceSummary: String = "",
    val knownLimitations: List<String> = emptyList(),
    val deviceHealthNotes: String = ""
)

@Serializable
data class ProviderSelectionDecision(
    val selectedProvider: ProviderKind,
    val isSimulated: Boolean,
    val allowedForAuthorizedFinancing: Boolean,
    val warningBanner: String?,
    val blockingReasons: List<String>
)

@Serializable
data class RestorationVerificationResult(
    val agreementId: String,
    val requestedAtIso: String,
    val actualDeviceStateConfirmed: Boolean,
    val displayedStatus: String,
    val failureReason: SafetyFailureKind? = null,
    val userMessage: String
)
