"use strict";
Object.defineProperty(exports, "__esModule", { value: true });
exports.EmiGuardBackendService = void 0;
exports.parseAndValidateQrInvitePayload = parseAndValidateQrInvitePayload;
exports.assertVerifiedAuth = assertVerifiedAuth;
const node_crypto_1 = require("node:crypto");
const compatibilityEngine_1 = require("./compatibilityEngine");
const emiEngine_1 = require("./emiEngine");
const financingProvider_1 = require("./financingProvider");
const pdfGenerator_1 = require("./pdfGenerator");
const types_1 = require("./types");
function sha256Hex(value) {
    return (0, node_crypto_1.createHash)('sha256').update(value).digest('hex');
}
function assertValidId(value, label) {
    if (typeof value !== 'string' || !/^[a-zA-Z0-9_\-]{1,128}$/.test(value)) {
        throw new types_1.DomainError('invalid-argument', `Invalid ${label}`);
    }
    return value;
}
function parseAndValidateQrInvitePayload(rawPayload) {
    if (typeof rawPayload !== 'string')
        return null;
    const trimmed = rawPayload.trim();
    if (!trimmed.startsWith('emiguard://invite?'))
        return null;
    // Reject any Android Enterprise/MDM provisioning extras or embedded PII keys
    const lower = trimmed.toLowerCase();
    const forbidden = ['provisioning', 'dpc', 'admin_component', 'phone=', 'email=', 'aadhaar', 'pan=', 'amount='];
    if (forbidden.some((f) => lower.includes(f))) {
        return null;
    }
    const query = trimmed.slice('emiguard://invite?'.length);
    const params = new Map();
    try {
        for (const part of query.split('&')) {
            const idx = part.indexOf('=');
            if (idx <= 0)
                continue;
            const key = decodeURIComponent(part.slice(0, idx));
            const val = decodeURIComponent(part.slice(idx + 1));
            if (key !== 'org' && key !== 'code')
                return null;
            params.set(key, val);
        }
    }
    catch {
        return null;
    }
    const org = params.get('org') ?? '';
    const code = (params.get('code') ?? '').toUpperCase();
    if (!/^[a-zA-Z0-9_\-]{1,128}$/.test(org))
        return null;
    if (!/^EG-[A-Z0-9]{8,40}$/.test(code))
        return null;
    return { organizationId: org, inviteCode: code };
}
function assertVerifiedAuth(auth) {
    if (!auth || !auth.uid) {
        throw new types_1.DomainError('unauthenticated', 'Authentication required');
    }
    if (!auth.emailVerified && !auth.phoneNumber) {
        throw new types_1.DomainError('permission-denied', 'Verified email or phone number required');
    }
    return auth;
}
async function requireStaffRole(tx, orgId, auth, allowedRoles) {
    const member = await tx.get(`organizations/${orgId}/staff_memberships/${auth.uid}`);
    if (!member || member.status !== 'ACTIVE') {
        throw new types_1.DomainError('permission-denied', 'Active staff membership required');
    }
    const role = member.role;
    if (!allowedRoles.includes(role)) {
        throw new types_1.DomainError('permission-denied', `Role ${role} is not permitted for this operation`);
    }
    const branchIds = Array.isArray(member.branchIds) ? member.branchIds : [];
    return { role, branchIds };
}
function writeAuditLog(tx, store, orgId, actorUid, action, entityType, entityId, summary, metadata = {}) {
    const logId = store.generateId('log');
    tx.set(`organizations/${orgId}/audit_logs/${logId}`, {
        logId,
        organizationId: orgId,
        actorUid,
        action,
        entityType,
        entityId,
        summary,
        metadata,
        timestamp: store.nowIso(),
        schemaVersion: 1,
    });
}
class EmiGuardBackendService {
    store;
    provider;
    constructor(store, provider = new financingProvider_1.SimulatedFinancingProvider()) {
        this.store = store;
        this.provider = provider;
    }
    async createOrganization(authRaw, input) {
        const auth = assertVerifiedAuth(authRaw);
        const orgId = assertValidId(input.organizationId, 'organizationId');
        const now = this.store.nowIso();
        return this.store.runTransaction(async (tx) => {
            const existingOrg = await tx.get(`organizations/${orgId}`);
            if (existingOrg) {
                throw new types_1.DomainError('already-exists', `Organization ${orgId} already exists`);
            }
            const branchId = `${orgId}-main`;
            tx.set(`organizations/${orgId}`, {
                organizationId: orgId,
                name: input.name.trim(),
                gstin: input.gstin?.trim() ?? '',
                supportPhone: input.supportPhone.trim(),
                supportEmail: input.supportEmail.trim(),
                status: 'ACTIVE',
                schemaVersion: 1,
                createdAt: now,
                updatedAt: now,
            });
            tx.set(`organizations/${orgId}/branches/${branchId}`, {
                branchId,
                organizationId: orgId,
                name: input.mainBranchName.trim(),
                code: input.mainBranchCode.trim().toUpperCase(),
                address: input.address.trim(),
                active: true,
                createdAt: now,
            });
            tx.set(`organizations/${orgId}/staff_memberships/${auth.uid}`, {
                uid: auth.uid,
                organizationId: orgId,
                role: 'OWNER',
                branchIds: [branchId],
                status: 'ACTIVE',
                displayName: auth.phoneNumber ?? auth.uid,
                createdAt: now,
                updatedAt: now,
            });
            tx.set(`organizations/${orgId}/shop_settings/public`, {
                organizationId: orgId,
                shopName: input.name.trim(),
                shopAddress: input.address.trim(),
                supportPhone: input.supportPhone.trim(),
                supportEmail: input.supportEmail.trim(),
                defaultInterestMethod: 'FLAT_RATE',
                defaultAnnualRateBps: 1200,
                defaultTenureMonths: 6,
                roundToRupee: true,
                upiVerified: false,
                updatedAt: now,
            });
            writeAuditLog(tx, this.store, orgId, auth.uid, 'ORGANIZATION_CREATED', 'organization', orgId, `Created organization ${input.name}`);
            return { organizationId: orgId, branchId };
        });
    }
    async inviteOrUpdateStaff(authRaw, input) {
        const auth = assertVerifiedAuth(authRaw);
        const orgId = assertValidId(input.organizationId, 'organizationId');
        const targetUid = assertValidId(input.targetUid, 'targetUid');
        const now = this.store.nowIso();
        return this.store.runTransaction(async (tx) => {
            await requireStaffRole(tx, orgId, auth, ['PLATFORM_ADMIN', 'OWNER']);
            tx.set(`organizations/${orgId}/staff_memberships/${targetUid}`, {
                uid: targetUid,
                organizationId: orgId,
                role: input.role,
                branchIds: input.branchIds,
                status: input.status,
                displayName: input.displayName.trim(),
                updatedAt: now,
            });
            writeAuditLog(tx, this.store, orgId, auth.uid, input.status === 'REVOKED' ? 'STAFF_REVOKED' : 'STAFF_ROLE_UPDATED', 'staff_membership', targetUid, `Set ${targetUid} to ${input.role} (${input.status})`);
            return { uid: targetUid, role: input.role, status: input.status };
        });
    }
    async createCustomer(authRaw, input) {
        const auth = assertVerifiedAuth(authRaw);
        const orgId = assertValidId(input.organizationId, 'organizationId');
        const branchId = assertValidId(input.branchId, 'branchId');
        const customerId = input.customerId
            ? assertValidId(input.customerId, 'customerId')
            : this.store.generateId('cust');
        const now = this.store.nowIso();
        if (!input.fullName.trim() || !/^\+?\d{10,15}$/.test(input.phone.trim())) {
            throw new types_1.DomainError('invalid-argument', 'Valid customer full name and phone required');
        }
        if (input.consentGiven !== true) {
            throw new types_1.DomainError('failed-precondition', 'Explicit customer consent is mandatory before customer registration');
        }
        return this.store.runTransaction(async (tx) => {
            await requireStaffRole(tx, orgId, auth, [
                'PLATFORM_ADMIN',
                'OWNER',
                'BRANCH_MANAGER',
                'SALES_EXECUTIVE',
            ]);
            const phoneKey = `phone_${sha256Hex(input.phone.trim()).slice(0, 24)}`;
            const existingPhone = await tx.get(`organizations/${orgId}/unique_reservations/${phoneKey}`);
            if (existingPhone) {
                throw new types_1.DomainError('already-exists', 'Customer phone number already registered');
            }
            tx.set(`organizations/${orgId}/unique_reservations/${phoneKey}`, {
                type: 'CUSTOMER_PHONE',
                entityId: customerId,
                organizationId: orgId,
                createdAt: now,
            });
            tx.set(`organizations/${orgId}/customers/${customerId}`, {
                customerId,
                organizationId: orgId,
                branchId,
                fullName: input.fullName.trim(),
                phone: input.phone.trim(),
                email: input.email?.trim() ?? '',
                address: input.address.trim(),
                linkedUserId: null,
                totalOutstandingPaise: 0,
                activeAgreementCount: 0,
                createdByUid: auth.uid,
                createdAt: now,
                updatedAt: now,
                schemaVersion: 1,
            });
            const consentId = this.store.generateId('consent');
            tx.set(`organizations/${orgId}/customer_consents/${consentId}`, {
                consentId,
                organizationId: orgId,
                customerId,
                linkedUserId: null,
                purpose: input.consentPurpose ?? 'EMI_FINANCING_AND_COMMUNICATION',
                accepted: true,
                capturedByUid: auth.uid,
                capturedAt: now,
            });
            writeAuditLog(tx, this.store, orgId, auth.uid, 'CUSTOMER_CREATED', 'customer', customerId, `Registered customer ${input.fullName.trim()}`);
            return { customerId };
        });
    }
    async registerProductAndDevice(authRaw, input) {
        const auth = assertVerifiedAuth(authRaw);
        const orgId = assertValidId(input.organizationId, 'organizationId');
        const branchId = assertValidId(input.branchId, 'branchId');
        const productId = assertValidId(input.productId, 'productId');
        const deviceId = input.deviceId
            ? assertValidId(input.deviceId, 'deviceId')
            : this.store.generateId('dev');
        const now = this.store.nowIso();
        if (!input.imei1 && !input.serialNumber) {
            throw new types_1.DomainError('invalid-argument', 'Either IMEI1 or serialNumber is required');
        }
        if (input.imei1 && !/^\d{15}$/.test(input.imei1)) {
            throw new types_1.DomainError('invalid-argument', 'IMEI1 must be exactly 15 digits');
        }
        if (input.imei2 && !/^\d{15}$/.test(input.imei2)) {
            throw new types_1.DomainError('invalid-argument', 'IMEI2 must be exactly 15 digits');
        }
        return this.store.runTransaction(async (tx) => {
            await requireStaffRole(tx, orgId, auth, [
                'PLATFORM_ADMIN',
                'OWNER',
                'BRANCH_MANAGER',
                'SALES_EXECUTIVE',
            ]);
            // Deterministic uniqueness locks for IMEI1, IMEI2, serialNumber
            const locks = [];
            if (input.imei1) {
                locks.push({ key: `imei_${input.imei1}`, label: `IMEI ${input.imei1}` });
            }
            if (input.imei2) {
                locks.push({ key: `imei_${input.imei2}`, label: `IMEI2 ${input.imei2}` });
            }
            if (input.serialNumber) {
                locks.push({
                    key: `serial_${sha256Hex(input.serialNumber.trim().toUpperCase()).slice(0, 24)}`,
                    label: `Serial ${input.serialNumber}`,
                });
            }
            for (const lock of locks) {
                const existing = await tx.get(`organizations/${orgId}/unique_reservations/${lock.key}`);
                if (existing) {
                    throw new types_1.DomainError('already-exists', `Duplicate identifier detected: ${lock.label}`);
                }
            }
            for (const lock of locks) {
                tx.set(`organizations/${orgId}/unique_reservations/${lock.key}`, {
                    type: 'DEVICE_IDENTIFIER',
                    entityId: deviceId,
                    organizationId: orgId,
                    createdAt: now,
                });
            }
            const existingProduct = await tx.get(`organizations/${orgId}/products/${productId}`);
            if (!existingProduct) {
                tx.set(`organizations/${orgId}/products/${productId}`, {
                    productId,
                    organizationId: orgId,
                    category: input.category.trim(),
                    brand: input.brand.trim(),
                    modelName: input.modelName.trim(),
                    purchasePricePaise: input.purchasePricePaise,
                    sellingPricePaise: input.sellingPricePaise,
                    active: true,
                    createdAt: now,
                });
            }
            tx.set(`organizations/${orgId}/devices/${deviceId}`, {
                deviceId,
                organizationId: orgId,
                branchId,
                productId,
                imei1: input.imei1 ?? null,
                imei2: input.imei2 ?? null,
                serialNumber: input.serialNumber?.trim().toUpperCase() ?? null,
                status: 'AVAILABLE',
                createdAt: now,
                updatedAt: now,
            });
            const invId = this.store.generateId('inv');
            tx.set(`organizations/${orgId}/inventory/${invId}`, {
                inventoryId: invId,
                organizationId: orgId,
                branchId,
                productId,
                deviceId,
                movementType: 'STOCK_IN',
                recordedByUid: auth.uid,
                timestamp: now,
            });
            writeAuditLog(tx, this.store, orgId, auth.uid, 'DEVICE_REGISTERED', 'device', deviceId, `Added ${input.brand} ${input.modelName} (${input.imei1 ?? input.serialNumber})`);
            return { productId, deviceId };
        });
    }
    async createSaleAtomic(authRaw, input) {
        const auth = assertVerifiedAuth(authRaw);
        const orgId = assertValidId(input.organizationId, 'organizationId');
        const branchId = assertValidId(input.branchId, 'branchId');
        const customerId = assertValidId(input.customerId, 'customerId');
        const deviceId = assertValidId(input.deviceId, 'deviceId');
        const idempKey = assertValidId(input.idempotencyKey, 'idempotencyKey');
        const now = this.store.nowIso();
        if (!input.customerConsentAccepted || !input.kfsAccepted) {
            throw new types_1.DomainError('failed-precondition', 'Customer consent and Key Facts Statement acceptance are mandatory');
        }
        return this.store.runTransaction(async (tx) => {
            await requireStaffRole(tx, orgId, auth, [
                'PLATFORM_ADMIN',
                'OWNER',
                'BRANCH_MANAGER',
                'SALES_EXECUTIVE',
            ]);
            // Idempotency lock — prevents duplicate sales on retried requests
            const idempPath = `organizations/${orgId}/unique_reservations/sale_idemp_${idempKey}`;
            const existingIdemp = await tx.get(idempPath);
            if (existingIdemp) {
                const prevAgreement = await tx.get(`organizations/${orgId}/agreements/${existingIdemp.agreementId}`);
                if (prevAgreement) {
                    return {
                        saleId: existingIdemp.saleId,
                        agreementId: prevAgreement.agreementId,
                        agreementNumber: prevAgreement.agreementNumber,
                        totalRepaymentPaise: prevAgreement.totalRepaymentPaise,
                        regularInstallmentPaise: prevAgreement.regularInstallmentPaise,
                        totalInterestPaise: prevAgreement.interestPaise,
                    };
                }
            }
            // Unique agreement number lock
            const agrNumKey = `agrnum_${sha256Hex(input.agreementNumber.trim().toUpperCase()).slice(0, 24)}`;
            const existingAgrNum = await tx.get(`organizations/${orgId}/unique_reservations/${agrNumKey}`);
            if (existingAgrNum) {
                throw new types_1.DomainError('already-exists', `Agreement number ${input.agreementNumber} already exists`);
            }
            const customer = await tx.get(`organizations/${orgId}/customers/${customerId}`);
            if (!customer)
                throw new types_1.DomainError('not-found', 'Customer not found');
            const device = await tx.get(`organizations/${orgId}/devices/${deviceId}`);
            if (!device)
                throw new types_1.DomainError('not-found', 'Device not found');
            if (device.status !== 'AVAILABLE') {
                throw new types_1.DomainError('failed-precondition', `Device is not available (status: ${device.status})`);
            }
            const product = await tx.get(`organizations/${orgId}/products/${device.productId}`);
            if (!product)
                throw new types_1.DomainError('not-found', 'Product not found');
            // Server-authoritative EMI calculation (never trust client totals)
            const schedule = (0, emiEngine_1.calculateEmiSchedule)({
                productPricePaise: product.sellingPricePaise,
                downPaymentPaise: input.downPaymentPaise,
                annualRateBps: input.annualRateBps,
                tenureMonths: input.tenureMonths,
                processingFeePaise: input.processingFeePaise,
                method: input.method,
                firstDueDate: input.firstDueDate,
                roundToRupee: input.roundToRupee ?? true,
            });
            const saleId = this.store.generateId('sale');
            const agreementId = this.store.generateId('agr');
            const linkedUserId = customer.linkedUserId ?? null;
            tx.set(idempPath, {
                type: 'SALE_IDEMPOTENCY',
                saleId,
                agreementId,
                organizationId: orgId,
                createdAt: now,
            });
            tx.set(`organizations/${orgId}/unique_reservations/${agrNumKey}`, {
                type: 'AGREEMENT_NUMBER',
                agreementId,
                organizationId: orgId,
                createdAt: now,
            });
            // Mark serialized device as SOLD atomically (prevents double-selling)
            tx.update(`organizations/${orgId}/devices/${deviceId}`, {
                status: 'SOLD',
                soldAgreementId: agreementId,
                updatedAt: now,
            });
            tx.set(`organizations/${orgId}/sales/${saleId}`, {
                saleId,
                organizationId: orgId,
                branchId,
                customerId,
                productId: product.productId,
                deviceId,
                agreementId,
                productPricePaise: product.sellingPricePaise,
                downPaymentPaise: input.downPaymentPaise,
                createdByUid: auth.uid,
                createdAt: now,
            });
            const status = linkedUserId ? 'ACTIVE' : 'PENDING_ACCEPTANCE';
            tx.set(`organizations/${orgId}/agreements/${agreementId}`, {
                agreementId,
                agreementNumber: input.agreementNumber.trim().toUpperCase(),
                organizationId: orgId,
                branchId,
                saleId,
                customerId,
                customerName: customer.fullName,
                linkedUserId,
                guarantorId: input.guarantorId ?? null,
                guarantorUserIds: [],
                productId: product.productId,
                productLabel: `${product.brand} ${product.modelName}`,
                deviceId,
                imei1: device.imei1 ?? null,
                status,
                method: schedule.method,
                annualRateBps: schedule.annualRateBps,
                tenureMonths: schedule.tenureMonths,
                productPricePaise: product.sellingPricePaise,
                downPaymentPaise: schedule.downPaymentPaise,
                principalPaise: schedule.principalPaise,
                interestPaise: schedule.totalInterestPaise,
                processingFeePaise: schedule.processingFeePaise,
                totalRepaymentPaise: schedule.totalRepaymentPaise,
                totalPaidPaise: 0,
                outstandingPaise: schedule.totalRepaymentPaise,
                regularInstallmentPaise: schedule.regularInstallmentPaise,
                finalInstallmentPaise: schedule.finalInstallmentPaise,
                termsLockedAt: now,
                createdByUid: auth.uid,
                createdAt: now,
                updatedAt: now,
                schemaVersion: 1,
            });
            for (const item of schedule.installments) {
                const instId = `inst_${String(item.installmentNumber).padStart(2, '0')}`;
                tx.set(`organizations/${orgId}/agreements/${agreementId}/installments/${instId}`, {
                    ...item,
                    installmentId: instId,
                    organizationId: orgId,
                    agreementId,
                    linkedUserId,
                    amountPaidPaise: 0,
                    status: 'PENDING',
                    paidAt: null,
                });
            }
            tx.update(`organizations/${orgId}/customers/${customerId}`, {
                totalOutstandingPaise: (customer.totalOutstandingPaise ?? 0) + schedule.totalRepaymentPaise,
                activeAgreementCount: (customer.activeAgreementCount ?? 0) + 1,
                updatedAt: now,
            });
            // Simulated financing-provider record (clearly SIMULATED_ONLY)
            const providerRecord = this.provider.reconcileStatus({
                recordId: `prov_${agreementId}`,
                organizationId: orgId,
                agreementId,
                deviceId,
                linkedUserId,
                consentCaptured: input.customerConsentAccepted,
                hasOpenDispute: false,
                outstandingPaise: schedule.totalRepaymentPaise,
                nowIso: now,
            });
            tx.set(`organizations/${orgId}/financing_provider_records/${providerRecord.recordId}`, {
                ...providerRecord,
            });
            writeAuditLog(tx, this.store, orgId, auth.uid, 'SALE_CREATED', 'agreement', agreementId, `Created EMI sale ${input.agreementNumber} (${(0, pdfGenerator_1.formatPaiseAsInr)(schedule.totalRepaymentPaise)})`);
            return {
                saleId,
                agreementId,
                agreementNumber: input.agreementNumber.trim().toUpperCase(),
                totalRepaymentPaise: schedule.totalRepaymentPaise,
                regularInstallmentPaise: schedule.regularInstallmentPaise,
                totalInterestPaise: schedule.totalInterestPaise,
            };
        });
    }
    async createCustomerInvitation(authRaw, input) {
        const auth = assertVerifiedAuth(authRaw);
        const orgId = assertValidId(input.organizationId, 'organizationId');
        const customerId = assertValidId(input.customerId, 'customerId');
        const agreementId = assertValidId(input.agreementId, 'agreementId');
        const nowMs = Date.parse(this.store.nowIso());
        // Short default TTL (24h, bounded 1..72h) to limit exposure window
        const ttlHours = Math.min(Math.max(input.ttlHours ?? 24, 1), 72);
        const expiresAt = new Date(nowMs + ttlHours * 3600 * 1000).toISOString();
        // Cryptographically secure 128-bit high-entropy token (zero PII inside QR payload)
        const rawCode = `EG-${(0, node_crypto_1.randomBytes)(16).toString('hex').toUpperCase()}`;
        const inviteHash = sha256Hex(rawCode);
        return this.store.runTransaction(async (tx) => {
            await requireStaffRole(tx, orgId, auth, [
                'PLATFORM_ADMIN',
                'OWNER',
                'BRANCH_MANAGER',
                'SALES_EXECUTIVE',
            ]);
            const customer = await tx.get(`organizations/${orgId}/customers/${customerId}`);
            const agreement = await tx.get(`organizations/${orgId}/agreements/${agreementId}`);
            if (!customer || !agreement) {
                throw new types_1.DomainError('not-found', 'Customer or agreement not found');
            }
            if (agreement.organizationId !== orgId || agreement.customerId !== customerId) {
                throw new types_1.DomainError('permission-denied', 'Agreement does not belong to the specified customer and organization');
            }
            tx.set(`organizations/${orgId}/customer_invitations/${inviteHash}`, {
                inviteHash,
                organizationId: orgId,
                customerId,
                agreementId,
                status: 'ACTIVE',
                expiresAt,
                createdByUid: auth.uid,
                createdAt: this.store.nowIso(),
                redeemedByUid: null,
                redeemedAt: null,
            });
            writeAuditLog(tx, this.store, orgId, auth.uid, 'CUSTOMER_INVITE_CREATED', 'customer', customerId, `Generated single-use onboarding invite (ref ${inviteHash.slice(0, 8)}) for ${agreement.agreementNumber}`);
            // Minimal QR URI: NO sensitive financial totals, KYC, or PII embedded
            const qrPayload = `emiguard://invite?org=${encodeURIComponent(orgId)}&code=${encodeURIComponent(rawCode)}`;
            return { inviteCode: rawCode, qrPayload, expiresAt, inviteHash };
        });
    }
    async revokeCustomerInvitation(authRaw, input) {
        const auth = assertVerifiedAuth(authRaw);
        const orgId = assertValidId(input.organizationId, 'organizationId');
        const inviteHash = assertValidId(input.inviteHash, 'inviteHash');
        await this.store.runTransaction(async (tx) => {
            await requireStaffRole(tx, orgId, auth, ['PLATFORM_ADMIN', 'OWNER', 'BRANCH_MANAGER']);
            const invite = await tx.get(`organizations/${orgId}/customer_invitations/${inviteHash}`);
            if (!invite)
                throw new types_1.DomainError('not-found', 'Invitation not found');
            tx.update(`organizations/${orgId}/customer_invitations/${inviteHash}`, {
                status: 'REVOKED',
                revokedAt: this.store.nowIso(),
                revokedByUid: auth.uid,
            });
            writeAuditLog(tx, this.store, orgId, auth.uid, 'CUSTOMER_INVITE_REVOKED', 'customer_invitation', inviteHash.slice(0, 8), `Revoked customer onboarding invite (ref ${inviteHash.slice(0, 8)})`);
        });
    }
    async redeemCustomerInvitation(authRaw, input) {
        const auth = assertVerifiedAuth(authRaw);
        let orgId = assertValidId(input.organizationId, 'organizationId');
        if (!input.acceptedAgreementAndPrivacy) {
            throw new types_1.DomainError('failed-precondition', 'Customer must accept agreement terms and privacy notice');
        }
        // Support direct QR URI payloads with strict anti-PII & anti-MDM validation
        let normalizedCode = (input.inviteCode ?? '').trim();
        if (normalizedCode.startsWith('emiguard://')) {
            const parsed = parseAndValidateQrInvitePayload(normalizedCode);
            if (!parsed) {
                throw new types_1.DomainError('invalid-argument', 'Invalid or unsafe QR invitation payload');
            }
            if (parsed.organizationId !== orgId) {
                throw new types_1.DomainError('permission-denied', 'Invitation belongs to a different organization');
            }
            orgId = parsed.organizationId;
            normalizedCode = parsed.inviteCode;
        }
        else {
            normalizedCode = normalizedCode.toUpperCase();
        }
        if (!/^EG-[A-Z0-9]{8,40}$/.test(normalizedCode)) {
            throw new types_1.DomainError('invalid-argument', 'Invalid invitation code format');
        }
        const inviteHash = sha256Hex(normalizedCode);
        const now = this.store.nowIso();
        const nowMs = Date.parse(now);
        const rateLimitPath = `organizations/${orgId}/invitation_rate_limits/${sha256Hex(auth.uid).slice(0, 32)}`;
        const WINDOW_MS = 15 * 60 * 1000;
        const MAX_FAILED_ATTEMPTS = 5;
        // Commit rate-limit increments on failure before surfacing safe error
        const outcome = await this.store.runTransaction(async (tx) => {
            const rateDoc = await tx.get(rateLimitPath);
            const windowStart = typeof rateDoc?.windowStartMs === 'number' ? rateDoc.windowStartMs : nowMs;
            const inWindow = nowMs - windowStart < WINDOW_MS;
            const attempts = inWindow ? Number(rateDoc?.failedAttempts ?? 0) : 0;
            if (attempts >= MAX_FAILED_ATTEMPTS) {
                return {
                    ok: false,
                    code: 'resource-exhausted',
                    message: 'Too many invalid invitation attempts. Please wait 15 minutes and try again.',
                };
            }
            const recordFailure = (code, message) => {
                tx.set(rateLimitPath, {
                    uidHash: sha256Hex(auth.uid).slice(0, 16),
                    organizationId: orgId,
                    windowStartMs: inWindow ? windowStart : nowMs,
                    failedAttempts: attempts + 1,
                    updatedAt: now,
                });
                return { ok: false, code, message };
            };
            const invite = await tx.get(`organizations/${orgId}/customer_invitations/${inviteHash}`);
            if (!invite || invite.organizationId !== orgId) {
                return recordFailure('not-found', 'Invalid or unavailable invitation code');
            }
            if (invite.status !== 'ACTIVE') {
                return recordFailure('failed-precondition', `Invitation is ${String(invite.status)}`);
            }
            if (Date.parse(invite.expiresAt) < nowMs) {
                tx.update(`organizations/${orgId}/customer_invitations/${inviteHash}`, {
                    status: 'EXPIRED',
                });
                return recordFailure('failed-precondition', 'Invitation has expired');
            }
            const customerId = invite.customerId;
            const agreementId = invite.agreementId;
            const customer = await tx.get(`organizations/${orgId}/customers/${customerId}`);
            const agreement = await tx.get(`organizations/${orgId}/agreements/${agreementId}`);
            if (!customer || !agreement) {
                return recordFailure('not-found', 'Associated customer or agreement not found');
            }
            if (agreement.customerId !== customerId || agreement.organizationId !== orgId) {
                return recordFailure('permission-denied', 'Invitation binding validation failed');
            }
            if (customer.linkedUserId && customer.linkedUserId !== auth.uid) {
                return recordFailure('already-exists', 'Customer account is already linked to another user');
            }
            // Success: reset rate limit bucket and consume invitation atomically
            tx.delete(rateLimitPath);
            tx.update(`organizations/${orgId}/customer_invitations/${inviteHash}`, {
                status: 'REDEEMED',
                redeemedByUid: auth.uid,
                redeemedAt: now,
            });
            tx.update(`organizations/${orgId}/customers/${customerId}`, {
                linkedUserId: auth.uid,
                updatedAt: now,
            });
            tx.update(`organizations/${orgId}/agreements/${agreementId}`, {
                linkedUserId: auth.uid,
                status: 'ACTIVE',
                customerAcceptedAt: now,
                updatedAt: now,
            });
            const installments = await tx.list(`organizations/${orgId}/agreements/${agreementId}/installments`);
            for (const inst of installments) {
                tx.update(`organizations/${orgId}/agreements/${agreementId}/installments/${inst.id}`, { linkedUserId: auth.uid });
            }
            tx.set(`user_links/${auth.uid}/tenants/${orgId}`, {
                organizationId: orgId,
                customerId,
                linkedAt: now,
            });
            tx.update(`organizations/${orgId}/financing_provider_records/prov_${agreementId}`, {
                linkedUserId: auth.uid,
                lastSyncedAt: now,
            });
            const consentId = this.store.generateId('consent');
            tx.set(`organizations/${orgId}/customer_consents/${consentId}`, {
                consentId,
                organizationId: orgId,
                customerId,
                linkedUserId: auth.uid,
                purpose: 'AGREEMENT_LINKING_AND_PRIVACY',
                accepted: true,
                capturedByUid: auth.uid,
                capturedAt: now,
            });
            writeAuditLog(tx, this.store, orgId, auth.uid, 'CUSTOMER_INVITE_REDEEMED', 'agreement', agreementId, `Customer ${customerId} linked account via invite ref ${inviteHash.slice(0, 8)}`);
            return { ok: true, customerId, agreementId };
        });
        if (!outcome.ok) {
            throw new types_1.DomainError(outcome.code, outcome.message);
        }
        return { customerId: outcome.customerId, agreementId: outcome.agreementId };
    }
    async recordPayment(authRaw, input) {
        const auth = assertVerifiedAuth(authRaw);
        const orgId = assertValidId(input.organizationId, 'organizationId');
        const agreementId = assertValidId(input.agreementId, 'agreementId');
        const idempKey = assertValidId(input.idempotencyKey, 'idempotencyKey');
        const now = this.store.nowIso();
        const asOfDate = input.asOfIsoDate ?? now.slice(0, 10);
        if (input.method === 'UPI_VERIFIED' && !input.providerVerified) {
            throw new types_1.DomainError('failed-precondition', 'Online UPI payments cannot be marked verified without provider or manual reconciliation confirmation');
        }
        return this.store.runTransaction(async (tx) => {
            await requireStaffRole(tx, orgId, auth, [
                'PLATFORM_ADMIN',
                'OWNER',
                'BRANCH_MANAGER',
                'COLLECTION_EXECUTIVE',
                'ACCOUNTANT',
            ]);
            const idempPath = `organizations/${orgId}/unique_reservations/pay_idemp_${idempKey}`;
            const existingIdemp = await tx.get(idempPath);
            if (existingIdemp) {
                const agreement = await tx.get(`organizations/${orgId}/agreements/${agreementId}`);
                return {
                    paymentId: existingIdemp.paymentId,
                    receiptId: existingIdemp.receiptId,
                    newOutstandingPaise: agreement?.outstandingPaise ?? 0,
                    agreementStatus: agreement?.status ?? 'ACTIVE',
                    alreadyProcessed: true,
                };
            }
            const agreement = await tx.get(`organizations/${orgId}/agreements/${agreementId}`);
            if (!agreement)
                throw new types_1.DomainError('not-found', 'Agreement not found');
            if (agreement.status === 'COMPLETED' || agreement.status === 'CANCELLED') {
                throw new types_1.DomainError('failed-precondition', `Cannot accept payment for ${agreement.status} agreement`);
            }
            const rawInstallments = await tx.list(`organizations/${orgId}/agreements/${agreementId}/installments`);
            const installments = rawInstallments.map((doc) => doc.data);
            const { allocations } = (0, emiEngine_1.allocatePaymentOldestFirst)(installments, input.amountPaise, asOfDate);
            const paymentId = this.store.generateId('pay');
            const receiptId = this.store.generateId('rcpt');
            tx.set(idempPath, {
                type: 'PAYMENT_IDEMPOTENCY',
                paymentId,
                receiptId,
                organizationId: orgId,
                createdAt: now,
            });
            const newTotalPaid = (agreement.totalPaidPaise ?? 0) + input.amountPaise;
            const newOutstanding = agreement.totalRepaymentPaise - newTotalPaid;
            const newStatus = newOutstanding === 0 ? 'COMPLETED' : 'ACTIVE';
            const allocationIds = allocations.map(() => this.store.generateId('alloc'));
            tx.set(`organizations/${orgId}/payments/${paymentId}`, {
                paymentId,
                organizationId: orgId,
                branchId: agreement.branchId,
                agreementId,
                customerId: agreement.customerId,
                linkedUserId: agreement.linkedUserId ?? null,
                amountPaise: input.amountPaise,
                method: input.method,
                referenceNumber: input.referenceNumber?.trim() ?? '',
                status: 'VERIFIED',
                idempotencyKey: idempKey,
                allocationIds,
                recordedByUid: auth.uid,
                recordedAt: now,
                reversedAt: null,
                reversalId: null,
            });
            for (let i = 0; i < allocations.length; i++) {
                const alloc = allocations[i];
                const allocId = allocationIds[i];
                tx.set(`organizations/${orgId}/payment_allocations/${allocId}`, {
                    allocationId: allocId,
                    organizationId: orgId,
                    paymentId,
                    agreementId,
                    linkedUserId: agreement.linkedUserId ?? null,
                    installmentId: alloc.installmentId,
                    installmentNumber: alloc.installmentNumber,
                    allocatedPaise: alloc.allocatedPaise,
                    createdAt: now,
                });
                tx.update(`organizations/${orgId}/agreements/${agreementId}/installments/${alloc.installmentId}`, {
                    amountPaidPaise: alloc.newAmountPaidPaise,
                    status: alloc.newStatus,
                    paidAt: alloc.newStatus === 'PAID' ? now : null,
                });
            }
            tx.update(`organizations/${orgId}/agreements/${agreementId}`, {
                totalPaidPaise: newTotalPaid,
                outstandingPaise: newOutstanding,
                status: newStatus,
                completedAt: newStatus === 'COMPLETED' ? now : null,
                updatedAt: now,
            });
            const customer = await tx.get(`organizations/${orgId}/customers/${agreement.customerId}`);
            if (customer) {
                tx.update(`organizations/${orgId}/customers/${agreement.customerId}`, {
                    totalOutstandingPaise: Math.max(0, (customer.totalOutstandingPaise ?? 0) - input.amountPaise),
                    activeAgreementCount: newStatus === 'COMPLETED'
                        ? Math.max(0, (customer.activeAgreementCount ?? 1) - 1)
                        : customer.activeAgreementCount ?? 1,
                    updatedAt: now,
                });
            }
            const receiptPathInfo = (0, pdfGenerator_1.buildDocumentStoragePath)(orgId, agreement.customerId, agreement.agreementNumber, 'PAYMENT_RECEIPT', receiptId);
            tx.set(`organizations/${orgId}/receipts/${receiptId}`, {
                receiptId,
                receiptNumber: `RCP-${receiptId.slice(-6).toUpperCase()}`,
                organizationId: orgId,
                agreementId,
                paymentId,
                customerId: agreement.customerId,
                linkedUserId: agreement.linkedUserId ?? null,
                amountPaise: input.amountPaise,
                method: input.method,
                issuedAt: now,
                fileName: receiptPathInfo.fileName,
                storagePath: receiptPathInfo.storagePath,
            });
            // Update server-maintained daily collection summary
            const summaryPath = `organizations/${orgId}/daily_collection_summaries/${asOfDate}`;
            const existingSummary = await tx.get(summaryPath);
            tx.set(summaryPath, {
                dateKey: asOfDate,
                organizationId: orgId,
                totalCollectedPaise: (existingSummary?.totalCollectedPaise ?? 0) + input.amountPaise,
                paymentCount: (existingSummary?.paymentCount ?? 0) + 1,
                reversalPaise: existingSummary?.reversalPaise ?? 0,
                updatedAt: now,
            });
            // Auto-release simulated financing provider record upon full repayment
            if (newStatus === 'COMPLETED') {
                const provRec = this.provider.reconcileStatus({
                    recordId: `prov_${agreementId}`,
                    organizationId: orgId,
                    agreementId,
                    deviceId: agreement.deviceId,
                    linkedUserId: agreement.linkedUserId ?? null,
                    consentCaptured: true,
                    hasOpenDispute: false,
                    outstandingPaise: 0,
                    nowIso: now,
                });
                tx.set(`organizations/${orgId}/financing_provider_records/${provRec.recordId}`, {
                    ...provRec,
                });
            }
            writeAuditLog(tx, this.store, orgId, auth.uid, 'PAYMENT_RECORDED', 'payment', paymentId, `Recorded ${(0, pdfGenerator_1.formatPaiseAsInr)(input.amountPaise)} via ${input.method}; remaining ${(0, pdfGenerator_1.formatPaiseAsInr)(newOutstanding)}`);
            return {
                paymentId,
                receiptId,
                newOutstandingPaise: newOutstanding,
                agreementStatus: newStatus,
                alreadyProcessed: false,
            };
        });
    }
    async reversePayment(authRaw, input) {
        const auth = assertVerifiedAuth(authRaw);
        const orgId = assertValidId(input.organizationId, 'organizationId');
        const paymentId = assertValidId(input.paymentId, 'paymentId');
        const revIdempKey = input.idempotencyKey
            ? assertValidId(input.idempotencyKey, 'idempotencyKey')
            : null;
        const now = this.store.nowIso();
        const asOfDate = input.asOfIsoDate ?? now.slice(0, 10);
        if (!input.reason || input.reason.trim().length < 5) {
            throw new types_1.DomainError('invalid-argument', 'A clear reversal reason (min 5 chars) is required');
        }
        return this.store.runTransaction(async (tx) => {
            await requireStaffRole(tx, orgId, auth, ['PLATFORM_ADMIN', 'OWNER', 'ACCOUNTANT']);
            const payment = await tx.get(`organizations/${orgId}/payments/${paymentId}`);
            if (!payment || payment.organizationId !== orgId) {
                throw new types_1.DomainError('not-found', 'Payment not found');
            }
            if (payment.status === 'REVERSED') {
                if (revIdempKey && payment.reversalIdempotencyKey === revIdempKey) {
                    const existingAgr = await tx.get(`organizations/${orgId}/agreements/${payment.agreementId}`);
                    return {
                        reversalId: payment.reversalId,
                        newOutstandingPaise: existingAgr?.outstandingPaise ?? 0,
                        agreementStatus: existingAgr?.status ?? 'ACTIVE',
                        alreadyProcessed: true,
                    };
                }
                throw new types_1.DomainError('failed-precondition', 'Payment has already been reversed');
            }
            const agreementId = payment.agreementId;
            const agreement = await tx.get(`organizations/${orgId}/agreements/${agreementId}`);
            if (!agreement || agreement.organizationId !== orgId) {
                throw new types_1.DomainError('not-found', 'Agreement not found');
            }
            // Bounded authoritative allocation lookup (NEVER uses unbounded tx.list over org history):
            // 1. Primary O(k) direct tx.get using allocationIds stored immutably on the payment record.
            // 2. Fallback indexed queryByField('paymentId', paymentId) for legacy payments pre-migration.
            const targetAllocs = [];
            const storedAllocIds = Array.isArray(payment.allocationIds)
                ? payment.allocationIds
                : [];
            if (storedAllocIds.length > 0) {
                for (const allocId of storedAllocIds) {
                    const doc = await tx.get(`organizations/${orgId}/payment_allocations/${allocId}`);
                    if (!doc) {
                        throw new types_1.DomainError('failed-precondition', `Missing authoritative allocation document ${allocId}`);
                    }
                    targetAllocs.push({ id: allocId, data: doc });
                }
            }
            else {
                const queried = await tx.queryByField(`organizations/${orgId}/payment_allocations`, 'paymentId', paymentId, 120);
                targetAllocs.push(...queried);
            }
            const amountPaise = payment.amountPaise;
            let allocatedSum = 0;
            for (const allocDoc of targetAllocs) {
                if (allocDoc.data.organizationId !== orgId ||
                    allocDoc.data.paymentId !== paymentId ||
                    allocDoc.data.agreementId !== agreementId) {
                    throw new types_1.DomainError('failed-precondition', 'Allocation ownership mismatch detected');
                }
                allocatedSum += Number(allocDoc.data.allocatedPaise ?? 0);
            }
            if (allocatedSum !== amountPaise) {
                throw new types_1.DomainError('failed-precondition', `Reversal invariant failed: allocated ${allocatedSum} paise != payment ${amountPaise} paise`);
            }
            for (const allocDoc of targetAllocs) {
                const instId = allocDoc.data.installmentId;
                const allocated = allocDoc.data.allocatedPaise;
                const instPath = `organizations/${orgId}/agreements/${agreementId}/installments/${instId}`;
                const inst = await tx.get(instPath);
                if (inst) {
                    const newPaid = Math.max(0, inst.amountPaidPaise - allocated);
                    const status = newPaid >= inst.amountDuePaise
                        ? 'PAID'
                        : newPaid > 0
                            ? inst.dueDate < asOfDate
                                ? 'OVERDUE'
                                : 'PARTIAL'
                            : inst.dueDate < asOfDate
                                ? 'OVERDUE'
                                : 'PENDING';
                    tx.update(instPath, {
                        amountPaidPaise: newPaid,
                        status,
                        paidAt: status === 'PAID' ? inst.paidAt : null,
                    });
                }
            }
            const newTotalPaid = Math.max(0, (agreement.totalPaidPaise ?? 0) - amountPaise);
            const newOutstanding = agreement.totalRepaymentPaise - newTotalPaid;
            const wasCompleted = agreement.status === 'COMPLETED';
            const agreementDisputes = await tx.queryByField(`organizations/${orgId}/disputes`, 'agreementId', agreementId, 20);
            const hasOpenDispute = agreementDisputes.some((d) => d.data.status === 'OPEN');
            const newStatus = hasOpenDispute
                ? 'DISPUTED'
                : newOutstanding === 0
                    ? 'COMPLETED'
                    : 'ACTIVE';
            const reversalId = this.store.generateId('rev');
            tx.set(`organizations/${orgId}/payment_reversals/${reversalId}`, {
                reversalId,
                organizationId: orgId,
                paymentId,
                agreementId,
                customerId: payment.customerId,
                linkedUserId: payment.linkedUserId ?? null,
                amountPaise,
                reason: input.reason.trim(),
                idempotencyKey: revIdempKey,
                reversedAllocationCount: targetAllocs.length,
                reversedByUid: auth.uid,
                reversedAt: now,
            });
            tx.update(`organizations/${orgId}/payments/${paymentId}`, {
                status: 'REVERSED',
                reversalId,
                reversalIdempotencyKey: revIdempKey,
                reversedAt: now,
            });
            tx.update(`organizations/${orgId}/agreements/${agreementId}`, {
                totalPaidPaise: newTotalPaid,
                outstandingPaise: newOutstanding,
                status: newStatus,
                completedAt: newStatus === 'COMPLETED' ? agreement.completedAt : null,
                updatedAt: now,
            });
            const customer = await tx.get(`organizations/${orgId}/customers/${payment.customerId}`);
            if (customer) {
                tx.update(`organizations/${orgId}/customers/${payment.customerId}`, {
                    totalOutstandingPaise: (customer.totalOutstandingPaise ?? 0) + amountPaise,
                    activeAgreementCount: wasCompleted
                        ? (customer.activeAgreementCount ?? 0) + 1
                        : customer.activeAgreementCount ?? 1,
                    updatedAt: now,
                });
            }
            if (wasCompleted && newOutstanding > 0) {
                const provRec = this.provider.reconcileStatus({
                    recordId: `prov_${agreementId}`,
                    organizationId: orgId,
                    agreementId,
                    deviceId: agreement.deviceId,
                    linkedUserId: agreement.linkedUserId ?? null,
                    consentCaptured: true,
                    hasOpenDispute,
                    outstandingPaise: newOutstanding,
                    nowIso: now,
                });
                tx.set(`organizations/${orgId}/financing_provider_records/${provRec.recordId}`, {
                    ...provRec,
                });
            }
            const summaryPath = `organizations/${orgId}/daily_collection_summaries/${asOfDate}`;
            const existingSummary = await tx.get(summaryPath);
            tx.set(summaryPath, {
                dateKey: asOfDate,
                organizationId: orgId,
                totalCollectedPaise: existingSummary?.totalCollectedPaise ?? 0,
                paymentCount: existingSummary?.paymentCount ?? 0,
                reversalPaise: (existingSummary?.reversalPaise ?? 0) + amountPaise,
                updatedAt: now,
            });
            writeAuditLog(tx, this.store, orgId, auth.uid, 'PAYMENT_REVERSED', 'payment', paymentId, `Reversed ${(0, pdfGenerator_1.formatPaiseAsInr)(amountPaise)} across ${targetAllocs.length} allocation(s) (Reason: ${input.reason.trim()}); restored balance ${(0, pdfGenerator_1.formatPaiseAsInr)(newOutstanding)}`);
            return {
                reversalId,
                newOutstandingPaise: newOutstanding,
                agreementStatus: newStatus,
                alreadyProcessed: false,
            };
        });
    }
    async createOrResolveDispute(authRaw, input) {
        const auth = assertVerifiedAuth(authRaw);
        const orgId = assertValidId(input.organizationId, 'organizationId');
        const agreementId = assertValidId(input.agreementId, 'agreementId');
        const now = this.store.nowIso();
        if (input.action !== 'CREATE' && input.action !== 'RESOLVE') {
            throw new types_1.DomainError('invalid-argument', 'Dispute action must be CREATE or RESOLVE');
        }
        return this.store.runTransaction(async (tx) => {
            const agreement = await tx.get(`organizations/${orgId}/agreements/${agreementId}`);
            if (!agreement || agreement.organizationId !== orgId) {
                throw new types_1.DomainError('not-found', 'Agreement not found');
            }
            if (input.action === 'CREATE') {
                const isCustomer = agreement.linkedUserId === auth.uid;
                if (!isCustomer) {
                    await requireStaffRole(tx, orgId, auth, [
                        'PLATFORM_ADMIN',
                        'OWNER',
                        'BRANCH_MANAGER',
                        'ACCOUNTANT',
                    ]);
                }
                const reasonText = (input.reason ?? '').trim();
                if (reasonText.length < 5) {
                    throw new types_1.DomainError('invalid-argument', 'A clear dispute reason (min 5 chars) is required');
                }
                const disputeId = this.store.generateId('disp');
                const previousStatus = agreement.status ?? 'ACTIVE';
                tx.set(`organizations/${orgId}/disputes/${disputeId}`, {
                    disputeId,
                    organizationId: orgId,
                    agreementId,
                    customerId: agreement.customerId,
                    linkedUserId: agreement.linkedUserId ?? null,
                    reason: reasonText,
                    previousAgreementStatus: previousStatus,
                    status: 'OPEN',
                    createdByUid: auth.uid,
                    createdAt: now,
                    resolvedAt: null,
                    resolutionNote: null,
                });
                tx.update(`organizations/${orgId}/agreements/${agreementId}`, {
                    status: 'DISPUTED',
                    updatedAt: now,
                });
                const provRec = this.provider.reconcileStatus({
                    recordId: `prov_${agreementId}`,
                    organizationId: orgId,
                    agreementId,
                    deviceId: agreement.deviceId,
                    linkedUserId: agreement.linkedUserId ?? null,
                    consentCaptured: true,
                    hasOpenDispute: true,
                    outstandingPaise: agreement.outstandingPaise,
                    nowIso: now,
                });
                tx.set(`organizations/${orgId}/financing_provider_records/${provRec.recordId}`, {
                    ...provRec,
                });
                writeAuditLog(tx, this.store, orgId, auth.uid, 'DISPUTE_OPENED', 'dispute', disputeId, `Dispute opened for ${agreement.agreementNumber}`);
                return { disputeId, status: 'OPEN' };
            }
            // RESOLVE branch: strict existence, tenant, agreement binding & single-resolve checks
            await requireStaffRole(tx, orgId, auth, ['PLATFORM_ADMIN', 'OWNER', 'BRANCH_MANAGER']);
            const disputeId = assertValidId(input.disputeId ?? '', 'disputeId');
            const noteText = (input.resolutionNote ?? '').trim();
            if (noteText.length < 5) {
                throw new types_1.DomainError('invalid-argument', 'A clear resolution note (min 5 chars) is required');
            }
            const dispute = await tx.get(`organizations/${orgId}/disputes/${disputeId}`);
            if (!dispute) {
                throw new types_1.DomainError('not-found', 'Dispute not found');
            }
            if (dispute.organizationId !== orgId || dispute.agreementId !== agreementId) {
                throw new types_1.DomainError('permission-denied', 'Dispute does not belong to the specified agreement and organization');
            }
            if (dispute.status !== 'OPEN') {
                throw new types_1.DomainError('failed-precondition', `Dispute is already ${String(dispute.status)}`);
            }
            tx.update(`organizations/${orgId}/disputes/${disputeId}`, {
                status: 'RESOLVED',
                resolutionNote: noteText,
                resolvedByUid: auth.uid,
                resolvedAt: now,
            });
            const otherDisputes = await tx.queryByField(`organizations/${orgId}/disputes`, 'agreementId', agreementId, 20);
            const stillHasOpenDispute = otherDisputes.some((d) => d.id !== disputeId && d.data.status === 'OPEN');
            if (!stillHasOpenDispute) {
                const restoredStatus = agreement.outstandingPaise === 0
                    ? 'COMPLETED'
                    : (dispute.previousAgreementStatus &&
                        dispute.previousAgreementStatus !== 'DISPUTED')
                        ? dispute.previousAgreementStatus
                        : 'ACTIVE';
                tx.update(`organizations/${orgId}/agreements/${agreementId}`, {
                    status: restoredStatus,
                    updatedAt: now,
                });
            }
            const provRec = this.provider.reconcileStatus({
                recordId: `prov_${agreementId}`,
                organizationId: orgId,
                agreementId,
                deviceId: agreement.deviceId,
                linkedUserId: agreement.linkedUserId ?? null,
                consentCaptured: true,
                hasOpenDispute: stillHasOpenDispute,
                outstandingPaise: agreement.outstandingPaise,
                nowIso: now,
            });
            tx.set(`organizations/${orgId}/financing_provider_records/${provRec.recordId}`, {
                ...provRec,
            });
            writeAuditLog(tx, this.store, orgId, auth.uid, 'DISPUTE_RESOLVED', 'dispute', disputeId, `Dispute resolved for ${agreement.agreementNumber}`);
            return { disputeId, status: 'RESOLVED' };
        });
    }
    async generateDocumentPdf(authRaw, input) {
        const auth = assertVerifiedAuth(authRaw);
        const orgId = assertValidId(input.organizationId, 'organizationId');
        const agreementId = assertValidId(input.agreementId, 'agreementId');
        return this.store.runTransaction(async (tx) => {
            const agreement = await tx.get(`organizations/${orgId}/agreements/${agreementId}`);
            if (!agreement)
                throw new types_1.DomainError('not-found', 'Agreement not found');
            const isCustomer = agreement.linkedUserId === auth.uid;
            if (!isCustomer) {
                await requireStaffRole(tx, orgId, auth, [
                    'PLATFORM_ADMIN',
                    'OWNER',
                    'BRANCH_MANAGER',
                    'SALES_EXECUTIVE',
                    'COLLECTION_EXECUTIVE',
                    'ACCOUNTANT',
                    'AUDITOR',
                ]);
            }
            const shop = (await tx.get(`organizations/${orgId}/shop_settings/public`)) ?? {
                shopName: 'Shivam Electronics',
                shopAddress: 'Main Road Retail Store',
                supportPhone: '+91-0000000000',
            };
            const installments = (await tx.list(`organizations/${orgId}/agreements/${agreementId}/installments`)).map((d) => d.data);
            const lines = [
                `Product: ${agreement.productLabel}`,
                `IMEI / Device ID: ${agreement.imei1 ?? agreement.deviceId}`,
                `Product Price: ${(0, pdfGenerator_1.formatPaiseAsInr)(agreement.productPricePaise)}`,
                `Down Payment: ${(0, pdfGenerator_1.formatPaiseAsInr)(agreement.downPaymentPaise)}`,
                `Financed Principal: ${(0, pdfGenerator_1.formatPaiseAsInr)(agreement.principalPaise)}`,
                `Interest (${agreement.method}, ${(agreement.annualRateBps / 100).toFixed(2)}% p.a.): ${(0, pdfGenerator_1.formatPaiseAsInr)(agreement.interestPaise)}`,
                `Processing Fee: ${(0, pdfGenerator_1.formatPaiseAsInr)(agreement.processingFeePaise)}`,
                `Total Repayment: ${(0, pdfGenerator_1.formatPaiseAsInr)(agreement.totalRepaymentPaise)}`,
                `Total Paid: ${(0, pdfGenerator_1.formatPaiseAsInr)(agreement.totalPaidPaise)}`,
                `Outstanding Balance: ${(0, pdfGenerator_1.formatPaiseAsInr)(agreement.outstandingPaise)}`,
                `Status: ${agreement.status}`,
                '',
                'Installment Schedule:',
            ];
            for (const inst of installments.sort((a, b) => a.installmentNumber - b.installmentNumber)) {
                lines.push(`#${inst.installmentNumber} | Due ${inst.dueDate} | Due: ${(0, pdfGenerator_1.formatPaiseAsInr)(inst.amountDuePaise)} | Paid: ${(0, pdfGenerator_1.formatPaiseAsInr)(inst.amountPaidPaise)} | ${inst.status}`);
            }
            const pdfBuffer = (0, pdfGenerator_1.generateFinancialPdfBuffer)({
                kind: input.kind,
                shopName: shop.shopName,
                shopAddress: shop.shopAddress,
                supportPhone: shop.supportPhone,
                agreementNumber: agreement.agreementNumber,
                customerName: agreement.customerName,
                lines,
                generatedAtIso: this.store.nowIso(),
            });
            const customerId = agreement.customerId;
            const { fileName, storagePath } = (0, pdfGenerator_1.buildDocumentStoragePath)(orgId, customerId, agreement.agreementNumber, input.kind, input.paymentId);
            return {
                fileName,
                storagePath,
                organizationId: orgId,
                customerId,
                pdfBuffer,
            };
        });
    }
    async upsertCompatibilityEntry(authRaw, entry) {
        const auth = assertVerifiedAuth(authRaw);
        const orgId = assertValidId(entry.organizationId, 'organizationId');
        const entryId = assertValidId(entry.entryId, 'entryId');
        (0, compatibilityEngine_1.validateCompatibilityRegistryEntry)(entry);
        const now = this.store.nowIso();
        return this.store.runTransaction(async (tx) => {
            await requireStaffRole(tx, orgId, auth, ['PLATFORM_ADMIN', 'OWNER', 'BRANCH_MANAGER']);
            const saved = {
                ...entry,
                organizationId: orgId,
                entryId,
                updatedAt: now,
            };
            tx.set(`organizations/${orgId}/device_compatibility_registry/${entryId}`, { ...saved });
            writeAuditLog(tx, this.store, orgId, auth.uid, 'COMPATIBILITY_ENTRY_UPDATED', 'compatibility', entryId, `Updated ${entry.manufacturer} ${entry.model} (Android ${entry.androidVersion}, ${entry.firmwareVersion}) -> ${entry.compatibilityStatus}`);
            return saved;
        });
    }
    async evaluateDeviceCompatibility(authRaw, input) {
        const auth = assertVerifiedAuth(authRaw);
        const orgId = assertValidId(input.organizationId, 'organizationId');
        return this.store.runTransaction(async (tx) => {
            await requireStaffRole(tx, orgId, auth, [
                'PLATFORM_ADMIN',
                'OWNER',
                'BRANCH_MANAGER',
                'SALES_EXECUTIVE',
                'AUDITOR',
            ]);
            const registryDoc = input.entryId
                ? await tx.get(`organizations/${orgId}/device_compatibility_registry/${assertValidId(input.entryId, 'entryId')}`)
                : null;
            const registryEntry = registryDoc ? registryDoc : null;
            return (0, compatibilityEngine_1.evaluateCompatibilityGate)({
                report: input.report,
                registryEntry,
                realRestrictionsEnabled: financingProvider_1.REAL_DEVICE_RESTRICTIONS_ENABLED,
                allowSimulatedProvider: Boolean(input.allowSimulatedProvider),
                isOrdinaryManagedTestDevice: Boolean(input.isOrdinaryManagedTestDevice),
            });
        });
    }
    async createBranch(authRaw, input) {
        const auth = assertVerifiedAuth(authRaw);
        const orgId = assertValidId(input.organizationId, 'organizationId');
        const branchId = input.branchId
            ? assertValidId(input.branchId, 'branchId')
            : this.store.generateId('br');
        const now = this.store.nowIso();
        if (!input.name?.trim() || !input.code?.trim()) {
            throw new types_1.DomainError('invalid-argument', 'Branch name and code are required');
        }
        return this.store.runTransaction(async (tx) => {
            await requireStaffRole(tx, orgId, auth, ['PLATFORM_ADMIN', 'OWNER']);
            const existing = await tx.get(`organizations/${orgId}/branches/${branchId}`);
            if (existing) {
                throw new types_1.DomainError('already-exists', `Branch ${branchId} already exists`);
            }
            tx.set(`organizations/${orgId}/branches/${branchId}`, {
                branchId,
                organizationId: orgId,
                name: input.name.trim(),
                code: input.code.trim().toUpperCase(),
                address: (input.address ?? '').trim(),
                active: true,
                createdAt: now,
            });
            writeAuditLog(tx, this.store, orgId, auth.uid, 'BRANCH_CREATED', 'branch', branchId, `Created branch ${input.name.trim()} (${input.code.trim().toUpperCase()})`);
            return { branchId };
        });
    }
    async addGuarantor(authRaw, input) {
        const auth = assertVerifiedAuth(authRaw);
        const orgId = assertValidId(input.organizationId, 'organizationId');
        const customerId = assertValidId(input.customerId, 'customerId');
        if (!input.fullName?.trim() || !/^\+?\d{10,15}$/.test((input.phone ?? '').trim())) {
            throw new types_1.DomainError('invalid-argument', 'Valid guarantor full name and phone required');
        }
        if (input.consentCaptured !== true) {
            throw new types_1.DomainError('failed-precondition', 'Explicit guarantor consent is mandatory before storing guarantor information');
        }
        const now = this.store.nowIso();
        return this.store.runTransaction(async (tx) => {
            await requireStaffRole(tx, orgId, auth, [
                'PLATFORM_ADMIN',
                'OWNER',
                'BRANCH_MANAGER',
                'SALES_EXECUTIVE',
            ]);
            const customer = await tx.get(`organizations/${orgId}/customers/${customerId}`);
            if (!customer)
                throw new types_1.DomainError('not-found', 'Customer not found');
            const guarantorId = this.store.generateId('guar');
            tx.set(`organizations/${orgId}/guarantors/${guarantorId}`, {
                guarantorId,
                organizationId: orgId,
                customerId,
                fullName: input.fullName.trim(),
                phone: input.phone.trim(),
                relationship: (input.relationship ?? 'FAMILY').trim(),
                consentCaptured: true,
                linkedUserId: null,
                capturedByUid: auth.uid,
                createdAt: now,
            });
            writeAuditLog(tx, this.store, orgId, auth.uid, 'GUARANTOR_ADDED', 'guarantor', guarantorId, `Added guarantor ${input.fullName.trim()} for customer ${customerId}`);
            return { guarantorId };
        });
    }
    async registerCustomerDocument(authRaw, input) {
        const auth = assertVerifiedAuth(authRaw);
        const orgId = assertValidId(input.organizationId, 'organizationId');
        const customerId = assertValidId(input.customerId, 'customerId');
        const expectedPrefix = `organizations/${orgId}/customers/${customerId}/`;
        if (typeof input.storagePath !== 'string' ||
            !input.storagePath.startsWith(expectedPrefix) ||
            input.storagePath.includes('..')) {
            throw new types_1.DomainError('invalid-argument', 'Storage path escapes customer tenant boundary');
        }
        const now = this.store.nowIso();
        return this.store.runTransaction(async (tx) => {
            await requireStaffRole(tx, orgId, auth, [
                'PLATFORM_ADMIN',
                'OWNER',
                'BRANCH_MANAGER',
                'SALES_EXECUTIVE',
            ]);
            const customer = await tx.get(`organizations/${orgId}/customers/${customerId}`);
            if (!customer)
                throw new types_1.DomainError('not-found', 'Customer not found');
            const docId = this.store.generateId('cdoc');
            tx.set(`organizations/${orgId}/customer_documents/${docId}`, {
                docId,
                organizationId: orgId,
                customerId,
                linkedUserId: customer.linkedUserId ?? null,
                documentType: input.documentType,
                storagePath: input.storagePath,
                contentType: input.contentType,
                uploadedByUid: auth.uid,
                createdAt: now,
            });
            writeAuditLog(tx, this.store, orgId, auth.uid, 'CUSTOMER_DOCUMENT_REGISTERED', 'customer_document', docId, `Registered ${input.documentType} document for ${customerId}`);
            return { docId };
        });
    }
    async validateStaffSession(authRaw, input) {
        const auth = assertVerifiedAuth(authRaw);
        const orgId = assertValidId(input.organizationId, 'organizationId');
        return this.store.runTransaction(async (tx) => {
            const org = await tx.get(`organizations/${orgId}`);
            if (!org || org.status !== 'ACTIVE') {
                throw new types_1.DomainError('permission-denied', 'Organization is not active');
            }
            const member = await tx.get(`organizations/${orgId}/staff_memberships/${auth.uid}`);
            if (!member || member.status !== 'ACTIVE') {
                throw new types_1.DomainError('permission-denied', 'Staff session revoked or inactive');
            }
            return {
                authorized: true,
                role: member.role,
                branchIds: Array.isArray(member.branchIds) ? member.branchIds : [],
                displayName: member.displayName ?? auth.uid,
                organizationName: org.name ?? orgId,
            };
        });
    }
    async saveNotificationPreferences(authRaw, input) {
        const auth = assertVerifiedAuth(authRaw);
        const orgId = assertValidId(input.organizationId, 'organizationId');
        const now = this.store.nowIso();
        return this.store.runTransaction(async (tx) => {
            const isStaff = await tx.get(`organizations/${orgId}/staff_memberships/${auth.uid}`);
            const isLinked = await tx.get(`user_links/${auth.uid}/tenants/${orgId}`);
            if ((!isStaff || isStaff.status !== 'ACTIVE') && !isLinked) {
                throw new types_1.DomainError('permission-denied', 'No active tenant association for notifications');
            }
            tx.set(`organizations/${orgId}/notification_preferences/${auth.uid}`, {
                uid: auth.uid,
                upcomingReminders: Boolean(input.upcomingReminders),
                dueTodayReminders: Boolean(input.dueTodayReminders),
                overdueReminders: Boolean(input.overdueReminders),
                paymentConfirmations: Boolean(input.paymentConfirmations),
                disputeUpdates: Boolean(input.disputeUpdates),
                lockScreenSafeMode: Boolean(input.lockScreenSafeMode),
                fcmTokenHash: input.fcmToken ? sha256Hex(input.fcmToken).slice(0, 32) : null,
                updatedAt: now,
            });
            return { ok: true };
        });
    }
}
exports.EmiGuardBackendService = EmiGuardBackendService;
//# sourceMappingURL=services.js.map