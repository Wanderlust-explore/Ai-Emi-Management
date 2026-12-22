package `in`.emiguard.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class StaffRole {
    PLATFORM_ADMIN,
    OWNER,
    BRANCH_MANAGER,
    SALES_EXECUTIVE,
    COLLECTION_EXECUTIVE,
    ACCOUNTANT,
    AUDITOR;

    fun canCreateSale(): Boolean = this in setOf(PLATFORM_ADMIN, OWNER, BRANCH_MANAGER, SALES_EXECUTIVE)
    fun canRecordPayment(): Boolean = this in setOf(PLATFORM_ADMIN, OWNER, BRANCH_MANAGER, COLLECTION_EXECUTIVE, ACCOUNTANT)
    fun canReversePayment(): Boolean = this in setOf(PLATFORM_ADMIN, OWNER, ACCOUNTANT)
    fun canManageStaff(): Boolean = this in setOf(PLATFORM_ADMIN, OWNER)
    fun canViewReports(): Boolean = this in setOf(PLATFORM_ADMIN, OWNER, BRANCH_MANAGER, ACCOUNTANT, AUDITOR)
    fun canViewAuditLogs(): Boolean = this in setOf(PLATFORM_ADMIN, OWNER, BRANCH_MANAGER, AUDITOR)
    fun canManageDisputes(): Boolean = this in setOf(PLATFORM_ADMIN, OWNER, BRANCH_MANAGER)
}

@Serializable
enum class InterestMethod {
    FLAT_RATE,
    REDUCING_BALANCE,
    ZERO_INTEREST
}

@Serializable
enum class AgreementStatus {
    DRAFT,
    PENDING_ACCEPTANCE,
    ACTIVE,
    OVERDUE,
    DISPUTED,
    COMPLETED,
    CANCELLED
}

@Serializable
enum class InstallmentStatus {
    PENDING,
    PARTIAL,
    PAID,
    OVERDUE
}

@Serializable
enum class PaymentMethod {
    CASH,
    UPI_VERIFIED,
    BANK_TRANSFER
}

@Serializable
enum class PaymentStatus {
    VERIFIED,
    PENDING_VERIFICATION,
    FAILED,
    REVERSED
}

@Serializable
enum class DeviceStatus {
    AVAILABLE,
    RESERVED,
    SOLD,
    RETURNED
}

@Serializable
enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK
}

@Serializable
enum class AppLanguage(val code: String, val displayLabel: String) {
    ENGLISH("en", "English"),
    HINDI("hi", "हिन्दी"),
    GUJARATI("gu", "ગુજરાતી")
}

@Serializable
enum class DocumentKind {
    EMI_AGREEMENT,
    KEY_FACTS_STATEMENT,
    PAYMENT_RECEIPT,
    ACCOUNT_STATEMENT,
    INSTALLMENT_SCHEDULE,
    COMPLETION_CERTIFICATE
}

@Serializable
data class Organization(
    val organizationId: String,
    val name: String,
    val gstin: String = "",
    val supportPhone: String = "",
    val supportEmail: String = "",
    val status: String = "ACTIVE"
)

@Serializable
data class Branch(
    val branchId: String,
    val organizationId: String,
    val name: String,
    val code: String,
    val address: String,
    val active: Boolean = true
)

@Serializable
data class StaffMembership(
    val uid: String,
    val organizationId: String,
    val role: StaffRole,
    val branchIds: List<String> = emptyList(),
    val status: String,
    val displayName: String
)

@Serializable
data class Customer(
    val customerId: String,
    val organizationId: String,
    val branchId: String,
    val fullName: String,
    val phone: String,
    val email: String = "",
    val address: String = "",
    val linkedUserId: String? = null,
    val totalOutstandingPaise: Long = 0L,
    val activeAgreementCount: Int = 0
)

@Serializable
data class Product(
    val productId: String,
    val organizationId: String,
    val category: String,
    val brand: String,
    val modelName: String,
    val purchasePricePaise: Long,
    val sellingPricePaise: Long,
    val active: Boolean = true
)

@Serializable
data class DeviceItem(
    val deviceId: String,
    val organizationId: String,
    val branchId: String,
    val productId: String,
    val imei1: String? = null,
    val imei2: String? = null,
    val serialNumber: String? = null,
    val status: DeviceStatus = DeviceStatus.AVAILABLE
)

@Serializable
data class Guarantor(
    val guarantorId: String,
    val organizationId: String,
    val fullName: String,
    val phone: String,
    val relationship: String,
    val consentCaptured: Boolean = false
)

@Serializable
data class Agreement(
    val agreementId: String,
    val agreementNumber: String,
    val organizationId: String,
    val branchId: String,
    val customerId: String,
    val customerName: String,
    val linkedUserId: String? = null,
    val productId: String,
    val productLabel: String,
    val deviceId: String,
    val imei1: String? = null,
    val status: AgreementStatus,
    val method: InterestMethod,
    val annualRateBps: Int,
    val tenureMonths: Int,
    val productPricePaise: Long,
    val downPaymentPaise: Long,
    val principalPaise: Long,
    val interestPaise: Long,
    val processingFeePaise: Long,
    val totalRepaymentPaise: Long,
    val totalPaidPaise: Long,
    val outstandingPaise: Long,
    val regularInstallmentPaise: Long,
    val finalInstallmentPaise: Long,
    val nextDueDate: String? = null,
    val nextInstallmentPaise: Long = 0L
)

@Serializable
data class Installment(
    val installmentId: String,
    val organizationId: String,
    val agreementId: String,
    val installmentNumber: Int,
    val dueDate: String,
    val amountDuePaise: Long,
    val principalComponentPaise: Long,
    val interestComponentPaise: Long,
    val amountPaidPaise: Long,
    val status: InstallmentStatus
)

@Serializable
data class PaymentRecord(
    val paymentId: String,
    val organizationId: String,
    val agreementId: String,
    val customerId: String,
    val amountPaise: Long,
    val method: PaymentMethod,
    val referenceNumber: String = "",
    val status: PaymentStatus,
    val recordedAt: String,
    val reversalId: String? = null
)

@Serializable
data class ReceiptRecord(
    val receiptId: String,
    val receiptNumber: String,
    val agreementId: String,
    val paymentId: String,
    val amountPaise: Long,
    val method: PaymentMethod,
    val issuedAt: String,
    val storagePath: String
)

@Serializable
data class DisputeRecord(
    val disputeId: String,
    val organizationId: String,
    val agreementId: String,
    val customerId: String,
    val reason: String,
    val status: String,
    val createdAt: String,
    val resolutionNote: String? = null
)

@Serializable
data class AuditLogEntry(
    val logId: String,
    val organizationId: String,
    val actorUid: String,
    val action: String,
    val entityType: String,
    val entityId: String,
    val summary: String,
    val timestamp: String
)

@Serializable
data class DailyCollectionSummary(
    val dateKey: String,
    val organizationId: String,
    val totalCollectedPaise: Long,
    val paymentCount: Int,
    val reversalPaise: Long
)

@Serializable
data class ShopSettings(
    val organizationId: String,
    val shopName: String = "Shivam Electronics",
    val shopAddress: String = "",
    val supportPhone: String = "",
    val supportEmail: String = "",
    val upiId: String = "",
    val upiVerified: Boolean = false,
    val defaultInterestMethod: InterestMethod = InterestMethod.FLAT_RATE,
    val defaultAnnualRateBps: Int = 1200,
    val defaultTenureMonths: Int = 6,
    val roundToRupee: Boolean = true
)

@Serializable
data class ProviderStatusInfo(
    val recordId: String,
    val agreementId: String,
    val providerId: String,
    val mode: String = "SIMULATED_ONLY",
    val realRestrictionsEnabled: Boolean = false,
    val consentCaptured: Boolean = false,
    val enrollmentStatus: String = "NOT_ENROLLED",
    val deviceStatusLabel: String = "Simulated: Not Enrolled",
    val lastSyncedAt: String = "",
    val note: String = ""
)

@Serializable
data class NotificationPreferences(
    val uid: String,
    val upcomingReminders: Boolean = true,
    val dueTodayReminders: Boolean = true,
    val overdueReminders: Boolean = true,
    val paymentConfirmations: Boolean = true,
    val disputeUpdates: Boolean = true,
    val lockScreenSafeMode: Boolean = true
)

@Serializable
data class CustomerInvitationResult(
    val inviteCode: String,
    val qrPayload: String,
    val expiresAt: String,
    val inviteHash: String
)

@Serializable
data class DashboardMetrics(
    val totalFinancedPaise: Long = 0L,
    val totalOutstandingPaise: Long = 0L,
    val todayCollectionsPaise: Long = 0L,
    val monthlyCollectionsPaise: Long = 0L,
    val activeAgreements: Int = 0,
    val overdueAgreements: Int = 0,
    val completedAgreements: Int = 0,
    val upcomingInstallmentsCount: Int = 0
)

@Serializable
data class CustomerDocumentRecord(
    val documentId: String,
    val organizationId: String,
    val customerId: String,
    val agreementId: String? = null,
    val kind: String,
    val fileName: String,
    val storagePath: String,
    val mimeType: String = "application/pdf",
    val uploadedAt: String = ""
)

@Serializable
data class UserTenantLink(
    val organizationId: String,
    val customerId: String? = null,
    val role: String = "CUSTOMER",
    val updatedAt: String = ""
)

