package `in`.emiguard.core.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.time.LocalDate

@Serializable
private data class FixtureFile(val cases: List<FixtureCase>)

@Serializable
private data class FixtureCase(
    val id: String,
    val description: String = "",
    val productPricePaise: Long,
    val downPaymentPaise: Long,
    val annualRateBps: Int,
    val tenureMonths: Int,
    val processingFeePaise: Long,
    val method: InterestMethod,
    val firstDueDate: String,
    val roundToRupee: Boolean,
    val expectedPrincipalPaise: Long,
    val expectedTotalInterestPaise: Long? = null,
    val expectedTotalRepaymentPaise: Long? = null,
    val expectedRegularEmiPaise: Long,
    val expectedFinalEmiPaise: Long? = null
)

class EmiCalculatorTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun matchesSharedFinancialFixtures() {
        val file = listOf(
            File("../shared/financial-test-fixtures.json"),
            File("shared/financial-test-fixtures.json")
        ).first { it.exists() }

        val fixtureData = json.decodeFromString<FixtureFile>(file.readText())
        fixtureData.cases.forEach { tc ->
            val result = EmiCalculator.calculateSchedule(
                EmiCalculationRequest(
                    productPricePaise = tc.productPricePaise,
                    downPaymentPaise = tc.downPaymentPaise,
                    annualRateBps = tc.annualRateBps,
                    tenureMonths = tc.tenureMonths,
                    processingFeePaise = tc.processingFeePaise,
                    method = tc.method,
                    firstDueDate = LocalDate.parse(tc.firstDueDate),
                    roundToRupee = tc.roundToRupee
                )
            )
            assertEquals("${tc.id}: principal", tc.expectedPrincipalPaise, result.principalPaise)
            tc.expectedTotalInterestPaise?.let {
                assertEquals("${tc.id}: interest", it, result.totalInterestPaise)
            }
            tc.expectedTotalRepaymentPaise?.let {
                assertEquals("${tc.id}: totalRepayment", it, result.totalRepaymentPaise)
            }
            assertEquals("${tc.id}: regularEmi", tc.expectedRegularEmiPaise, result.regularInstallmentPaise)
            tc.expectedFinalEmiPaise?.let {
                assertEquals("${tc.id}: finalEmi", it, result.finalInstallmentPaise)
            }
            assertEquals(
                "${tc.id}: schedule sum",
                result.totalRepaymentPaise,
                result.installments.sumOf { it.amountDuePaise }
            )
            assertEquals("${tc.id}: remaining principal 0", 0L, result.installments.last().remainingPrincipalAfterPaise)
        }
    }
}
