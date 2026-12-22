"use strict";
Object.defineProperty(exports, "__esModule", { value: true });
exports.EmiGuardBackendService = void 0;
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
            if (input.consentGiven) {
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
            }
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
        const ttlHours = Math.min(Math.max(input.ttlHours ?? 72, 1), 168);
        const expiresAt = new Date(nowMs + ttlHours * 3600 * 1000).toISOString();
        // High-entropy short human-enterable code + zero PII inside QR payload
        const rawCode = `EG-${(0, node_crypto_1.randomBytes)(4).toString('hex').toUpperCase()}`;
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
            writeAuditLog(tx, this.store, orgId, auth.uid, 'CUSTOMER_INVITE_CREATED', 'customer', customerId, `Generated single-use customer onboarding invite for ${agreement.agreementNumber}`);
            // Minimal QR URI: NO sensitive financial totals, KYC, or PII embedded
            const qrPayload = `emiguard://invite?org=${encodeURIComponent(orgId)}&code=${encodeURIComponent(rawCode)}`;
            return { inviteCode: rawCode, qrPayload, expiresAt, inviteHash };
        });
    }
    async revokeCustomerInvitation(authRaw, input) {
        const auth = assertVerifiedAuth(authRaw);
        const orgId = assertValidId(input.organizationId, 'organizationId');
        await this.store.runTransaction(async (tx) => {
            await requireStaffRole(tx, orgId, auth, ['PLATFORM_ADMIN', 'OWNER', 'BRANCH_MANAGER']);
            const invite = await tx.get(`organizations/${orgId}/customer_invitations/${input.inviteHash}`);
            if (!invite)
                throw new types_1.DomainError('not-found', 'Invitation not found');
            tx.update(`organizations/${orgId}/customer_invitations/${input.inviteHash}`, {
                status: 'REVOKED',
                revokedAt: this.store.nowIso(),
            });
        });
    }
    async redeemCustomerInvitation(authRaw, input) {
        const auth = assertVerifiedAuth(authRaw);
        const orgId = assertValidId(input.organizationId, 'organizationId');
        if (!input.acceptedAgreementAndPrivacy) {
            throw new types_1.DomainError('failed-precondition', 'Customer must accept agreement terms and privacy notice');
        }
        const inviteHash = sha256Hex(input.inviteCode.trim().toUpperCase());
        const now = this.store.nowIso();
        return this.store.runTransaction(async (tx) => {
            const invite = await tx.get(`organizations/${orgId}/customer_invitations/${inviteHash}`);
            if (!invite) {
                throw new types_1.DomainError('not-found', 'Invalid invitation code');
            }
            if (invite.status !== 'ACTIVE') {
                throw new types_1.DomainError('failed-precondition', `Invitation is ${invite.status}`);
            }
            if (Date.parse(invite.expiresAt) < Date.parse(now)) {
                tx.update(`organizations/${orgId}/customer_invitations/${inviteHash}`, {
                    status: 'EXPIRED',
                });
                throw new types_1.DomainError('failed-precondition', 'Invitation has expired');
            }
            const customerId = invite.customerId;
            const agreementId = invite.agreementId;
            const customer = await tx.get(`organizations/${orgId}/customers/${customerId}`);
            if (!customer)
                throw new types_1.DomainError('not-found', 'Customer not found');
            if (customer.linkedUserId && customer.linkedUserId !== auth.uid) {
                throw new types_1.DomainError('already-exists', 'Customer account is already linked to another user');
            }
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
            writeAuditLog(tx, this.store, orgId, auth.uid, 'CUSTOMER_INVITE_REDEEMED', 'agreement', agreementId, `Customer ${customerId} linked account and accepted agreement`);
            return { customerId, agreementId };
        });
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
                recordedByUid: auth.uid,
                recordedAt: now,
                reversedAt: null,
                reversalId: null,
            });
            for (const alloc of allocations) {
                const allocId = this.store.generateId('alloc');
                tx.set(`organizations/${orgId}/payment_allocations/${allocId}`, {
                    allocationId: allocId,
                    organizationId: orgId,
                    paymentId,
                    agreementId,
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
                storagePath: `organizations/${orgId}/customers/${agreement.customerId}/documents/${receiptId}.pdf`,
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
        const now = this.store.nowIso();
        const asOfDate = input.asOfIsoDate ?? now.slice(0, 10);
        if (!input.reason || input.reason.trim().length < 5) {
            throw new types_1.DomainError('invalid-argument', 'A clear reversal reason (min 5 chars) is required');
        }
        return this.store.runTransaction(async (tx) => {
            await requireStaffRole(tx, orgId, auth, ['PLATFORM_ADMIN', 'OWNER', 'ACCOUNTANT']);
            const payment = await tx.get(`organizations/${orgId}/payments/${paymentId}`);
            if (!payment)
                throw new types_1.DomainError('not-found', 'Payment not found');
            if (payment.status === 'REVERSED') {
                throw new types_1.DomainError('failed-precondition', 'Payment has already been reversed');
            }
            const agreementId = payment.agreementId;
            const agreement = await tx.get(`organizations/${orgId}/agreements/${agreementId}`);
            if (!agreement)
                throw new types_1.DomainError('not-found', 'Agreement not found');
            const allAllocs = await tx.list(`organizations/${orgId}/payment_allocations`);
            const targetAllocs = allAllocs.filter((a) => a.data.paymentId === paymentId);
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
                            ? 'PARTIAL'
                            : inst.dueDate < asOfDate
                                ? 'OVERDUE'
                                : 'PENDING';
                    tx.update(instPath, { amountPaidPaise: newPaid, status, paidAt: null });
                }
            }
            const amountPaise = payment.amountPaise;
            const newTotalPaid = Math.max(0, (agreement.totalPaidPaise ?? 0) - amountPaise);
            const newOutstanding = agreement.totalRepaymentPaise - newTotalPaid;
            const wasCompleted = agreement.status === 'COMPLETED';
            const newStatus = newOutstanding === 0 ? 'COMPLETED' : 'ACTIVE';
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
                reversedByUid: auth.uid,
                reversedAt: now,
            });
            tx.update(`organizations/${orgId}/payments/${paymentId}`, {
                status: 'REVERSED',
                reversalId,
                reversedAt: now,
            });
            tx.update(`organizations/${orgId}/agreements/${agreementId}`, {
                totalPaidPaise: newTotalPaid,
                outstandingPaise: newOutstanding,
                status: newStatus,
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
            writeAuditLog(tx, this.store, orgId, auth.uid, 'PAYMENT_REVERSED', 'payment', paymentId, `Reversed ${(0, pdfGenerator_1.formatPaiseAsInr)(amountPaise)} (Reason: ${input.reason.trim()}); restored balance ${(0, pdfGenerator_1.formatPaiseAsInr)(newOutstanding)}`);
            return { reversalId, newOutstandingPaise: newOutstanding, agreementStatus: newStatus };
        });
    }
    async createOrResolveDispute(authRaw, input) {
        const auth = assertVerifiedAuth(authRaw);
        const orgId = assertValidId(input.organizationId, 'organizationId');
        const agreementId = assertValidId(input.agreementId, 'agreementId');
        const now = this.store.nowIso();
        return this.store.runTransaction(async (tx) => {
            const agreement = await tx.get(`organizations/${orgId}/agreements/${agreementId}`);
            if (!agreement)
                throw new types_1.DomainError('not-found', 'Agreement not found');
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
                const disputeId = this.store.generateId('disp');
                tx.set(`organizations/${orgId}/disputes/${disputeId}`, {
                    disputeId,
                    organizationId: orgId,
                    agreementId,
                    customerId: agreement.customerId,
                    linkedUserId: agreement.linkedUserId ?? null,
                    reason: input.reason?.trim() ?? 'Balance or payment inquiry',
                    status: 'OPEN',
                    createdByUid: auth.uid,
                    createdAt: now,
                    resolvedAt: null,
                    resolutionNote: null,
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
            await requireStaffRole(tx, orgId, auth, ['PLATFORM_ADMIN', 'OWNER', 'BRANCH_MANAGER']);
            const disputeId = assertValidId(input.disputeId ?? '', 'disputeId');
            tx.update(`organizations/${orgId}/disputes/${disputeId}`, {
                status: 'RESOLVED',
                resolutionNote: input.resolutionNote?.trim() ?? 'Resolved by retailer admin',
                resolvedByUid: auth.uid,
                resolvedAt: now,
            });
            const provRec = this.provider.reconcileStatus({
                recordId: `prov_${agreementId}`,
                organizationId: orgId,
                agreementId,
                deviceId: agreement.deviceId,
                linkedUserId: agreement.linkedUserId ?? null,
                consentCaptured: true,
                hasOpenDispute: false,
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
            return {
                fileName: `${agreement.agreementNumber}_${input.kind.toLowerCase()}.pdf`,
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
}
exports.EmiGuardBackendService = EmiGuardBackendService;
//# sourceMappingURL=services.js.map