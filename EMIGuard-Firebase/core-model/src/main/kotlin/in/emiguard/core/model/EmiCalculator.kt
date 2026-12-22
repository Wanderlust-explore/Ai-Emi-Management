package `in`.emiguard.core.model

import java.math.BigInteger
import java.time.LocalDate

data class EmiCalculationRequest(
    val productPricePaise: Long,
    val downPaymentPaise: Long,
    val annualRateBps: Int,
    val tenureMonths: Int,
    val processingFeePaise: Long,
    val method: InterestMethod,
    val firstDueDate: LocalDate,
    val roundToRupee: Boolean = true
)

data class EmiSchedulePreviewItem(
    val installmentNumber: Int,
    val dueDate: LocalDate,
    val amountDuePaise: Long,
    val principalComponentPaise: Long,
    val interestComponentPaise: Long,
    val remainingPrincipalAfterPaise: Long
)

data class EmiSchedulePreview(
    val principalPaise: Long,
    val downPaymentPaise: Long,
    val processingFeePaise: Long,
    val totalInterestPaise: Long,
    val totalRepaymentPaise: Long,
    val totalCostOfPurchasePaise: Long,
    val regularInstallmentPaise: Long,
    val finalInstallmentPaise: Long,
    val method: InterestMethod,
    val annualRateBps: Int,
    val tenureMonths: Int,
    val installments: List<EmiSchedulePreviewItem>
)

/**
 * Exact BigInteger scaled-arithmetic EMI preview engine.
 * Mirrors functions/src/emiEngine.ts bit-for-bit so Kotlin previews match
 * server-authoritative TypeScript calculations with zero floating-point drift.
 */
object EmiCalculator {
    private val SCALE = BigInteger.valueOf(1_000_000_000_000_000_000L) // 1e18
    private val TWELVE = BigInteger.valueOf(12L)
    private val TEN_THOUSAND = BigInteger.valueOf(10_000L)
    private val HUNDRED = BigInteger.valueOf(100L)
    private val TWO = BigInteger.valueOf(2L)

    fun roundDivHalfUp(numerator: BigInteger, denominator: BigInteger): BigInteger {
        require(denominator > BigInteger.ZERO) { "Denominator must be positive" }
        val negative = numerator < BigInteger.ZERO
        val absNum = numerator.abs()
        val q = (absNum.multiply(TWO).add(denominator)).divide(denominator.multiply(TWO))
        return if (negative) q.negate() else q
    }

    private fun roundToNearestRupee(paise: BigInteger): BigInteger =
        roundDivHalfUp(paise, HUNDRED).multiply(HUNDRED)

    private fun powScaled(baseScaled: BigInteger, exponent: Int): BigInteger {
        var result = SCALE
        var base = baseScaled
        var exp = exponent
        while (exp > 0) {
            if (exp % 2 == 1) {
                result = roundDivHalfUp(result.multiply(base), SCALE)
            }
            exp /= 2
            if (exp > 0) {
                base = roundDivHalfUp(base.multiply(base), SCALE)
            }
        }
        return result
    }

    fun calculateSchedule(request: EmiCalculationRequest): EmiSchedulePreview {
        require(request.productPricePaise > 0L) { "Product price must be > 0" }
        require(request.downPaymentPaise in 0L until request.productPricePaise) {
            "Down payment must be >= 0 and less than product price"
        }
        require(request.annualRateBps in 0..6000) { "Annual rate must be between 0% and 60%" }
        require(request.tenureMonths in 1..60) { "Tenure must be between 1 and 60 months" }
        require(request.processingFeePaise >= 0L) { "Processing fee cannot be negative" }

        val principal = BigInteger.valueOf(request.productPricePaise - request.downPaymentPaise)
        val tenure = BigInteger.valueOf(request.tenureMonths.toLong())
        val rateBps = BigInteger.valueOf(request.annualRateBps.toLong())
        val effectiveMethod =
            if (request.annualRateBps == 0) InterestMethod.ZERO_INTEREST else request.method

        val items = mutableListOf<EmiSchedulePreviewItem>()
        var totalInterest = BigInteger.ZERO
        var totalRepayment = BigInteger.ZERO

        if (effectiveMethod == InterestMethod.ZERO_INTEREST || effectiveMethod == InterestMethod.FLAT_RATE) {
            totalInterest = if (effectiveMethod == InterestMethod.ZERO_INTEREST) {
                BigInteger.ZERO
            } else {
                roundDivHalfUp(
                    principal.multiply(rateBps).multiply(tenure),
                    TWELVE.multiply(TEN_THOUSAND)
                )
            }
            totalRepayment = principal.add(totalInterest)

            val rawRegular = roundDivHalfUp(totalRepayment, tenure)
            val regularEmi = if (request.roundToRupee) roundToNearestRupee(rawRegular) else rawRegular
            val regularPrincipal = roundDivHalfUp(principal, tenure)

            var paidRepaymentSoFar = BigInteger.ZERO
            var paidPrincipalSoFar = BigInteger.ZERO
            var paidInterestSoFar = BigInteger.ZERO

            for (i in 1..request.tenureMonths) {
                val isLast = i == request.tenureMonths
                val amountDue = if (isLast) totalRepayment.subtract(paidRepaymentSoFar) else regularEmi
                val principalPart = if (isLast) principal.subtract(paidPrincipalSoFar) else regularPrincipal
                val interestPart = if (isLast) totalInterest.subtract(paidInterestSoFar) else amountDue.subtract(principalPart)

                paidRepaymentSoFar = paidRepaymentSoFar.add(amountDue)
                paidPrincipalSoFar = paidPrincipalSoFar.add(principalPart)
                paidInterestSoFar = paidInterestSoFar.add(interestPart)
                val remaining = principal.subtract(paidPrincipalSoFar).max(BigInteger.ZERO)

                items.add(
                    EmiSchedulePreviewItem(
                        installmentNumber = i,
                        dueDate = request.firstDueDate.plusMonths((i - 1).toLong()),
                        amountDuePaise = amountDue.toLong(),
                        principalComponentPaise = principalPart.toLong(),
                        interestComponentPaise = interestPart.toLong(),
                        remainingPrincipalAfterPaise = remaining.toLong()
                    )
                )
            }
        } else {
            val monthlyRateScaled = roundDivHalfUp(rateBps.multiply(SCALE), TWELVE.multiply(TEN_THOUSAND))
            val onePlusR = SCALE.add(monthlyRateScaled)
            val factor = powScaled(onePlusR, request.tenureMonths)
            val emiNumerator = principal.multiply(monthlyRateScaled).multiply(factor)
            val emiDenominator = factor.subtract(SCALE).multiply(SCALE)
            val rawEmi = roundDivHalfUp(emiNumerator, emiDenominator)
            val regularEmi = if (request.roundToRupee) roundToNearestRupee(rawEmi) else rawEmi

            var remainingPrincipal = principal
            for (i in 1..request.tenureMonths) {
                val isLast = i == request.tenureMonths
                val interestPart = roundDivHalfUp(remainingPrincipal.multiply(rateBps), TWELVE.multiply(TEN_THOUSAND))
                val principalPart = if (isLast) {
                    remainingPrincipal
                } else {
                    regularEmi.subtract(interestPart).min(remainingPrincipal)
                }
                val amountDue = principalPart.add(interestPart)

                remainingPrincipal = remainingPrincipal.subtract(principalPart)
                totalInterest = totalInterest.add(interestPart)
                totalRepayment = totalRepayment.add(amountDue)

                items.add(
                    EmiSchedulePreviewItem(
                        installmentNumber = i,
                        dueDate = request.firstDueDate.plusMonths((i - 1).toLong()),
                        amountDuePaise = amountDue.toLong(),
                        principalComponentPaise = principalPart.toLong(),
                        interestComponentPaise = interestPart.toLong(),
                        remainingPrincipalAfterPaise = remainingPrincipal.toLong()
                    )
                )
            }
        }

        return EmiSchedulePreview(
            principalPaise = principal.toLong(),
            downPaymentPaise = request.downPaymentPaise,
            processingFeePaise = request.processingFeePaise,
            totalInterestPaise = totalInterest.toLong(),
            totalRepaymentPaise = totalRepayment.toLong(),
            totalCostOfPurchasePaise = request.downPaymentPaise + totalRepayment.toLong() + request.processingFeePaise,
            regularInstallmentPaise = items.first().amountDuePaise,
            finalInstallmentPaise = items.last().amountDuePaise,
            method = effectiveMethod,
            annualRateBps = request.annualRateBps,
            tenureMonths = request.tenureMonths,
            installments = items
        )
    }
}
