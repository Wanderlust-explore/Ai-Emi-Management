package `in`.emiguard.core.security

import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import dagger.hilt.android.qualifiers.ApplicationContext
import `in`.emiguard.core.model.CompatibilityRegistryEntry
import `in`.emiguard.core.model.CompatibilityStatus
import `in`.emiguard.core.model.DeviceCapabilitySnapshot
import `in`.emiguard.core.model.OfficialDlcPartner
import `in`.emiguard.core.model.ProviderKind
import `in`.emiguard.core.model.ProviderSelectionDecision
import `in`.emiguard.core.model.ProviderStatusInfo
import `in`.emiguard.core.model.RestorationVerificationResult
import `in`.emiguard.core.model.SafetyFailureKind
import `in`.emiguard.core.model.TargetManufacturer
import java.security.MessageDigest
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Pure, testable Android compatibility evaluator & 5-provider selector.
 * Never assumes compatibility solely from OEM or Android version, and never
 * silently substitutes enterprise Device Owner mode for consumer financing.
 */
object CompatibilityEvaluator {

    const val ANDROID_14_API = 34
    const val ANDROID_15_API = 35
    const val ANDROID_16_API = 36

    fun hashFingerprint(rawFingerprint: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(rawFingerprint.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }.take(16)
    }

    fun selectProvider(
        snapshot: DeviceCapabilitySnapshot,
        registryEntry: CompatibilityRegistryEntry?,
        allowSimulatedProvider: Boolean,
        isOrdinaryManagedTestDevice: Boolean = false
    ): ProviderSelectionDecision {
        val blockers = mutableListOf<String>()

        // Detect firmware drift regression immediately
        val firmwareChanged = registryEntry != null &&
            registryEntry.firmwareVersion.isNotBlank() &&
            !registryEntry.firmwareVersion.equals("ANY_UNTESTED", ignoreCase = true) &&
            registryEntry.firmwareVersion != snapshot.firmwareVersion

        if (firmwareChanged) {
            blockers += "Firmware changed since last verification (${registryEntry!!.firmwareVersion} → ${snapshot.firmwareVersion}); re-testing required."
        }

        // Dev/staging simulated mode is explicit and never disguised as real management
        if (allowSimulatedProvider && !snapshot.officialFinancingAuthorized && !snapshot.oemProviderAuthorized) {
            val status = registryEntry?.compatibilityStatus ?: CompatibilityStatus.UNTESTED
            if (status == CompatibilityStatus.UNSUPPORTED) {
                return ProviderSelectionDecision(
                    selectedProvider = ProviderKind.UNSUPPORTED_DEVICE,
                    isSimulated = false,
                    allowedForAuthorizedFinancing = false,
                    warningBanner = "Device marked UNSUPPORTED in compatibility registry.",
                    blockingReasons = blockers + "Device model is marked UNSUPPORTED."
                )
            }
            return ProviderSelectionDecision(
                selectedProvider = ProviderKind.SIMULATED_DEV,
                isSimulated = true,
                allowedForAuthorizedFinancing = false,
                warningBanner = "SIMULATED_ONLY — commercial financing restrictions remain disabled until authorization exists.",
                blockingReasons = blockers + listOfNotNull(
                    if (status == CompatibilityStatus.UNTESTED) "Model status is UNTESTED — never assume compatibility." else null,
                    "Official financing authorization is not verified."
                )
            )
        }

        // Ordinary company-owned managed-device testing path (explicitly isolated!)
        if (isOrdinaryManagedTestDevice) {
            if (!snapshot.supportsManagedUsersFeature && !snapshot.supportsDeviceAdminFeature) {
                return ProviderSelectionDecision(
                    selectedProvider = ProviderKind.UNSUPPORTED_DEVICE,
                    isSimulated = false,
                    allowedForAuthorizedFinancing = false,
                    warningBanner = "Device lacks documented Android enterprise management features.",
                    blockingReasons = blockers + "Missing FEATURE_DEVICE_ADMIN / FEATURE_MANAGED_USERS."
                )
            }
            return ProviderSelectionDecision(
                selectedProvider = ProviderKind.COMPANY_OWNED_MANAGED_TEST,
                isSimulated = false,
                allowedForAuthorizedFinancing = false, // NEVER substitute for consumer financing!
                warningBanner = "Ordinary company-owned managed-device testing ONLY — not authorized for consumer financing.",
                blockingReasons = blockers + "Enterprise management cannot substitute for authorized consumer financing."
            )
        }

        // Authorized DeviceLockManager (Android 14 / API 34+)
        val eligibleForAuthorized =
            DeviceRestrictionPolicy.REAL_RESTRICTIONS_ENABLED &&
                !firmwareChanged &&
                registryEntry != null &&
                registryEntry.compatibilityStatus.allowsAuthorizedFinancingWorkflow(
                    authorizationVerified = registryEntry.authorizationVerified
                )

        if (eligibleForAuthorized && snapshot.supportsOfficialDeviceLockApi && snapshot.deviceLockServicePresent && snapshot.officialFinancingAuthorized) {
            return ProviderSelectionDecision(
                selectedProvider = ProviderKind.AUTHORIZED_DEVICE_LOCK_MANAGER,
                isSimulated = false,
                allowedForAuthorizedFinancing = true,
                warningBanner = null,
                blockingReasons = emptyList()
            )
        }

        // Authorized OEM financing provider
        if (eligibleForAuthorized && snapshot.oemProviderAuthorized) {
            return ProviderSelectionDecision(
                selectedProvider = ProviderKind.AUTHORIZED_OEM_FINANCING,
                isSimulated = false,
                allowedForAuthorizedFinancing = true,
                warningBanner = null,
                blockingReasons = emptyList()
            )
        }

        // Strict fail-closed fallback: block unsupported/untested/unauthorized devices
        if (!DeviceRestrictionPolicy.REAL_RESTRICTIONS_ENABLED) {
            blockers += "Commercial financing restrictions are hard-disabled pending authorization and legal review."
        }
        if (registryEntry == null || registryEntry.compatibilityStatus == CompatibilityStatus.UNTESTED) {
            blockers += "Device model/firmware is UNTESTED in the compatibility registry."
        } else if (registryEntry.compatibilityStatus == CompatibilityStatus.REGRESSION_DETECTED) {
            blockers += "REGRESSION_DETECTED — financing workflow blocked until resolved."
        } else if (registryEntry.compatibilityStatus == CompatibilityStatus.UNSUPPORTED) {
            blockers += "UNSUPPORTED device."
        } else if (registryEntry.compatibilityStatus == CompatibilityStatus.PARTIALLY_SUPPORTED) {
            blockers += "PARTIALLY_SUPPORTED — cannot enter full authorized financing workflow."
        }
        if (!snapshot.officialFinancingAuthorized && !snapshot.oemProviderAuthorized) {
            blockers += "No verified Google DeviceLockManager or OEM financing authorization."
        }

        return ProviderSelectionDecision(
            selectedProvider = ProviderKind.UNSUPPORTED_DEVICE,
            isSimulated = false,
            allowedForAuthorizedFinancing = false,
            warningBanner = "Blocked from authorized financing workflow until verified and authorized.",
            blockingReasons = blockers.distinct()
        )
    }

    /**
     * Never claims successful restoration unless the actual device state confirms release/restoration.
     */
    fun verifyRestorationState(
        agreementId: String,
        repaymentVerifiedByServer: Boolean,
        networkAvailable: Boolean,
        actualDeviceReportsRestored: Boolean,
        authExpired: Boolean = false,
        nowIso: String = Instant.now().toString()
    ): RestorationVerificationResult {
        if (authExpired) {
            return RestorationVerificationResult(
                agreementId = agreementId,
                requestedAtIso = nowIso,
                actualDeviceStateConfirmed = false,
                displayedStatus = "VERIFICATION_PENDING_AUTH",
                failureReason = SafetyFailureKind.EXPIRED_AUTH,
                userMessage = "Session expired. Please sign in again before confirming device restoration."
            )
        }
        if (!repaymentVerifiedByServer) {
            return RestorationVerificationResult(
                agreementId = agreementId,
                requestedAtIso = nowIso,
                actualDeviceStateConfirmed = false,
                displayedStatus = "REPAYMENT_UNVERIFIED",
                failureReason = SafetyFailureKind.REPAYMENT_UNVERIFIED,
                userMessage = "Repayment is not yet verified by the server. Restoration cannot be confirmed."
            )
        }
        if (!networkAvailable) {
            return RestorationVerificationResult(
                agreementId = agreementId,
                requestedAtIso = nowIso,
                actualDeviceStateConfirmed = false,
                displayedStatus = "PENDING_DEVICE_SYNC",
                failureReason = SafetyFailureKind.NETWORK_INTERRUPTION,
                userMessage = "Offline — restoration confirmation will sync once connectivity resumes."
            )
        }
        if (!actualDeviceReportsRestored) {
            return RestorationVerificationResult(
                agreementId = agreementId,
                requestedAtIso = nowIso,
                actualDeviceStateConfirmed = false,
                displayedStatus = "RESTORATION_NOT_CONFIRMED",
                failureReason = SafetyFailureKind.INVALID_RESPONSE,
                userMessage = "Actual device state has NOT confirmed restoration yet. Support can assist immediately."
            )
        }
        return RestorationVerificationResult(
            agreementId = agreementId,
            requestedAtIso = nowIso,
            actualDeviceStateConfirmed = true,
            displayedStatus = "RESTORED_CONFIRMED",
            failureReason = null,
            userMessage = "Device state confirms full restoration and release."
        )
    }
}

/**
 * Reusable documented-API Android Device Compatibility Engine.
 * Uses zero root access, zero hidden APIs, zero exploits, and zero permission bypasses.
 */
@Singleton
class DeviceCompatibilityEngine @Inject constructor(
    @ApplicationContext private val context: Context
) {
    fun detectCapabilities(
        appVersion: String,
        officialFinancingAuthorized: Boolean = false,
        oemProviderAuthorized: Boolean = false
    ): DeviceCapabilitySnapshot {
        val pm = context.packageManager
        val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
        val pkgName = context.packageName

        val hasDeviceAdmin = pm.hasSystemFeature(PackageManager.FEATURE_DEVICE_ADMIN)
        val hasManagedUsers = pm.hasSystemFeature(PackageManager.FEATURE_MANAGED_USERS)
        val sdkInt = Build.VERSION.SDK_INT
        val supportsDeviceLockApi = sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        // Use documented Context.DEVICE_LOCK_SERVICE ("device_lock") on API 34+; never probe hidden APIs.
        val deviceLockServicePresent = if (sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            runCatching { context.getSystemService(Context.DEVICE_LOCK_SERVICE) != null }.getOrDefault(false)
        } else {
            false
        }

        val isDeviceOwner = runCatching { dpm?.isDeviceOwnerApp(pkgName) == true }.getOrDefault(false)
        val isProfileOwner = runCatching { dpm?.isProfileOwnerApp(pkgName) == true }.getOrDefault(false)

        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val isOnline = runCatching {
            val net = cm?.activeNetwork ?: return@runCatching false
            val caps = cm.getNetworkCapabilities(net) ?: return@runCatching false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }.getOrDefault(false)

        val enrollmentCaps = buildList {
            add("CUSTOMER_ACCOUNT_QR_LINKING")
            if (hasDeviceAdmin) add("ORDINARY_DEVICE_ADMIN_API")
            if (hasManagedUsers) add("COMPANY_OWNED_MANAGED_TEST_ONLY")
            if (supportsDeviceLockApi && deviceLockServicePresent) add("DEVICELOCK_API_PRESENT_UNVERIFIED")
        }

        return DeviceCapabilitySnapshot(
            manufacturer = Build.MANUFACTURER ?: "Unknown",
            brand = Build.BRAND ?: "Unknown",
            normalizedManufacturer = TargetManufacturer.fromBuild(Build.MANUFACTURER ?: "", Build.BRAND ?: ""),
            model = Build.MODEL ?: "Unknown",
            sdkInt = sdkInt,
            androidRelease = Build.VERSION.RELEASE ?: "Unknown",
            firmwareVersion = Build.DISPLAY ?: "Unknown",
            buildFingerprintHash = CompatibilityEvaluator.hashFingerprint(Build.FINGERPRINT ?: "unknown"),
            supportsDeviceAdminFeature = hasDeviceAdmin,
            supportsManagedUsersFeature = hasManagedUsers,
            supportsOfficialDeviceLockApi = supportsDeviceLockApi,
            deviceLockServicePresent = deviceLockServicePresent,
            isDeviceOwnerApp = isDeviceOwner,
            isProfileOwnerApp = isProfileOwner,
            officialFinancingAuthorized = officialFinancingAuthorized,
            oemProviderAuthorized = oemProviderAuthorized,
            appVersion = appVersion,
            isOnline = isOnline,
            supportedEnrollmentCapabilities = enrollmentCaps,
            detectedAtIso = Instant.now().toString()
        )
    }
}

/**
 * Isolated implementations for the 5-provider architecture.
 */
@Singleton
class CompanyOwnedManagedTestProvider @Inject constructor() : FinancingProviderAdapter {
    override val providerId: String = "emiguard-company-owned-test-v1"
    override val isSimulated: Boolean = false

    override fun evaluateStatus(
        agreementId: String,
        consentCaptured: Boolean,
        hasOpenDispute: Boolean,
        outstandingPaise: Long
    ): ProviderStatusInfo = ProviderStatusInfo(
        recordId = "cotest_$agreementId",
        agreementId = agreementId,
        providerId = providerId,
        mode = "COMPANY_OWNED_TEST_ONLY",
        realRestrictionsEnabled = false,
        consentCaptured = consentCaptured,
        enrollmentStatus = if (consentCaptured) "ORDINARY_TEST_MODE" else "CONSENT_PENDING",
        deviceStatusLabel = "Company-owned managed test only (NOT consumer financing)",
        lastSyncedAt = Instant.now().toString(),
        note = "Never substituted for unauthorized consumer smartphone financing."
    )
}

@Singleton
class AuthorizedDeviceLockManagerProvider @Inject constructor() : FinancingProviderAdapter {
    override val providerId: String = "android-devicelockmanager-api34"
    override val isSimulated: Boolean = false
    val supportedOfficialPartners: List<OfficialDlcPartner> = listOf(
        OfficialDlcPartner.GLOBETEK,
        OfficialDlcPartner.TRUSTONIC
    )
    var activePartner: OfficialDlcPartner = OfficialDlcPartner.UNSPECIFIED
        private set

    override fun evaluateStatus(
        agreementId: String,
        consentCaptured: Boolean,
        hasOpenDispute: Boolean,
        outstandingPaise: Long
    ): ProviderStatusInfo = ProviderStatusInfo(
        recordId = "dlm_$agreementId",
        agreementId = agreementId,
        providerId = providerId,
        mode = "DISABLED_PENDING_AUTHORIZATION",
        realRestrictionsEnabled = false,
        consentCaptured = consentCaptured,
        enrollmentStatus = "AUTHORIZATION_REQUIRED",
        deviceStatusLabel = "Disabled: awaiting official DLC partner authorization (Globetek / Trustonic)",
        lastSyncedAt = Instant.now().toString(),
        note = "Google's DLC team confirms official Device Lock Controller access is available exclusively through Globetek and Trustonic. Active partner: ${activePartner.displayName}."
    )
}

@Singleton
class AuthorizedOemFinancingProvider @Inject constructor() : FinancingProviderAdapter {
    override val providerId: String = "authorized-oem-financing-adapter"
    override val isSimulated: Boolean = false

    override fun evaluateStatus(
        agreementId: String,
        consentCaptured: Boolean,
        hasOpenDispute: Boolean,
        outstandingPaise: Long
    ): ProviderStatusInfo = ProviderStatusInfo(
        recordId = "oem_$agreementId",
        agreementId = agreementId,
        providerId = providerId,
        mode = "DISABLED_PENDING_OEM_CONTRACT",
        realRestrictionsEnabled = false,
        consentCaptured = consentCaptured,
        enrollmentStatus = "AUTHORIZATION_REQUIRED",
        deviceStatusLabel = "Disabled: awaiting manufacturer financing contract",
        lastSyncedAt = Instant.now().toString(),
        note = "No OEM workaround or private API calls permitted."
    )
}

@Singleton
class UnsupportedDeviceProvider @Inject constructor() : FinancingProviderAdapter {
    override val providerId: String = "unsupported-device-handler"
    override val isSimulated: Boolean = false

    override fun evaluateStatus(
        agreementId: String,
        consentCaptured: Boolean,
        hasOpenDispute: Boolean,
        outstandingPaise: Long
    ): ProviderStatusInfo = ProviderStatusInfo(
        recordId = "unsup_$agreementId",
        agreementId = agreementId,
        providerId = providerId,
        mode = "UNSUPPORTED_BLOCKED",
        realRestrictionsEnabled = false,
        consentCaptured = consentCaptured,
        enrollmentStatus = "BLOCKED_UNSUPPORTED",
        deviceStatusLabel = "Unsupported or unverified device — financing control blocked",
        lastSyncedAt = Instant.now().toString(),
        note = "Customer retains full device access, emergency calling, and support."
    )
}
