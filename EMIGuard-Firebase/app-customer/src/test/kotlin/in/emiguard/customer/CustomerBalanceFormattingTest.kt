package `in`.emiguard.customer

import `in`.emiguard.core.common.InrFormatter
import `in`.emiguard.core.testing.TestFixtures
import org.junit.Assert.assertEquals
import org.junit.Test

class CustomerBalanceFormattingTest {
    @Test
    fun formatsAcceptanceScenarioBalancesAccurately() {
        val initial = TestFixtures.acceptanceAgreement.outstandingPaise
        assertEquals("₹15,900", InrFormatter.formatPaise(initial))
        val afterPartial100 = initial - 10000L
        assertEquals("₹15,800", InrFormatter.formatPaise(afterPartial100))
        val afterReversal = afterPartial100 + 10000L
        assertEquals("₹15,900", InrFormatter.formatPaise(afterReversal))
    }
}
