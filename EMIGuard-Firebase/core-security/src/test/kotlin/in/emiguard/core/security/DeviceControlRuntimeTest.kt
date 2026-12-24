package `in`.emiguard.core.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.time.Instant
import java.util.Base64

class DeviceControlRuntimeTest {

    private class FakeClock(private var current: Instant) : ControlClock {
        override fun now(): Instant = current
        fun advanceSeconds(seconds: Long) {
            current = current.plusSeconds(seconds)
        }
    }

    private fun generateTestKeyPair(): KeyPair {
        val gen = KeyPairGenerator.getInstance("EC")
        gen.initialize(ECGenParameterSpec("secp256r1"))
        return gen.generateKeyPair()
    }

    private fun toPublicKeyPem(keyPair: KeyPair): String {
        val b64 = Base64.getMimeEncoder(64, "\n".toByteArray(StandardCharsets.US_ASCII))
            .encodeToString(keyPair.public.encoded)
        return "-----BEGIN PUBLIC KEY-----\n$b64\n-----END PUBLIC KEY-----\n"
    }

    private fun signWithPrivateKeyForTest(keyPair: KeyPair, canonicalPayload: String): String {
        val sig = Signature.getInstance("SHA256withECDSA")
        sig.initSign(keyPair.private)
        sig.update(canonicalPayload.toByteArray(StandardCharsets.UTF_8))
        return sig.sign().joinToString("") { "%02x".format(it) }
    }

    private val serverKeyPair = generateTestKeyPair()
    private val serverPublicKeyPem = toPublicKeyPem(serverKeyPair)
    private val attackerKeyPair = generateTestKeyPair()

    private fun allFlagsOnForTest() = EffectiveControlFlags(
        masterEnabled = true,
        lock = true,
        location = true,
        relocationAlert = true,
        ring = true,
        factoryResetBlock = true,
        reminders = true
    )

    private fun signCommand(
        clock: FakeClock,
        action: DeviceCommandAction,
        deviceId: String = "dev-1",
        agreementId: String = "agr-1",
        nonce: String = "nonce-${action.name}-1",
        commandId: String = "cmd-$nonce",
        keyId: String = "test-k1",
        keyPair: KeyPair = serverKeyPair,
        ttlSeconds: Long = 900L,
        approverUid: String? = null
    ): SignedDeviceCommand {
        val now = clock.now()
        val unsigned = SignedDeviceCommand(
            commandId = commandId,
            agreementId = agreementId,
            deviceId = deviceId,
            action = action,
            issuedAtIso = now.toString(),
            expiresAtIso = now.plusSeconds(ttlSeconds).toString(),
            nonce = nonce,
            keyId = keyId,
            issuerUid = "staff-1",
            approverUid = approverUid,
            signatureHex = ""
        )
        return unsigned.copy(
            signatureHex = signWithPrivateKeyForTest(keyPair, unsigned.canonicalPayload())
        )
    }

    @Test
    fun allGeneratedFlagsDefaultToOffAndNeverBlockSafetyActions() {
        assertFalse(GeneratedRestrictionConfig.REAL_DEVICE_RESTRICTIONS_ENABLED)
        assertFalse(DeviceRestrictionPolicy.REAL_RESTRICTIONS_ENABLED)
        for (flag in FinancingFeatureFlag.entries) {
            assertFalse("Flag ${flag.key} must default false", GeneratedRestrictionConfig.featureDefault(flag))
            assertFalse("Policy flag ${flag.key} must default false", DeviceRestrictionPolicy.isFeatureEnabled(flag))
        }
        assertTrue(DeviceRestrictionPolicy.isActionPermittedByFlags("UNLOCK"))
        assertTrue(DeviceRestrictionPolicy.isActionPermittedByFlags("STOP_RING"))
        assertTrue(DeviceRestrictionPolicy.isActionPermittedByFlags("RELEASE"))
        assertFalse(DeviceRestrictionPolicy.isActionPermittedByFlags("RESTRICT_PARTIAL"))
        assertFalse(DeviceRestrictionPolicy.isActionPermittedByFlags("RESTRICT_FULL"))
        assertFalse(DeviceRestrictionPolicy.isActionPermittedByFlags("RING"))
        assertFalse(DeviceRestrictionPolicy.isActionPermittedByFlags("ENABLE_LOCATION"))
        assertFalse(DeviceRestrictionPolicy.isActionPermittedByFlags("BLOCK_FACTORY_RESET"))
        assertFalse(DeviceRestrictionPolicy.isActionPermittedByFlags("REMIND"))
    }

    @Test
    fun disableOnlyClampsCanNeverEnableFlagsAndMasterOffDisablesAll() {
        val defaultFlags = EffectiveControlFlags()
        val attemptEnable = defaultFlags.clampDisableOnly(
            masterOverride = true,
            lockOverride = true,
            ringOverride = true
        )
        assertFalse(attemptEnable.masterEnabled)
        assertFalse(attemptEnable.lock)
        assertFalse(attemptEnable.ring)

        val masterOff = allFlagsOnForTest().clampDisableOnly(masterOverride = false)
        assertFalse(masterOff.isFeatureEnabled(FinancingFeatureFlag.LOCK))
        assertFalse(masterOff.isFeatureEnabled(FinancingFeatureFlag.LOCATION))
        assertFalse(masterOff.isFeatureEnabled(FinancingFeatureFlag.RING))
        assertTrue(masterOff.isActionPermitted(DeviceCommandAction.UNLOCK))
        assertTrue(masterOff.isActionPermitted(DeviceCommandAction.STOP_RING))
        assertTrue(masterOff.isActionPermitted(DeviceCommandAction.RELEASE))
    }

    @Test
    fun commandVerifierChecksSignatureExpiryReplayDeviceAndRelease() {
        val clock = FakeClock(Instant.parse("2026-12-24T00:00:00Z"))
        val verifier = CommandVerifier(clock, serverPublicKeyPem, "dev-1")
        val flags = allFlagsOnForTest()

        // Valid command accepted once
        val valid = signCommand(clock, DeviceCommandAction.RESTRICT_PARTIAL, nonce = "n1")
        assertEquals(CommandVerificationResult.Accepted, verifier.verify(valid, flags, isPermanentlyReleased = false))

        // Replay blocked
        val replay = verifier.verify(valid, flags, isPermanentlyReleased = false)
        assertEquals(CommandVerificationResult.Rejected("REPLAY_DETECTED"), replay)

        // Wrong device blocked
        val wrongDevice = signCommand(clock, DeviceCommandAction.RESTRICT_PARTIAL, deviceId = "dev-99", nonce = "n2")
        assertEquals(
            CommandVerificationResult.Rejected("WRONG_DEVICE"),
            verifier.verify(wrongDevice, flags, isPermanentlyReleased = false)
        )

        // Tampered signature blocked
        val tampered = signCommand(clock, DeviceCommandAction.RESTRICT_PARTIAL, nonce = "n3")
            .copy(signatureHex = "0".repeat(64))
        assertEquals(
            CommandVerificationResult.Rejected("INVALID_SIGNATURE"),
            verifier.verify(tampered, flags, isPermanentlyReleased = false)
        )

        // Forged command signed by attacker's private key blocked
        val unsignedForForgery = signCommand(clock, DeviceCommandAction.RESTRICT_PARTIAL, nonce = "n3b")
        val forged = unsignedForForgery.copy(
            signatureHex = signWithPrivateKeyForTest(attackerKeyPair, unsignedForForgery.canonicalPayload())
        )
        assertEquals(
            CommandVerificationResult.Rejected("INVALID_SIGNATURE"),
            verifier.verify(forged, flags, isPermanentlyReleased = false)
        )

        // Expired command blocked
        val expiring = signCommand(clock, DeviceCommandAction.RESTRICT_PARTIAL, nonce = "n4", ttlSeconds = 60)
        clock.advanceSeconds(61)
        assertEquals(
            CommandVerificationResult.Rejected("COMMAND_EXPIRED"),
            verifier.verify(expiring, flags, isPermanentlyReleased = false)
        )

        // Permanently released blocks re-lock but allows RELEASE/UNLOCK
        val relock = signCommand(clock, DeviceCommandAction.RESTRICT_FULL, nonce = "n5")
        assertEquals(
            CommandVerificationResult.Rejected("ALREADY_RELEASED"),
            verifier.verify(relock, flags, isPermanentlyReleased = true)
        )
        val releaseAgain = signCommand(clock, DeviceCommandAction.RELEASE, nonce = "n6")
        assertEquals(
            CommandVerificationResult.Accepted,
            verifier.verify(releaseAgain, EffectiveControlFlags(), isPermanentlyReleased = true)
        )
    }

    @Test
    fun offlineReleaseTokenEnforcesBindingSignatureExpiryAndSingleUse() {
        val clock = FakeClock(Instant.parse("2026-12-24T00:00:00Z"))
        val verifier = OfflineReleaseTokenVerifier(clock, serverPublicKeyPem, "dev-1", "agr-1")
        val unsigned = OfflineReleaseToken(
            tokenId = "off-1",
            agreementId = "agr-1",
            deviceId = "dev-1",
            issuedAtIso = clock.now().toString(),
            expiresAtIso = clock.now().plusSeconds(3600).toString(),
            nonce = "off-nonce-1",
            keyId = "test-k1",
            signatureHex = ""
        )
        val token = unsigned.copy(
            signatureHex = signWithPrivateKeyForTest(serverKeyPair, unsigned.canonicalPayload())
        )
        assertEquals(
            CommandVerificationResult.Rejected("WRONG_DEVICE"),
            verifier.verify(token.copy(deviceId = "dev-other"))
        )
        assertEquals(
            CommandVerificationResult.Rejected("WRONG_AGREEMENT"),
            verifier.verify(token.copy(agreementId = "agr-other"))
        )
        assertEquals(
            CommandVerificationResult.Rejected("INVALID_SIGNATURE"),
            verifier.verify(token.copy(signatureHex = "a".repeat(64)))
        )
        val forgedToken = unsigned.copy(
            nonce = "off-nonce-forged",
            signatureHex = signWithPrivateKeyForTest(attackerKeyPair, unsigned.copy(nonce = "off-nonce-forged").canonicalPayload())
        )
        assertEquals(
            CommandVerificationResult.Rejected("INVALID_SIGNATURE"),
            verifier.verify(forgedToken)
        )
        assertEquals(CommandVerificationResult.Accepted, verifier.verify(token))
        assertEquals(CommandVerificationResult.Rejected("TOKEN_ALREADY_USED"), verifier.verify(token))

        val expiredUnsigned = unsigned.copy(
            nonce = "off-nonce-2",
            expiresAtIso = clock.now().minusSeconds(10).toString()
        )
        val expiredToken = expiredUnsigned.copy(
            signatureHex = signWithPrivateKeyForTest(serverKeyPair, expiredUnsigned.canonicalPayload())
        )
        assertEquals(CommandVerificationResult.Rejected("TOKEN_EXPIRED"), verifier.verify(expiredToken))
    }

    @Test
    fun locationRequiresConsentAndVisibleNotificationAndPrunesByTtl() {
        val clock = FakeClock(Instant.parse("2026-12-24T00:00:00Z"))
        val location = FakeLocationPrivacyController(clock, retentionHours = 72)
        val flags = allFlagsOnForTest()

        assertNull(location.recordSample("agr-1", "dev-1", 19.07, 72.87, 15f, consentCaptured = false, visibleNotificationActive = true, flags = flags))
        assertNull(location.recordSample("agr-1", "dev-1", 19.07, 72.87, 15f, consentCaptured = true, visibleNotificationActive = false, flags = flags))
        assertNotNull(location.recordSample("agr-1", "dev-1", 19.07, 72.87, 15f, consentCaptured = true, visibleNotificationActive = true, flags = flags))
        assertEquals(1, location.activeSamples().size)

        clock.advanceSeconds(72 * 3600L)
        assertEquals(1, location.pruneExpired())
        assertEquals(0, location.activeSamples().size)
    }

    @Test
    fun ringSupportsCustomerAndAuthorizedAdminAtCustomerRequestWithAuditLogAndRebootReconciler() {
        val clock = FakeClock(Instant.parse("2026-12-24T00:00:00Z"))
        val location = FakeLocationPrivacyController(clock)
        val ring = FakeCustomerRingController(clock, maxDurationSeconds = 120)
        val reconciler = RebootReconciler(location, ring)
        val flags = allFlagsOnForTest()

        assertFalse(ring.startCustomerRing(requestedByCustomer = false, flags = flags, actorUid = "collector-1", isAuthorizedAdmin = false))
        assertFalse(ring.startCustomerRing(requestedByCustomer = false, flags = flags, actorUid = "owner-1", isAuthorizedAdmin = true, reason = "Collections call"))
        assertFalse(ring.startCustomerRing(requestedByCustomer = true, flags = flags, actorUid = "owner-1", isAuthorizedAdmin = true, reason = ""))
        assertTrue(ring.startCustomerRing(requestedByCustomer = true, flags = flags, actorUid = "owner-1", isAuthorizedAdmin = true, reason = "Customer called support: phone misplaced"))
        assertTrue(ring.isRinging)
        ring.stopRing(actorUid = "customer", isAuthorizedAdmin = false, reason = "Found phone")
        assertFalse(ring.isRinging)

        assertTrue(ring.startCustomerRing(requestedByCustomer = true, flags = flags))
        ring.stopRing(actorUid = "owner-1", isAuthorizedAdmin = true, reason = "Customer asked admin to stop")
        assertFalse(ring.isRinging)
        assertEquals(4, ring.auditLog.size)

        assertTrue(ring.startCustomerRing(requestedByCustomer = true, flags = flags))
        val active = mutableSetOf(
            ActiveRestrictionKind.FULL_LOCK,
            ActiveRestrictionKind.LOCATION_TRACKING,
            ActiveRestrictionKind.RINGING,
            ActiveRestrictionKind.FACTORY_RESET_BLOCK
        )

        clock.advanceSeconds(125)
        val report = reconciler.reconcile(
            state = DeviceControlState.RESTRICTED,
            activeRestrictions = active,
            flags = EffectiveControlFlags()
        )
        assertTrue(report.ringAutoStopped)
        assertFalse(ring.isRinging)
        assertTrue(report.liftedActions.contains(DeviceCommandAction.UNLOCK))
        assertTrue(report.liftedActions.contains(DeviceCommandAction.STOP_LOCATION))
        assertTrue(report.liftedActions.contains(DeviceCommandAction.CLEAR_FACTORY_RESET_BLOCK))
        assertTrue(active.isEmpty())
    }

    @Test
    fun fakeProviderBlocksFactoryResetWithoutAuthorityAndHandlesRelease() {
        val clock = FakeClock(Instant.parse("2026-12-24T00:00:00Z"))
        val normal = FakeDeviceControlProvider(DeviceAuthorityMode.NORMAL_APP)
        val blockCmd = signCommand(clock, DeviceCommandAction.BLOCK_FACTORY_RESET, nonce = "fr-1")
        assertTrue(normal.apply(blockCmd).isFailure)

        val oem = FakeDeviceControlProvider(DeviceAuthorityMode.AUTHORIZED_OEM_FINANCING)
        assertTrue(oem.apply(blockCmd).isSuccess)
        assertTrue(oem.activeRestrictions.contains(ActiveRestrictionKind.FACTORY_RESET_BLOCK))

        val releaseCmd = signCommand(clock, DeviceCommandAction.RELEASE, nonce = "rel-1")
        assertTrue(oem.apply(releaseCmd).isSuccess)
        assertTrue(oem.activeRestrictions.isEmpty())
        assertTrue(oem.managementRelinquished)
    }

    @Test
    fun essentialServicesListAlwaysIncludesEmergencyCalls() {
        assertTrue(EssentialServices.ALWAYS_ALLOWED.contains("EMERGENCY_CALLS"))
        assertTrue(EssentialServices.ALWAYS_ALLOWED.contains("SOS_ALERTS"))
        assertTrue(EssentialServices.ALWAYS_ALLOWED.contains("INCOMING_CALLS"))
        assertTrue(EssentialServices.ALWAYS_ALLOWED.contains("SMS_BASIC"))
        assertTrue(EssentialServices.ALWAYS_ALLOWED.contains("PAYMENT_ACCESS"))
        assertTrue(EssentialServices.ALWAYS_ALLOWED.contains("SUPPORT_ACCESS"))
    }

    @Test
    fun missingOrRotatedKeysRejectCommandsAndSupportOverlapRotation() {
        val clock = FakeClock(Instant.parse("2026-12-24T00:00:00Z"))
        val rotatedKeyPair = generateTestKeyPair()
        val rotatedPubPem = toPublicKeyPem(rotatedKeyPair)

        val unlockK1 = signCommand(clock, DeviceCommandAction.UNLOCK, nonce = "rot-u1", keyId = "k1", keyPair = serverKeyPair)
        val unlockK2 = signCommand(clock, DeviceCommandAction.UNLOCK, nonce = "rot-u2", keyId = "k2", keyPair = rotatedKeyPair)
        val releaseK2 = signCommand(clock, DeviceCommandAction.RELEASE, nonce = "rot-r2", keyId = "k2", keyPair = rotatedKeyPair)

        val emptyVerifier = CommandVerifier(clock, PublicKeyRing(emptyMap()), "dev-1")
        assertEquals(
            CommandVerificationResult.Rejected("KEY_MISSING_OR_UNKNOWN"),
            emptyVerifier.verify(unlockK1, EffectiveControlFlags(), isPermanentlyReleased = false)
        )

        val overlapRing = PublicKeyRing(mapOf("k1" to serverPublicKeyPem, "k2" to rotatedPubPem))
        val overlapVerifier = CommandVerifier(clock, overlapRing, "dev-1")
        assertEquals(CommandVerificationResult.Accepted, overlapVerifier.verify(unlockK1, EffectiveControlFlags(), false))
        assertEquals(CommandVerificationResult.Accepted, overlapVerifier.verify(unlockK2, EffectiveControlFlags(), false))

        val retiredRing = PublicKeyRing(mapOf("k2" to rotatedPubPem))
        val retiredVerifier = CommandVerifier(clock, retiredRing, "dev-1")
        assertEquals(
            CommandVerificationResult.Rejected("KEY_MISSING_OR_UNKNOWN"),
            retiredVerifier.verify(unlockK1.copy(commandId = "cmd-k1-late", nonce = "n-k1-late"), EffectiveControlFlags(), false)
        )
        assertEquals(CommandVerificationResult.Accepted, retiredVerifier.verify(releaseK2, EffectiveControlFlags(), false))
    }

    @Test
    fun fileReplayStorePersistsUsedCommandIdsAndOfflineReleaseTokensAcrossRestart() {
        val tmpDir = Files.createTempDirectory("emiguard-replay-kt").toFile()
        val backingFile = tmpDir.resolve("replay-nonces.txt")
        try {
            val clock = FakeClock(Instant.parse("2026-12-24T00:00:00Z"))
            val store1 = FileReplayNonceStore(backingFile)
            val cmdVerifier1 = CommandVerifier(clock, serverPublicKeyPem, "dev-1", "test-k1", store1)
            val tokVerifier1 = OfflineReleaseTokenVerifier(clock, serverPublicKeyPem, "dev-1", "agr-1", "test-k1", store1)

            val unlock = signCommand(clock, DeviceCommandAction.UNLOCK, nonce = "persist-n1")
            val unsignedTok = OfflineReleaseToken(
                tokenId = "off-persist-1",
                agreementId = "agr-1",
                deviceId = "dev-1",
                issuedAtIso = clock.now().toString(),
                expiresAtIso = clock.now().plusSeconds(3600).toString(),
                nonce = "off-persist-nonce-1",
                keyId = "test-k1",
                signatureHex = ""
            )
            val token = unsignedTok.copy(signatureHex = signWithPrivateKeyForTest(serverKeyPair, unsignedTok.canonicalPayload()))

            assertEquals(CommandVerificationResult.Accepted, cmdVerifier1.verify(unlock, EffectiveControlFlags(), false))
            assertEquals(CommandVerificationResult.Accepted, tokVerifier1.verify(token))

            // Simulate full app restart / device reboot with brand-new instances
            val store2 = FileReplayNonceStore(backingFile)
            val cmdVerifier2 = CommandVerifier(clock, serverPublicKeyPem, "dev-1", "test-k1", store2)
            val tokVerifier2 = OfflineReleaseTokenVerifier(clock, serverPublicKeyPem, "dev-1", "agr-1", "test-k1", store2)

            assertEquals(
                CommandVerificationResult.Rejected("REPLAY_DETECTED"),
                cmdVerifier2.verify(unlock, EffectiveControlFlags(), false)
            )
            assertEquals(
                CommandVerificationResult.Rejected("REPLAY_DETECTED"),
                cmdVerifier2.verify(unlock.copy(nonce = "different-nonce"), EffectiveControlFlags(), false)
            )
            assertEquals(
                CommandVerificationResult.Rejected("TOKEN_ALREADY_USED"),
                tokVerifier2.verify(token)
            )
            assertEquals(
                CommandVerificationResult.Rejected("TOKEN_ALREADY_USED"),
                tokVerifier2.verify(token.copy(nonce = "different-tok-nonce"))
            )
        } finally {
            tmpDir.deleteRecursively()
        }
    }
}
