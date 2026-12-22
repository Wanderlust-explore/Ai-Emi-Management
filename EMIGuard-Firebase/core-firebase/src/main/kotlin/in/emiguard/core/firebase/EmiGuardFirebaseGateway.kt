package `in`.emiguard.core.firebase

import android.net.Uri
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreSettings
import com.google.firebase.firestore.PersistentCacheSettings
import com.google.firebase.firestore.Query
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.storage.StorageMetadata
import com.google.firebase.storage.UploadTask
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import `in`.emiguard.core.common.AppResult
import `in`.emiguard.core.model.Agreement
import `in`.emiguard.core.model.AgreementStatus
import `in`.emiguard.core.model.AuditLogEntry
import `in`.emiguard.core.model.Branch
import `in`.emiguard.core.model.CompatibilityRegistryEntry
import `in`.emiguard.core.model.CompatibilityStatus
import `in`.emiguard.core.model.Customer
import `in`.emiguard.core.model.CustomerDocumentRecord
import `in`.emiguard.core.model.CustomerInvitationResult
import `in`.emiguard.core.model.DailyCollectionSummary
import `in`.emiguard.core.model.DeviceItem
import `in`.emiguard.core.model.DeviceStatus
import `in`.emiguard.core.model.DisputeRecord
import `in`.emiguard.core.model.DocumentKind
import `in`.emiguard.core.model.Guarantor
import `in`.emiguard.core.model.Installment
import `in`.emiguard.core.model.InstallmentStatus
import `in`.emiguard.core.model.InterestMethod
import `in`.emiguard.core.model.PaymentMethod
import `in`.emiguard.core.model.PaymentRecord
import `in`.emiguard.core.model.PaymentStatus
import `in`.emiguard.core.model.Product
import `in`.emiguard.core.model.ProviderKind
import `in`.emiguard.core.model.ProviderStatusInfo
import `in`.emiguard.core.model.ReceiptRecord
import `in`.emiguard.core.model.StaffMembership
import `in`.emiguard.core.model.StaffRole
import `in`.emiguard.core.model.TargetManufacturer
import `in`.emiguard.core.model.TestOutcome
import `in`.emiguard.core.model.UserTenantLink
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

sealed interface PrivateUploadState {
    data object Idle : PrivateUploadState
    data class Uploading(
        val fileName: String,
        val storagePath: String,
        val progressFraction: Float,
        val bytesTransferred: Long,
        val totalBytes: Long
    ) : PrivateUploadState

    data class Completed(
        val fileName: String,
        val storagePath: String,
        val contentType: String
    ) : PrivateUploadState

    data class Cancelled(val fileName: String) : PrivateUploadState

    data class Failed(
        val fileName: String,
        val storagePath: String,
        val message: String
    ) : PrivateUploadState
}

class PrivateUploadHandle(private val task: UploadTask) {
    fun cancel(): Boolean = task.cancel()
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

    suspend fun listProducts(orgId: String, limitCount: Long = 100L): AppResult<List<Product>> =
        runCatching {
            val snap = firestore
                .collection("organizations").document(orgId)
                .collection("products")
                .whereEqualTo("organizationId", orgId)
                .limit(limitCount)
                .get()
                .await()
            snap.documents.map { d ->
                Product(
                    productId = d.getString("productId") ?: d.id,
                    organizationId = orgId,
                    category = d.getString("category") ?: "",
                    brand = d.getString("brand") ?: "",
                    modelName = d.getString("modelName") ?: "",
                    purchasePricePaise = d.getLong("purchasePricePaise") ?: 0L,
                    sellingPricePaise = d.getLong("sellingPricePaise") ?: 0L,
                    active = d.getBoolean("active") ?: true
                )
            }
        }.fold(
            onSuccess = { AppResult.Success(it) },
            onFailure = { AppResult.Error(it.message ?: "Failed to fetch product catalog", cause = it) }
        )

    fun uploadPrivateCustomerFile(
        orgId: String,
        customerId: String,
        folder: String,
        fileName: String,
        contentType: String,
        fileSizeBytes: Long,
        sourceUri: Uri? = null,
        sourceBytes: ByteArray? = null,
        onStateChange: (PrivateUploadState) -> Unit
    ): PrivateUploadHandle? {
        val allowedFolders = setOf("profile", "kyc", "guarantor_kyc", "signatures", "consent_evidence")
        val allowedMimes = setOf("image/jpeg", "image/png", "image/webp", "application/pdf")
        val maxBytes = 5L * 1024L * 1024L
        val safeName = fileName.trim().replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val storagePath = "organizations/$orgId/customers/$customerId/$folder/$safeName"

        if (folder !in allowedFolders || safeName.isBlank() || safeName.contains("..")) {
            onStateChange(PrivateUploadState.Failed(safeName, storagePath, "Invalid private storage path or folder."))
            return null
        }
        if (contentType !in allowedMimes) {
            onStateChange(PrivateUploadState.Failed(safeName, storagePath, "Unsupported file type. Allowed: JPG, PNG, WebP, or PDF."))
            return null
        }
        if ((folder == "profile" || folder == "signatures") && contentType == "application/pdf") {
            onStateChange(PrivateUploadState.Failed(safeName, storagePath, "Photos and signatures must be JPEG, PNG, or WebP images."))
            return null
        }
        if (fileSizeBytes <= 0L || fileSizeBytes > maxBytes) {
            onStateChange(PrivateUploadState.Failed(safeName, storagePath, "File must be non-empty and smaller than 5 MB."))
            return null
        }

        val metadata = StorageMetadata.Builder()
            .setContentType(contentType)
            .setCacheControl("private, max-age=0, no-store")
            .build()
        val ref = storage.reference.child(storagePath)
        val task = when {
            sourceBytes != null -> ref.putBytes(sourceBytes, metadata)
            sourceUri != null -> ref.putFile(sourceUri, metadata)
            else -> {
                onStateChange(PrivateUploadState.Failed(safeName, storagePath, "No file source provided for upload."))
                return null
            }
        }

        onStateChange(PrivateUploadState.Uploading(safeName, storagePath, 0f, 0L, fileSizeBytes))
        task.addOnProgressListener { snap ->
            val total = snap.totalByteCount.coerceAtLeast(1L)
            val frac = (snap.bytesTransferred.toFloat() / total.toFloat()).coerceIn(0f, 1f)
            onStateChange(PrivateUploadState.Uploading(safeName, storagePath, frac, snap.bytesTransferred, total))
        }.addOnSuccessListener {
            onStateChange(PrivateUploadState.Completed(safeName, storagePath, contentType))
        }.addOnCanceledListener {
            onStateChange(PrivateUploadState.Cancelled(safeName))
        }.addOnFailureListener { err ->
            onStateChange(PrivateUploadState.Failed(safeName, storagePath, err.message ?: "Private upload failed."))
        }
        return PrivateUploadHandle(task)
    }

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
                .orderBy("timestamp", Query.Direction.DESCENDING)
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

    suspend fun listDailyCollectionSummaries(
        orgId: String,
        limitCount: Long = 14L
    ): AppResult<List<DailyCollectionSummary>> = runCatching {
        val snap = firestore
            .collection("organizations").document(orgId)
            .collection("daily_collection_summaries")
            .whereEqualTo("organizationId", orgId)
            .orderBy("dateKey", Query.Direction.DESCENDING)
            .limit(limitCount)
            .get()
            .await()
        snap.documents.map { d ->
            DailyCollectionSummary(
                dateKey = d.getString("dateKey") ?: d.id,
                organizationId = orgId,
                totalCollectedPaise = d.getLong("totalCollectedPaise") ?: 0L,
                paymentCount = (d.getLong("paymentCount") ?: 0L).toInt(),
                reversalPaise = d.getLong("reversalPaise") ?: 0L
            )
        }.sortedBy { it.dateKey }
    }.fold(
        onSuccess = { AppResult.Success(it) },
        onFailure = { AppResult.Error(it.message ?: "Failed to fetch daily collection summaries", cause = it) }
    )

    suspend fun listBranches(orgId: String, limitCount: Long = 50L): AppResult<List<Branch>> = runCatching {
        val snap = firestore
            .collection("organizations").document(orgId)
            .collection("branches")
            .whereEqualTo("organizationId", orgId)
            .limit(limitCount)
            .get()
            .await()
        snap.documents.map { d ->
            Branch(
                branchId = d.getString("branchId") ?: d.id,
                organizationId = orgId,
                name = d.getString("name") ?: "",
                code = d.getString("code") ?: "",
                address = d.getString("address") ?: "",
                active = d.getBoolean("active") ?: true
            )
        }
    }.fold(
        onSuccess = { AppResult.Success(it) },
        onFailure = { AppResult.Error(it.message ?: "Failed to fetch branches", cause = it) }
    )

    suspend fun listStaffMembers(orgId: String, limitCount: Long = 50L): AppResult<List<StaffMembership>> = runCatching {
        val snap = firestore
            .collection("organizations").document(orgId)
            .collection("staff_memberships")
            .whereEqualTo("organizationId", orgId)
            .limit(limitCount)
            .get()
            .await()
        snap.documents.map { d ->
            StaffMembership(
                uid = d.getString("uid") ?: d.id,
                organizationId = orgId,
                role = runCatching { StaffRole.valueOf(d.getString("role") ?: "AUDITOR") }
                    .getOrDefault(StaffRole.AUDITOR),
                branchIds = (d.get("branchIds") as? List<*>)?.filterIsInstance<String>() ?: emptyList(),
                status = d.getString("status") ?: "REVOKED",
                displayName = d.getString("displayName") ?: d.id
            )
        }
    }.fold(
        onSuccess = { AppResult.Success(it) },
        onFailure = { AppResult.Error(it.message ?: "Failed to fetch staff members", cause = it) }
    )

    suspend fun listGuarantors(orgId: String, customerId: String): AppResult<List<Guarantor>> = runCatching {
        val snap = firestore
            .collection("organizations").document(orgId)
            .collection("guarantors")
            .whereEqualTo("organizationId", orgId)
            .whereEqualTo("customerId", customerId)
            .limit(20L)
            .get()
            .await()
        snap.documents.map { d ->
            Guarantor(
                guarantorId = d.getString("guarantorId") ?: d.id,
                organizationId = orgId,
                fullName = d.getString("fullName") ?: "",
                phone = d.getString("phone") ?: "",
                relationship = d.getString("relationship") ?: "",
                consentCaptured = d.getBoolean("consentCaptured") ?: false
            )
        }
    }.fold(
        onSuccess = { AppResult.Success(it) },
        onFailure = { AppResult.Error(it.message ?: "Failed to fetch guarantors", cause = it) }
    )

    suspend fun listCustomerDocuments(
        orgId: String,
        customerId: String
    ): AppResult<List<CustomerDocumentRecord>> = runCatching {
        val snap = firestore
            .collection("organizations").document(orgId)
            .collection("customer_documents")
            .whereEqualTo("organizationId", orgId)
            .whereEqualTo("customerId", customerId)
            .limit(50L)
            .get()
            .await()
        snap.documents.map { d ->
            val path = d.getString("storagePath") ?: ""
            CustomerDocumentRecord(
                documentId = d.getString("docId") ?: d.getString("documentId") ?: d.id,
                organizationId = orgId,
                customerId = customerId,
                agreementId = d.getString("agreementId"),
                kind = d.getString("documentType") ?: d.getString("kind") ?: "KYC_ID",
                fileName = d.getString("fileName") ?: path.substringAfterLast('/'),
                storagePath = path,
                mimeType = d.getString("contentType") ?: d.getString("mimeType") ?: "application/pdf",
                uploadedAt = d.getString("createdAt") ?: d.getString("uploadedAt") ?: ""
            )
        }
    }.fold(
        onSuccess = { AppResult.Success(it) },
        onFailure = { AppResult.Error(it.message ?: "Failed to fetch customer documents", cause = it) }
    )

    suspend fun listUserTenantLinks(uid: String, limitCount: Long = 10L): AppResult<List<UserTenantLink>> = runCatching {
        val snap = firestore
            .collection("user_links").document(uid)
            .collection("tenants")
            .limit(limitCount)
            .get()
            .await()
        snap.documents.map { d ->
            UserTenantLink(
                organizationId = d.getString("organizationId") ?: d.id,
                customerId = d.getString("customerId"),
                role = d.getString("role") ?: "CUSTOMER",
                updatedAt = d.getString("updatedAt") ?: ""
            )
        }
    }.fold(
        onSuccess = { AppResult.Success(it) },
        onFailure = { AppResult.Error(it.message ?: "Failed to load linked organizations", cause = it) }
    )

    suspend fun listReceipts(
        orgId: String,
        onlyForUserUid: String? = null,
        limitCount: Long = 50L
    ): AppResult<List<ReceiptRecord>> = runCatching {
        val base = firestore
            .collection("organizations").document(orgId)
            .collection("receipts")
            .whereEqualTo("organizationId", orgId)
        val query = if (onlyForUserUid != null) {
            base.whereEqualTo("linkedUserId", onlyForUserUid).limit(limitCount)
        } else {
            base.limit(limitCount)
        }
        val snap = query.get().await()
        snap.documents.map { d ->
            ReceiptRecord(
                receiptId = d.getString("receiptId") ?: d.id,
                receiptNumber = d.getString("receiptNumber") ?: "",
                agreementId = d.getString("agreementId") ?: "",
                paymentId = d.getString("paymentId") ?: "",
                amountPaise = d.getLong("amountPaise") ?: 0L,
                method = runCatching { PaymentMethod.valueOf(d.getString("method") ?: "CASH") }
                    .getOrDefault(PaymentMethod.CASH),
                issuedAt = d.getString("issuedAt") ?: "",
                storagePath = d.getString("storagePath") ?: ""
            )
        }
    }.fold(
        onSuccess = { AppResult.Success(it) },
        onFailure = { AppResult.Error(it.message ?: "Failed to fetch receipts", cause = it) }
    )

    suspend fun listDisputes(
        orgId: String,
        onlyForUserUid: String? = null,
        limitCount: Long = 50L
    ): AppResult<List<DisputeRecord>> = runCatching {
        val base = firestore
            .collection("organizations").document(orgId)
            .collection("disputes")
            .whereEqualTo("organizationId", orgId)
        val query = if (onlyForUserUid != null) {
            base.whereEqualTo("linkedUserId", onlyForUserUid).limit(limitCount)
        } else {
            base.limit(limitCount)
        }
        val snap = query.get().await()
        snap.documents.map { d ->
            DisputeRecord(
                disputeId = d.getString("disputeId") ?: d.id,
                organizationId = orgId,
                agreementId = d.getString("agreementId") ?: "",
                customerId = d.getString("customerId") ?: "",
                reason = d.getString("reason") ?: "",
                status = d.getString("status") ?: "OPEN",
                createdAt = d.getString("createdAt") ?: "",
                resolutionNote = d.getString("resolutionNote")
            )
        }
    }.fold(
        onSuccess = { AppResult.Success(it) },
        onFailure = { AppResult.Error(it.message ?: "Failed to fetch disputes", cause = it) }
    )

    suspend fun getFinancingProviderRecord(
        orgId: String,
        agreementId: String
    ): AppResult<ProviderStatusInfo?> = runCatching {
        val doc = firestore
            .collection("organizations").document(orgId)
            .collection("financing_provider_records").document("prov_$agreementId")
            .get()
            .await()
        if (!doc.exists()) return@runCatching null
        ProviderStatusInfo(
            recordId = doc.getString("recordId") ?: doc.id,
            agreementId = doc.getString("agreementId") ?: agreementId,
            providerId = doc.getString("providerId") ?: "unknown",
            mode = doc.getString("mode") ?: "SIMULATED_ONLY",
            realRestrictionsEnabled = doc.getBoolean("realRestrictionsEnabled") ?: false,
            consentCaptured = doc.getBoolean("consentCaptured") ?: false,
            enrollmentStatus = doc.getString("enrollmentStatus") ?: "STATUS_UNAVAILABLE",
            deviceStatusLabel = doc.getString("deviceStatusLabel") ?: "Status unavailable",
            lastSyncedAt = doc.getString("lastSyncedAt") ?: "",
            note = doc.getString("note") ?: ""
        )
    }.fold(
        onSuccess = { AppResult.Success(it) },
        onFailure = { AppResult.Error(it.message ?: "Failed to fetch financing provider status", cause = it) }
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
        reason: String,
        idempotencyKey: String? = null
    ): AppResult<Map<String, Any?>> = callFunction(
        name = "reversePayment",
        payload = hashMapOf<String, Any?>(
            "organizationId" to orgId,
            "paymentId" to paymentId,
            "reason" to reason
        ).apply {
            if (!idempotencyKey.isNullOrBlank()) put("idempotencyKey", idempotencyKey)
        }
    )

    suspend fun callValidateStaffSession(orgId: String): AppResult<Map<String, Any?>> = callFunction(
        name = "validateStaffSession",
        payload = hashMapOf("organizationId" to orgId)
    )

    suspend fun callGetOnboardingStatus(): AppResult<Map<String, Any?>> = callFunction(
        name = "getOnboardingStatus",
        payload = hashMapOf()
    )

    suspend fun callCreateOrganization(
        organizationId: String,
        name: String,
        gstin: String = "",
        supportPhone: String = "",
        supportEmail: String = "",
        ownerName: String = "",
        mainBranchName: String = "",
        mainBranchCode: String = "MAIN",
        address: String = "",
        city: String = "",
        state: String = "",
        pinCode: String = "",
        upiId: String = "",
        shopLogoUrl: String = "",
        idempotencyKey: String? = null
    ): AppResult<Map<String, Any?>> = callFunction(
        name = "createOrganization",
        payload = hashMapOf<String, Any?>(
            "organizationId" to organizationId,
            "name" to name,
            "ownerName" to ownerName,
            "gstin" to gstin,
            "supportPhone" to supportPhone,
            "supportEmail" to supportEmail,
            "mainBranchName" to mainBranchName.ifBlank { "$name — Main Branch" },
            "mainBranchCode" to mainBranchCode.ifBlank { "MAIN" },
            "address" to address,
            "city" to city,
            "state" to state,
            "pinCode" to pinCode,
            "upiId" to upiId,
            "shopLogoUrl" to shopLogoUrl
        ).apply {
            if (!idempotencyKey.isNullOrBlank()) put("idempotencyKey", idempotencyKey)
        }
    )

    suspend fun callCreateBranch(
        orgId: String,
        branchId: String,
        name: String,
        code: String,
        address: String
    ): AppResult<Map<String, Any?>> = callFunction(
        name = "createBranch",
        payload = hashMapOf(
            "organizationId" to orgId,
            "branchId" to branchId,
            "name" to name,
            "code" to code,
            "address" to address
        )
    )

    suspend fun callInviteOrUpdateStaff(
        orgId: String,
        targetUid: String,
        role: StaffRole,
        status: String,
        displayName: String,
        branchIds: List<String> = emptyList()
    ): AppResult<Map<String, Any?>> = callFunction(
        name = "inviteOrUpdateStaff",
        payload = hashMapOf(
            "organizationId" to orgId,
            "targetUid" to targetUid,
            "role" to role.name,
            "status" to status,
            "displayName" to displayName,
            "branchIds" to branchIds
        )
    )

    suspend fun callCreateStaffInvitation(
        orgId: String,
        role: StaffRole,
        branchIds: List<String>,
        intendedEmail: String = "",
        intendedPhone: String = "",
        displayName: String = "",
        ttlHours: Int = 48
    ): AppResult<Map<String, Any?>> = callFunction(
        name = "createStaffInvitation",
        payload = hashMapOf<String, Any?>(
            "organizationId" to orgId,
            "role" to role.name,
            "branchIds" to branchIds,
            "displayName" to displayName,
            "ttlHours" to ttlHours
        ).apply {
            if (intendedEmail.isNotBlank()) put("intendedEmail", intendedEmail.trim())
            if (intendedPhone.isNotBlank()) put("intendedPhone", intendedPhone.trim())
        }
    )

    suspend fun callRevokeStaffInvitation(
        orgId: String,
        inviteHash: String
    ): AppResult<Map<String, Any?>> = callFunction(
        name = "revokeStaffInvitation",
        payload = hashMapOf(
            "organizationId" to orgId,
            "inviteHash" to inviteHash
        )
    )

    suspend fun callAcceptStaffInvitation(
        orgId: String,
        inviteCode: String
    ): AppResult<Map<String, Any?>> = callFunction(
        name = "acceptStaffInvitation",
        payload = hashMapOf(
            "organizationId" to orgId,
            "inviteCode" to inviteCode
        )
    )

    suspend fun callAddGuarantor(
        orgId: String,
        customerId: String,
        fullName: String,
        phone: String,
        relationship: String,
        consentCaptured: Boolean
    ): AppResult<Map<String, Any?>> = callFunction(
        name = "addGuarantor",
        payload = hashMapOf(
            "organizationId" to orgId,
            "customerId" to customerId,
            "fullName" to fullName,
            "phone" to phone,
            "relationship" to relationship,
            "consentCaptured" to consentCaptured
        )
    )

    suspend fun callRegisterCustomerDocument(
        orgId: String,
        customerId: String,
        kind: String,
        fileName: String,
        storagePath: String,
        mimeType: String = "application/pdf",
        agreementId: String? = null
    ): AppResult<Map<String, Any?>> {
        val docType = when (kind.trim().uppercase()) {
            "KYC_ID", "ID_PROOF", "ADDRESS_PROOF" -> "KYC_ID"
            "CUSTOMER_PHOTO", "PHOTO" -> "CUSTOMER_PHOTO"
            "GUARANTOR_KYC", "GUARANTOR_ID" -> "GUARANTOR_KYC"
            "SIGNATURE" -> "SIGNATURE"
            "CONSENT_EVIDENCE", "CONSENT" -> "CONSENT_EVIDENCE"
            else -> "OTHER"
        }
        return callFunction(
            name = "registerCustomerDocument",
            payload = hashMapOf<String, Any?>(
                "organizationId" to orgId,
                "customerId" to customerId,
                "documentType" to docType,
                "storagePath" to storagePath,
                "contentType" to mimeType
            )
        )
    }

    suspend fun callSaveNotificationPreferences(
        orgId: String,
        upcomingReminders: Boolean,
        lockScreenSafeMode: Boolean,
        fcmToken: String? = null
    ): AppResult<Map<String, Any?>> = callFunction(
        name = "saveNotificationPreferences",
        payload = hashMapOf<String, Any?>(
            "organizationId" to orgId,
            "upcomingReminders" to upcomingReminders,
            "dueTodayReminders" to true,
            "overdueReminders" to true,
            "paymentConfirmations" to true,
            "disputeUpdates" to true,
            "lockScreenSafeMode" to lockScreenSafeMode
        ).apply {
            if (!fcmToken.isNullOrBlank()) put("fcmToken", fcmToken)
        }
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

    suspend fun callResolveDispute(
        orgId: String,
        agreementId: String,
        disputeId: String,
        resolutionNote: String
    ): AppResult<Map<String, Any?>> = callFunction(
        name = "createOrResolveDispute",
        payload = hashMapOf(
            "organizationId" to orgId,
            "agreementId" to agreementId,
            "disputeId" to disputeId,
            "resolutionNote" to resolutionNote,
            "action" to "RESOLVE"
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
        kind: DocumentKind,
        paymentId: String? = null
    ): AppResult<Map<String, Any?>> = callFunction(
        name = "generateFinancialDocument",
        payload = hashMapOf<String, Any?>(
            "organizationId" to orgId,
            "agreementId" to agreementId,
            "kind" to kind.name
        ).apply {
            if (!paymentId.isNullOrBlank()) put("paymentId", paymentId)
        }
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
