package `in`.emiguard.admin

import `in`.emiguard.core.model.AgreementStatus
import `in`.emiguard.core.testing.TestFixtures
import org.junit.Assert.assertEquals
import org.junit.Test

class AdminDashboardStateTest {
    @Test
    fun aggregatesDashboardMetricsFromAgreements() {
        val state = AdminDashboardState(
            customers = listOf(TestFixtures.sampleCustomer),
            agreements = listOf(TestFixtures.acceptanceAgreement)
        )
        assertEquals(1590000L, state.metrics.totalFinancedPaise)
        assertEquals(1590000L, state.metrics.totalOutstandingPaise)
        assertEquals(1, state.metrics.activeAgreements)
        assertEquals(AgreementStatus.ACTIVE, state.agreements.first().status)
    }
}
