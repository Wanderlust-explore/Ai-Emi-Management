package `in`.emiguard.core.firebase

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreSettings
import com.google.firebase.firestore.PersistentCacheSettings
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.storage.FirebaseStorage
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import `in`.emiguard.core.common.AppResult
import `in`.emiguard.core.model.Agreement
import `in`.emiguard.core.model.AgreementStatus
import `in`.emiguard.core.model.AuditLogEntry
import `in`.emiguard.core.model.CompatibilityRegistryEntry
import `in`.emiguard.core.model.CompatibilityStatus
import `in`.emiguard.core.model.Customer
import `in`.emiguard.core.model.CustomerInvitationResult
import `in`.emiguard.core.model.DeviceItem
import `in`.emiguard.core.model.DeviceStatus
import `in`.emiguard.core.model.DocumentKind
import `in`.emiguard.core.model.Installment
import `in`.emiguard.core.model.InstallmentStatus
import `in`.emiguard.core.model.InterestMethod
import `in`.emiguard.core.model.PaymentMethod
import `in`.emiguard.core.model.PaymentRecord
import `in`.emiguard.core.model.PaymentStatus
import `in`.emiguard.core.model.ProviderKind
import `in`.emiguard.core.model.StaffMembership
import `in`.emiguard.core.model.StaffRole
import `in`.emiguard.core.model.TargetManufacturer
import `in`.emiguard.core.model.TestOutcome
import kotlinx.coroutines.tasks.await
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

object EmulatorConfig {
    const val HOST = "10.0.2.2" // Android emulator loopback to host machine
    const val AUTH_PORT = 9099
    const val FIRESTORE_PORT = 8080
    const val FUNCTIONS_PORT = 5001
    const val STORAGE_PORT = 9199
    private val attached = AtomicBoolean(false)

    fun attachIfEnabled(
        useEmulators: Boolean,
        auth: FirebaseAuth,
        firestore: FirebaseFirestore,
        functions: FirebaseFunctions,
        storage: FirebaseStorage
    ) {
        if (!useEmulators || !attached.compareAndSet(false, true)) return
        auth.useEmulator(HOST, AUTH_PORT)
        firestore.useEmulator(HOST, FIRESTORE_PORT)
        functions.useEmulator(HOST, FUNCTIONS_PORT)
        storage.useEmulator(HOST, STORAGE_PORT)
    }
}

@Module
@InstallIn(SingletonComponent::class)
object FirebaseModule {
    @Provides
    @Singleton
    fun provideFirebaseAuth(): FirebaseAuth = FirebaseAuth.getInstance()

    @Provides
    @Singleton
    fun provideFirestore(): FirebaseFirestore {
        val db = FirebaseFirestore.getInstance()
        val cache = PersistentCacheSettings.newBuilder()
            .setSizeBytes(40L * 1024L * 1024L) // Bounded 40MB local cache
            .build()
        db.firestoreSettings = FirebaseFirestoreSettings.Builder()
            .setLocalCacheSettings(cache)
            .build()
        return db
    }

    @Provides
    @Singleton
    fun provideFunctions(): FirebaseFunctions = FirebaseFunctions.getInstance("asia-south1")

    @Provides
    @Singleton
    fun provideStorage(): FirebaseStorage = FirebaseStorage.getInstance()
}

/**
 * Shared Firebase repository gateway wrapping bounded Firestore reads and
 * authoritative Cloud Functions callables (region: asia-south1).
 */
@Singleton
class EmiGuardFirebaseGateway @Inject constructor(
    val auth: FirebaseAuth,
    val firestore: FirebaseFirestore,
    val functions: FirebaseFunctions,
    val storage: FirebaseStorage
) {
    suspend fun fetchStaffMembership(orgId: String, uid: String): AppResult<StaffMembership?> =
        runCatching {
            val snap = firestore
                .collection("organizations").document(orgId)
                .collection("staff_memberships").document(uid)
                .get()
                .await()
            if (!snap.exists()) null
            else StaffMembership(
                uid = snap.getString("uid") ?: uid,
                organizationId = snap.getString("organizationId") ?: orgId,
                role = runCatching { StaffRole.valueOf(snap.getString("role") ?: "AUDITOR") }
                    .getOrDefault(StaffRole.AUDITOR),
                branchIds = (snap.get("branchIds") as? List<*>)?.filterIsInstance<String>() ?: emptyList(),
                status = snap.getString("status") ?: "REVOKED",
                displayName = snap.getString("displayName") ?: uid
            )
        }.fold(
            onSuccess = { AppResult.Success(it) },
            onFailure = { AppResult.Error(it.message ?: "Failed to load membership", cause = it) }
        )

    suspend fun listCustomers(orgId: String, limitCount: Long = 50L): AppResult<List<Customer>> =
        runCatching {
            val snap = firestore
                .collection("organizations").document(orgId)
                .collection("customers")
                .whereEqualTo("organizationId", orgId)
                .limit(limitCount)
                .get()
                .await()
            snap.documents.map { d ->
                Customer(
                    customerId = d.getString("customerId") ?: d.id,
                    organizationId = orgId,
                    branchId = d.getString("branchId") ?: "",
                    fullName = d.getString("fullName") ?: "",
                    phone = d.getString("phone") ?: "",
                    email = d.getString("email") ?: "",
                    address = d.getString("address") ?: "",
                    linkedUserId = d.getString("linkedUserId"),
                    totalOutstandingPaise = d.getLong("totalOutstandingPaise") ?: 0L,
                    activeAgreementCount = (d.getLong("activeAgreementCount") ?: 0L).toInt()
                )
            }
        }.fold(
            onSuccess = { AppResult.Success(it) },
            onFailure = { AppResult.Error(it.message ?: "Failed to fetch customers", cause = it) }
        )

    suspend fun listDevices(orgId: String, limitCount: Long = 50L): AppResult<List<DeviceItem>> =
        runCatching {
            val snap = firestore
                .collection("organizations").document(orgId)
                .collection("devices")
                .whereEqualTo("organizationId", orgId)
                .limit(limitCount)
                .get()
                .await()
            snap.documents.map { d ->
                DeviceItem(
                    deviceId = d.getString("deviceId") ?: d.id,
                    organizationId = orgId,
                    branchId = d.getString("branchId") ?: "",
                    productId = d.getString("productId") ?: "",
                    imei1 = d.getString("imei1"),
                    imei2 = d.getString("imei2"),
                    serialNumber = d.getString("serialNumber"),
                    status = runCatching { DeviceStatus.valueOf(d.getString("status") ?: "AVAILABLE") }
                        .getOrDefault(DeviceStatus.AVAILABLE)
                )
            }
        }.fold(
            onSuccess = { AppResult.Success(it) },
            onFailure = { AppResult.Error(it.message ?: "Failed to fetch inventory", cause = it) }
        )

    suspend fun listAgreements(
        orgId: String,
        onlyForUserUid: String? = null,
        limitCount: Long = 50L
    ): AppResult<List<Agreement>> = runCatching {
        val base = firestore
            .collection("organizations").document(orgId)
            .collection("agreements")
            .whereEqualTo("organizationId", orgId)
        val query = if (onlyForUserUid != null) {
            base.whereEqualTo("linkedUserId", onlyForUserUid).limit(limitCount)
        } else {
            base.limit(limitCount)
        }
        val snap = query.get().await()
        snap.documents.map { d ->
            Agreement(
                agreementId = d.getString("agreementId") ?: d.id,
                agreementNumber = d.getString("agreementNumber") ?: "",
                organizationId = orgId,
                branchId = d.getString("branchId") ?: "",
                customerId = d.getString("customerId") ?: "",
                customerName = d.getString("customerName") ?: "",
                linkedUserId = d.getString("linkedUserId"),
                productId = d.getString("productId") ?: "",
                productLabel = d.getString("productLabel") ?: "",
                deviceId = d.getString("deviceId") ?: "",
                imei1 = d.getString("imei1"),
                status = runCatching { AgreementStatus.valueOf(d.getString("status") ?: "ACTIVE") }
                    .getOrDefault(AgreementStatus.ACTIVE),
                method = runCatching { InterestMethod.valueOf(d.getString("method") ?: "FLAT_RATE") }
                    .getOrDefault(InterestMethod.FLAT_RATE),
                annualRateBps = (d.getLong("annualRateBps") ?: 0L).toInt(),
                tenureMonths = (d.getLong("tenureMonths") ?: 1L).toInt(),
                productPricePaise = d.getLong("productPricePaise") ?: 0L,
                downPaymentPaise = d.getLong("downPaymentPaise") ?: 0L,
                principalPaise = d.getLong("principalPaise") ?: 0L,
                interestPaise = d.getLong("interestPaise") ?: 0L,
                processingFeePaise = d.getLong("processingFeePaise") ?: 0L,
                totalRepaymentPaise = d.getLong("totalRepaymentPaise") ?: 0L,
                totalPaidPaise = d.getLong("totalPaidPaise") ?: 0L,
                outstandingPaise = d.getLong("outstandingPaise") ?: 0L,
                regularInstallmentPaise = d.getLong("regularInstallmentPaise") ?: 0L,
                finalInstallmentPaise = d.getLong("finalInstallmentPaise") ?: 0L
            )
        }
    }.fold(
        onSuccess = { AppResult.Success(it) },
        onFailure = { AppResult.Error(it.message ?: "Failed to fetch agreements", cause = it) }
    )

    suspend fun listInstallments(orgId: String, agreementId: String): AppResult<List<Installment>> =
        runCatching {
            val snap = firestore
                .collection("organizations").document(orgId)
                .collection("agreements").document(agreementId)
                .collection("installments")
                .whereEqualTo("organizationId", orgId)
                .limit(60L)
                .get()
                .await()
            snap.documents.map { d ->
                Installment(
                    installmentId = d.getString("installmentId") ?: d.id,
                    organizationId = orgId,
                    agreementId = agreementId,
                    installmentNumber = (d.getLong("installmentNumber") ?: 0L).toInt(),
                    dueDate = d.getString("dueDate") ?: "",
                    amountDuePaise = d.getLong("amountDuePaise") ?: 0L,
                    principalComponentPaise = d.getLong("principalComponentPaise") ?: 0L,
                    interestComponentPaise = d.getLong("interestComponentPaise") ?: 0L,
                    amountPaidPaise = d.getLong("amountPaidPaise") ?: 0L,
                    status = runCatching { InstallmentStatus.valueOf(d.getString("status") ?: "PENDING") }
                        .getOrDefault(InstallmentStatus.PENDING)
                )
            }.sortedBy { it.installmentNumber }
        }.fold(
            onSuccess = { AppResult.Success(it) },
            onFailure = { AppResult.Error(it.message ?: "Failed to fetch installments", cause = it) }
        )

    suspend fun listPayments(
        orgId: String,
        onlyForUserUid: String? = null,
        limitCount: Long = 50L
    ): AppResult<List<PaymentRecord>> = runCatching {
        val base = firestore
            .collection("organizations").document(orgId)
            .collection("payments")
            .whereEqualTo("organizationId", orgId)
        val query = if (onlyForUserUid != null) {
            base.whereEqualTo("linkedUserId", onlyForUserUid).limit(limitCount)
        } else {
            base.limit(limitCount)
        }
        val snap = query.get().await()
        snap.documents.map { d ->
            PaymentRecord(
                paymentId = d.getString("paymentId") ?: d.id,
                organizationId = orgId,
                agreementId = d.getString("agreementId") ?: "",
                customerId = d.getString("customerId") ?: "",
                amountPaise = d.getLong("amountPaise") ?: 0L,
                method = runCatching { PaymentMethod.valueOf(d.getString("method") ?: "CASH") }
                    .getOrDefault(PaymentMethod.CASH),
                referenceNumber = d.getString("referenceNumber") ?: "",
                status = runCatching { PaymentStatus.valueOf(d.getString("status") ?: "VERIFIED") }
                    .getOrDefault(PaymentStatus.VERIFIED),
                recordedAt = d.getString("recordedAt") ?: "",
                reversalId = d.getString("reversalId")
            )
        }
    }.fold(
        onSuccess = { AppResult.Success(it) },
        onFailure = { AppResult.Error(it.message ?: "Failed to fetch payments", cause = it) }
    )

    suspend fun listAuditLogs(orgId: String, limitCount: Long = 50L): AppResult<List<AuditLogEntry>> =
        runCatching {
            val snap = firestore
                .collection("organizations").document(orgId)
                .collection("audit_logs")
                .whereEqualTo("organizationId", orgId)
                .limit(limitCount)
                .get()
                .await()
            snap.documents.map { d ->
                AuditLogEntry(
                    logId = d.getString("logId") ?: d.id,
                    organizationId = orgId,
                    actorUid = d.getString("actorUid") ?: "",
                    action = d.getString("action") ?: "",
                    entityType = d.getString("entityType") ?: "",
                    entityId = d.getString("entityId") ?: "",
                    summary = d.getString("summary") ?: "",
                    timestamp = d.getString("timestamp") ?: ""
                )
            }
        }.fold(
            onSuccess = { AppResult.Success(it) },
            onFailure = { AppResult.Error(it.message ?: "Failed to fetch audit logs", cause = it) }
        )

    // --- Authoritative Cloud Function Calls ---
    suspend fun callRecordPayment(
        orgId: String,
        agreementId: String,
        amountPaise: Long,
        method: PaymentMethod,
        referenceNumber: String,
        idempotencyKey: String,
        providerVerified: Boolean = false
    ): AppResult<Map<String, Any?>> = callFunction(
        name = "recordPayment",
        payload = hashMapOf(
            "organizationId" to orgId,
            "agreementId" to agreementId,
            "amountPaise" to amountPaise,
            "method" to method.name,
            "referenceNumber" to referenceNumber,
            "idempotencyKey" to idempotencyKey,
            "providerVerified" to providerVerified
        )
    )

    suspend fun callReversePayment(
        orgId: String,
        paymentId: String,
        reason: String
    ): AppResult<Map<String, Any?>> = callFunction(
        name = "reversePayment",
        payload = hashMapOf(
            "organizationId" to orgId,
            "paymentId" to paymentId,
            "reason" to reason
        )
    )

    suspend fun callCreateSaleAtomic(payload: Map<String, Any?>): AppResult<Map<String, Any?>> =
        callFunction("createSaleAtomic", payload)

    suspend fun callCreateCustomer(payload: Map<String, Any?>): AppResult<Map<String, Any?>> =
        callFunction("createCustomer", payload)

    suspend fun callRegisterProductAndDevice(payload: Map<String, Any?>): AppResult<Map<String, Any?>> =
        callFunction("registerProductAndDevice", payload)

    suspend fun callCreateDispute(
        orgId: String,
        agreementId: String,
        reason: String
    ): AppResult<Map<String, Any?>> = callFunction(
        name = "createOrResolveDispute",
        payload = hashMapOf(
            "organizationId" to orgId,
            "agreementId" to agreementId,
            "reason" to reason,
            "action" to "CREATE"
        )
    )

    suspend fun callCreateCustomerInvitation(
        orgId: String,
        customerId: String,
        agreementId: String
    ): AppResult<CustomerInvitationResult> {
        val res = callFunction(
            name = "createCustomerInvitation",
            payload = hashMapOf(
                "organizationId" to orgId,
                "customerId" to customerId,
                "agreementId" to agreementId
            )
        )
        return when (res) {
            is AppResult.Error -> res
            is AppResult.Success -> AppResult.Success(
                CustomerInvitationResult(
                    inviteCode = res.data["inviteCode"] as? String ?: "",
                    qrPayload = res.data["qrPayload"] as? String ?: "",
                    expiresAt = res.data["expiresAt"] as? String ?: "",
                    inviteHash = res.data["inviteHash"] as? String ?: ""
                )
            )
        }
    }

    suspend fun callRedeemCustomerInvitation(
        orgId: String,
        inviteCode: String,
        accepted: Boolean
    ): AppResult<Map<String, Any?>> = callFunction(
        name = "redeemCustomerInvitation",
        payload = hashMapOf(
            "organizationId" to orgId,
            "inviteCode" to inviteCode,
            "acceptedAgreementAndPrivacy" to accepted
        )
    )

    suspend fun callGenerateDocument(
        orgId: String,
        agreementId: String,
        kind: DocumentKind
    ): AppResult<Map<String, Any?>> = callFunction(
        name = "generateFinancialDocument",
        payload = hashMapOf(
            "organizationId" to orgId,
            "agreementId" to agreementId,
            "kind" to kind.name
        )
    )

    suspend fun listCompatibilityRegistry(
        orgId: String,
        limitCount: Long = 100L
    ): AppResult<List<CompatibilityRegistryEntry>> = runCatching {
        val snap = firestore
            .collection("organizations").document(orgId)
            .collection("device_compatibility_registry")
            .whereEqualTo("organizationId", orgId)
            .limit(limitCount)
            .get()
            .await()
        snap.documents.map { d ->
            CompatibilityRegistryEntry(
                entryId = d.getString("entryId") ?: d.id,
                organizationId = orgId,
                manufacturer = runCatching { TargetManufacturer.valueOf(d.getString("manufacturer") ?: "OTHER") }
                    .getOrDefault(TargetManufacturer.OTHER),
                model = d.getString("model") ?: "",
                androidVersion = d.getString("androidVersion") ?: "",
                sdkInt = (d.getLong("sdkInt") ?: 0L).toInt(),
                firmwareVersion = d.getString("firmwareVersion") ?: "",
                supportedFeatures = (d.get("supportedFeatures") as? List<*>)?.filterIsInstance<String>() ?: emptyList(),
                enrollmentTest = runCatching { TestOutcome.valueOf(d.getString("enrollmentTest") ?: "UNTESTED") }
                    .getOrDefault(TestOutcome.UNTESTED),
                emergencyAccessTest = runCatching { TestOutcome.valueOf(d.getString("emergencyAccessTest") ?: "UNTESTED") }
                    .getOrDefault(TestOutcome.UNTESTED),
                restorationTest = runCatching { TestOutcome.valueOf(d.getString("restorationTest") ?: "UNTESTED") }
                    .getOrDefault(TestOutcome.UNTESTED),
                offlineRecoveryTest = runCatching { TestOutcome.valueOf(d.getString("offlineRecoveryTest") ?: "UNTESTED") }
                    .getOrDefault(TestOutcome.UNTESTED),
                permanentReleaseTest = runCatching { TestOutcome.valueOf(d.getString("permanentReleaseTest") ?: "UNTESTED") }
                    .getOrDefault(TestOutcome.UNTESTED),
                compatibilityStatus = runCatching { CompatibilityStatus.valueOf(d.getString("compatibilityStatus") ?: "UNTESTED") }
                    .getOrDefault(CompatibilityStatus.UNTESTED),
                authorizationVerified = d.getBoolean("authorizationVerified") ?: false,
                authorizationSource = d.getString("authorizationSource") ?: "NONE",
                recommendedProvider = runCatching { ProviderKind.valueOf(d.getString("recommendedProvider") ?: "UNSUPPORTED_DEVICE") }
                    .getOrDefault(ProviderKind.UNSUPPORTED_DEVICE),
                lastTestedDate = d.getString("lastTestedDate"),
                appVersion = d.getString("appVersion") ?: "1.0.0",
                evidenceSummary = d.getString("evidenceSummary") ?: "",
                knownLimitations = (d.get("knownLimitations") as? List<*>)?.filterIsInstance<String>() ?: emptyList()
            )
        }
    }.fold(
        onSuccess = { AppResult.Success(it) },
        onFailure = { AppResult.Error(it.message ?: "Failed to load compatibility registry", cause = it) }
    )

    @Suppress("UNCHECKED_CAST")
    private suspend fun callFunction(
        name: String,
        payload: Map<String, Any?>
    ): AppResult<Map<String, Any?>> = runCatching {
        val result = functions.getHttpsCallable(name).call(payload).await()
        (result.getData() as? Map<String, Any?>) ?: emptyMap()
    }.fold(
        onSuccess = { AppResult.Success(it) },
        onFailure = { AppResult.Error(it.message ?: "Cloud Function $name failed", cause = it) }
    )
}
