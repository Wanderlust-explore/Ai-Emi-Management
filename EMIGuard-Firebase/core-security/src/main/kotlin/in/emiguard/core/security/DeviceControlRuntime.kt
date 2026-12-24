package `in`.emiguard.core.security

import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.KeyFactory
import java.security.PublicKey
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.time.Instant
import java.util.Base64

/**
 * Clock abstraction for deterministic unit testing (e.g., DPD 29/30/59/60, ring timeout, TTL).
 */
interface ControlClock {
    fun now(): Instant
}

object SystemControlClock : ControlClock {
    override fun now(): Instant = Instant.now()
}

/**
 * Mutable snapshot of effective runtime flags (strictly disable-only:
 * callers may only pass false to disable a feature already enabled by config).
 */
data class EffectiveControlFlags(
    val masterEnabled: Boolean = DeviceRestrictionPolicy.REAL_RESTRICTIONS_ENABLED,
    val lock: Boolean = DeviceRestrictionPolicy.isFeatureEnabled(FinancingFeatureFlag.LOCK),
    val location: Boolean = DeviceRestrictionPolicy.isFeatureEnabled(FinancingFeatureFlag.LOCATION),
    val relocationAlert: Boolean = DeviceRestrictionPolicy.isFeatureEnabled(FinancingFeatureFlag.RELOCATION_ALERT),
    val ring: Boolean = DeviceRestrictionPolicy.isFeatureEnabled(FinancingFeatureFlag.RING),
    val factoryResetBlock: Boolean = DeviceRestrictionPolicy.isFeatureEnabled(FinancingFeatureFlag.FACTORY_RESET_BLOCK),
    val reminders: Boolean = DeviceRestrictionPolicy.isFeatureEnabled(FinancingFeatureFlag.REMINDERS)
) {
    fun isFeatureEnabled(flag: FinancingFeatureFlag): Boolean {
        if (!masterEnabled) return false
        return when (flag) {
            FinancingFeatureFlag.LOCK -> lock
            FinancingFeatureFlag.LOCATION -> location
            FinancingFeatureFlag.RELOCATION_ALERT -> relocationAlert
            FinancingFeatureFlag.RING -> ring
            FinancingFeatureFlag.FACTORY_RESET_BLOCK -> factoryResetBlock
            FinancingFeatureFlag.REMINDERS -> reminders
        }
    }

    fun isActionPermitted(action: DeviceCommandAction): Boolean {
        if (action.isUnblockableSafetyAction) return true
        return when (action) {
            DeviceCommandAction.REMIND, DeviceCommandAction.NOTICE ->
                isFeatureEnabled(FinancingFeatureFlag.REMINDERS)
            DeviceCommandAction.RESTRICT_PARTIAL, DeviceCommandAction.RESTRICT_FULL ->
                isFeatureEnabled(FinancingFeatureFlag.LOCK)
            DeviceCommandAction.ENABLE_LOCATION ->
                isFeatureEnabled(FinancingFeatureFlag.LOCATION)
            DeviceCommandAction.RING ->
                isFeatureEnabled(FinancingFeatureFlag.RING)
            DeviceCommandAction.BLOCK_FACTORY_RESET ->
                isFeatureEnabled(FinancingFeatureFlag.FACTORY_RESET_BLOCK)
            else -> false
        }
    }

    /**
     * Disable-only clamp: an external env/remote override can NEVER turn a flag ON.
     */
    fun clampDisableOnly(
        masterOverride: Boolean = true,
        lockOverride: Boolean = true,
        locationOverride: Boolean = true,
        relocationOverride: Boolean = true,
        ringOverride: Boolean = true,
        factoryResetOverride: Boolean = true,
        remindersOverride: Boolean = true
    ): EffectiveControlFlags = EffectiveControlFlags(
        masterEnabled = masterEnabled && masterOverride,
        lock = lock && lockOverride,
        location = location && locationOverride,
        relocationAlert = relocationAlert && relocationOverride,
        ring = ring && ringOverride,
        factoryResetBlock = factoryResetBlock && factoryResetOverride,
        reminders = reminders && remindersOverride
    )
}

/**
 * Verify-only ECDSA P-256 (SHA256withECDSA, DER hex signature) verifier.
 * Android apps ONLY hold the backend's public key (X.509 SPKI PEM) — they have
 * NO signing method and CANNOT extract a secret capable of forging commands or tokens.
 */
object EcdsaCommandVerifier {
    private val HEX_EVEN = Regex("^[0-9a-fA-F]+$")

    fun parsePublicKeyPem(publicKeyPem: String): PublicKey {
        val base64 = publicKeyPem
            .replace("-----BEGIN PUBLIC KEY-----", "")
            .replace("-----END PUBLIC KEY-----", "")
            .replace("\\s".toRegex(), "")
        val der = Base64.getDecoder().decode(base64)
        return KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(der))
    }

    fun verifyHex(publicKeyPem: String, canonicalPayload: String, providedHex: String): Boolean {
        if (providedHex.isEmpty() || providedHex.length % 2 != 0 || !HEX_EVEN.matches(providedHex)) {
            return false
        }
        return runCatching {
            val publicKey = parsePublicKeyPem(publicKeyPem)
            val sig = Signature.getInstance("SHA256withECDSA")
            sig.initVerify(publicKey)
            sig.update(canonicalPayload.toByteArray(StandardCharsets.UTF_8))
            sig.verify(hexToBytes(providedHex))
        }.getOrDefault(false)
    }

    private fun hexToBytes(hex: String): ByteArray {
        val out = ByteArray(hex.length / 2)
        for (i in out.indices) {
            out[i] = hex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
        return out
    }
}

/**
 * Verify-only public key ring supporting zero-downtime key rotation.
 * Apps load ONLY X.509 SPKI public keys from BuildConfig (:core-security) — never private keys.
 */
class PublicKeyRing(
    keys: Map<String, String> = emptyMap()
) {
    private val ring: Map<String, String> = keys.filter { (k, v) -> k.isNotBlank() && v.isNotBlank() }

    fun getPublicKeyPem(keyId: String): String? = if (keyId.isBlank()) null else ring[keyId]

    fun hasAnyKey(): Boolean = ring.isNotEmpty()

    companion object {
        fun single(keyId: String, publicKeyPem: String): PublicKeyRing =
            PublicKeyRing(if (keyId.isBlank() || publicKeyPem.isBlank()) emptyMap() else mapOf(keyId to publicKeyPem))

        /**
         * Reads active + optional previous ECDSA P-256 public key from :core-security BuildConfig.
         * Both app-admin and app-customer inherit these verify-only fields.
         */
        fun fromBuildConfig(): PublicKeyRing = PublicKeyRing(
            buildMap {
                if (BuildConfig.DEVICE_COMMAND_KEY_ID.isNotBlank() &&
                    BuildConfig.DEVICE_COMMAND_PUBLIC_KEY_PEM.isNotBlank()
                ) {
                    put(BuildConfig.DEVICE_COMMAND_KEY_ID, BuildConfig.DEVICE_COMMAND_PUBLIC_KEY_PEM)
                }
                if (BuildConfig.DEVICE_COMMAND_PREVIOUS_KEY_ID.isNotBlank() &&
                    BuildConfig.DEVICE_COMMAND_PREVIOUS_PUBLIC_KEY_PEM.isNotBlank()
                ) {
                    put(
                        BuildConfig.DEVICE_COMMAND_PREVIOUS_KEY_ID,
                        BuildConfig.DEVICE_COMMAND_PREVIOUS_PUBLIC_KEY_PEM
                    )
                }
            }
        )
    }
}

/**
 * Persistent replay protection store tracking BOTH IDs and nonces
 * so used command IDs and offline release codes remain rejected after app restart and phone reboot.
 */
interface ReplayNonceStore {
    fun hasCommand(commandId: String, nonce: String): Boolean
    fun recordCommand(commandId: String, nonce: String)
    fun hasOfflineToken(tokenId: String, nonce: String): Boolean
    fun recordOfflineToken(tokenId: String, nonce: String)
}

class InMemoryReplayNonceStore(
    private val commandIds: MutableSet<String> = mutableSetOf(),
    private val commandNonces: MutableSet<String> = mutableSetOf(),
    private val offlineTokenIds: MutableSet<String> = mutableSetOf(),
    private val offlineTokenNonces: MutableSet<String> = mutableSetOf()
) : ReplayNonceStore {
    override fun hasCommand(commandId: String, nonce: String): Boolean =
        commandIds.contains(commandId) || commandNonces.contains(nonce)

    override fun recordCommand(commandId: String, nonce: String) {
        commandIds.add(commandId)
        commandNonces.add(nonce)
    }

    override fun hasOfflineToken(tokenId: String, nonce: String): Boolean =
        offlineTokenIds.contains(tokenId) || offlineTokenNonces.contains(nonce)

    override fun recordOfflineToken(tokenId: String, nonce: String) {
        offlineTokenIds.add(tokenId)
        offlineTokenNonces.add(nonce)
    }
}

/**
 * Atomic, fsynced file-backed replay store (safe for app restart and device reboot).
 * Uses line-oriented format `CMD_ID:<id>`, `CMD_NONCE:<n>`, `TOK_ID:<id>`, `TOK_NONCE:<n>`.
 */
class FileReplayNonceStore(private val backingFile: File) : ReplayNonceStore {
    private val commandIds = linkedSetOf<String>()
    private val commandNonces = linkedSetOf<String>()
    private val offlineTokenIds = linkedSetOf<String>()
    private val offlineTokenNonces = linkedSetOf<String>()

    init {
        load()
    }

    private fun load() {
        if (!backingFile.exists()) return
        backingFile.readLines(StandardCharsets.UTF_8).forEach { line ->
            when {
                line.startsWith("CMD_ID:") -> commandIds.add(line.removePrefix("CMD_ID:"))
                line.startsWith("CMD_NONCE:") -> commandNonces.add(line.removePrefix("CMD_NONCE:"))
                line.startsWith("TOK_ID:") -> offlineTokenIds.add(line.removePrefix("TOK_ID:"))
                line.startsWith("TOK_NONCE:") -> offlineTokenNonces.add(line.removePrefix("TOK_NONCE:"))
            }
        }
    }

    private fun persistAtomic() {
        backingFile.parentFile?.mkdirs()
        val tmpFile = File(backingFile.parentFile, "${backingFile.name}.tmp")
        val content = buildString {
            commandIds.forEach { append("CMD_ID:").append(it).append('\n') }
            commandNonces.forEach { append("CMD_NONCE:").append(it).append('\n') }
            offlineTokenIds.forEach { append("TOK_ID:").append(it).append('\n') }
            offlineTokenNonces.forEach { append("TOK_NONCE:").append(it).append('\n') }
        }
        FileOutputStream(tmpFile).use { fos ->
            fos.write(content.toByteArray(StandardCharsets.UTF_8))
            fos.fd.sync()
        }
        Files.move(
            tmpFile.toPath(),
            backingFile.toPath(),
            StandardCopyOption.REPLACE_EXISTING,
            StandardCopyOption.ATOMIC_MOVE
        )
    }

    @Synchronized
    override fun hasCommand(commandId: String, nonce: String): Boolean =
        commandIds.contains(commandId) || commandNonces.contains(nonce)

    @Synchronized
    override fun recordCommand(commandId: String, nonce: String) {
        commandIds.add(commandId)
        commandNonces.add(nonce)
        persistAtomic()
    }

    @Synchronized
    override fun hasOfflineToken(tokenId: String, nonce: String): Boolean =
        offlineTokenIds.contains(tokenId) || offlineTokenNonces.contains(nonce)

    @Synchronized
    override fun recordOfflineToken(tokenId: String, nonce: String) {
        offlineTokenIds.add(tokenId)
        offlineTokenNonces.add(nonce)
        persistAtomic()
    }
}

sealed class CommandVerificationResult {
    data object Accepted : CommandVerificationResult()
    data class Rejected(val reason: String) : CommandVerificationResult()
}

/**
 * Device-side verifier for backend-signed financing control commands.
 * Enforces: device binding, persistent commandId + nonce replay protection, expiry window,
 * asymmetric ECDSA P-256 public-key ring check (never bypasses verification if key is missing/rotated),
 * permanently-released guard, and disable-only flag checks.
 */
class CommandVerifier(
    private val clock: ControlClock,
    private val publicKeyRing: PublicKeyRing,
    private val expectedDeviceId: String,
    private val replayStore: ReplayNonceStore = InMemoryReplayNonceStore()
) {
    constructor(
        clock: ControlClock,
        publicKeyPem: String,
        expectedDeviceId: String,
        keyId: String = "test-k1",
        replayStore: ReplayNonceStore = InMemoryReplayNonceStore()
    ) : this(clock, PublicKeyRing.single(keyId, publicKeyPem), expectedDeviceId, replayStore)

    fun verify(
        cmd: SignedDeviceCommand,
        flags: EffectiveControlFlags,
        isPermanentlyReleased: Boolean
    ): CommandVerificationResult {
        if (cmd.deviceId != expectedDeviceId) {
            return CommandVerificationResult.Rejected("WRONG_DEVICE")
        }
        if (replayStore.hasCommand(cmd.commandId, cmd.nonce)) {
            return CommandVerificationResult.Rejected("REPLAY_DETECTED")
        }
        val expiresAt = runCatching { Instant.parse(cmd.expiresAtIso) }.getOrNull()
            ?: return CommandVerificationResult.Rejected("INVALID_EXPIRY")
        if (clock.now().isAfter(expiresAt)) {
            return CommandVerificationResult.Rejected("COMMAND_EXPIRED")
        }
        val pubKeyPem = publicKeyRing.getPublicKeyPem(cmd.keyId)
            ?: return CommandVerificationResult.Rejected("KEY_MISSING_OR_UNKNOWN")
        if (!EcdsaCommandVerifier.verifyHex(pubKeyPem, cmd.canonicalPayload(), cmd.signatureHex)) {
            return CommandVerificationResult.Rejected("INVALID_SIGNATURE")
        }
        if (isPermanentlyReleased && !cmd.action.isUnblockableSafetyAction) {
            return CommandVerificationResult.Rejected("ALREADY_RELEASED")
        }
        if (!flags.isActionPermitted(cmd.action)) {
            return CommandVerificationResult.Rejected("FLAG_DISABLED")
        }
        replayStore.recordCommand(cmd.commandId, cmd.nonce)
        return CommandVerificationResult.Accepted
    }
}

/**
 * Verifies backend-signed offline release tokens using the pinned ECDSA P-256 public key ring.
 * Tokens are bound to agreementId + deviceId, expire cleanly, and are persistently single-use.
 */
class OfflineReleaseTokenVerifier(
    private val clock: ControlClock,
    private val publicKeyRing: PublicKeyRing,
    private val expectedDeviceId: String,
    private val expectedAgreementId: String,
    private val replayStore: ReplayNonceStore = InMemoryReplayNonceStore()
) {
    constructor(
        clock: ControlClock,
        publicKeyPem: String,
        expectedDeviceId: String,
        expectedAgreementId: String,
        keyId: String = "test-k1",
        replayStore: ReplayNonceStore = InMemoryReplayNonceStore()
    ) : this(
        clock,
        PublicKeyRing.single(keyId, publicKeyPem),
        expectedDeviceId,
        expectedAgreementId,
        replayStore
    )

    fun verify(token: OfflineReleaseToken): CommandVerificationResult {
        if (token.action != "RELEASE") {
            return CommandVerificationResult.Rejected("INVALID_ACTION")
        }
        if (token.deviceId != expectedDeviceId) {
            return CommandVerificationResult.Rejected("WRONG_DEVICE")
        }
        if (token.agreementId != expectedAgreementId) {
            return CommandVerificationResult.Rejected("WRONG_AGREEMENT")
        }
        if (replayStore.hasOfflineToken(token.tokenId, token.nonce)) {
            return CommandVerificationResult.Rejected("TOKEN_ALREADY_USED")
        }
        val expiresAt = runCatching { Instant.parse(token.expiresAtIso) }.getOrNull()
            ?: return CommandVerificationResult.Rejected("INVALID_EXPIRY")
        if (clock.now().isAfter(expiresAt)) {
            return CommandVerificationResult.Rejected("TOKEN_EXPIRED")
        }
        val pubKeyPem = publicKeyRing.getPublicKeyPem(token.keyId)
            ?: return CommandVerificationResult.Rejected("KEY_MISSING_OR_UNKNOWN")
        if (!EcdsaCommandVerifier.verifyHex(pubKeyPem, token.canonicalPayload(), token.signatureHex)) {
            return CommandVerificationResult.Rejected("INVALID_SIGNATURE")
        }
        replayStore.recordOfflineToken(token.tokenId, token.nonce)
        return CommandVerificationResult.Accepted
    }
}

/**
 * Privacy-preserving location controller:
 * - Requires feature flag ON (master AND location)
 * - Requires explicit customer consent
 * - Requires a visible foreground notification
 * - Automatically prunes samples past short retention TTL
 */
interface LocationPrivacyController {
    fun recordSample(
        agreementId: String,
        deviceId: String,
        latitude: Double,
        longitude: Double,
        accuracyMeters: Float,
        consentCaptured: Boolean,
        visibleNotificationActive: Boolean,
        flags: EffectiveControlFlags
    ): LocationSampleRecord?

    fun stopTracking()
    fun pruneExpired(): Int
    fun activeSamples(): List<LocationSampleRecord>
}

class FakeLocationPrivacyController(
    private val clock: ControlClock,
    private val retentionHours: Long = GeneratedRestrictionConfig.LOCATION_RETENTION_HOURS.toLong()
) : LocationPrivacyController {
    private val samples = mutableListOf<LocationSampleRecord>()
    var isTrackingActive: Boolean = false
        private set

    override fun recordSample(
        agreementId: String,
        deviceId: String,
        latitude: Double,
        longitude: Double,
        accuracyMeters: Float,
        consentCaptured: Boolean,
        visibleNotificationActive: Boolean,
        flags: EffectiveControlFlags
    ): LocationSampleRecord? {
        if (!flags.isFeatureEnabled(FinancingFeatureFlag.LOCATION)) return null
        if (!consentCaptured || !visibleNotificationActive) return null
        val now = clock.now()
        val rec = LocationSampleRecord(
            sampleId = "loc_${samples.size + 1}",
            agreementId = agreementId,
            deviceId = deviceId,
            latitude = latitude,
            longitude = longitude,
            accuracyMeters = accuracyMeters,
            capturedAtIso = now.toString(),
            expiresAtIso = now.plusSeconds(retentionHours * 3600L).toString(),
            consentCaptured = true,
            visibleNotificationActive = true
        )
        samples.add(rec)
        isTrackingActive = true
        return rec
    }

    override fun stopTracking() {
        isTrackingActive = false
    }

    override fun pruneExpired(): Int {
        val now = clock.now()
        val before = samples.size
        samples.removeAll { !Instant.parse(it.expiresAtIso).isAfter(now) }
        return before - samples.size
    }

    override fun activeSamples(): List<LocationSampleRecord> = samples.toList()
}

/**
 * Audit record for ring start/stop events.
 */
data class RingAuditEntry(
    val action: String,
    val actorUid: String,
    val isAuthorizedAdmin: Boolean,
    val customerRequested: Boolean,
    val reason: String,
    val timestampIso: String
)

/**
 * Lost-device ring controller with automatic timeout.
 * Allowed starters: linked customer, OR authorized admin strictly at the customer's logged request.
 * Allowed stoppers: either side (customer or authorized admin) or automatic timeout.
 */
interface CustomerRingController {
    val isRinging: Boolean
    val autoStopAt: Instant?
    val auditLog: List<RingAuditEntry>
    fun startCustomerRing(
        requestedByCustomer: Boolean,
        flags: EffectiveControlFlags,
        actorUid: String = "customer",
        isAuthorizedAdmin: Boolean = false,
        reason: String = "Customer requested lost-device ring"
    ): Boolean
    fun stopRing(actorUid: String = "customer", isAuthorizedAdmin: Boolean = false, reason: String = "Stopped")
    fun checkAutoTimeout(): Boolean
}

class FakeCustomerRingController(
    private val clock: ControlClock,
    private val maxDurationSeconds: Long = GeneratedRestrictionConfig.RING_MAX_DURATION_SECONDS.toLong()
) : CustomerRingController {
    override var isRinging: Boolean = false
        private set
    override var autoStopAt: Instant? = null
        private set
    private val _auditLog = mutableListOf<RingAuditEntry>()
    override val auditLog: List<RingAuditEntry>
        get() = _auditLog.toList()

    override fun startCustomerRing(
        requestedByCustomer: Boolean,
        flags: EffectiveControlFlags,
        actorUid: String,
        isAuthorizedAdmin: Boolean,
        reason: String
    ): Boolean {
        if (!requestedByCustomer) return false
        if (actorUid != "customer" && !isAuthorizedAdmin) return false
        if (isAuthorizedAdmin && reason.trim().length < 5) return false
        if (!flags.isFeatureEnabled(FinancingFeatureFlag.RING)) return false
        isRinging = true
        autoStopAt = clock.now().plusSeconds(maxDurationSeconds)
        _auditLog.add(
            RingAuditEntry(
                action = "RING_STARTED",
                actorUid = actorUid,
                isAuthorizedAdmin = isAuthorizedAdmin,
                customerRequested = true,
                reason = reason.trim(),
                timestampIso = clock.now().toString()
            )
        )
        return true
    }

    override fun stopRing(actorUid: String, isAuthorizedAdmin: Boolean, reason: String) {
        isRinging = false
        autoStopAt = null
        _auditLog.add(
            RingAuditEntry(
                action = "RING_STOPPED",
                actorUid = actorUid,
                isAuthorizedAdmin = isAuthorizedAdmin,
                customerRequested = !isAuthorizedAdmin && actorUid != "auto-timeout",
                reason = reason.trim(),
                timestampIso = clock.now().toString()
            )
        )
    }

    override fun checkAutoTimeout(): Boolean {
        val stopAt = autoStopAt ?: return false
        if (!clock.now().isBefore(stopAt)) {
            stopRing(actorUid = "auto-timeout", isAuthorizedAdmin = false, reason = "Auto-timeout expired")
            return true
        }
        return false
    }
}

/**
 * Result of device-side reconciliation after reboot or connectivity restoration.
 */
data class RebootReconciliationReport(
    val liftedActions: List<DeviceCommandAction>,
    val ringAutoStopped: Boolean,
    val prunedLocationSamples: Int,
    val pendingReleaseRetryRequired: Boolean
)

/**
 * Runs on BOOT_COMPLETED / network restore to enforce safety invariants:
 * - Turning any flag OFF immediately lifts that active restriction
 * - Timed-out rings auto-stop
 * - Expired location entries are pruned
 * - RELEASE_PENDING always schedules a retry until device confirmation completes
 */
class RebootReconciler(
    private val locationController: LocationPrivacyController,
    private val ringController: CustomerRingController
) {
    fun reconcile(
        state: DeviceControlState,
        activeRestrictions: MutableSet<ActiveRestrictionKind>,
        flags: EffectiveControlFlags
    ): RebootReconciliationReport {
        val lifted = mutableListOf<DeviceCommandAction>()

        if (state == DeviceControlState.RELEASE_PENDING || state == DeviceControlState.RELEASED) {
            if (activeRestrictions.isNotEmpty()) {
                lifted.add(DeviceCommandAction.RELEASE)
                activeRestrictions.clear()
            }
            locationController.stopTracking()
            ringController.stopRing()
            val pruned = locationController.pruneExpired()
            return RebootReconciliationReport(
                liftedActions = lifted,
                ringAutoStopped = false,
                prunedLocationSamples = pruned,
                pendingReleaseRetryRequired = state == DeviceControlState.RELEASE_PENDING
            )
        }

        if (
            (activeRestrictions.contains(ActiveRestrictionKind.PARTIAL_LOCK) ||
                activeRestrictions.contains(ActiveRestrictionKind.FULL_LOCK)) &&
            !flags.isFeatureEnabled(FinancingFeatureFlag.LOCK)
        ) {
            activeRestrictions.remove(ActiveRestrictionKind.PARTIAL_LOCK)
            activeRestrictions.remove(ActiveRestrictionKind.FULL_LOCK)
            lifted.add(DeviceCommandAction.UNLOCK)
        }

        if (
            activeRestrictions.contains(ActiveRestrictionKind.LOCATION_TRACKING) &&
            !flags.isFeatureEnabled(FinancingFeatureFlag.LOCATION)
        ) {
            activeRestrictions.remove(ActiveRestrictionKind.LOCATION_TRACKING)
            locationController.stopTracking()
            lifted.add(DeviceCommandAction.STOP_LOCATION)
        }

        var ringTimedOut = ringController.checkAutoTimeout()
        if (
            activeRestrictions.contains(ActiveRestrictionKind.RINGING) &&
            (!flags.isFeatureEnabled(FinancingFeatureFlag.RING) || ringTimedOut)
        ) {
            activeRestrictions.remove(ActiveRestrictionKind.RINGING)
            ringController.stopRing()
            if (!ringTimedOut) {
                lifted.add(DeviceCommandAction.STOP_RING)
            }
        }

        if (
            activeRestrictions.contains(ActiveRestrictionKind.FACTORY_RESET_BLOCK) &&
            !flags.isFeatureEnabled(FinancingFeatureFlag.FACTORY_RESET_BLOCK)
        ) {
            activeRestrictions.remove(ActiveRestrictionKind.FACTORY_RESET_BLOCK)
            lifted.add(DeviceCommandAction.CLEAR_FACTORY_RESET_BLOCK)
        }

        val pruned = locationController.pruneExpired()
        return RebootReconciliationReport(
            liftedActions = lifted,
            ringAutoStopped = ringTimedOut,
            prunedLocationSamples = pruned,
            pendingReleaseRetryRequired = false
        )
    }
}

/**
 * Deterministic fake provider strictly for automated testing and simulations.
 * Never performs real OS control.
 */
class FakeDeviceControlProvider(
    val authorityMode: DeviceAuthorityMode = DeviceAuthorityMode.SIMULATED_ONLY
) {
    val providerId: String = "fake-android-device-control-v1"
    val isSimulated: Boolean = true
    val appliedCommands: MutableList<SignedDeviceCommand> = mutableListOf()
    val activeRestrictions: MutableSet<ActiveRestrictionKind> = mutableSetOf()
    var failNextCount: Int = 0
    var managementRelinquished: Boolean = false
        private set

    fun apply(cmd: SignedDeviceCommand): Result<Unit> {
        if (failNextCount > 0) {
            failNextCount -= 1
            return Result.failure(IllegalStateException("Simulated transient device failure"))
        }
        if (
            cmd.action == DeviceCommandAction.BLOCK_FACTORY_RESET &&
            authorityMode != DeviceAuthorityMode.DEVICE_OWNER_TEST &&
            authorityMode != DeviceAuthorityMode.AUTHORIZED_OEM_FINANCING
        ) {
            return Result.failure(
                UnsupportedOperationException("Factory reset block unavailable under $authorityMode")
            )
        }
        when (cmd.action) {
            DeviceCommandAction.RESTRICT_PARTIAL -> activeRestrictions.add(ActiveRestrictionKind.PARTIAL_LOCK)
            DeviceCommandAction.RESTRICT_FULL -> {
                activeRestrictions.remove(ActiveRestrictionKind.PARTIAL_LOCK)
                activeRestrictions.add(ActiveRestrictionKind.FULL_LOCK)
            }
            DeviceCommandAction.UNLOCK -> {
                activeRestrictions.remove(ActiveRestrictionKind.PARTIAL_LOCK)
                activeRestrictions.remove(ActiveRestrictionKind.FULL_LOCK)
            }
            DeviceCommandAction.ENABLE_LOCATION -> activeRestrictions.add(ActiveRestrictionKind.LOCATION_TRACKING)
            DeviceCommandAction.STOP_LOCATION -> activeRestrictions.remove(ActiveRestrictionKind.LOCATION_TRACKING)
            DeviceCommandAction.RING -> activeRestrictions.add(ActiveRestrictionKind.RINGING)
            DeviceCommandAction.STOP_RING -> activeRestrictions.remove(ActiveRestrictionKind.RINGING)
            DeviceCommandAction.BLOCK_FACTORY_RESET -> activeRestrictions.add(ActiveRestrictionKind.FACTORY_RESET_BLOCK)
            DeviceCommandAction.CLEAR_FACTORY_RESET_BLOCK -> activeRestrictions.remove(ActiveRestrictionKind.FACTORY_RESET_BLOCK)
            DeviceCommandAction.RELEASE -> {
                activeRestrictions.clear()
                managementRelinquished = true
            }
            DeviceCommandAction.REMIND, DeviceCommandAction.NOTICE -> Unit
        }
        appliedCommands.add(cmd)
        return Result.success(Unit)
    }
}
