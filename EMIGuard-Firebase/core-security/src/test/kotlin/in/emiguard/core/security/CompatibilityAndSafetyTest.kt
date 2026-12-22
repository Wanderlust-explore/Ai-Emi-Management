package `in`.emiguard.core.security

import `in`.emiguard.core.model.CompatibilityRegistryEntry
import `in`.emiguard.core.model.CompatibilityStatus
import `in`.emiguard.core.model.DeviceCapabilitySnapshot
import `in`.emiguard.core.model.ProviderKind
import `in`.emiguard.core.model.SafetyFailureKind
import `in`.emiguard.core.model.TargetManufacturer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CompatibilityAndSafetyTest {

    private fun sampleSnapshot(
        manufacturer: String = "Samsung",
        brand: String = "samsung",
        model: String = "SM-A556E",
        sdkInt: Int = 35,
        firmware: String = "UP1A.231005.007",
        deviceLockPresent: Boolean = true,
        officialAuth: Boolean = false,
        oemAuth: Boolean = false
    ) = DeviceCapabilitySnapshot(
        manufacturer = manufacturer,
        brand = brand,
        normalizedManufacturer = TargetManufacturer.fromBuild(manufacturer, brand),
        model = model,
        sdkInt = sdkInt,
        androidRelease = when (sdkInt) { 34 -> "14"; 35 -> "15"; 36 -> "16"; else -> sdkInt.toString() },
        firmwareVersion = firmware,
        buildFingerprintHash = "abcd1234abcd1234",
        supportsDeviceAdminFeature = true,
        supportsManagedUsersFeature = true,
        supportsOfficialDeviceLockApi = sdkInt >= 34,
        deviceLockServicePresent = deviceLockPresent,
        isDeviceOwnerApp = false,
        isProfileOwnerApp = false,
        officialFinancingAuthorized = officialAuth,
        oemProviderAuthorized = oemAuth,
        appVersion = "1.0.0",
        isOnline = true,
        supportedEnrollmentCapabilities = listOf("CUSTOMER_ACCOUNT_QR_LINKING"),
        detectedAtIso = "2026-12-21T00:00:00Z"
    )

    @Test
    fun normalizesAll14TargetManufacturersCorrectly() {
        assertEquals(TargetManufacturer.SAMSUNG, TargetManufacturer.fromBuild("samsung", "samsung"))
        assertEquals(TargetManufacturer.GOOGLE_PIXEL, TargetManufacturer.fromBuild("Google", "Pixel 9"))
        assertEquals(TargetManufacturer.MOTOROLA, TargetManufacturer.fromBuild("motorola", "moto"))
        assertEquals(TargetManufacturer.ONEPLUS, TargetManufacturer.fromBuild("OnePlus", "OnePlus"))
        assertEquals(TargetManufacturer.OPPO, TargetManufacturer.fromBuild("OPPO", "OPPO"))
        assertEquals(TargetManufacturer.REALME, TargetManufacturer.fromBuild("realme", "realme"))
        assertEquals(TargetManufacturer.VIVO, TargetManufacturer.fromBuild("vivo", "vivo"))
        assertEquals(TargetManufacturer.IQOO, TargetManufacturer.fromBuild("vivo", "iQOO"))
        assertEquals(TargetManufacturer.NOTHING, TargetManufacturer.fromBuild("Nothing", "Nothing"))
        assertEquals(TargetManufacturer.XIAOMI, TargetManufacturer.fromBuild("Xiaomi", "Xiaomi"))
        assertEquals(TargetManufacturer.REDMI, TargetManufacturer.fromBuild("Xiaomi", "Redmi"))
        assertEquals(TargetManufacturer.POCO, TargetManufacturer.fromBuild("Xiaomi", "POCO"))
        assertEquals(TargetManufacturer.INFINIX, TargetManufacturer.fromBuild("INFINIX", "Infinix"))
        assertEquals(TargetManufacturer.TECNO, TargetManufacturer.fromBuild("TECNO", "TECNO"))
    }

    @Test
    fun neverMarksUntestedDeviceAsCompatibleForAuthorizedFinancing() {
        val snap = sampleSnapshot(sdkInt = 36)
        val decision = CompatibilityEvaluator.selectProvider(
            snapshot = snap,
            registryEntry = null,
            allowSimulatedProvider = false
        )
        assertEquals(ProviderKind.UNSUPPORTED_DEVICE, decision.selectedProvider)
        assertFalse(decision.allowedForAuthorizedFinancing)
        assertTrue(decision.blockingReasons.any { it.contains("UNTESTED") })
    }

    @Test
    fun neverSilentlySubstitutesEnterpriseManagementForConsumerFinancing() {
        val snap = sampleSnapshot()
        val decision = CompatibilityEvaluator.selectProvider(
            snapshot = snap,
            registryEntry = null,
            allowSimulatedProvider = false,
            isOrdinaryManagedTestDevice = true
        )
        assertEquals(ProviderKind.COMPANY_OWNED_MANAGED_TEST, decision.selectedProvider)
        assertFalse(decision.allowedForAuthorizedFinancing)
    }

    @Test
    fun detectsFirmwareChangeAndBlocksFinancing() {
        val entry = CompatibilityRegistryEntry(
            entryId = "reg-1",
            organizationId = "shivam-electronics",
            manufacturer = TargetManufacturer.SAMSUNG,
            model = "SM-A556E",
            androidVersion = "15",
            sdkInt = 35,
            firmwareVersion = "OLD_BUILD_1",
            compatibilityStatus = CompatibilityStatus.AUTHORIZED_FINANCING_COMPATIBLE,
            authorizationVerified = true
        )
        val snap = sampleSnapshot(firmware = "NEW_BUILD_2", officialAuth = true)
        val decision = CompatibilityEvaluator.selectProvider(snap, entry, allowSimulatedProvider = false)
        assertFalse(decision.allowedForAuthorizedFinancing)
        assertTrue(decision.blockingReasons.any { it.contains("Firmware changed") })
    }

    @Test
    fun neverReportsRestorationSuccessWithoutActualDeviceStateConfirmation() {
        val unconfirmed = CompatibilityEvaluator.verifyRestorationState(
            agreementId = "agr-1",
            repaymentVerifiedByServer = true,
            networkAvailable = true,
            actualDeviceReportsRestored = false
        )
        assertFalse(unconfirmed.actualDeviceStateConfirmed)
        assertEquals("RESTORATION_NOT_CONFIRMED", unconfirmed.displayedStatus)
        assertEquals(SafetyFailureKind.INVALID_RESPONSE, unconfirmed.failureReason)

        val offline = CompatibilityEvaluator.verifyRestorationState(
            agreementId = "agr-1",
            repaymentVerifiedByServer = true,
            networkAvailable = false,
            actualDeviceReportsRestored = true
        )
        assertFalse(offline.actualDeviceStateConfirmed)
        assertEquals(SafetyFailureKind.NETWORK_INTERRUPTION, offline.failureReason)

        val confirmed = CompatibilityEvaluator.verifyRestorationState(
            agreementId = "agr-1",
            repaymentVerifiedByServer = true,
            networkAvailable = true,
            actualDeviceReportsRestored = true
        )
        assertTrue(confirmed.actualDeviceStateConfirmed)
        assertEquals("RESTORED_CONFIRMED", confirmed.displayedStatus)
    }
}
