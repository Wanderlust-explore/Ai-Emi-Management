package `in`.emiguard.core.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SecurityAndProviderTest {
    @Test
    fun realDeviceRestrictionsAreStrictlyDisabled() {
        assertFalse(DeviceRestrictionPolicy.REAL_RESTRICTIONS_ENABLED)
        val provider = SimulatedFinancingProvider()
        val paused = provider.evaluateStatus(
            agreementId = "agr-1",
            consentCaptured = true,
            hasOpenDispute = true,
            outstandingPaise = 1590000L
        )
        assertEquals("SIMULATED_ONLY", paused.mode)
        assertFalse(paused.realRestrictionsEnabled)
        assertEquals("DISPUTE_PAUSED", paused.enrollmentStatus)

        val released = provider.evaluateStatus(
            agreementId = "agr-1",
            consentCaptured = true,
            hasOpenDispute = false,
            outstandingPaise = 0L
        )
        assertEquals("RELEASED", released.enrollmentStatus)
    }

    @Test
    fun parsesValidMinimalQrInviteAndRejectsInvalid() {
        val parsed = QrInviteParser.parse("emiguard://invite?org=shivam-electronics&code=EG-A1B2C3D4")
        assertNotNull(parsed)
        assertEquals("shivam-electronics", parsed?.organizationId)
        assertEquals("EG-A1B2C3D4", parsed?.inviteCode)

        assertNull(QrInviteParser.parse("https://malicious.example.com?code=123"))
        assertNull(QrInviteParser.parse("android.app.extra.PROVISIONING_DEVICE_ADMIN_COMPONENT_NAME=bad"))
    }
}
