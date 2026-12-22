package `in`.emiguard.core.testing

import `in`.emiguard.core.model.Agreement
import `in`.emiguard.core.model.AgreementStatus
import `in`.emiguard.core.model.Customer
import `in`.emiguard.core.model.InterestMethod

object TestFixtures {
    const val ORG_ID = "shivam-electronics"
    const val BRANCH_ID = "shivam-electronics-main"

    val sampleCustomer = Customer(
        customerId = "cust-0001",
        organizationId = ORG_ID,
        branchId = BRANCH_ID,
        fullName = "Aarav Patel",
        phone = "+919876543210",
        address = "MG Road, Surat",
        totalOutstandingPaise = 1590000L,
        activeAgreementCount = 1
    )

    val acceptanceAgreement = Agreement(
        agreementId = "agr-0001",
        agreementNumber = "SE-2027-0001",
        organizationId = ORG_ID,
        branchId = BRANCH_ID,
        customerId = sampleCustomer.customerId,
        customerName = sampleCustomer.fullName,
        productId = "prod-phone-20k",
        productLabel = "Redmi Note 14 5G",
        deviceId = "dev-0001",
        imei1 = "356789012345678",
        status = AgreementStatus.ACTIVE,
        method = InterestMethod.FLAT_RATE,
        annualRateBps = 1200,
        tenureMonths = 6,
        productPricePaise = 2000000L,
        downPaymentPaise = 500000L,
        principalPaise = 1500000L,
        interestPaise = 90000L,
        processingFeePaise = 0L,
        totalRepaymentPaise = 1590000L,
        totalPaidPaise = 0L,
        outstandingPaise = 1590000L,
        regularInstallmentPaise = 265000L,
        finalInstallmentPaise = 265000L,
        nextDueDate = "2027-01-15",
        nextInstallmentPaise = 265000L
    )
}
