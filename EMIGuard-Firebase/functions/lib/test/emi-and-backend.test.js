"use strict";
Object.defineProperty(exports, "__esModule", { value: true });
const node_assert_1 = require("node:assert");
const node_fs_1 = require("node:fs");
const node_path_1 = require("node:path");
const node_test_1 = require("node:test");
const emiEngine_1 = require("../src/emiEngine");
const inMemoryStore_1 = require("../src/inMemoryStore");
const pdfGenerator_1 = require("../src/pdfGenerator");
const services_1 = require("../src/services");
const fixturesPath = (0, node_path_1.resolve)(__dirname, '../../../shared/financial-test-fixtures.json');
const fixtures = JSON.parse((0, node_fs_1.readFileSync)(fixturesPath, 'utf8'));
(0, node_test_1.describe)('Shared Financial Test Fixtures (EMI Engine)', () => {
    for (const tc of fixtures.cases) {
        (0, node_test_1.it)(`matches fixture: ${tc.id}`, () => {
            const result = (0, emiEngine_1.calculateEmiSchedule)({
                productPricePaise: tc.productPricePaise,
                downPaymentPaise: tc.downPaymentPaise,
                annualRateBps: tc.annualRateBps,
                tenureMonths: tc.tenureMonths,
                processingFeePaise: tc.processingFeePaise,
                method: tc.method,
                firstDueDate: tc.firstDueDate,
                roundToRupee: tc.roundToRupee,
            });
            node_assert_1.strict.equal(result.principalPaise, tc.expectedPrincipalPaise);
            if (tc.expectedTotalInterestPaise !== undefined) {
                node_assert_1.strict.equal(result.totalInterestPaise, tc.expectedTotalInterestPaise);
            }
            if (tc.expectedTotalRepaymentPaise !== undefined) {
                node_assert_1.strict.equal(result.totalRepaymentPaise, tc.expectedTotalRepaymentPaise);
            }
            node_assert_1.strict.equal(result.regularInstallmentPaise, tc.expectedRegularEmiPaise);
            if (tc.expectedFinalEmiPaise !== undefined) {
                node_assert_1.strict.equal(result.finalInstallmentPaise, tc.expectedFinalEmiPaise);
            }
            // Invariant: exact integer sum
            const sumDue = result.installments.reduce((s, i) => s + i.amountDuePaise, 0);
            const sumPrincipal = result.installments.reduce((s, i) => s + i.principalComponentPaise, 0);
            node_assert_1.strict.equal(sumDue, result.totalRepaymentPaise);
            node_assert_1.strict.equal(sumPrincipal, result.principalPaise);
            node_assert_1.strict.equal(result.installments.at(-1)?.remainingPrincipalAfterPaise, 0);
        });
    }
    (0, node_test_1.it)('rejects overpayments exceeding total balance', () => {
        const installments = [
            {
                installmentId: 'inst_01',
                organizationId: 'org1',
                agreementId: 'agr1',
                linkedUserId: null,
                installmentNumber: 1,
                dueDate: '2027-01-15',
                amountDuePaise: 265000,
                principalComponentPaise: 250000,
                interestComponentPaise: 15000,
                remainingPrincipalAfterPaise: 0,
                amountPaidPaise: 0,
                status: 'PENDING',
                paidAt: null,
            },
        ];
        node_assert_1.strict.throws(() => (0, emiEngine_1.allocatePaymentOldestFirst)(installments, 300000, '2027-01-10'), /exceeds/);
    });
});
(0, node_test_1.describe)('Mandatory 12-Step End-to-End Acceptance Scenario & Security Safeguards', () => {
    const ownerAuth = { uid: 'owner-1', emailVerified: true, phoneNumber: '+919999000001' };
    const salesAuth = { uid: 'sales-1', emailVerified: true, phoneNumber: '+919999000002' };
    const customerAuth = { uid: 'cust-uid-1', emailVerified: false, phoneNumber: '+919876543210' };
    const otherCustomerAuth = { uid: 'cust-uid-2', emailVerified: false, phoneNumber: '+919811112222' };
    const otherOrgOwnerAuth = { uid: 'owner-other', emailVerified: true, phoneNumber: '+919777777777' };
    const ORG = 'shivam-electronics';
    (0, node_test_1.it)('executes complete ₹20,000 sale -> ₹100 partial payment -> reversal -> full completion', async () => {
        const store = new inMemoryStore_1.InMemoryTransactionalStore('2027-01-01T09:00:00.000Z');
        const svc = new services_1.EmiGuardBackendService(store);
        // Setup org & staff
        const { branchId } = await svc.createOrganization(ownerAuth, {
            organizationId: ORG,
            name: 'Shivam Electronics',
            gstin: '24ABCDE1234F1Z5',
            supportPhone: '+919999000001',
            supportEmail: 'support@shivamelectronics.in',
            mainBranchName: 'Main Showroom',
            mainBranchCode: 'MAIN',
            address: 'Station Road, Gujarat',
        });
        await svc.inviteOrUpdateStaff(ownerAuth, {
            organizationId: ORG,
            targetUid: salesAuth.uid,
            role: 'SALES_EXECUTIVE',
            branchIds: [branchId],
            status: 'ACTIVE',
            displayName: 'Ravi Sales',
        });
        // Step 1: Admin creates customer
        const { customerId } = await svc.createCustomer(salesAuth, {
            organizationId: ORG,
            branchId,
            fullName: 'Aarav Patel',
            phone: '+919876543210',
            address: 'MG Road, Surat',
            consentGiven: true,
        });
        // Duplicate phone must fail
        await node_assert_1.strict.rejects(svc.createCustomer(salesAuth, {
            organizationId: ORG,
            branchId,
            fullName: 'Duplicate Person',
            phone: '+919876543210',
            address: 'Somewhere',
            consentGiven: true,
        }), /already registered/);
        // Step 2: Admin registers inventory (₹20,000 smartphone)
        const { deviceId } = await svc.registerProductAndDevice(ownerAuth, {
            organizationId: ORG,
            branchId,
            productId: 'prod-phone-20k',
            category: 'Smartphone',
            brand: 'Redmi',
            modelName: 'Note 14 5G',
            purchasePricePaise: 1700000,
            sellingPricePaise: 2000000,
            imei1: '356789012345678',
        });
        // Duplicate IMEI must fail
        await node_assert_1.strict.rejects(svc.registerProductAndDevice(ownerAuth, {
            organizationId: ORG,
            branchId,
            productId: 'prod-phone-20k',
            category: 'Smartphone',
            brand: 'Redmi',
            modelName: 'Note 14 5G',
            purchasePricePaise: 1700000,
            sellingPricePaise: 2000000,
            imei1: '356789012345678',
        }), /Duplicate identifier/);
        // Step 3 & 4: Atomic EMI sale (₹5,000 down, ₹15,000 principal, 12% flat, 6m)
        const saleRes = await svc.createSaleAtomic(ownerAuth, {
            organizationId: ORG,
            branchId,
            customerId,
            deviceId,
            agreementNumber: 'SE-2027-0001',
            downPaymentPaise: 500000,
            annualRateBps: 1200,
            tenureMonths: 6,
            processingFeePaise: 0,
            method: 'FLAT_RATE',
            firstDueDate: '2027-01-15',
            roundToRupee: true,
            idempotencyKey: 'sale-idemp-001',
            customerConsentAccepted: true,
            kfsAccepted: true,
        });
        node_assert_1.strict.equal(saleRes.totalInterestPaise, 90000); // ₹900
        node_assert_1.strict.equal(saleRes.totalRepaymentPaise, 1590000); // ₹15,900
        node_assert_1.strict.equal(saleRes.regularInstallmentPaise, 265000); // ₹2,650
        // Retried sale with same idempotencyKey returns existing sale instead of duplicating
        const retrySale = await svc.createSaleAtomic(ownerAuth, {
            organizationId: ORG,
            branchId,
            customerId,
            deviceId,
            agreementNumber: 'SE-2027-0001',
            downPaymentPaise: 500000,
            annualRateBps: 1200,
            tenureMonths: 6,
            processingFeePaise: 0,
            method: 'FLAT_RATE',
            firstDueDate: '2027-01-15',
            idempotencyKey: 'sale-idemp-001',
            customerConsentAccepted: true,
            kfsAccepted: true,
        });
        node_assert_1.strict.equal(retrySale.agreementId, saleRes.agreementId);
        // Double-selling the same device with a new idempotencyKey must fail
        await node_assert_1.strict.rejects(svc.createSaleAtomic(ownerAuth, {
            organizationId: ORG,
            branchId,
            customerId,
            deviceId,
            agreementNumber: 'SE-2027-0002',
            downPaymentPaise: 500000,
            annualRateBps: 1200,
            tenureMonths: 6,
            processingFeePaise: 0,
            method: 'FLAT_RATE',
            firstDueDate: '2027-01-15',
            idempotencyKey: 'sale-idemp-002',
            customerConsentAccepted: true,
            kfsAccepted: true,
        }), /not available/);
        // Step 5 & 6: Customer invite QR (minimal PII) & single-use redemption
        const invite = await svc.createCustomerInvitation(ownerAuth, {
            organizationId: ORG,
            customerId,
            agreementId: saleRes.agreementId,
            ttlHours: 24,
        });
        node_assert_1.strict.equal(invite.qrPayload.includes('15900'), false);
        node_assert_1.strict.equal(invite.qrPayload.includes('Aarav'), false);
        await svc.redeemCustomerInvitation(customerAuth, {
            organizationId: ORG,
            inviteCode: invite.inviteCode,
            acceptedAgreementAndPrivacy: true,
        });
        // Reusing single-use invite must fail
        await node_assert_1.strict.rejects(svc.redeemCustomerInvitation(otherCustomerAuth, {
            organizationId: ORG,
            inviteCode: invite.inviteCode,
            acceptedAgreementAndPrivacy: true,
        }), /REDEEMED/);
        const agrAfterLink = store.snapshotDoc(`organizations/${ORG}/agreements/${saleRes.agreementId}`);
        node_assert_1.strict.equal(agrAfterLink?.outstandingPaise, 1590000);
        node_assert_1.strict.equal(agrAfterLink?.linkedUserId, customerAuth.uid);
        node_assert_1.strict.equal(agrAfterLink?.status, 'ACTIVE');
        // Cross-tenant & wrong-customer PDF access must fail
        await node_assert_1.strict.rejects(svc.generateDocumentPdf(otherCustomerAuth, {
            organizationId: ORG,
            agreementId: saleRes.agreementId,
            kind: 'EMI_AGREEMENT',
        }), /Active staff membership required/);
        await node_assert_1.strict.rejects(svc.generateDocumentPdf(otherOrgOwnerAuth, {
            organizationId: ORG,
            agreementId: saleRes.agreementId,
            kind: 'EMI_AGREEMENT',
        }), /Active staff membership required/);
        // Step 7 & 8: Admin records ₹100 partial payment -> balance ₹15,800
        const pay1 = await svc.recordPayment(ownerAuth, {
            organizationId: ORG,
            agreementId: saleRes.agreementId,
            amountPaise: 10000, // ₹100
            method: 'CASH',
            idempotencyKey: 'pay-001',
        });
        node_assert_1.strict.equal(pay1.newOutstandingPaise, 1580000); // ₹15,800
        node_assert_1.strict.equal(pay1.alreadyProcessed, false);
        // Duplicate payment submission with same idempotencyKey is safely skipped
        const pay1Dup = await svc.recordPayment(ownerAuth, {
            organizationId: ORG,
            agreementId: saleRes.agreementId,
            amountPaise: 10000,
            method: 'CASH',
            idempotencyKey: 'pay-001',
        });
        node_assert_1.strict.equal(pay1Dup.alreadyProcessed, true);
        node_assert_1.strict.equal(pay1Dup.newOutstandingPaise, 1580000);
        // Unverified online UPI payment must be blocked
        await node_assert_1.strict.rejects(svc.recordPayment(ownerAuth, {
            organizationId: ORG,
            agreementId: saleRes.agreementId,
            amountPaise: 10000,
            method: 'UPI_VERIFIED',
            idempotencyKey: 'pay-upi-unverified',
            providerVerified: false,
        }), /cannot be marked verified/);
        // Sales executive cannot reverse or record payments
        await node_assert_1.strict.rejects(svc.reversePayment(salesAuth, {
            organizationId: ORG,
            paymentId: pay1.paymentId,
            reason: 'Unauthorized attempt',
        }), /not permitted/);
        // Step 9 & 10: Admin reverses ₹100 payment -> balance restored to ₹15,900
        const rev = await svc.reversePayment(ownerAuth, {
            organizationId: ORG,
            paymentId: pay1.paymentId,
            reason: 'Cashier entered wrong receipt amount',
        });
        node_assert_1.strict.equal(rev.newOutstandingPaise, 1590000); // ₹15,900
        // Step 11: Audit history contains both PAYMENT_RECORDED and PAYMENT_REVERSED
        const logs = store.listDocs(`organizations/${ORG}/audit_logs`).map((d) => d.data.action);
        node_assert_1.strict.ok(logs.includes('PAYMENT_RECORDED'));
        node_assert_1.strict.ok(logs.includes('PAYMENT_REVERSED'));
        // Dispute pauses simulated financing provider record safely
        const dispute = await svc.createOrResolveDispute(customerAuth, {
            organizationId: ORG,
            agreementId: saleRes.agreementId,
            action: 'CREATE',
            reason: 'Verify balance after reversal',
        });
        const provDisputed = store.snapshotDoc(`organizations/${ORG}/financing_provider_records/prov_${saleRes.agreementId}`);
        node_assert_1.strict.equal(provDisputed?.enrollmentStatus, 'DISPUTE_PAUSED');
        node_assert_1.strict.equal(provDisputed?.mode, 'SIMULATED_ONLY');
        node_assert_1.strict.equal(provDisputed?.realRestrictionsEnabled, false);
        await svc.createOrResolveDispute(ownerAuth, {
            organizationId: ORG,
            agreementId: saleRes.agreementId,
            disputeId: dispute.disputeId,
            action: 'RESOLVE',
            resolutionNote: 'Confirmed ₹15,900 balance with customer',
        });
        // Step 12: Full fictional repayment completes the agreement & releases simulated status
        const finalPay = await svc.recordPayment(ownerAuth, {
            organizationId: ORG,
            agreementId: saleRes.agreementId,
            amountPaise: 1590000, // ₹15,900
            method: 'BANK_TRANSFER',
            referenceNumber: 'NEFT-2027-TEST-99',
            idempotencyKey: 'pay-final-001',
        });
        node_assert_1.strict.equal(finalPay.newOutstandingPaise, 0);
        node_assert_1.strict.equal(finalPay.agreementStatus, 'COMPLETED');
        const provReleased = store.snapshotDoc(`organizations/${ORG}/financing_provider_records/prov_${saleRes.agreementId}`);
        node_assert_1.strict.equal(provReleased?.enrollmentStatus, 'RELEASED');
        // Generate PDF completion certificate & validate PDF header
        const pdf = await svc.generateDocumentPdf(customerAuth, {
            organizationId: ORG,
            agreementId: saleRes.agreementId,
            kind: 'COMPLETION_CERTIFICATE',
        });
        node_assert_1.strict.ok(pdf.pdfBuffer.toString('utf8').startsWith('%PDF-1.4'));
        node_assert_1.strict.ok(pdf.pdfBuffer.toString('utf8').includes('COMPLETION CERTIFICATE'));
        node_assert_1.strict.ok(pdf.pdfBuffer.toString('utf8').includes('SE-2027-0001'));
    });
});
(0, node_test_1.describe)('Phase 2 Regression Suite — Scale Reversal, Auth, Invite Security, Disputes, PDF & EMI Edge Cases', () => {
    const ownerAuth = { uid: 'owner-p2', emailVerified: true, phoneNumber: '+919900000001' };
    const salesAuth = { uid: 'sales-p2', emailVerified: true, phoneNumber: '+919900000002' };
    const acctAuth = { uid: 'acct-p2', emailVerified: true, phoneNumber: '+919900000003' };
    const custAuth = { uid: 'cust-p2', emailVerified: true, phoneNumber: '+919800000011' };
    const intruderAuth = { uid: 'intruder-p2', emailVerified: true, phoneNumber: '+919700000099' };
    const otherOrgOwner = { uid: 'other-owner-p2', emailVerified: true, phoneNumber: '+919600000088' };
    const ORG = 'shivam-p2';
    const OTHER_ORG = 'rival-p2';
    async function seedOrgAndSale() {
        const store = new inMemoryStore_1.InMemoryTransactionalStore('2027-02-01T10:00:00.000Z');
        const svc = new services_1.EmiGuardBackendService(store);
        const { branchId } = await svc.createOrganization(ownerAuth, {
            organizationId: ORG,
            name: 'Shivam Electronics P2',
            gstin: '24ABCDE1234F1Z5',
            supportPhone: '+919900000001',
            supportEmail: 'support@shivam-p2.in',
            mainBranchName: 'Main Branch',
            mainBranchCode: 'MAIN',
            address: 'Surat, Gujarat',
        });
        await svc.createOrganization(otherOrgOwner, {
            organizationId: OTHER_ORG,
            name: 'Rival Shop',
            gstin: '',
            supportPhone: '+919600000088',
            supportEmail: 'rival@shop.in',
            mainBranchName: 'Rival Main',
            mainBranchCode: 'RM',
            address: 'Ahmedabad',
        });
        await svc.inviteOrUpdateStaff(ownerAuth, {
            organizationId: ORG,
            targetUid: salesAuth.uid,
            role: 'SALES_EXECUTIVE',
            branchIds: [branchId],
            status: 'ACTIVE',
            displayName: 'Sales Staff',
        });
        await svc.inviteOrUpdateStaff(ownerAuth, {
            organizationId: ORG,
            targetUid: acctAuth.uid,
            role: 'ACCOUNTANT',
            branchIds: [branchId],
            status: 'ACTIVE',
            displayName: 'Accountant Staff',
        });
        const { customerId } = await svc.createCustomer(salesAuth, {
            organizationId: ORG,
            branchId,
            fullName: 'Meera Shah',
            phone: '+919800000011',
            address: 'Ring Road, Surat',
            consentGiven: true,
        });
        const { deviceId } = await svc.registerProductAndDevice(ownerAuth, {
            organizationId: ORG,
            branchId,
            productId: 'prod-p2-phone',
            category: 'SMARTPHONE',
            brand: 'Samsung',
            modelName: 'Galaxy A55',
            purchasePricePaise: 1800000,
            sellingPricePaise: 2000000,
            imei1: '359988776655443',
        });
        const sale = await svc.createSaleAtomic(ownerAuth, {
            organizationId: ORG,
            branchId,
            customerId,
            deviceId,
            agreementNumber: 'SE-P2-0001',
            downPaymentPaise: 500000,
            annualRateBps: 1200,
            tenureMonths: 6,
            processingFeePaise: 0,
            method: 'FLAT_RATE',
            firstDueDate: '2027-03-01',
            roundToRupee: true,
            idempotencyKey: 'sale-p2-001',
            customerConsentAccepted: true,
            kfsAccepted: true,
        });
        return { store, svc, branchId, customerId, deviceId, sale };
    }
    (0, node_test_1.it)('ISS-001: reverses multi-installment & completed payment accurately with >200 allocations in store', async () => {
        const { store, svc, sale } = await seedOrgAndSale();
        // Seed 250 unrelated payment_allocations exceeding store.maxListLimit (200)
        await store.runTransaction(async (tx) => {
            for (let i = 0; i < 250; i++) {
                tx.set(`organizations/${ORG}/payment_allocations/zz_noise_${String(i).padStart(3, '0')}`, {
                    allocationId: `zz_noise_${i}`,
                    organizationId: ORG,
                    paymentId: `other_pay_${i % 20}`,
                    agreementId: `other_agr_${i % 10}`,
                    installmentId: `other_inst_${i % 6}`,
                    allocatedPaise: 10000,
                });
            }
        });
        // Multi-installment full payoff (₹15,900 -> spans all 6 installments -> marks agreement COMPLETED)
        const pay = await svc.recordPayment(acctAuth, {
            organizationId: ORG,
            agreementId: sale.agreementId,
            amountPaise: 1590000,
            method: 'BANK_TRANSFER',
            referenceNumber: 'NEFT-SCALE-1',
            idempotencyKey: 'pay-scale-001',
        });
        node_assert_1.strict.equal(pay.agreementStatus, 'COMPLETED');
        node_assert_1.strict.equal(pay.newOutstandingPaise, 0);
        const rev = await svc.reversePayment(acctAuth, {
            organizationId: ORG,
            paymentId: pay.paymentId,
            reason: 'Bank transfer bounced after clearing',
            idempotencyKey: 'rev-scale-001',
        });
        node_assert_1.strict.equal(rev.newOutstandingPaise, 1590000);
        node_assert_1.strict.equal(rev.alreadyProcessed, false);
        // Agreement reverted to ACTIVE and simulated provider reverted from RELEASED to ACTIVE
        const agrAfterRev = store.snapshotDoc(`organizations/${ORG}/agreements/${sale.agreementId}`);
        node_assert_1.strict.equal(agrAfterRev?.status, 'ACTIVE');
        node_assert_1.strict.equal(agrAfterRev?.totalPaidPaise, 0);
        const provAfterRev = store.snapshotDoc(`organizations/${ORG}/financing_provider_records/prov_${sale.agreementId}`);
        node_assert_1.strict.equal(provAfterRev?.enrollmentStatus, 'SIMULATED_ENROLLED');
        // Reversal retry with same idempotencyKey returns safely without double-reversing
        const revRetry = await svc.reversePayment(acctAuth, {
            organizationId: ORG,
            paymentId: pay.paymentId,
            reason: 'Bank transfer bounced after clearing',
            idempotencyKey: 'rev-scale-001',
        });
        node_assert_1.strict.equal(revRetry.alreadyProcessed, true);
        node_assert_1.strict.equal(revRetry.newOutstandingPaise, 1590000);
        // Legacy payment fallback (missing allocationIds on payment doc) uses bounded queryByField
        const legacyPay = await svc.recordPayment(acctAuth, {
            organizationId: ORG,
            agreementId: sale.agreementId,
            amountPaise: 265000,
            method: 'CASH',
            idempotencyKey: 'pay-legacy-001',
        });
        await store.runTransaction(async (tx) => {
            const p = await tx.get(`organizations/${ORG}/payments/${legacyPay.paymentId}`);
            if (p) {
                const copy = { ...p };
                delete copy.allocationIds;
                tx.set(`organizations/${ORG}/payments/${legacyPay.paymentId}`, copy);
            }
        });
        const legacyRev = await svc.reversePayment(ownerAuth, {
            organizationId: ORG,
            paymentId: legacyPay.paymentId,
            reason: 'Legacy fallback reversal verification',
        });
        node_assert_1.strict.equal(legacyRev.newOutstandingPaise, 1590000);
    });
    (0, node_test_1.it)('ISS-002: immediately blocks revoked staff from session validation, customer creation, payments, and reversals', async () => {
        const { svc, branchId, sale } = await seedOrgAndSale();
        const pay = await svc.recordPayment(acctAuth, {
            organizationId: ORG,
            agreementId: sale.agreementId,
            amountPaise: 10000,
            method: 'CASH',
            idempotencyKey: 'pay-before-revoke',
        });
        // Valid active staff session succeeds
        const valid = await svc.validateStaffSession(salesAuth, { organizationId: ORG });
        node_assert_1.strict.equal(valid.authorized, true);
        node_assert_1.strict.equal(valid.role, 'SALES_EXECUTIVE');
        // Owner revokes both sales and accountant
        await svc.inviteOrUpdateStaff(ownerAuth, {
            organizationId: ORG,
            targetUid: salesAuth.uid,
            role: 'SALES_EXECUTIVE',
            branchIds: [branchId],
            status: 'REVOKED',
            displayName: 'Sales Staff',
        });
        await svc.inviteOrUpdateStaff(ownerAuth, {
            organizationId: ORG,
            targetUid: acctAuth.uid,
            role: 'ACCOUNTANT',
            branchIds: [branchId],
            status: 'REVOKED',
            displayName: 'Accountant Staff',
        });
        await node_assert_1.strict.rejects(svc.validateStaffSession(salesAuth, { organizationId: ORG }), /revoked or inactive|Active staff membership required/i);
        await node_assert_1.strict.rejects(svc.createCustomer(salesAuth, {
            organizationId: ORG,
            branchId,
            fullName: 'Blocked Customer',
            phone: '+919988776655',
            address: 'Anywhere',
            consentGiven: true,
        }), /Active staff membership required/);
        await node_assert_1.strict.rejects(svc.recordPayment(acctAuth, {
            organizationId: ORG,
            agreementId: sale.agreementId,
            amountPaise: 5000,
            method: 'CASH',
            idempotencyKey: 'pay-after-revoke',
        }), /Active staff membership required/);
        await node_assert_1.strict.rejects(svc.reversePayment(acctAuth, {
            organizationId: ORG,
            paymentId: pay.paymentId,
            reason: 'Attempt after revocation',
        }), /Active staff membership required/);
    });
    (0, node_test_1.it)('ISS-003: assertVerifiedAuth rejects unauthenticated and unverified email accounts', () => {
        node_assert_1.strict.throws(() => (0, services_1.assertVerifiedAuth)(null), /Authentication required/);
        node_assert_1.strict.throws(() => (0, services_1.assertVerifiedAuth)({ uid: 'u1', emailVerified: false, phoneNumber: null }), /verified|verify/i);
        const verifiedPhone = (0, services_1.assertVerifiedAuth)({ uid: 'u2', emailVerified: false, phoneNumber: '+919876543210' });
        node_assert_1.strict.equal(verifiedPhone.uid, 'u2');
    });
    (0, node_test_1.it)('ISS-010 & QR Security: 128-bit entropy, hashed logs, cross-tenant/expired/revoked rejection, unsafe QR rejection, and persisted rate limiting', async () => {
        const { store, svc, customerId, sale } = await seedOrgAndSale();
        const inv = await svc.createCustomerInvitation(ownerAuth, {
            organizationId: ORG,
            customerId,
            agreementId: sale.agreementId,
        });
        node_assert_1.strict.match(inv.inviteCode, /^EG-[A-F0-9]{32}$/);
        // Verify raw invite code is never stored in DB or audit logs
        const inviteDocs = store.listDocs(`organizations/${ORG}/customer_invitations`);
        node_assert_1.strict.equal(inviteDocs.length, 1);
        node_assert_1.strict.equal(JSON.stringify(inviteDocs[0].data).includes(inv.inviteCode), false);
        const auditLogs = store.listDocs(`organizations/${ORG}/audit_logs`);
        node_assert_1.strict.equal(JSON.stringify(auditLogs).includes(inv.inviteCode), false);
        // QR parser safety checks
        node_assert_1.strict.equal((0, services_1.parseAndValidateQrInvitePayload)('emiguard://invite?org=shivam-p2&code=' + inv.inviteCode)?.inviteCode, inv.inviteCode);
        node_assert_1.strict.equal((0, services_1.parseAndValidateQrInvitePayload)('emiguard://invite?org=shivam-p2&code=EG-ABCDEF123456&android.app.extra.PROVISIONING_DEVICE_ADMIN=1'), null);
        node_assert_1.strict.equal((0, services_1.parseAndValidateQrInvitePayload)('emiguard://invite?org=shivam-p2&code=EG-ABCDEF123456&phone=9876543210'), null);
        node_assert_1.strict.equal((0, services_1.parseAndValidateQrInvitePayload)('emiguard://invite?org=%E0%A4%A&code=EG-ABCDEF123456'), null);
        // Cross-tenant redemption rejected
        await node_assert_1.strict.rejects(svc.redeemCustomerInvitation(custAuth, {
            organizationId: OTHER_ORG,
            inviteCode: inv.qrPayload,
            acceptedAgreementAndPrivacy: true,
        }), /different organization/i);
        // Revoked invite rejected
        await svc.revokeCustomerInvitation(ownerAuth, {
            organizationId: ORG,
            inviteHash: inv.inviteHash,
        });
        await node_assert_1.strict.rejects(svc.redeemCustomerInvitation(custAuth, {
            organizationId: ORG,
            inviteCode: inv.inviteCode,
            acceptedAgreementAndPrivacy: true,
        }), /REVOKED/);
        // Rate limiting persists failed attempts across aborted transactions and locks out on 6th attempt
        for (let i = 1; i <= 5; i++) {
            await node_assert_1.strict.rejects(svc.redeemCustomerInvitation(intruderAuth, {
                organizationId: ORG,
                inviteCode: `EG-${String(i).repeat(32).slice(0, 32)}`,
                acceptedAgreementAndPrivacy: true,
            }), /Invalid or unavailable invitation code/i);
        }
        await node_assert_1.strict.rejects(svc.redeemCustomerInvitation(intruderAuth, {
            organizationId: ORG,
            inviteCode: `EG-${'F'.repeat(32)}`,
            acceptedAgreementAndPrivacy: true,
        }), /Too many invalid invitation attempts/i);
    });
    (0, node_test_1.it)('ISS-018: enforces mandatory consent on customer/guarantor and strict multi-dispute lifecycle', async () => {
        const { store, svc, branchId, customerId, sale } = await seedOrgAndSale();
        await node_assert_1.strict.rejects(svc.createCustomer(salesAuth, {
            organizationId: ORG,
            branchId,
            fullName: 'No Consent',
            phone: '+919111222333',
            address: 'Surat',
            consentGiven: false,
        }), /consent is mandatory/i);
        await node_assert_1.strict.rejects(svc.addGuarantor(ownerAuth, {
            organizationId: ORG,
            customerId,
            fullName: 'Relative',
            phone: '+919222333444',
            relationship: 'Brother',
            consentCaptured: false,
        }), /guarantor consent is mandatory/i);
        const g = await svc.addGuarantor(ownerAuth, {
            organizationId: ORG,
            customerId,
            fullName: 'Relative',
            phone: '+919222333444',
            relationship: 'Brother',
            consentCaptured: true,
        });
        node_assert_1.strict.ok(g.guarantorId);
        // Link customer so they can raise disputes
        const inv = await svc.createCustomerInvitation(ownerAuth, {
            organizationId: ORG,
            customerId,
            agreementId: sale.agreementId,
        });
        await svc.redeemCustomerInvitation(custAuth, {
            organizationId: ORG,
            inviteCode: inv.inviteCode,
            acceptedAgreementAndPrivacy: true,
        });
        // Short reason & invalid action rejected
        await node_assert_1.strict.rejects(svc.createOrResolveDispute(custAuth, {
            organizationId: ORG,
            agreementId: sale.agreementId,
            action: 'CREATE',
            reason: 'bad',
        }), /min 5 chars/i);
        await node_assert_1.strict.rejects(svc.createOrResolveDispute(ownerAuth, {
            organizationId: ORG,
            agreementId: sale.agreementId,
            action: 'UNKNOWN',
            reason: 'Invalid action test',
        }), /CREATE or RESOLVE/i);
        // Two open disputes -> resolving only one keeps agreement DISPUTED
        const d1 = await svc.createOrResolveDispute(custAuth, {
            organizationId: ORG,
            agreementId: sale.agreementId,
            action: 'CREATE',
            reason: 'First billing concern',
        });
        const d2 = await svc.createOrResolveDispute(custAuth, {
            organizationId: ORG,
            agreementId: sale.agreementId,
            action: 'CREATE',
            reason: 'Second receipt concern',
        });
        node_assert_1.strict.equal(store.snapshotDoc(`organizations/${ORG}/agreements/${sale.agreementId}`)?.status, 'DISPUTED');
        // Wrong agreementId on resolve fails
        await node_assert_1.strict.rejects(svc.createOrResolveDispute(ownerAuth, {
            organizationId: ORG,
            agreementId: 'wrong-agreement-id',
            disputeId: d1.disputeId,
            action: 'RESOLVE',
            resolutionNote: 'Wrong agreement check',
        }), /Agreement not found|does not belong/);
        await svc.createOrResolveDispute(ownerAuth, {
            organizationId: ORG,
            agreementId: sale.agreementId,
            disputeId: d1.disputeId,
            action: 'RESOLVE',
            resolutionNote: 'Resolved first concern',
        });
        // Still DISPUTED because d2 is open
        node_assert_1.strict.equal(store.snapshotDoc(`organizations/${ORG}/agreements/${sale.agreementId}`)?.status, 'DISPUTED');
        // Double resolve rejected
        await node_assert_1.strict.rejects(svc.createOrResolveDispute(ownerAuth, {
            organizationId: ORG,
            agreementId: sale.agreementId,
            disputeId: d1.disputeId,
            action: 'RESOLVE',
            resolutionNote: 'Duplicate resolve',
        }), /already resolved/i);
        await svc.createOrResolveDispute(ownerAuth, {
            organizationId: ORG,
            agreementId: sale.agreementId,
            disputeId: d2.disputeId,
            action: 'RESOLVE',
            resolutionNote: 'Resolved second concern',
        });
        node_assert_1.strict.equal(store.snapshotDoc(`organizations/${ORG}/agreements/${sale.agreementId}`)?.status, 'ACTIVE');
    });
    (0, node_test_1.it)('ISS-016: generates valid multi-page PDF 1.4 without clipping 60-month schedules and enforces unified storage paths', () => {
        const schedule = (0, emiEngine_1.calculateEmiSchedule)({
            productPricePaise: 6000000,
            downPaymentPaise: 1000000,
            annualRateBps: 1400,
            tenureMonths: 60,
            processingFeePaise: 0,
            method: 'REDUCING_BALANCE',
            firstDueDate: '2027-01-31',
            roundToRupee: true,
        });
        const pdfBuf = (0, pdfGenerator_1.generateFinancialPdfBuffer)({
            kind: 'INSTALLMENT_SCHEDULE',
            shopName: 'Shivam Electronics',
            shopAddress: 'Station Road, Surat',
            supportPhone: '+919900000001',
            agreementNumber: 'SE-60M-0001',
            customerName: 'Vikram Desai',
            generatedAtIso: '2027-01-01T00:00:00.000Z',
            lines: [
                'Tenure: 60 Months',
                'Method: REDUCING_BALANCE',
                ...schedule.installments.map((i) => `#${i.installmentNumber} Due ${i.dueDate} Amt ${i.amountDuePaise}`),
            ],
        });
        const text = pdfBuf.toString('utf8');
        node_assert_1.strict.ok(text.startsWith('%PDF-1.4'));
        node_assert_1.strict.ok(text.includes('/Count 2') || text.includes('/Count 3'));
        node_assert_1.strict.ok(text.includes('#60 Due'));
        node_assert_1.strict.ok(text.includes('xref'));
        node_assert_1.strict.ok(text.includes('%%EOF'));
        const p = (0, pdfGenerator_1.buildDocumentStoragePath)('org-a', 'cust-1', 'SE-60M-0001', 'PAYMENT_RECEIPT', 'pay-9');
        node_assert_1.strict.equal(p.storagePath, 'organizations/org-a/customers/cust-1/documents/SE-60M-0001_payment_receipt_pay-9.pdf');
        node_assert_1.strict.equal(p.fileName, 'SE-60M-0001_payment_receipt_pay-9.pdf');
    });
    (0, node_test_1.it)('ISS-019 & Phase 2 Workflows: leap-year dates, negative rates, cross-org sale block, branch/doc/notification safeguards', async () => {
        node_assert_1.strict.equal((0, emiEngine_1.addMonthsIso)('2024-01-31', 1), '2024-02-29'); // leap year
        node_assert_1.strict.equal((0, emiEngine_1.addMonthsIso)('2025-01-31', 1), '2025-02-28'); // non-leap year
        node_assert_1.strict.throws(() => (0, emiEngine_1.calculateEmiSchedule)({
            productPricePaise: 2000000,
            downPaymentPaise: 500000,
            annualRateBps: -100,
            tenureMonths: 6,
            processingFeePaise: 0,
            method: 'FLAT_RATE',
            firstDueDate: '2027-01-15',
            roundToRupee: true,
        }), /between 0% and 60%/i);
        const { store, svc, customerId, deviceId } = await seedOrgAndSale();
        // Cross-org sale attempt rejected
        await node_assert_1.strict.rejects(svc.createSaleAtomic(otherOrgOwner, {
            organizationId: ORG,
            branchId: `${ORG}-main`,
            customerId,
            deviceId,
            agreementNumber: 'CROSS-ORG-01',
            downPaymentPaise: 500000,
            annualRateBps: 1200,
            tenureMonths: 6,
            processingFeePaise: 0,
            method: 'FLAT_RATE',
            firstDueDate: '2027-03-01',
            idempotencyKey: 'cross-sale-001',
            customerConsentAccepted: true,
            kfsAccepted: true,
        }), /Active staff membership required/);
        // Branch creation
        const b = await svc.createBranch(ownerAuth, {
            organizationId: ORG,
            branchId: 'surat-west',
            name: 'Surat West',
            code: 'SW',
            address: 'Adajan, Surat',
        });
        node_assert_1.strict.equal(b.branchId, 'surat-west');
        // Document path traversal rejected
        await node_assert_1.strict.rejects(svc.registerCustomerDocument(ownerAuth, {
            organizationId: ORG,
            customerId,
            documentType: 'KYC_ID',
            storagePath: `organizations/${ORG}/customers/${customerId}/../../other/evil.pdf`,
            contentType: 'application/pdf',
        }), /escapes customer tenant boundary/i);
        // Unlinked user cannot save notification preferences for this org
        await node_assert_1.strict.rejects(svc.saveNotificationPreferences(custAuth, {
            organizationId: ORG,
            upcomingReminders: false,
            dueTodayReminders: true,
            overdueReminders: true,
            paymentConfirmations: true,
            disputeUpdates: true,
            lockScreenSafeMode: true,
            fcmToken: 'raw-fcm-secret-token-value-123456',
        }), /No active tenant association/i);
        // Owner saves notification preferences hashing FCM token instead of storing raw token
        await svc.saveNotificationPreferences(ownerAuth, {
            organizationId: ORG,
            upcomingReminders: false,
            dueTodayReminders: true,
            overdueReminders: true,
            paymentConfirmations: true,
            disputeUpdates: true,
            lockScreenSafeMode: true,
            fcmToken: 'raw-fcm-secret-token-value-123456',
        });
        const prefDoc = store.snapshotDoc(`organizations/${ORG}/notification_preferences/${ownerAuth.uid}`);
        node_assert_1.strict.equal(prefDoc?.upcomingReminders, false);
        node_assert_1.strict.equal(JSON.stringify(prefDoc).includes('raw-fcm-secret-token-value-123456'), false);
        node_assert_1.strict.ok(typeof prefDoc?.fcmTokenHash === 'string' && /^[a-f0-9]{32}$/.test(prefDoc.fcmTokenHash));
    });
});
//# sourceMappingURL=emi-and-backend.test.js.map