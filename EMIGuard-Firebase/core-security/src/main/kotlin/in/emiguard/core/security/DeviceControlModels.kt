package `in`.emiguard.core.security

/**
 * Single 9-state device financing lifecycle matching backend deviceControlEngine.ts.
 * Only the backend transitions state; RELEASED is strictly terminal.
 */
enum class DeviceControlState {
    CONSENT_PENDING,
    ENROLLED,
    OVERDUE,
    WARNED,
    PARTLY_RESTRICTED,
    RESTRICTED,
    DISPUTE_PAUSED,
    RELEASE_PENDING,
    RELEASED
}

enum class DeviceCommandAction {
    REMIND,
    NOTICE,
    RESTRICT_PARTIAL,
    RESTRICT_FULL,
    UNLOCK,
    ENABLE_LOCATION,
    STOP_LOCATION,
    RING,
    STOP_RING,
    BLOCK_FACTORY_RESET,
    CLEAR_FACTORY_RESET_BLOCK,
    RELEASE;

    /**
     * Safety invariant: UNLOCK, STOP_RING, RELEASE, STOP_LOCATION, and
     * CLEAR_FACTORY_RESET_BLOCK are NEVER blocked by feature flags.
     */
    val isUnblockableSafetyAction: Boolean
        get() = this == UNLOCK ||
            this == STOP_RING ||
            this == RELEASE ||
            this == STOP_LOCATION ||
            this == CLEAR_FACTORY_RESET_BLOCK
}

enum class ActiveRestrictionKind {
    PARTIAL_LOCK,
    FULL_LOCK,
    LOCATION_TRACKING,
    RINGING,
    FACTORY_RESET_BLOCK
}

enum class DeviceAuthorityMode {
    NORMAL_APP,
    DEVICE_OWNER_TEST,
    AUTHORIZED_DEVICE_LOCK_MANAGER,
    AUTHORIZED_OEM_FINANCING,
    SIMULATED_ONLY
}

enum class NoticeKind {
    PRE_DUE,
    OVERDUE,
    WARNING_30_DPD,
    FINAL_WARNING_60_DPD,
    RESTORATION_NOTICE
}

object EssentialServices {
    /**
     * Protected essential services under RBI Responsible Business Conduct (6 Aug 2026).
     * Never restricted under any mode or delinquency stage.
     */
    val ALWAYS_ALLOWED: List<String> = listOf(
        "EMERGENCY_CALLS",
        "SOS_ALERTS",
        "GOVT_ALERTS",
        "INCOMING_CALLS",
        "SMS_BASIC",
        "PAYMENT_ACCESS",
        "SUPPORT_ACCESS"
    )
}

data class SignedDeviceCommand(
    val commandId: String,
    val agreementId: String,
    val deviceId: String,
    val action: DeviceCommandAction,
    val issuedAtIso: String,
    val expiresAtIso: String,
    val nonce: String,
    val keyId: String,
    val issuerUid: String,
    val approverUid: String? = null,
    val autoStopAtIso: String? = null,
    val signatureHex: String
) {
    fun canonicalPayload(): String = listOf(
        commandId,
        agreementId,
        deviceId,
        action.name,
        issuedAtIso,
        expiresAtIso,
        nonce,
        keyId,
        issuerUid,
        approverUid ?: "",
        autoStopAtIso ?: ""
    ).joinToString("|")
}

data class OfflineReleaseToken(
    val tokenId: String,
    val agreementId: String,
    val deviceId: String,
    val action: String = "RELEASE",
    val issuedAtIso: String,
    val expiresAtIso: String,
    val nonce: String,
    val keyId: String,
    val signatureHex: String
) {
    fun canonicalPayload(): String = listOf(
        tokenId,
        agreementId,
        deviceId,
        action,
        issuedAtIso,
        expiresAtIso,
        nonce,
        keyId
    ).joinToString("|")
}

data class DeviceHealthSnapshot(
    val agreementId: String,
    val deviceId: String,
    val lastSeenAtIso: String,
    val appVersion: String,
    val permissions: Map<String, Boolean>,
    val isOnline: Boolean,
    val pendingCommandCount: Int,
    val failedCommandCount: Int,
    val activeRestrictions: List<ActiveRestrictionKind>,
    val providerMode: String
)

data class FullRestrictionApprovalItem(
    val requestId: String,
    val agreementId: String,
    val deviceId: String,
    val requesterUid: String,
    val requesterRole: String,
    val approverUid: String? = null,
    val reason: String,
    val status: String,
    val createdAtIso: String,
    val expiresAtIso: String
)

data class NoticeRecordUi(
    val noticeId: String,
    val agreementId: String,
    val kind: NoticeKind,
    val channel: String,
    val sentAtIso: String,
    val deliveredAtIso: String?,
    val status: String,
    val message: String
)

data class AdminAlertUi(
    val alertId: String,
    val agreementId: String,
    val deviceId: String,
    val type: String,
    val message: String,
    val distanceMeters: Int?,
    val autoLockTriggered: Boolean = false,
    val createdAtIso: String
)

data class LocationSampleRecord(
    val sampleId: String,
    val agreementId: String,
    val deviceId: String,
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float,
    val capturedAtIso: String,
    val expiresAtIso: String,
    val consentCaptured: Boolean,
    val visibleNotificationActive: Boolean
)
