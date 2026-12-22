package `in`.emiguard.feature.customers

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Paint
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Draw
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import `in`.emiguard.core.common.InrFormatter
import `in`.emiguard.core.designsystem.components.AgreementStatusChip
import `in`.emiguard.core.designsystem.components.EmptyStateView
import `in`.emiguard.core.designsystem.components.StatusChip
import `in`.emiguard.core.designsystem.theme.EmiGuardColors
import `in`.emiguard.core.designsystem.theme.EmiGuardSpacing
import `in`.emiguard.core.firebase.PrivateUploadState
import `in`.emiguard.core.model.Agreement
import `in`.emiguard.core.model.Customer
import `in`.emiguard.core.model.CustomerDocumentRecord
import `in`.emiguard.core.model.Guarantor
import java.io.ByteArrayOutputStream

@Composable
fun CustomersListScreen(
    customers: List<Customer>,
    onAddCustomer: (fullName: String, phone: String, address: String, consent: Boolean) -> Unit,
    onSelectCustomer: (Customer) -> Unit
) {
    var search by remember { mutableStateOf("") }
    var showAddDialog by remember { mutableStateOf(false) }

    val filtered = remember(customers, search) {
        if (search.isBlank()) customers
        else customers.filter {
            it.fullName.contains(search, ignoreCase = true) ||
                it.phone.contains(search, ignoreCase = true)
        }
    }

    Scaffold(
        floatingActionButton = {
            FloatingActionButton(onClick = { showAddDialog = true }) {
                Icon(Icons.Outlined.PersonAdd, contentDescription = "Add Customer")
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = EmiGuardSpacing.Lg)
        ) {
            Spacer(modifier = Modifier.height(EmiGuardSpacing.Md))
            Text("Customers", style = MaterialTheme.typography.headlineMedium)
            Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                placeholder = { Text("Search by name or mobile number") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(EmiGuardSpacing.Md))

            if (filtered.isEmpty()) {
                EmptyStateView(
                    title = "No customers found",
                    description = "Register a financing customer with explicit consent to start an EMI sale.",
                    actionLabel = "Add Customer",
                    onAction = { showAddDialog = true }
                )
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Sm)) {
                    items(filtered, key = { it.customerId }) { customer ->
                        Card(
                            onClick = { onSelectCustomer(customer) },
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                        ) {
                            Row(
                                modifier = Modifier.padding(EmiGuardSpacing.Md).fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(customer.fullName, style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        customer.phone,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        "${customer.activeAgreementCount} active agreement(s)",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        InrFormatter.formatPaise(customer.totalOutstandingPaise),
                                        style = MaterialTheme.typography.titleMedium,
                                        color = if (customer.totalOutstandingPaise > 0) MaterialTheme.colorScheme.primary
                                        else EmiGuardColors.StatusSuccess
                                    )
                                    StatusChip(
                                        label = if (customer.linkedUserId != null) "LINKED" else "UNLINKED",
                                        containerColor = if (customer.linkedUserId != null)
                                            EmiGuardColors.StatusSuccessContainer else EmiGuardColors.StatusWarningContainer,
                                        contentColor = if (customer.linkedUserId != null)
                                            EmiGuardColors.StatusSuccess else EmiGuardColors.StatusWarning
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        var name by remember { mutableStateOf("") }
        var phone by remember { mutableStateOf("+91") }
        var address by remember { mutableStateOf("") }
        var consent by remember { mutableStateOf(false) }

        val normalizedPhone = phone.trim()
        val phoneDigits = normalizedPhone.filter { it.isDigit() }
        val isPhoneValid = phoneDigits.length in 10..15 &&
            normalizedPhone.all { it.isDigit() || it == '+' } &&
            (!normalizedPhone.contains('+') || normalizedPhone.startsWith('+'))

        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            title = { Text("Register Customer") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Sm)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Full Name") }, singleLine = true)
                    OutlinedTextField(
                        value = phone,
                        onValueChange = { phone = it },
                        label = { Text("Mobile (+91...)") },
                        singleLine = true,
                        isError = phone.length > 3 && !isPhoneValid,
                        supportingText = {
                            Text(
                                if (phone.length > 3 && !isPhoneValid) {
                                    "Enter 10–15 digits (optional leading +)."
                                } else {
                                    "Email is not required — customers can sign in with Phone OTP."
                                }
                            )
                        }
                    )
                    OutlinedTextField(value = address, onValueChange = { address = it }, label = { Text("Address") })
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = consent, onCheckedChange = { consent = it })
                        Text("Customer provided financing & privacy consent", style = MaterialTheme.typography.labelLarge)
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = name.isNotBlank() && isPhoneValid && consent,
                    onClick = {
                        onAddCustomer(name.trim(), normalizedPhone, address.trim(), consent)
                        showAddDialog = false
                    }
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) { Text("Cancel") }
            }
        )
    }
}

private data class UploadCategory(
    val label: String,
    val docKind: String,
    val folder: String,
    val mimeTypes: Array<String>
)

private val kycUploadCategories = listOf(
    UploadCategory("Profile Photo", "CUSTOMER_PHOTO", "profile", arrayOf("image/jpeg", "image/png", "image/webp")),
    UploadCategory("ID Document", "KYC_ID", "kyc", arrayOf("image/jpeg", "image/png", "image/webp", "application/pdf")),
    UploadCategory("Guarantor KYC", "GUARANTOR_KYC", "guarantor_kyc", arrayOf("image/jpeg", "image/png", "image/webp", "application/pdf")),
    UploadCategory("Consent Evidence", "CONSENT_EVIDENCE", "consent_evidence", arrayOf("image/jpeg", "image/png", "image/webp", "application/pdf"))
)

@Composable
fun CustomerDetailScreen(
    customer: Customer,
    agreements: List<Agreement>,
    guarantors: List<Guarantor>,
    documents: List<CustomerDocumentRecord>,
    onBack: () -> Unit,
    onSelectAgreement: (Agreement) -> Unit,
    onAddGuarantor: (fullName: String, phone: String, relationship: String, consentCaptured: Boolean) -> Unit,
    onRegisterDocument: (kind: String, fileName: String, storagePath: String) -> Unit,
    uploadState: PrivateUploadState = PrivateUploadState.Idle,
    onUploadDocumentUri: ((docKind: String, folder: String, fileName: String, mimeType: String, sizeBytes: Long, uri: Uri) -> Unit)? = null,
    onUploadSignatureBytes: ((fileName: String, pngBytes: ByteArray) -> Unit)? = null,
    onUploadImageBytes: ((docKind: String, folder: String, fileName: String, contentType: String, imageBytes: ByteArray) -> Unit)? = null,
    onCancelUpload: (() -> Unit)? = null,
    onRetryUpload: (() -> Unit)? = null
) {
    val context = LocalContext.current
    var showGuarantorDialog by remember { mutableStateOf(false) }
    var showDocumentDialog by remember { mutableStateOf(false) }
    var showSignaturePad by remember { mutableStateOf(false) }
    var pendingCategory by remember { mutableStateOf<UploadCategory?>(null) }
    var pendingCameraCategory by remember { mutableStateOf<UploadCategory?>(null) }
    var cameraFeedback by remember { mutableStateOf<String?>(null) }

    val openDocLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        val cat = pendingCategory ?: return@rememberLauncherForActivityResult
        if (uri == null) return@rememberLauncherForActivityResult
        val resolver = context.contentResolver
        val mime = resolver.getType(uri) ?: "application/octet-stream"
        var fileName = "${cat.folder}_${System.currentTimeMillis()}.bin"
        var sizeBytes = 0L
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = c.getColumnIndex(OpenableColumns.SIZE)
                if (nameIdx >= 0 && !c.isNull(nameIdx)) fileName = c.getString(nameIdx)
                if (sizeIdx >= 0 && !c.isNull(sizeIdx)) sizeBytes = c.getLong(sizeIdx)
            }
        }
        cameraFeedback = null
        onUploadDocumentUri?.invoke(cat.docKind, cat.folder, fileName, mime, sizeBytes, uri)
    }

    val takePhotoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicturePreview()
    ) { bitmap ->
        val cat = pendingCameraCategory ?: return@rememberLauncherForActivityResult
        if (bitmap == null) {
            cameraFeedback = "Camera capture cancelled. You can retry or select a file instead."
            return@rememberLauncherForActivityResult
        }
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
        val jpegBytes = out.toByteArray()
        cameraFeedback = null
        onUploadImageBytes?.invoke(
            cat.docKind,
            cat.folder,
            "${cat.folder}_cam_${System.currentTimeMillis()}.jpg",
            "image/jpeg",
            jpegBytes
        )
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val cat = pendingCameraCategory
        if (granted && cat != null) {
            cameraFeedback = null
            runCatching { takePhotoLauncher.launch(null) }
                .onFailure {
                    cameraFeedback = "No camera app available. Please pick a photo using the upload buttons below."
                }
        } else {
            cameraFeedback = "Camera permission denied. Use the file upload buttons to attach an existing photo or PDF."
        }
    }

    val launchCameraCapture: (UploadCategory) -> Unit = { cat ->
        pendingCameraCategory = cat
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            cameraFeedback = null
            runCatching { takePhotoLauncher.launch(null) }
                .onFailure {
                    cameraFeedback = "No camera app available. Please pick a photo using the upload buttons below."
                }
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = EmiGuardSpacing.Lg),
        verticalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Sm)
    ) {
        item {
            Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                }
                Column {
                    Text(customer.fullName, style = MaterialTheme.typography.headlineSmall)
                    Text(
                        "${customer.phone} • ${if (customer.linkedUserId != null) "App Linked" else "Not Linked"}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (customer.address.isNotBlank()) {
                Text(
                    customer.address,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.height(EmiGuardSpacing.Xs))
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Row(
                    modifier = Modifier.padding(EmiGuardSpacing.Md).fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text("Outstanding", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(InrFormatter.formatPaise(customer.totalOutstandingPaise), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text("Active Agreements", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(customer.activeAgreementCount.toString(), style = MaterialTheme.typography.titleLarge)
                    }
                }
            }
        }

        item { Text("Agreements", style = MaterialTheme.typography.titleMedium) }
        if (agreements.isEmpty()) {
            item {
                Text("No agreements linked to this customer yet.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            items(agreements, key = { it.agreementId }) { agr ->
                Card(
                    onClick = { onSelectAgreement(agr) },
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Row(
                        modifier = Modifier.padding(EmiGuardSpacing.Md).fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(agr.agreementNumber, style = MaterialTheme.typography.titleMedium)
                            Text(agr.productLabel, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(InrFormatter.formatPaise(agr.outstandingPaise), style = MaterialTheme.typography.titleMedium)
                            AgreementStatusChip(status = agr.status.name)
                        }
                    }
                }
            }
        }

        item {
            Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Guarantors", style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = { showGuarantorDialog = true }) { Text("Add Guarantor") }
            }
        }
        if (guarantors.isEmpty()) {
            item {
                Text("No guarantor recorded.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            items(guarantors, key = { it.guarantorId }) { g ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Row(
                        modifier = Modifier.padding(EmiGuardSpacing.Md).fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(g.fullName, style = MaterialTheme.typography.titleMedium)
                            Text("${g.relationship} • ${g.phone}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        StatusChip(
                            label = if (g.consentCaptured) "CONSENT OK" else "PENDING",
                            containerColor = if (g.consentCaptured) EmiGuardColors.StatusSuccessContainer else EmiGuardColors.StatusWarningContainer,
                            contentColor = if (g.consentCaptured) EmiGuardColors.StatusSuccess else EmiGuardColors.StatusWarning
                        )
                    }
                }
            }
        }

        item {
            Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("KYC & Consent Uploads", style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = { showDocumentDialog = true }) { Text("Manual Path") }
            }
            if (onUploadDocumentUri != null || onUploadSignatureBytes != null || onUploadImageBytes != null) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (onUploadImageBytes != null) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            kycUploadCategories.take(2).forEach { cat ->
                                Button(
                                    onClick = { launchCameraCapture(cat) },
                                    enabled = uploadState !is PrivateUploadState.Uploading,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Outlined.PhotoCamera, contentDescription = null)
                                    Spacer(modifier = Modifier.padding(2.dp))
                                    Text(if (cat.docKind == "CUSTOMER_PHOTO") "Take Photo" else "Capture ID", maxLines = 1)
                                }
                            }
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        kycUploadCategories.take(2).forEach { cat ->
                            OutlinedButton(
                                onClick = {
                                    pendingCategory = cat
                                    openDocLauncher.launch(cat.mimeTypes)
                                },
                                enabled = onUploadDocumentUri != null && uploadState !is PrivateUploadState.Uploading,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Outlined.UploadFile, contentDescription = null)
                                Spacer(modifier = Modifier.padding(2.dp))
                                Text(cat.label, maxLines = 1)
                            }
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        kycUploadCategories.drop(2).forEach { cat ->
                            OutlinedButton(
                                onClick = {
                                    pendingCategory = cat
                                    openDocLauncher.launch(cat.mimeTypes)
                                },
                                enabled = onUploadDocumentUri != null && uploadState !is PrivateUploadState.Uploading,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Outlined.UploadFile, contentDescription = null)
                                Spacer(modifier = Modifier.padding(2.dp))
                                Text(cat.label, maxLines = 1)
                            }
                        }
                    }
                    if (cameraFeedback != null) {
                        Text(
                            text = cameraFeedback ?: "",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    if (onUploadSignatureBytes != null) {
                        Button(
                            onClick = { showSignaturePad = true },
                            enabled = uploadState !is PrivateUploadState.Uploading,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Outlined.Draw, contentDescription = null)
                            Spacer(modifier = Modifier.padding(4.dp))
                            Text("Capture Customer Consent Signature")
                        }
                    }
                }
            }

            when (uploadState) {
                is PrivateUploadState.Uploading -> {
                    Spacer(modifier = Modifier.height(8.dp))
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Column(modifier = Modifier.padding(EmiGuardSpacing.Md), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Uploading ${uploadState.fileName} (${(uploadState.progressFraction * 100).toInt()}%)", style = MaterialTheme.typography.labelLarge)
                            LinearProgressIndicator(progress = { uploadState.progressFraction }, modifier = Modifier.fillMaxWidth())
                            if (onCancelUpload != null) {
                                TextButton(onClick = onCancelUpload) { Text("Cancel Upload") }
                            }
                        }
                    }
                }
                is PrivateUploadState.Failed -> {
                    Spacer(modifier = Modifier.height(8.dp))
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
                    ) {
                        Column(modifier = Modifier.padding(EmiGuardSpacing.Md), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Upload failed: ${uploadState.fileName}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onErrorContainer)
                            Text(uploadState.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
                            if (onRetryUpload != null) {
                                TextButton(onClick = onRetryUpload) { Text("Retry Upload") }
                            }
                        }
                    }
                }
                is PrivateUploadState.Cancelled -> {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("Upload cancelled: ${uploadState.fileName}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                else -> Unit
            }
        }

        if (documents.isEmpty()) {
            item {
                Text("No private KYC documents uploaded yet.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            items(documents, key = { it.documentId }) { doc ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Row(
                        modifier = Modifier.padding(EmiGuardSpacing.Md).fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Outlined.Description, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Column {
                            Text(doc.fileName, style = MaterialTheme.typography.titleMedium)
                            Text("${doc.kind} • ${doc.uploadedAt.take(10)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(EmiGuardSpacing.Lg)) }
    }

    if (showGuarantorDialog) {
        var gName by remember { mutableStateOf("") }
        var gPhone by remember { mutableStateOf("+91") }
        var gRelation by remember { mutableStateOf("Family") }
        var gConsent by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { showGuarantorDialog = false },
            title = { Text("Add Guarantor") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = gName, onValueChange = { gName = it }, label = { Text("Full Name") }, singleLine = true)
                    OutlinedTextField(value = gPhone, onValueChange = { gPhone = it }, label = { Text("Mobile (+91...)") }, singleLine = true)
                    OutlinedTextField(value = gRelation, onValueChange = { gRelation = it }, label = { Text("Relationship") }, singleLine = true)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = gConsent, onCheckedChange = { gConsent = it })
                        Text("Guarantor consent captured", style = MaterialTheme.typography.labelLarge)
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = gName.isNotBlank() && gPhone.length >= 10 && gRelation.isNotBlank() && gConsent,
                    onClick = {
                        onAddGuarantor(gName.trim(), gPhone.trim(), gRelation.trim(), gConsent)
                        showGuarantorDialog = false
                    }
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showGuarantorDialog = false }) { Text("Cancel") } }
        )
    }

    if (showDocumentDialog) {
        var docKind by remember { mutableStateOf("KYC_ID") }
        var fileName by remember { mutableStateOf("kyc_document.pdf") }
        val suggestedPath = "organizations/${customer.organizationId}/customers/${customer.customerId}/kyc/${fileName.trim()}"
        AlertDialog(
            onDismissRequest = { showDocumentDialog = false },
            title = { Text("Register KYC Document Metadata") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = docKind, onValueChange = { docKind = it }, label = { Text("Document Type") }, singleLine = true)
                    OutlinedTextField(value = fileName, onValueChange = { fileName = it }, label = { Text("File Name (PDF/JPG/PNG)") }, singleLine = true)
                    Text(
                        "Stored privately under your organization path. Never stores public URLs or unencrypted local copies.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(onClick = { docKind = "ADDRESS_PROOF" }, modifier = Modifier.fillMaxWidth()) {
                        Text("Mark as Address Proof")
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = docKind.isNotBlank() && fileName.isNotBlank() && !fileName.contains(".."),
                    onClick = {
                        onRegisterDocument(docKind.trim(), fileName.trim(), suggestedPath)
                        showDocumentDialog = false
                    }
                ) { Text("Register") }
            },
            dismissButton = { TextButton(onClick = { showDocumentDialog = false }) { Text("Cancel") } }
        )
    }

    if (showSignaturePad && onUploadSignatureBytes != null) {
        SignaturePadDialog(
            onDismiss = { showSignaturePad = false },
            onSavePng = { pngBytes ->
                onUploadSignatureBytes("signature_${System.currentTimeMillis()}.png", pngBytes)
                showSignaturePad = false
            }
        )
    }
}

@Composable
private fun SignaturePadDialog(
    onDismiss: () -> Unit,
    onSavePng: (ByteArray) -> Unit
) {
    val strokes = remember { mutableStateListOf<List<Offset>>() }
    var currentStroke by remember { mutableStateOf<List<Offset>>(emptyList()) }
    val canvasWidth = 600
    val canvasHeight = 260

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Customer Consent Signature") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Ask the customer to sign below to record consent evidence securely in private Storage.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(160.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.White)
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp))
                        .pointerInput(Unit) {
                            detectDragGestures(
                                onDragStart = { offset -> currentStroke = listOf(offset) },
                                onDrag = { change, _ ->
                                    change.consume()
                                    currentStroke = currentStroke + change.position
                                },
                                onDragEnd = {
                                    if (currentStroke.size > 1) strokes.add(currentStroke)
                                    currentStroke = emptyList()
                                }
                            )
                        }
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val drawStroke: (List<Offset>) -> Unit = { pts ->
                            if (pts.size > 1) {
                                val path = Path().apply {
                                    moveTo(pts.first().x, pts.first().y)
                                    pts.drop(1).forEach { lineTo(it.x, it.y) }
                                }
                                drawPath(
                                    path = path,
                                    color = Color.Black,
                                    style = Stroke(width = 5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                                )
                            }
                        }
                        strokes.forEach(drawStroke)
                        drawStroke(currentStroke)
                    }
                }
                TextButton(onClick = {
                    strokes.clear()
                    currentStroke = emptyList()
                }) { Text("Clear Pad") }
            }
        },
        confirmButton = {
            Button(
                enabled = strokes.isNotEmpty(),
                onClick = {
                    val bitmap = Bitmap.createBitmap(canvasWidth, canvasHeight, Bitmap.Config.ARGB_8888)
                    val androidCanvas = android.graphics.Canvas(bitmap)
                    androidCanvas.drawColor(android.graphics.Color.WHITE)
                    val paint = Paint().apply {
                        color = android.graphics.Color.BLACK
                        strokeWidth = 6f
                        style = Paint.Style.STROKE
                        strokeCap = Paint.Cap.ROUND
                        strokeJoin = Paint.Join.ROUND
                        isAntiAlias = true
                    }
                    // Crop and center drawn stroke bounds inside the exported bitmap with uniform padding
                    val allPoints = strokes.flatten()
                    val minX = allPoints.minOfOrNull { it.x } ?: 0f
                    val minY = allPoints.minOfOrNull { it.y } ?: 0f
                    val maxX = allPoints.maxOfOrNull { it.x } ?: 1f
                    val maxY = allPoints.maxOfOrNull { it.y } ?: 1f
                    val drawWidth = (maxX - minX).coerceAtLeast(1f)
                    val drawHeight = (maxY - minY).coerceAtLeast(1f)
                    val paddingPx = 24f
                    val scaleX = (canvasWidth - paddingPx * 2f) / drawWidth
                    val scaleY = (canvasHeight - paddingPx * 2f) / drawHeight
                    val scale = minOf(scaleX, scaleY, 3f)
                    val offsetX = (canvasWidth - drawWidth * scale) / 2f
                    val offsetY = (canvasHeight - drawHeight * scale) / 2f
                    strokes.forEach { pts ->
                        for (i in 1 until pts.size) {
                            val a = pts[i - 1]
                            val b = pts[i]
                            androidCanvas.drawLine(
                                offsetX + (a.x - minX) * scale,
                                offsetY + (a.y - minY) * scale,
                                offsetX + (b.x - minX) * scale,
                                offsetY + (b.y - minY) * scale,
                                paint
                            )
                        }
                    }
                    val out = ByteArrayOutputStream()
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                    bitmap.recycle()
                    onSavePng(out.toByteArray())
                }
            ) { Text("Save Signature") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
