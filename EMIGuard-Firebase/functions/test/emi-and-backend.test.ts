import { strict as assert } from 'node:assert';
import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { describe, it } from 'node:test';
import { addMonthsIso, allocatePaymentOldestFirst, calculateEmiSchedule } from '../src/emiEngine';
import { REAL_DEVICE_RESTRICTIONS_ENABLED } from '../src/financingProvider';
import { InMemoryTransactionalStore } from '../src/inMemoryStore';
import { buildDocumentStoragePath, generateFinancialPdfBuffer } from '../src/pdfGenerator';
import {
  assertVerifiedAuth,
  EmiGuardBackendService,
  parseAndValidateQrInvitePayload,
} from '../src/services';
import { AuthContext, InterestMethod, StoredInstallment } from '../src/types';

interface FixtureCase {
  id: string;
  productPricePaise: number;
  downPaymentPaise: number;
  annualRateBps: number;
  tenureMonths: number;
  processingFeePaise: number;
  method: InterestMethod;
  firstDueDate: string;
  roundToRupee: boolean;
  expectedPrincipalPaise: number;
  expectedTotalInterestPaise?: number;
  expectedTotalRepaymentPaise?: number;
  expectedRegularEmiPaise: number;
  expectedFinalEmiPaise?: number;
}

const fixturesPath = resolve(__dirname, '../../../shared/financial-test-fixtures.json');
const fixtures: { cases: FixtureCase[] } = JSON.parse(readFileSync(fixturesPath, 'utf8'));

describe('Shared Financial Test Fixtures (EMI Engine)', () => {
  for (const tc of fixtures.cases) {
    it(`matches fixture: ${tc.id}`, () => {
      const result = calculateEmiSchedule({
        productPricePaise: tc.productPricePaise,
        downPaymentPaise: tc.downPaymentPaise,
        annualRateBps: tc.annualRateBps,
        tenureMonths: tc.tenureMonths,
        processingFeePaise: tc.processingFeePaise,
        method: tc.method,
        firstDueDate: tc.firstDueDate,
        roundToRupee: tc.roundToRupee,
      });

      assert.equal(result.principalPaise, tc.expectedPrincipalPaise);
      if (tc.expectedTotalInterestPaise !== undefined) {
        assert.equal(result.totalInterestPaise, tc.expectedTotalInterestPaise);
      }
      if (tc.expectedTotalRepaymentPaise !== undefined) {
        assert.equal(result.totalRepaymentPaise, tc.expectedTotalRepaymentPaise);
      }
      assert.equal(result.regularInstallmentPaise, tc.expectedRegularEmiPaise);
      if (tc.expectedFinalEmiPaise !== undefined) {
        assert.equal(result.finalInstallmentPaise, tc.expectedFinalEmiPaise);
      }

      // Invariant: exact integer sum
      const sumDue = result.installments.reduce((s, i) => s + i.amountDuePaise, 0);
      const sumPrincipal = result.installments.reduce((s, i) => s + i.principalComponentPaise, 0);
      assert.equal(sumDue, result.totalRepaymentPaise);
      assert.equal(sumPrincipal, result.principalPaise);
      assert.equal(result.installments.at(-1)?.remainingPrincipalAfterPaise, 0);
    });
  }

  it('rejects overpayments exceeding total balance', () => {
    const installments: StoredInstallment[] = [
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
    assert.throws(() => allocatePaymentOldestFirst(installments, 300000, '2027-01-10'), /exceeds/);
  });
});

describe('Mandatory 12-Step End-to-End Acceptance Scenario & Security Safeguards', () => {
  const ownerAuth: AuthContext = { uid: 'owner-1', emailVerified: true, phoneNumber: '+919999000001' };
  const salesAuth: AuthContext = { uid: 'sales-1', emailVerified: true, phoneNumber: '+919999000002' };
  const customerAuth: AuthContext = { uid: 'cust-uid-1', emailVerified: false, phoneNumber: '+919876543210' };
  const otherCustomerAuth: AuthContext = { uid: 'cust-uid-2', emailVerified: false, phoneNumber: '+919811112222' };
  const otherOrgOwnerAuth: AuthContext = { uid: 'owner-other', emailVerified: true, phoneNumber: '+919777777777' };
  const ORG = 'shivam-electronics';

  it('executes complete ₹20,000 sale -> ₹100 partial payment -> reversal -> full completion', async () => {
    const store = new InMemoryTransactionalStore('2027-01-01T09:00:00.000Z');
    const svc = new EmiGuardBackendService(store);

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
    await assert.rejects(
      svc.createCustomer(salesAuth, {
        organizationId: ORG,
        branchId,
        fullName: 'Duplicate Person',
        phone: '+919876543210',
        address: 'Somewhere',
        consentGiven: true,
      }),
      /already registered/
    );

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
    await assert.rejects(
      svc.registerProductAndDevice(ownerAuth, {
        organizationId: ORG,
        branchId,
        productId: 'prod-phone-20k',
        category: 'Smartphone',
        brand: 'Redmi',
        modelName: 'Note 14 5G',
        purchasePricePaise: 1700000,
        sellingPricePaise: 2000000,
        imei1: '356789012345678',
      }),
      /Duplicate identifier/
    );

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

    assert.equal(saleRes.totalInterestPaise, 90000); // ₹900
    assert.equal(saleRes.totalRepaymentPaise, 1590000); // ₹15,900
    assert.equal(saleRes.regularInstallmentPaise, 265000); // ₹2,650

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
    assert.equal(retrySale.agreementId, saleRes.agreementId);

    // Double-selling the same device with a new idempotencyKey must fail
    await assert.rejects(
      svc.createSaleAtomic(ownerAuth, {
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
      }),
      /not available/
    );

    // Step 5 & 6: Customer invite QR (minimal PII) & single-use redemption
    const invite = await svc.createCustomerInvitation(ownerAuth, {
      organizationId: ORG,
      customerId,
      agreementId: saleRes.agreementId,
      ttlHours: 24,
    });
    assert.equal(invite.qrPayload.includes('15900'), false);
    assert.equal(invite.qrPayload.includes('Aarav'), false);

    await svc.redeemCustomerInvitation(customerAuth, {
      organizationId: ORG,
      inviteCode: invite.inviteCode,
      acceptedAgreementAndPrivacy: true,
    });

    // Reusing single-use invite must fail
    await assert.rejects(
      svc.redeemCustomerInvitation(otherCustomerAuth, {
        organizationId: ORG,
        inviteCode: invite.inviteCode,
        acceptedAgreementAndPrivacy: true,
      }),
      /REDEEMED/
    );

    const agrAfterLink = store.snapshotDoc(`organizations/${ORG}/agreements/${saleRes.agreementId}`);
    assert.equal(agrAfterLink?.outstandingPaise, 1590000);
    assert.equal(agrAfterLink?.linkedUserId, customerAuth.uid);
    assert.equal(agrAfterLink?.status, 'ACTIVE');

    // Cross-tenant & wrong-customer PDF access must fail
    await assert.rejects(
      svc.generateDocumentPdf(otherCustomerAuth, {
        organizationId: ORG,
        agreementId: saleRes.agreementId,
        kind: 'EMI_AGREEMENT',
      }),
      /Active staff membership required/
    );
    await assert.rejects(
      svc.generateDocumentPdf(otherOrgOwnerAuth, {
        organizationId: ORG,
        agreementId: saleRes.agreementId,
        kind: 'EMI_AGREEMENT',
      }),
      /Active staff membership required/
    );

    // Step 7 & 8: Admin records ₹100 partial payment -> balance ₹15,800
    const pay1 = await svc.recordPayment(ownerAuth, {
      organizationId: ORG,
      agreementId: saleRes.agreementId,
      amountPaise: 10000, // ₹100
      method: 'CASH',
      idempotencyKey: 'pay-001',
    });
    assert.equal(pay1.newOutstandingPaise, 1580000); // ₹15,800
    assert.equal(pay1.alreadyProcessed, false);

    // Duplicate payment submission with same idempotencyKey is safely skipped
    const pay1Dup = await svc.recordPayment(ownerAuth, {
      organizationId: ORG,
      agreementId: saleRes.agreementId,
      amountPaise: 10000,
      method: 'CASH',
      idempotencyKey: 'pay-001',
    });
    assert.equal(pay1Dup.alreadyProcessed, true);
    assert.equal(pay1Dup.newOutstandingPaise, 1580000);

    // Unverified online UPI payment must be blocked
    await assert.rejects(
      svc.recordPayment(ownerAuth, {
        organizationId: ORG,
        agreementId: saleRes.agreementId,
        amountPaise: 10000,
        method: 'UPI_VERIFIED',
        idempotencyKey: 'pay-upi-unverified',
        providerVerified: false,
      }),
      /cannot be marked verified/
    );

    // Sales executive cannot reverse or record payments
    await assert.rejects(
      svc.reversePayment(salesAuth, {
        organizationId: ORG,
        paymentId: pay1.paymentId,
        reason: 'Unauthorized attempt',
      }),
      /not permitted/
    );

    // Step 9 & 10: Admin reverses ₹100 payment -> balance restored to ₹15,900
    const rev = await svc.reversePayment(ownerAuth, {
      organizationId: ORG,
      paymentId: pay1.paymentId,
      reason: 'Cashier entered wrong receipt amount',
    });
    assert.equal(rev.newOutstandingPaise, 1590000); // ₹15,900

    // Step 11: Audit history contains both PAYMENT_RECORDED and PAYMENT_REVERSED
    const logs = store.listDocs(`organizations/${ORG}/audit_logs`).map((d) => d.data.action);
    assert.ok(logs.includes('PAYMENT_RECORDED'));
    assert.ok(logs.includes('PAYMENT_REVERSED'));

    // Dispute pauses simulated financing provider record safely
    const dispute = await svc.createOrResolveDispute(customerAuth, {
      organizationId: ORG,
      agreementId: saleRes.agreementId,
      action: 'CREATE',
      reason: 'Verify balance after reversal',
    });
    const provDisputed = store.snapshotDoc(
      `organizations/${ORG}/financing_provider_records/prov_${saleRes.agreementId}`
    );
    assert.equal(provDisputed?.enrollmentStatus, 'DISPUTE_PAUSED');
    assert.equal(provDisputed?.mode, 'SIMULATED_ONLY');
    assert.equal(provDisputed?.realRestrictionsEnabled, false);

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
    assert.equal(finalPay.newOutstandingPaise, 0);
    assert.equal(finalPay.agreementStatus, 'COMPLETED');

    const provReleased = store.snapshotDoc(
      `organizations/${ORG}/financing_provider_records/prov_${saleRes.agreementId}`
    );
    assert.equal(provReleased?.enrollmentStatus, 'RELEASED');

    // Generate PDF completion certificate & validate PDF header
    const pdf = await svc.generateDocumentPdf(customerAuth, {
      organizationId: ORG,
      agreementId: saleRes.agreementId,
      kind: 'COMPLETION_CERTIFICATE',
    });
    assert.ok(pdf.pdfBuffer.toString('utf8').startsWith('%PDF-1.4'));
    assert.ok(pdf.pdfBuffer.toString('utf8').includes('COMPLETION CERTIFICATE'));
    assert.ok(pdf.pdfBuffer.toString('utf8').includes('SE-2027-0001'));
  });
});

describe('Phase 2 Regression Suite — Scale Reversal, Auth, Invite Security, Disputes, PDF & EMI Edge Cases', () => {
  const ownerAuth: AuthContext = { uid: 'owner-p2', emailVerified: true, phoneNumber: '+919900000001' };
  const salesAuth: AuthContext = { uid: 'sales-p2', emailVerified: true, phoneNumber: '+919900000002' };
  const acctAuth: AuthContext = { uid: 'acct-p2', emailVerified: true, phoneNumber: '+919900000003' };
  const custAuth: AuthContext = { uid: 'cust-p2', emailVerified: true, phoneNumber: '+919800000011' };
  const intruderAuth: AuthContext = { uid: 'intruder-p2', emailVerified: true, phoneNumber: '+919700000099' };
  const otherOrgOwner: AuthContext = { uid: 'other-owner-p2', emailVerified: true, phoneNumber: '+919600000088' };
  const ORG = 'shivam-p2';
  const OTHER_ORG = 'rival-p2';

  async function seedOrgAndSale() {
    const store = new InMemoryTransactionalStore('2027-02-01T10:00:00.000Z');
    const svc = new EmiGuardBackendService(store);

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

  it('ISS-001: reverses multi-installment & completed payment accurately with >200 allocations in store', async () => {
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
    assert.equal(pay.agreementStatus, 'COMPLETED');
    assert.equal(pay.newOutstandingPaise, 0);

    const rev = await svc.reversePayment(acctAuth, {
      organizationId: ORG,
      paymentId: pay.paymentId,
      reason: 'Bank transfer bounced after clearing',
      idempotencyKey: 'rev-scale-001',
    });
    assert.equal(rev.newOutstandingPaise, 1590000);
    assert.equal(rev.alreadyProcessed, false);

    // Agreement reverted to ACTIVE and simulated provider reverted from RELEASED to ACTIVE
    const agrAfterRev = store.snapshotDoc(`organizations/${ORG}/agreements/${sale.agreementId}`);
    assert.equal(agrAfterRev?.status, 'ACTIVE');
    assert.equal(agrAfterRev?.totalPaidPaise, 0);
    const provAfterRev = store.snapshotDoc(`organizations/${ORG}/financing_provider_records/prov_${sale.agreementId}`);
    assert.equal(provAfterRev?.enrollmentStatus, 'SIMULATED_ENROLLED');

    // Reversal retry with same idempotencyKey returns safely without double-reversing
    const revRetry = await svc.reversePayment(acctAuth, {
      organizationId: ORG,
      paymentId: pay.paymentId,
      reason: 'Bank transfer bounced after clearing',
      idempotencyKey: 'rev-scale-001',
    });
    assert.equal(revRetry.alreadyProcessed, true);
    assert.equal(revRetry.newOutstandingPaise, 1590000);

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
    assert.equal(legacyRev.newOutstandingPaise, 1590000);
  });

  it('ISS-002: immediately blocks revoked staff from session validation, customer creation, payments, and reversals', async () => {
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
    assert.equal(valid.authorized, true);
    assert.equal(valid.role, 'SALES_EXECUTIVE');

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

    await assert.rejects(
      svc.validateStaffSession(salesAuth, { organizationId: ORG }),
      /revoked or inactive|Active staff membership required/i
    );
    await assert.rejects(
      svc.createCustomer(salesAuth, {
        organizationId: ORG,
        branchId,
        fullName: 'Blocked Customer',
        phone: '+919988776655',
        address: 'Anywhere',
        consentGiven: true,
      }),
      /Active staff membership required/
    );
    await assert.rejects(
      svc.recordPayment(acctAuth, {
        organizationId: ORG,
        agreementId: sale.agreementId,
        amountPaise: 5000,
        method: 'CASH',
        idempotencyKey: 'pay-after-revoke',
      }),
      /Active staff membership required/
    );
    await assert.rejects(
      svc.reversePayment(acctAuth, {
        organizationId: ORG,
        paymentId: pay.paymentId,
        reason: 'Attempt after revocation',
      }),
      /Active staff membership required/
    );
  });

  it('ISS-003: assertVerifiedAuth rejects unauthenticated and unverified email accounts', () => {
    assert.throws(() => assertVerifiedAuth(null), /Authentication required/);
    assert.throws(
      () => assertVerifiedAuth({ uid: 'u1', emailVerified: false, phoneNumber: null }),
      /verified|verify/i
    );
    const verifiedPhone = assertVerifiedAuth({ uid: 'u2', emailVerified: false, phoneNumber: '+919876543210' });
    assert.equal(verifiedPhone.uid, 'u2');
  });

  it('ISS-010 & QR Security: 128-bit entropy, hashed logs, cross-tenant/expired/revoked rejection, unsafe QR rejection, and persisted rate limiting', async () => {
    const { store, svc, customerId, sale } = await seedOrgAndSale();

    const inv = await svc.createCustomerInvitation(ownerAuth, {
      organizationId: ORG,
      customerId,
      agreementId: sale.agreementId,
    });
    assert.match(inv.inviteCode, /^EG-[A-F0-9]{32}$/);

    // Verify raw invite code is never stored in DB or audit logs
    const inviteDocs = store.listDocs(`organizations/${ORG}/customer_invitations`);
    assert.equal(inviteDocs.length, 1);
    assert.equal(JSON.stringify(inviteDocs[0].data).includes(inv.inviteCode), false);
    const auditLogs = store.listDocs(`organizations/${ORG}/audit_logs`);
    assert.equal(JSON.stringify(auditLogs).includes(inv.inviteCode), false);

    // QR parser safety checks
    assert.equal(parseAndValidateQrInvitePayload('emiguard://invite?org=shivam-p2&code=' + inv.inviteCode)?.inviteCode, inv.inviteCode);
    assert.equal(parseAndValidateQrInvitePayload('emiguard://invite?org=shivam-p2&code=EG-ABCDEF123456&android.app.extra.PROVISIONING_DEVICE_ADMIN=1'), null);
    assert.equal(parseAndValidateQrInvitePayload('emiguard://invite?org=shivam-p2&code=EG-ABCDEF123456&phone=9876543210'), null);
    assert.equal(parseAndValidateQrInvitePayload('emiguard://invite?org=%E0%A4%A&code=EG-ABCDEF123456'), null);

    // Cross-tenant redemption rejected
    await assert.rejects(
      svc.redeemCustomerInvitation(custAuth, {
        organizationId: OTHER_ORG,
        inviteCode: inv.qrPayload,
        acceptedAgreementAndPrivacy: true,
      }),
      /different organization/i
    );

    // Revoked invite rejected
    await svc.revokeCustomerInvitation(ownerAuth, {
      organizationId: ORG,
      inviteHash: inv.inviteHash,
    });
    await assert.rejects(
      svc.redeemCustomerInvitation(custAuth, {
        organizationId: ORG,
        inviteCode: inv.inviteCode,
        acceptedAgreementAndPrivacy: true,
      }),
      /REVOKED/
    );

    // Rate limiting persists failed attempts across aborted transactions and locks out on 6th attempt
    for (let i = 1; i <= 5; i++) {
      await assert.rejects(
        svc.redeemCustomerInvitation(intruderAuth, {
          organizationId: ORG,
          inviteCode: `EG-${String(i).repeat(32).slice(0, 32)}`,
          acceptedAgreementAndPrivacy: true,
        }),
        /Invalid or unavailable invitation code/i
      );
    }
    await assert.rejects(
      svc.redeemCustomerInvitation(intruderAuth, {
        organizationId: ORG,
        inviteCode: `EG-${'F'.repeat(32)}`,
        acceptedAgreementAndPrivacy: true,
      }),
      /Too many invalid invitation attempts/i
    );
  });

  it('ISS-018: enforces mandatory consent on customer/guarantor and strict multi-dispute lifecycle', async () => {
    const { store, svc, branchId, customerId, sale } = await seedOrgAndSale();

    await assert.rejects(
      svc.createCustomer(salesAuth, {
        organizationId: ORG,
        branchId,
        fullName: 'No Consent',
        phone: '+919111222333',
        address: 'Surat',
        consentGiven: false,
      }),
      /consent is mandatory/i
    );

    await assert.rejects(
      svc.addGuarantor(ownerAuth, {
        organizationId: ORG,
        customerId,
        fullName: 'Relative',
        phone: '+919222333444',
        relationship: 'Brother',
        consentCaptured: false,
      }),
      /guarantor consent is mandatory/i
    );

    const g = await svc.addGuarantor(ownerAuth, {
      organizationId: ORG,
      customerId,
      fullName: 'Relative',
      phone: '+919222333444',
      relationship: 'Brother',
      consentCaptured: true,
    });
    assert.ok(g.guarantorId);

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
    await assert.rejects(
      svc.createOrResolveDispute(custAuth, {
        organizationId: ORG,
        agreementId: sale.agreementId,
        action: 'CREATE',
        reason: 'bad',
      }),
      /min 5 chars/i
    );
    await assert.rejects(
      svc.createOrResolveDispute(ownerAuth, {
        organizationId: ORG,
        agreementId: sale.agreementId,
        action: 'UNKNOWN' as 'CREATE',
        reason: 'Invalid action test',
      }),
      /CREATE or RESOLVE/i
    );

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
    assert.equal(store.snapshotDoc(`organizations/${ORG}/agreements/${sale.agreementId}`)?.status, 'DISPUTED');

    // Wrong agreementId on resolve fails
    await assert.rejects(
      svc.createOrResolveDispute(ownerAuth, {
        organizationId: ORG,
        agreementId: 'wrong-agreement-id',
        disputeId: d1.disputeId,
        action: 'RESOLVE',
        resolutionNote: 'Wrong agreement check',
      }),
      /Agreement not found|does not belong/
    );

    await svc.createOrResolveDispute(ownerAuth, {
      organizationId: ORG,
      agreementId: sale.agreementId,
      disputeId: d1.disputeId,
      action: 'RESOLVE',
      resolutionNote: 'Resolved first concern',
    });
    // Still DISPUTED because d2 is open
    assert.equal(store.snapshotDoc(`organizations/${ORG}/agreements/${sale.agreementId}`)?.status, 'DISPUTED');

    // Double resolve rejected
    await assert.rejects(
      svc.createOrResolveDispute(ownerAuth, {
        organizationId: ORG,
        agreementId: sale.agreementId,
        disputeId: d1.disputeId,
        action: 'RESOLVE',
        resolutionNote: 'Duplicate resolve',
      }),
      /already resolved/i
    );

    await svc.createOrResolveDispute(ownerAuth, {
      organizationId: ORG,
      agreementId: sale.agreementId,
      disputeId: d2.disputeId,
      action: 'RESOLVE',
      resolutionNote: 'Resolved second concern',
    });
    assert.equal(store.snapshotDoc(`organizations/${ORG}/agreements/${sale.agreementId}`)?.status, 'ACTIVE');
  });

  it('ISS-016: generates valid multi-page PDF 1.4 without clipping 60-month schedules and enforces unified storage paths', () => {
    const schedule = calculateEmiSchedule({
      productPricePaise: 6000000,
      downPaymentPaise: 1000000,
      annualRateBps: 1400,
      tenureMonths: 60,
      processingFeePaise: 0,
      method: 'REDUCING_BALANCE',
      firstDueDate: '2027-01-31',
      roundToRupee: true,
    });
    const pdfBuf = generateFinancialPdfBuffer({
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
    assert.ok(text.startsWith('%PDF-1.4'));
    assert.ok(text.includes('/Count 2') || text.includes('/Count 3'));
    assert.ok(text.includes('#60 Due'));
    assert.ok(text.includes('xref'));
    assert.ok(text.includes('%%EOF'));

    const p = buildDocumentStoragePath('org-a', 'cust-1', 'SE-60M-0001', 'PAYMENT_RECEIPT', 'pay-9');
    assert.equal(
      p.storagePath,
      'organizations/org-a/customers/cust-1/documents/SE-60M-0001_payment_receipt_pay-9.pdf'
    );
    assert.equal(p.fileName, 'SE-60M-0001_payment_receipt_pay-9.pdf');
  });

  it('ISS-019 & Phase 2 Workflows: leap-year dates, negative rates, cross-org sale block, branch/doc/notification safeguards', async () => {
    assert.equal(addMonthsIso('2024-01-31', 1), '2024-02-29'); // leap year
    assert.equal(addMonthsIso('2025-01-31', 1), '2025-02-28'); // non-leap year

    assert.throws(
      () =>
        calculateEmiSchedule({
          productPricePaise: 2000000,
          downPaymentPaise: 500000,
          annualRateBps: -100,
          tenureMonths: 6,
          processingFeePaise: 0,
          method: 'FLAT_RATE',
          firstDueDate: '2027-01-15',
          roundToRupee: true,
        }),
      /between 0% and 60%/i
    );

    const { store, svc, customerId, deviceId } = await seedOrgAndSale();

    // Cross-org sale attempt rejected
    await assert.rejects(
      svc.createSaleAtomic(otherOrgOwner, {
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
      }),
      /Active staff membership required/
    );

    // Branch creation
    const b = await svc.createBranch(ownerAuth, {
      organizationId: ORG,
      branchId: 'surat-west',
      name: 'Surat West',
      code: 'SW',
      address: 'Adajan, Surat',
    });
    assert.equal(b.branchId, 'surat-west');

    // Document path traversal rejected
    await assert.rejects(
      svc.registerCustomerDocument(ownerAuth, {
        organizationId: ORG,
        customerId,
        documentType: 'KYC_ID',
        storagePath: `organizations/${ORG}/customers/${customerId}/../../other/evil.pdf`,
        contentType: 'application/pdf',
      }),
      /escapes customer tenant boundary/i
    );

    // Unlinked user cannot save notification preferences for this org
    await assert.rejects(
      svc.saveNotificationPreferences(custAuth, {
        organizationId: ORG,
        upcomingReminders: false,
        dueTodayReminders: true,
        overdueReminders: true,
        paymentConfirmations: true,
        disputeUpdates: true,
        lockScreenSafeMode: true,
        fcmToken: 'raw-fcm-secret-token-value-123456',
      }),
      /No active tenant association/i
    );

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
    assert.equal(prefDoc?.upcomingReminders, false);
    assert.equal(JSON.stringify(prefDoc).includes('raw-fcm-secret-token-value-123456'), false);
    assert.ok(typeof prefDoc?.fcmTokenHash === 'string' && /^[a-f0-9]{32}$/.test(prefDoc.fcmTokenHash));
  });
});

describe('Phase 3 Regression Suite — ISS-023 Strict Firestore Read-Before-Write Transactions', () => {
  it('InMemoryTransactionalStore throws immediately on get, list, or queryByField after any write', async () => {
    const store = new InMemoryTransactionalStore('2027-03-01T10:00:00.000Z');
    await store.runTransaction(async (tx) => {
      tx.set('organizations/o1/seed/doc1', { a: 1 });
    });

    // get after set
    await assert.rejects(
      store.runTransaction(async (tx) => {
        tx.set('organizations/o1/seed/doc2', { a: 2 });
        await tx.get('organizations/o1/seed/doc1');
      }),
      /Firestore transaction violation: get/
    );

    // list after update
    await assert.rejects(
      store.runTransaction(async (tx) => {
        tx.update('organizations/o1/seed/doc1', { a: 99 });
        await tx.list('organizations/o1/seed');
      }),
      /Firestore transaction violation: list/
    );

    // queryByField after delete
    await assert.rejects(
      store.runTransaction(async (tx) => {
        tx.delete('organizations/o1/seed/doc1');
        await tx.queryByField('organizations/o1/seed', 'a', 1);
      }),
      /Firestore transaction violation: queryByField/
    );

    // Verify failed transactions rolled back cleanly (doc1 untouched, doc2 absent)
    assert.equal(store.snapshotDoc('organizations/o1/seed/doc1')?.a, 1);
    assert.equal(store.snapshotDoc('organizations/o1/seed/doc2'), null);
  });

  it('executes every transactional Cloud Function path cleanly under strict read-before-write enforcement', async () => {
    const store = new InMemoryTransactionalStore('2027-03-01T08:00:00.000Z');
    const svc = new EmiGuardBackendService(store);
    const owner: AuthContext = { uid: 'p3-owner', emailVerified: true, phoneNumber: '+919900110001' };
    const sales: AuthContext = { uid: 'p3-sales', emailVerified: true, phoneNumber: '+919900110002' };
    const customer: AuthContext = { uid: 'p3-cust', emailVerified: false, phoneNumber: '+919800110003' };
    const orgId = 'shivam-p3';

    const { branchId } = await svc.createOrganization(owner, {
      organizationId: orgId,
      name: 'Shivam Electronics P3',
      gstin: '24AAAAA0000A1Z5',
      supportPhone: '+919900110001',
      supportEmail: 'help@shivam-p3.in',
      mainBranchName: 'Main',
      mainBranchCode: 'MN',
      address: 'Surat',
    });
    const branch2 = await svc.createBranch(owner, {
      organizationId: orgId,
      name: 'Katargam Branch',
      code: 'KT',
      address: 'Katargam, Surat',
    });
    assert.ok(branch2.branchId);

    await svc.inviteOrUpdateStaff(owner, {
      organizationId: orgId,
      targetUid: sales.uid,
      role: 'SALES_EXECUTIVE',
      branchIds: [branchId],
      status: 'ACTIVE',
      displayName: 'P3 Sales',
    });
    const session = await svc.validateStaffSession(sales, { organizationId: orgId });
    assert.equal(session.authorized, true);

    const { customerId } = await svc.createCustomer(sales, {
      organizationId: orgId,
      branchId,
      fullName: 'Kiran Joshi',
      phone: '+919800110003',
      address: 'Vesu, Surat',
      consentGiven: true,
    });
    const guar = await svc.addGuarantor(sales, {
      organizationId: orgId,
      customerId,
      fullName: 'Suresh Joshi',
      phone: '+919800110004',
      relationship: 'Father',
      consentCaptured: true,
    });
    const doc = await svc.registerCustomerDocument(sales, {
      organizationId: orgId,
      customerId,
      documentType: 'KYC_ID',
      storagePath: `organizations/${orgId}/customers/${customerId}/kyc/id_front.jpg`,
      contentType: 'image/jpeg',
    });
    assert.ok(doc.docId);

    // Register product + two devices (tests existingProduct read-before-write on both new & existing product)
    const dev1 = await svc.registerProductAndDevice(owner, {
      organizationId: orgId,
      branchId,
      productId: 'prod-p3-1',
      category: 'SMARTPHONE',
      brand: 'OnePlus',
      modelName: 'Nord CE 4',
      purchasePricePaise: 1900000,
      sellingPricePaise: 2400000,
      imei1: '351122334455667',
      imei2: '351122334455668',
    });
    const dev2 = await svc.registerProductAndDevice(owner, {
      organizationId: orgId,
      branchId,
      productId: 'prod-p3-1',
      category: 'SMARTPHONE',
      brand: 'OnePlus',
      modelName: 'Nord CE 4',
      purchasePricePaise: 1900000,
      sellingPricePaise: 2400000,
      serialNumber: 'OP-P3-SN-002',
    });
    assert.ok(dev2.deviceId);

    const sale = await svc.createSaleAtomic(owner, {
      organizationId: orgId,
      branchId,
      customerId,
      deviceId: dev1.deviceId,
      agreementNumber: 'SE-P3-0001',
      downPaymentPaise: 400000,
      annualRateBps: 1200,
      tenureMonths: 6,
      processingFeePaise: 0,
      method: 'FLAT_RATE',
      firstDueDate: '2027-04-01',
      roundToRupee: true,
      guarantorId: guar.guarantorId,
      idempotencyKey: 'p3-sale-001',
      customerConsentAccepted: true,
      kfsAccepted: true,
    });

    const inv1 = await svc.createCustomerInvitation(owner, {
      organizationId: orgId,
      customerId,
      agreementId: sale.agreementId,
    });
    await svc.revokeCustomerInvitation(owner, {
      organizationId: orgId,
      inviteHash: inv1.inviteHash,
    });
    const inv2 = await svc.createCustomerInvitation(owner, {
      organizationId: orgId,
      customerId,
      agreementId: sale.agreementId,
    });
    await svc.redeemCustomerInvitation(customer, {
      organizationId: orgId,
      inviteCode: inv2.qrPayload,
      acceptedAgreementAndPrivacy: true,
    });

    // Multi-installment payment & full reversal (touches multiple installments, disputes, customer, daily summary)
    const pay = await svc.recordPayment(owner, {
      organizationId: orgId,
      agreementId: sale.agreementId,
      amountPaise: 1200000,
      method: 'BANK_TRANSFER',
      referenceNumber: 'NEFT-P3-1',
      idempotencyKey: 'p3-pay-001',
    });
    assert.ok(pay.newOutstandingPaise > 0);

    const rev = await svc.reversePayment(owner, {
      organizationId: orgId,
      paymentId: pay.paymentId,
      reason: 'P3 strict tx multi-installment reversal check',
      idempotencyKey: 'p3-rev-001',
    });
    assert.equal(rev.newOutstandingPaise, sale.totalRepaymentPaise);

    // Open & resolve two disputes (exercises sibling dispute query before write)
    const d1 = await svc.createOrResolveDispute(customer, {
      organizationId: orgId,
      agreementId: sale.agreementId,
      action: 'CREATE',
      reason: 'Check schedule item 1',
    });
    const d2 = await svc.createOrResolveDispute(customer, {
      organizationId: orgId,
      agreementId: sale.agreementId,
      action: 'CREATE',
      reason: 'Check schedule item 2',
    });
    await svc.createOrResolveDispute(owner, {
      organizationId: orgId,
      agreementId: sale.agreementId,
      disputeId: d1.disputeId,
      action: 'RESOLVE',
      resolutionNote: 'Confirmed item 1 with customer',
    });
    await svc.createOrResolveDispute(owner, {
      organizationId: orgId,
      agreementId: sale.agreementId,
      disputeId: d2.disputeId,
      action: 'RESOLVE',
      resolutionNote: 'Confirmed item 2 with customer',
    });

    const pdf = await svc.generateDocumentPdf(customer, {
      organizationId: orgId,
      agreementId: sale.agreementId,
      kind: 'EMI_AGREEMENT',
    });
    assert.ok(pdf.pdfBuffer.toString('utf8').startsWith('%PDF-1.4'));

    await svc.saveNotificationPreferences(customer, {
      organizationId: orgId,
      upcomingReminders: true,
      dueTodayReminders: true,
      overdueReminders: true,
      paymentConfirmations: true,
      disputeUpdates: true,
      lockScreenSafeMode: true,
    });

    const compat = await svc.upsertCompatibilityEntry(owner, {
      entryId: 'samsung-a55-a15',
      organizationId: orgId,
      manufacturer: 'SAMSUNG',
      model: 'SM-A556E',
      androidVersion: '15',
      sdkInt: 35,
      firmwareVersion: 'A556EXXU1AYB1',
      supportedFeatures: [],
      enrollmentTest: 'UNTESTED',
      emergencyAccessTest: 'UNTESTED',
      restorationTest: 'UNTESTED',
      offlineRecoveryTest: 'UNTESTED',
      permanentReleaseTest: 'UNTESTED',
      compatibilityStatus: 'UNTESTED',
      authorizationVerified: false,
      authorizationSource: 'NONE',
      recommendedProvider: 'SIMULATED_DEV',
      lastTestedDate: null,
      appVersion: '1.0.0',
      evidenceSummary: 'P3 strict tx check',
      knownLimitations: [],
      updatedAt: store.nowIso(),
    });
    assert.equal(compat.entryId, 'samsung-a55-a15');

    const evalRes = await svc.evaluateDeviceCompatibility(sales, {
      organizationId: orgId,
      entryId: compat.entryId,
      report: {
        manufacturer: 'Samsung',
        brand: 'samsung',
        normalizedManufacturer: 'SAMSUNG',
        model: 'SM-A556E',
        sdkInt: 35,
        androidRelease: '15',
        firmwareVersion: 'A556EXXU1AYB1',
        supportsDeviceAdminFeature: true,
        supportsManagedUsersFeature: false,
        supportsOfficialDeviceLockApi: false,
        deviceLockServicePresent: false,
        officialFinancingAuthorized: false,
        oemProviderAuthorized: false,
        appVersion: '1.0.0',
        isOnline: true,
      },
      allowSimulatedProvider: true,
      isOrdinaryManagedTestDevice: false,
    });
    assert.equal(evalRes.allowedForAuthorizedFinancing, false);

    // Verify new KYC document types & strict MIME allowlist
    const guarDoc = await svc.registerCustomerDocument(sales, {
      organizationId: orgId,
      customerId,
      documentType: 'GUARANTOR_KYC',
      storagePath: `organizations/${orgId}/customers/${customerId}/guarantor_kyc/g_id.pdf`,
      contentType: 'application/pdf',
    });
    assert.ok(guarDoc.docId);

    const consentDoc = await svc.registerCustomerDocument(sales, {
      organizationId: orgId,
      customerId,
      documentType: 'CONSENT_EVIDENCE',
      storagePath: `organizations/${orgId}/customers/${customerId}/consent_evidence/signed_kfs.pdf`,
      contentType: 'application/pdf',
    });
    assert.ok(consentDoc.docId);

    await assert.rejects(
      svc.registerCustomerDocument(sales, {
        organizationId: orgId,
        customerId,
        documentType: 'KYC_ID',
        storagePath: `organizations/${orgId}/customers/${customerId}/kyc/payload.exe`,
        contentType: 'application/x-msdownload',
      }),
      /Unsupported document content type/i
    );
  });
});

describe('Phase 7 Financial Integrity & Edge-Case Verification Suite', () => {
  it('reconciles canonical ₹20,000 / ₹5,000 / ₹15,000 / 12% flat / 6m financing exactly', () => {
    const res = calculateEmiSchedule({
      productPricePaise: 2000000,
      downPaymentPaise: 500000,
      annualRateBps: 1200,
      tenureMonths: 6,
      processingFeePaise: 0,
      method: 'FLAT_RATE',
      firstDueDate: '2027-01-15',
      roundToRupee: true,
    });
    assert.equal(res.principalPaise, 1500000);
    assert.equal(res.totalInterestPaise, 90000);
    assert.equal(res.totalRepaymentPaise, 1590000);
    assert.equal(res.regularInstallmentPaise, 265000);
    assert.equal(res.finalInstallmentPaise, 265000);
    assert.equal(res.totalCostOfPurchasePaise, 2090000);
    assert.equal(res.installments.length, 6);
    assert.equal(
      res.installments.reduce((s, i) => s + i.amountDuePaise, 0),
      1590000
    );
    assert.equal(
      res.installments.reduce((s, i) => s + i.principalComponentPaise, 0),
      1500000
    );
    assert.equal(
      res.installments.reduce((s, i) => s + i.interestComponentPaise, 0),
      90000
    );
  });

  it('handles zero-interest financing and collapses 0 bps flat/reducing to ZERO_INTEREST', () => {
    const zeroExplicit = calculateEmiSchedule({
      productPricePaise: 1200000,
      downPaymentPaise: 200000,
      annualRateBps: 0,
      tenureMonths: 5,
      processingFeePaise: 0,
      method: 'ZERO_INTEREST',
      firstDueDate: '2027-01-10',
      roundToRupee: true,
    });
    assert.equal(zeroExplicit.method, 'ZERO_INTEREST');
    assert.equal(zeroExplicit.totalInterestPaise, 0);
    assert.equal(zeroExplicit.totalRepaymentPaise, 1000000);
    assert.equal(zeroExplicit.regularInstallmentPaise, 200000);

    const zeroFromFlat = calculateEmiSchedule({
      productPricePaise: 1000000,
      downPaymentPaise: 0,
      annualRateBps: 0,
      tenureMonths: 3,
      processingFeePaise: 25000,
      method: 'FLAT_RATE',
      firstDueDate: '2027-01-10',
      roundToRupee: true,
    });
    assert.equal(zeroFromFlat.method, 'ZERO_INTEREST');
    assert.equal(zeroFromFlat.totalInterestPaise, 0);
    assert.equal(zeroFromFlat.totalCostOfPurchasePaise, 1025000);
    assert.equal(
      zeroFromFlat.installments.reduce((s, i) => s + i.amountDuePaise, 0),
      1000000
    );
    assert.equal(zeroFromFlat.regularInstallmentPaise, 333300);
    assert.equal(zeroFromFlat.finalInstallmentPaise, 333400);
  });

  it('preserves exact paise sums with final-installment rounding adjustment (flat & reducing)', () => {
    for (const roundToRupee of [true, false]) {
      for (const method of ['FLAT_RATE', 'REDUCING_BALANCE'] as const) {
        const res = calculateEmiSchedule({
          productPricePaise: 1750000,
          downPaymentPaise: 250000,
          annualRateBps: 1350,
          tenureMonths: 7,
          processingFeePaise: 10000,
          method,
          firstDueDate: '2027-01-15',
          roundToRupee,
        });
        const sumDue = res.installments.reduce((s, i) => s + i.amountDuePaise, 0);
        const sumPrin = res.installments.reduce((s, i) => s + i.principalComponentPaise, 0);
        const sumInt = res.installments.reduce((s, i) => s + i.interestComponentPaise, 0);
        assert.equal(sumDue, res.totalRepaymentPaise);
        assert.equal(sumPrin, res.principalPaise);
        assert.equal(sumPrin + sumInt, res.totalRepaymentPaise);
        assert.equal(res.installments.at(-1)?.remainingPrincipalAfterPaise, 0);
      }
    }
  });

  it('rejects invalid financing inputs (rates, tenure, down payment, fee, NaN)', () => {
    const base = {
      productPricePaise: 2000000,
      downPaymentPaise: 500000,
      annualRateBps: 1200,
      tenureMonths: 6,
      processingFeePaise: 0,
      method: 'FLAT_RATE' as const,
      firstDueDate: '2027-01-15',
      roundToRupee: true,
    };

    assert.throws(() => calculateEmiSchedule({ ...base, annualRateBps: 6001 }), /0% and 60%/);
    assert.throws(() => calculateEmiSchedule({ ...base, annualRateBps: -1 }), /0% and 60%/);
    assert.throws(() => calculateEmiSchedule({ ...base, annualRateBps: Number.NaN }), /safe integer/);
    assert.throws(() => calculateEmiSchedule({ ...base, tenureMonths: 0 }), /1 and 60/);
    assert.throws(() => calculateEmiSchedule({ ...base, tenureMonths: -3 }), /1 and 60/);
    assert.throws(() => calculateEmiSchedule({ ...base, tenureMonths: 61 }), /1 and 60/);
    assert.throws(() => calculateEmiSchedule({ ...base, downPaymentPaise: 2000000 }), /Down payment/);
    assert.throws(() => calculateEmiSchedule({ ...base, downPaymentPaise: 2500000 }), /Down payment/);
    assert.throws(() => calculateEmiSchedule({ ...base, downPaymentPaise: -100 }), /Down payment/);
    assert.throws(() => calculateEmiSchedule({ ...base, productPricePaise: 0 }), /greater than zero/);
    assert.throws(() => calculateEmiSchedule({ ...base, processingFeePaise: -50 }), /negative/);
  });

  it('handles month-end clamping and leap year transitions accurately', () => {
    assert.equal(addMonthsIso('2027-01-31', 1), '2027-02-28');
    assert.equal(addMonthsIso('2027-01-31', 2), '2027-03-31');
    assert.equal(addMonthsIso('2027-01-31', 3), '2027-04-30');
    assert.equal(addMonthsIso('2028-01-31', 1), '2028-02-29'); // leap year
    assert.equal(addMonthsIso('2028-01-31', 2), '2028-03-31');
    assert.equal(addMonthsIso('2027-12-31', 2), '2028-02-29'); // crosses into leap year
  });

  it('validates zero/negative/NaN payment allocations, partial overdue, and advance multi-installment split', () => {
    const insts: StoredInstallment[] = [1, 2, 3].map((n) => ({
      installmentId: `i_${n}`,
      organizationId: 'org-t',
      agreementId: 'agr-t',
      linkedUserId: null,
      installmentNumber: n,
      dueDate: `2027-0${n}-10`,
      amountDuePaise: 100000,
      principalComponentPaise: 90000,
      interestComponentPaise: 10000,
      remainingPrincipalAfterPaise: (3 - n) * 90000,
      amountPaidPaise: 0,
      status: 'PENDING',
      paidAt: null,
    }));

    assert.throws(() => allocatePaymentOldestFirst(insts, 0, '2027-01-15'), /greater than zero/);
    assert.throws(() => allocatePaymentOldestFirst(insts, -500, '2027-01-15'), /greater than zero/);
    assert.throws(() => allocatePaymentOldestFirst(insts, Number.NaN, '2027-01-15'), /safe integer/);

    // Partial payment on an overdue installment keeps status OVERDUE
    const partialOverdue = allocatePaymentOldestFirst(insts, 40000, '2027-01-15');
    assert.equal(partialOverdue.allocations.length, 1);
    assert.equal(partialOverdue.allocations[0].newStatus, 'OVERDUE');
    assert.equal(partialOverdue.allocations[0].allocatedPaise, 40000);

    // Advance payment across 2.5 installments before due date
    const advance = allocatePaymentOldestFirst(insts, 250000, '2027-01-01');
    assert.equal(advance.allocations.length, 3);
    assert.equal(advance.allocations[0].newStatus, 'PAID');
    assert.equal(advance.allocations[1].newStatus, 'PAID');
    assert.equal(advance.allocations[2].newStatus, 'PARTIAL');
    assert.equal(advance.allocations[2].allocatedPaise, 50000);
    assert.equal(advance.remainingUnallocatedPaise, 0);
  });

  it('guarantees idempotent concurrent payment replay safety and excludes reversals from net daily summary', async () => {
    const store = new InMemoryTransactionalStore('2027-05-10T10:00:00.000Z');
    const svc = new EmiGuardBackendService(store);
    const owner: AuthContext = { uid: 'p7-owner', emailVerified: true, phoneNumber: '+919900770001' };
    const orgId = 'shivam-p7';

    const { branchId } = await svc.createOrganization(owner, {
      organizationId: orgId,
      name: 'Shivam P7',
      gstin: '',
      supportPhone: '+919900770001',
      supportEmail: 'p7@shivam.in',
      mainBranchName: 'Main',
      mainBranchCode: 'MN',
      address: 'Surat',
    });
    const { customerId } = await svc.createCustomer(owner, {
      organizationId: orgId,
      branchId,
      fullName: 'Dev Mehta',
      phone: '+919800770001',
      address: 'Surat',
      consentGiven: true,
    });
    const { deviceId } = await svc.registerProductAndDevice(owner, {
      organizationId: orgId,
      branchId,
      productId: 'prod-p7',
      category: 'SMARTPHONE',
      brand: 'Vivo',
      modelName: 'V40',
      purchasePricePaise: 1700000,
      sellingPricePaise: 2000000,
      imei1: '357700112233445',
    });
    const sale = await svc.createSaleAtomic(owner, {
      organizationId: orgId,
      branchId,
      customerId,
      deviceId,
      agreementNumber: 'SE-P7-0001',
      downPaymentPaise: 500000,
      annualRateBps: 1200,
      tenureMonths: 6,
      processingFeePaise: 0,
      method: 'FLAT_RATE',
      firstDueDate: '2027-06-10',
      roundToRupee: true,
      idempotencyKey: 'p7-sale-1',
      customerConsentAccepted: true,
      kfsAccepted: true,
    });

    // Fire 3 concurrent replays with identical idempotency key
    const replays = await Promise.all([
      svc.recordPayment(owner, {
        organizationId: orgId,
        agreementId: sale.agreementId,
        amountPaise: 265000,
        method: 'CASH',
        idempotencyKey: 'p7-replay-key',
      }),
      svc.recordPayment(owner, {
        organizationId: orgId,
        agreementId: sale.agreementId,
        amountPaise: 265000,
        method: 'CASH',
        idempotencyKey: 'p7-replay-key',
      }),
      svc.recordPayment(owner, {
        organizationId: orgId,
        agreementId: sale.agreementId,
        amountPaise: 265000,
        method: 'CASH',
        idempotencyKey: 'p7-replay-key',
      }),
    ]);

    const paymentIds = new Set(replays.map((r) => r.paymentId));
    assert.equal(paymentIds.size, 1);
    assert.equal(replays.filter((r) => !r.alreadyProcessed).length, 1);
    assert.equal(replays.filter((r) => r.alreadyProcessed).length, 2);

    const payDocs = store.listDocs(`organizations/${orgId}/payments`);
    assert.equal(payDocs.length, 1);

    const summaryBefore = store.snapshotDoc(`organizations/${orgId}/daily_collection_summaries/2027-05-10`);
    assert.equal(summaryBefore?.totalCollectedPaise, 265000);
    assert.equal(summaryBefore?.reversalPaise ?? 0, 0);

    // Reverse that payment -> net verified collection returns to 0 and reversalPaise tracks 265000
    await svc.reversePayment(owner, {
      organizationId: orgId,
      paymentId: replays[0].paymentId,
      reason: 'Duplicate cash slip correction',
      idempotencyKey: 'p7-rev-1',
    });

    const summaryAfter = store.snapshotDoc(`organizations/${orgId}/daily_collection_summaries/2027-05-10`);
    assert.equal(summaryAfter?.totalCollectedPaise, 0);
    assert.equal(summaryAfter?.reversalPaise, 265000);

    const agrFinal = store.snapshotDoc(`organizations/${orgId}/agreements/${sale.agreementId}`);
    assert.equal(agrFinal?.outstandingPaise, 1590000);
    assert.equal(agrFinal?.totalPaidPaise, 0);
  });

  it('executes exact P0 Shivam Electronics / Rahul Demo / Samsung Galaxy A55 lifecycle with expired & concurrent QR security and cross-day reversal', async () => {
    const store = new InMemoryTransactionalStore('2027-06-01T09:00:00.000Z');
    const svc = new EmiGuardBackendService(store);
    const adminAuth: AuthContext = { uid: 'p0-admin', emailVerified: true, phoneNumber: '+919900880001' };
    const rahulAuth: AuthContext = { uid: 'p0-rahul', emailVerified: true, phoneNumber: '+919800880001' };
    const rivalCustAuth: AuthContext = { uid: 'p0-other-cust', emailVerified: true, phoneNumber: '+919800880002' };
    const ORG = 'shivam-electronics';

    const { branchId } = await svc.createOrganization(adminAuth, {
      organizationId: ORG,
      name: 'Shivam Electronics',
      gstin: '24ABCDE1234F1Z5',
      supportPhone: '+919900880001',
      supportEmail: 'support@shivamelectronics.in',
      mainBranchName: 'Main Showroom',
      mainBranchCode: 'MAIN',
      address: 'Surat, Gujarat',
    });

    const { customerId } = await svc.createCustomer(adminAuth, {
      organizationId: ORG,
      branchId,
      fullName: 'Rahul Demo',
      phone: '+919800880001',
      address: 'Ring Road, Surat',
      consentGiven: true,
    });

    const { deviceId } = await svc.registerProductAndDevice(adminAuth, {
      organizationId: ORG,
      branchId,
      productId: 'prod-samsung-a55',
      category: 'SMARTPHONE',
      brand: 'Samsung',
      modelName: 'Galaxy A55',
      purchasePricePaise: 1750000,
      sellingPricePaise: 2000000,
      imei1: '358899001122334',
    });

    const sale = await svc.createSaleAtomic(adminAuth, {
      organizationId: ORG,
      branchId,
      customerId,
      deviceId,
      agreementNumber: 'SE-A55-0001',
      downPaymentPaise: 500000,
      annualRateBps: 1200,
      tenureMonths: 6,
      processingFeePaise: 0,
      method: 'FLAT_RATE',
      firstDueDate: '2027-07-01',
      roundToRupee: true,
      idempotencyKey: 'p0-rahul-sale-1',
      customerConsentAccepted: true,
      kfsAccepted: true,
    });

    // Exact acceptance numbers
    assert.equal(sale.totalInterestPaise, 90000);     // ₹900
    assert.equal(sale.totalRepaymentPaise, 1590000);  // ₹15,900
    assert.equal(sale.regularInstallmentPaise, 265000); // ₹2,650
    const savedAgr = store.snapshotDoc(`organizations/${ORG}/agreements/${sale.agreementId}`);
    assert.equal(savedAgr?.principalPaise, 1500000);  // ₹15,000
    assert.equal(
      ((savedAgr?.downPaymentPaise as number) ?? 0) +
        ((savedAgr?.totalRepaymentPaise as number) ?? 0) +
        ((savedAgr?.processingFeePaise as number) ?? 0),
      2090000
    ); // ₹20,900 incl. down payment
    assert.equal(savedAgr?.linkedUserId, null); // Account linking pending until QR redeemed

    // Expired invitation test (TTL = 1 hour, advance clock by 2 hours)
    const expInvite = await svc.createCustomerInvitation(adminAuth, {
      organizationId: ORG,
      customerId,
      agreementId: sale.agreementId,
      ttlHours: 1,
    });
    store.setClock('2027-06-01T11:30:00.000Z');
    await assert.rejects(
      svc.redeemCustomerInvitation(rahulAuth, {
        organizationId: ORG,
        inviteCode: expInvite.qrPayload,
        acceptedAgreementAndPrivacy: true,
      }),
      /expired/i
    );

    // Valid invite redeemed concurrently by Rahul and another customer -> strictly 1 wins
    const liveInvite = await svc.createCustomerInvitation(adminAuth, {
      organizationId: ORG,
      customerId,
      agreementId: sale.agreementId,
      ttlHours: 24,
    });
    const race = await Promise.allSettled([
      svc.redeemCustomerInvitation(rahulAuth, {
        organizationId: ORG,
        inviteCode: liveInvite.qrPayload,
        acceptedAgreementAndPrivacy: true,
      }),
      svc.redeemCustomerInvitation(rivalCustAuth, {
        organizationId: ORG,
        inviteCode: liveInvite.qrPayload,
        acceptedAgreementAndPrivacy: true,
      }),
    ]);
    assert.equal(race.filter((r) => r.status === 'fulfilled').length, 1);
    assert.equal(race.filter((r) => r.status === 'rejected').length, 1);

    // Verify account linking is recorded separately from authorized financing enrollment
    const linkedAgr = store.snapshotDoc(`organizations/${ORG}/agreements/${sale.agreementId}`);
    assert.ok(typeof linkedAgr?.linkedUserId === 'string');
    const prov = store.snapshotDoc(`organizations/${ORG}/financing_provider_records/prov_${sale.agreementId}`);
    assert.equal(prov?.mode, 'SIMULATED_ONLY');
    assert.equal(prov?.realRestrictionsEnabled, false);

    // Unauthorized customer mutation blocked
    await assert.rejects(
      svc.recordPayment(rahulAuth, {
        organizationId: ORG,
        agreementId: sale.agreementId,
        amountPaise: 265000,
        method: 'CASH',
        idempotencyKey: 'unauth-cust-pay',
      }),
      /Active staff membership required/
    );

    // Day 1 partial payment (₹2,650)
    store.setClock('2027-06-02T10:00:00.000Z');
    const p1 = await svc.recordPayment(adminAuth, {
      organizationId: ORG,
      agreementId: sale.agreementId,
      amountPaise: 265000,
      method: 'CASH',
      idempotencyKey: 'p0-pay-1',
    });
    assert.equal(p1.newOutstandingPaise, 1325000); // ₹13,250

    // Day 2 cross-day reversal decrements Day 1 totalCollectedPaise & logs Day 2 reversalPaise
    store.setClock('2027-06-03T10:00:00.000Z');
    await svc.reversePayment(adminAuth, {
      organizationId: ORG,
      paymentId: p1.paymentId,
      reason: 'Cross-day cash slip adjustment',
      idempotencyKey: 'p0-rev-1',
    });
    const day1Summary = store.snapshotDoc(`organizations/${ORG}/daily_collection_summaries/2027-06-02`);
    const day2Summary = store.snapshotDoc(`organizations/${ORG}/daily_collection_summaries/2027-06-03`);
    assert.equal(day1Summary?.totalCollectedPaise, 0);
    assert.equal(day1Summary?.paymentCount, 0);
    assert.equal(day2Summary?.reversalPaise, 265000);

    // Final full repayment completes agreement and releases simulated provider status
    const finalPay = await svc.recordPayment(adminAuth, {
      organizationId: ORG,
      agreementId: sale.agreementId,
      amountPaise: 1590000,
      method: 'BANK_TRANSFER',
      referenceNumber: 'NEFT-A55-FINAL',
      idempotencyKey: 'p0-pay-final',
    });
    assert.equal(finalPay.newOutstandingPaise, 0);
    assert.equal(finalPay.agreementStatus, 'COMPLETED');
    const releasedProv = store.snapshotDoc(`organizations/${ORG}/financing_provider_records/prov_${sale.agreementId}`);
    assert.equal(releasedProv?.enrollmentStatus, 'RELEASED');
    assert.equal(releasedProv?.realRestrictionsEnabled, false);
  });
});

describe('P0 Onboarding Bootstrap & Staff Invitation Security Suite', () => {
  it('supports brand-new owner onboarding -> idempotent retry -> duplicate block -> staff invite lifecycle -> revocation', async () => {
    const store = new InMemoryTransactionalStore();
    store.setClock('2027-07-01T09:00:00.000Z');
    const svc = new EmiGuardBackendService(store);

    const newOwner: AuthContext = {
      uid: 'uid-new-owner-1',
      emailVerified: true,
      phoneNumber: '+919900011122',
      email: 'owner@patelmobiles.example',
      displayName: 'Amit Patel',
    };
    const otherUser: AuthContext = {
      uid: 'uid-other-user',
      emailVerified: true,
      phoneNumber: '+919900033344',
      email: 'stranger@other.example',
      displayName: 'Other User',
    };
    const invitedStaff: AuthContext = {
      uid: 'uid-sales-invitee',
      emailVerified: true,
      phoneNumber: null,
      email: 'sales@patelmobiles.example',
      displayName: 'Neha Sales',
    };
    const unverifiedUser: AuthContext = {
      uid: 'uid-unverified',
      emailVerified: false,
      phoneNumber: null,
      email: 'unverified@example.com',
    };

    // 1. Unverified user rejected immediately
    await assert.rejects(
      svc.getOnboardingStatus(unverifiedUser),
      /Verified email or phone number required/
    );

    // 2. Brand-new verified owner requires shop setup (no deadlock)
    const before = await svc.getOnboardingStatus(newOwner);
    assert.equal(before.requiresShopSetup, true);
    assert.equal(before.activeOrganizations.length, 0);

    // 3. Invalid PIN code rejected
    await assert.rejects(
      svc.createOrganization(newOwner, {
        organizationId: 'patel-mobiles',
        name: 'Patel Mobiles',
        ownerName: 'Amit Patel',
        supportPhone: '+919900011122',
        supportEmail: 'owner@patelmobiles.example',
        mainBranchName: 'Main Showroom',
        mainBranchCode: 'MAIN',
        address: 'Station Road',
        city: 'Surat',
        state: 'Gujarat',
        pinCode: '3950',
        idempotencyKey: 'org-key-1',
      }),
      /PIN code must be exactly 6 digits/
    );

    // 4. Atomic shop creation + OWNER membership + user_staff_links
    const created = await svc.createOrganization(newOwner, {
      organizationId: 'patel-mobiles',
      name: 'Patel Mobiles',
      ownerName: 'Amit Patel',
      gstin: '24AAAAA0000A1Z5',
      supportPhone: '+919900011122',
      supportEmail: 'owner@patelmobiles.example',
      mainBranchName: 'Main Showroom',
      mainBranchCode: 'MAIN',
      address: 'Station Road',
      city: 'Surat',
      state: 'Gujarat',
      pinCode: '395003',
      upiId: 'patelmobiles@upi',
      idempotencyKey: 'org-key-1',
    });
    assert.equal(created.organizationId, 'patel-mobiles');
    assert.equal(created.branchId, 'patel-mobiles-main');
    assert.equal(created.role, 'OWNER');
    assert.equal(created.alreadyCreated, false);

    // 5. Idempotent retry returns same OWNER org without error
    const retry = await svc.createOrganization(newOwner, {
      organizationId: 'patel-mobiles',
      name: 'Patel Mobiles',
      ownerName: 'Amit Patel',
      supportPhone: '+919900011122',
      supportEmail: 'owner@patelmobiles.example',
      mainBranchName: 'Main Showroom',
      mainBranchCode: 'MAIN',
      address: 'Station Road',
      idempotencyKey: 'org-key-1',
    });
    assert.equal(retry.alreadyCreated, true);

    // 6. Another user CANNOT hijack or recreate the same org ID
    await assert.rejects(
      svc.createOrganization(otherUser, {
        organizationId: 'patel-mobiles',
        name: 'Fake Patel Mobiles',
        supportPhone: '+919900033344',
        supportEmail: 'stranger@other.example',
        mainBranchName: 'Fake',
        mainBranchCode: 'FAKE',
        address: 'Nowhere',
      }),
      /already exists/
    );

    // 7. Onboarding status now discovers the newly created org cleanly
    const after = await svc.getOnboardingStatus(newOwner);
    assert.equal(after.requiresShopSetup, false);
    assert.equal(after.activeOrganizations.length, 1);
    assert.equal(after.activeOrganizations[0].role, 'OWNER');

    // 8. Owner cannot invite OWNER or PLATFORM_ADMIN via invite token
    await assert.rejects(
      svc.createStaffInvitation(newOwner, {
        organizationId: 'patel-mobiles',
        role: 'OWNER',
        branchIds: ['patel-mobiles-main'],
      }),
      /cannot be assigned via staff invitation/
    );

    // 9. Owner cannot escalate someone to PLATFORM_ADMIN
    await assert.rejects(
      svc.inviteOrUpdateStaff(newOwner, {
        organizationId: 'patel-mobiles',
        targetUid: otherUser.uid,
        role: 'PLATFORM_ADMIN',
        branchIds: ['patel-mobiles-main'],
        status: 'ACTIVE',
        displayName: 'Hack',
      }),
      /PLATFORM_ADMIN/
    );

    // 10. Create email-bound staff invitation (48h TTL)
    const invite = await svc.createStaffInvitation(newOwner, {
      organizationId: 'patel-mobiles',
      role: 'SALES_EXECUTIVE',
      branchIds: ['patel-mobiles-main'],
      intendedEmail: 'sales@patelmobiles.example',
      displayName: 'Neha Sales',
      ttlHours: 48,
    });
    assert.match(invite.inviteCode, /^ST-[A-F0-9]{32}$/);

    // 11. Wrong email rejected
    await assert.rejects(
      svc.acceptStaffInvitation(otherUser, {
        organizationId: 'patel-mobiles',
        inviteCode: invite.inviteCode,
      }),
      /restricted to another email/
    );

    // 12. Wrong organization rejected (cross-tenant)
    await assert.rejects(
      svc.acceptStaffInvitation(invitedStaff, {
        organizationId: 'other-org',
        inviteCode: invite.qrPayload,
      }),
      /different organization/
    );

    // 13. Valid staff accepts invite via QR payload -> becomes ACTIVE
    const accepted = await svc.acceptStaffInvitation(invitedStaff, {
      organizationId: 'patel-mobiles',
      inviteCode: invite.qrPayload,
    });
    assert.equal(accepted.role, 'SALES_EXECUTIVE');
    const staffStatus = await svc.getOnboardingStatus(invitedStaff);
    assert.equal(staffStatus.requiresShopSetup, false);
    assert.equal(staffStatus.activeOrganizations[0].organizationId, 'patel-mobiles');

    // 14. Duplicate redemption rejected
    await assert.rejects(
      svc.acceptStaffInvitation(invitedStaff, {
        organizationId: 'patel-mobiles',
        inviteCode: invite.inviteCode,
      }),
      /REDEEMED/
    );

    // 15. Expired invite rejected
    const expInv = await svc.createStaffInvitation(newOwner, {
      organizationId: 'patel-mobiles',
      role: 'ACCOUNTANT',
      branchIds: ['patel-mobiles-main'],
      ttlHours: 1,
    });
    store.setClock('2027-07-02T00:00:00.000Z');
    await assert.rejects(
      svc.acceptStaffInvitation(otherUser, {
        organizationId: 'patel-mobiles',
        inviteCode: expInv.inviteCode,
      }),
      /expired/
    );

    // 16. Revoked invite rejected
    const revInv = await svc.createStaffInvitation(newOwner, {
      organizationId: 'patel-mobiles',
      role: 'AUDITOR',
      branchIds: ['patel-mobiles-main'],
      ttlHours: 24,
    });
    await svc.revokeStaffInvitation(newOwner, {
      organizationId: 'patel-mobiles',
      inviteHash: revInv.inviteHash,
    });
    await assert.rejects(
      svc.acceptStaffInvitation(otherUser, {
        organizationId: 'patel-mobiles',
        inviteCode: revInv.inviteCode,
      }),
      /REVOKED/
    );

    // 17. Revoking active staff updates user_staff_links and surfaces in revokedOrganizationIds
    await svc.inviteOrUpdateStaff(newOwner, {
      organizationId: 'patel-mobiles',
      targetUid: invitedStaff.uid,
      role: 'SALES_EXECUTIVE',
      branchIds: ['patel-mobiles-main'],
      status: 'REVOKED',
      displayName: 'Neha Sales',
    });
    const afterRevoke = await svc.getOnboardingStatus(invitedStaff);
    assert.equal(afterRevoke.requiresShopSetup, true);
    assert.deepEqual(afterRevoke.revokedOrganizationIds, ['patel-mobiles']);
    await assert.rejects(
      svc.validateStaffSession(invitedStaff, { organizationId: 'patel-mobiles' }),
      /revoked or inactive/
    );
  });
});

describe('Post-Merge Validation & Launch Completion Regression Suite', () => {
  it('completes phone-only customer lifecycle (no email) through ₹20k EMI, QR redemption, ₹100 payment, reversal, duplicate/concurrent/unauthorized guards, and final payoff', async () => {
    assert.equal(REAL_DEVICE_RESTRICTIONS_ENABLED, false);

    const store = new InMemoryTransactionalStore('2027-08-15T10:00:00.000Z');
    const svc = new EmiGuardBackendService(store);

    const ownerAuth: AuthContext = {
      uid: 'pm-owner',
      email: 'owner@meridianmobiles.in',
      emailVerified: true,
      phoneNumber: '+919900123401',
    };
    const phoneOnlyCustomerAuth: AuthContext = {
      uid: 'pm-cust-phone-only',
      emailVerified: false,
      phoneNumber: '+919800123402',
    };
    const unauthorizedAuth: AuthContext = {
      uid: 'pm-stranger',
      email: 'stranger@example.com',
      emailVerified: true,
      phoneNumber: '+919700123403',
    };
    const orgId = 'meridian-mobiles';

    // 1. Owner registers shop and main branch, then adds a secondary branch
    const { branchId: mainBranchId } = await svc.createOrganization(ownerAuth, {
      organizationId: orgId,
      name: 'Meridian Mobiles',
      gstin: '24BBBBB1111B1Z2',
      supportPhone: '+919900123401',
      supportEmail: 'owner@meridianmobiles.in',
      mainBranchName: 'City Center',
      mainBranchCode: 'CC',
      address: 'CG Road, Ahmedabad',
    });
    const secondBranch = await svc.createBranch(ownerAuth, {
      organizationId: orgId,
      name: 'Navrangpura',
      code: 'NV',
      address: 'Navrangpura, Ahmedabad',
    });
    assert.ok(secondBranch.branchId);

    // 2. Register customer WITHOUT email (explicit consent required)
    const { customerId } = await svc.createCustomer(ownerAuth, {
      organizationId: orgId,
      branchId: mainBranchId,
      fullName: 'Aarav Patel',
      phone: '+919800123402',
      email: '',
      address: 'Navrangpura, Ahmedabad',
      consentGiven: true,
    });
    const storedCustomer = store.snapshotDoc(`organizations/${orgId}/customers/${customerId}`);
    assert.equal(storedCustomer?.email, '');
    assert.equal(storedCustomer?.linkedUserId, null);

    // 3. Register dual-IMEI smartphone (valid Luhn IMEIs) and block duplicate IMEI2 reuse
    const { deviceId } = await svc.registerProductAndDevice(ownerAuth, {
      organizationId: orgId,
      branchId: mainBranchId,
      productId: 'prod-pm-a55',
      category: 'SMARTPHONE',
      brand: 'Samsung',
      modelName: 'Galaxy A55',
      purchasePricePaise: 1750000,
      sellingPricePaise: 2000000,
      imei1: '356938035643809',
      imei2: '490154203237518',
    });
    await assert.rejects(
      svc.registerProductAndDevice(ownerAuth, {
        organizationId: orgId,
        branchId: mainBranchId,
        productId: 'prod-pm-a55',
        category: 'SMARTPHONE',
        brand: 'Samsung',
        modelName: 'Galaxy A55',
        purchasePricePaise: 1750000,
        sellingPricePaise: 2000000,
        imei1: '490154203237518',
      }),
      /Duplicate identifier/i
    );

    // 4. Create canonical ₹20,000 / ₹5,000 / 12% flat / 6m / ₹0 fee EMI agreement
    const sale = await svc.createSaleAtomic(ownerAuth, {
      organizationId: orgId,
      branchId: mainBranchId,
      customerId,
      deviceId,
      agreementNumber: 'MM-PM-0001',
      downPaymentPaise: 500000,
      annualRateBps: 1200,
      tenureMonths: 6,
      processingFeePaise: 0,
      method: 'FLAT_RATE',
      firstDueDate: '2027-09-15',
      roundToRupee: true,
      idempotencyKey: 'pm-sale-001',
      customerConsentAccepted: true,
      kfsAccepted: true,
    });
    const storedAgr = store.snapshotDoc(`organizations/${orgId}/agreements/${sale.agreementId}`);
    assert.equal(storedAgr?.principalPaise, 1500000);
    assert.equal(storedAgr?.downPaymentPaise, 500000);
    assert.equal(sale.totalInterestPaise, 90000);
    assert.equal(sale.regularInstallmentPaise, 265000);
    assert.equal(sale.totalRepaymentPaise, 1590000);
    assert.equal(
      (storedAgr?.downPaymentPaise as number) +
        (storedAgr?.totalRepaymentPaise as number) +
        ((storedAgr?.processingFeePaise as number) ?? 0),
      2090000
    );

    // 5. Issue single-use QR invitation & verify unauthenticated / missing-consent guards
    const invite = await svc.createCustomerInvitation(ownerAuth, {
      organizationId: orgId,
      customerId,
      agreementId: sale.agreementId,
    });
    assert.ok(parseAndValidateQrInvitePayload(invite.qrPayload));

    await assert.rejects(
      svc.redeemCustomerInvitation(null, {
        organizationId: orgId,
        inviteCode: invite.qrPayload,
        acceptedAgreementAndPrivacy: true,
      }),
      /Authentication required/i
    );
    await assert.rejects(
      svc.redeemCustomerInvitation(phoneOnlyCustomerAuth, {
        organizationId: orgId,
        inviteCode: invite.qrPayload,
        acceptedAgreementAndPrivacy: false,
      }),
      /accept agreement terms and privacy notice/i
    );

    // 6. Phone-only customer (no email) redeems QR invitation successfully
    const redeemed = await svc.redeemCustomerInvitation(phoneOnlyCustomerAuth, {
      organizationId: orgId,
      inviteCode: invite.qrPayload,
      acceptedAgreementAndPrivacy: true,
    });
    assert.equal(redeemed.customerId, customerId);
    assert.equal(
      store.snapshotDoc(`organizations/${orgId}/customers/${customerId}`)?.linkedUserId,
      phoneOnlyCustomerAuth.uid
    );
    // Phone-only customer cannot execute staff actions
    await assert.rejects(
      svc.recordPayment(phoneOnlyCustomerAuth, {
        organizationId: orgId,
        agreementId: sale.agreementId,
        amountPaise: 10000,
        method: 'UPI_VERIFIED',
        providerVerified: true,
        idempotencyKey: 'pm-cust-hack-001',
      }),
      /Active staff membership required/
    );

    // 7. Record ₹100 payment (10000 paise) -> ₹15,800 (1580000 paise) remaining
    const pay100 = await svc.recordPayment(ownerAuth, {
      organizationId: orgId,
      agreementId: sale.agreementId,
      amountPaise: 10000,
      method: 'UPI_VERIFIED',
      providerVerified: true,
      referenceNumber: 'UPI-PM-100',
      idempotencyKey: 'pm-pay-100',
    });
    assert.equal(pay100.newOutstandingPaise, 1580000);

    // Concurrent duplicate replay produces exactly one charge
    const dupReplays = await Promise.all([
      svc.recordPayment(ownerAuth, {
        organizationId: orgId,
        agreementId: sale.agreementId,
        amountPaise: 10000,
        method: 'UPI_VERIFIED',
        providerVerified: true,
        referenceNumber: 'UPI-PM-100',
        idempotencyKey: 'pm-pay-100',
      }),
      svc.recordPayment(ownerAuth, {
        organizationId: orgId,
        agreementId: sale.agreementId,
        amountPaise: 10000,
        method: 'UPI_VERIFIED',
        providerVerified: true,
        referenceNumber: 'UPI-PM-100',
        idempotencyKey: 'pm-pay-100',
      }),
    ]);
    assert.ok(dupReplays.every((r) => r.alreadyProcessed && r.paymentId === pay100.paymentId));
    assert.equal(
      store.snapshotDoc(`organizations/${orgId}/agreements/${sale.agreementId}`)?.outstandingPaise,
      1580000
    );

    // 8. Unauthorized reversal rejected, owner reversal restores ₹15,900 & net daily summary 0
    await assert.rejects(
      svc.reversePayment(unauthorizedAuth, {
        organizationId: orgId,
        paymentId: pay100.paymentId,
        reason: 'Unauthorized reversal attempt',
        idempotencyKey: 'pm-unauth-rev',
      }),
      /Active staff membership required/
    );
    const rev100 = await svc.reversePayment(ownerAuth, {
      organizationId: orgId,
      paymentId: pay100.paymentId,
      reason: 'Customer UPI slip bounced',
      idempotencyKey: 'pm-rev-100',
    });
    assert.equal(rev100.newOutstandingPaise, 1590000);
    const daySummary = store.snapshotDoc(`organizations/${orgId}/daily_collection_summaries/2027-08-15`);
    assert.equal(daySummary?.totalCollectedPaise, 0);
    assert.equal(daySummary?.reversalPaise, 10000);

    // 9. Final payoff completes agreement and releases simulated financing record
    const payoff = await svc.recordPayment(ownerAuth, {
      organizationId: orgId,
      agreementId: sale.agreementId,
      amountPaise: 1590000,
      method: 'BANK_TRANSFER',
      referenceNumber: 'IMPS-PM-FINAL',
      idempotencyKey: 'pm-payoff',
    });
    assert.equal(payoff.newOutstandingPaise, 0);
    const finalAgr = store.snapshotDoc(`organizations/${orgId}/agreements/${sale.agreementId}`);
    assert.equal(finalAgr?.status, 'COMPLETED');
    const provRec = store.snapshotDoc(`organizations/${orgId}/financing_provider_records/prov_${sale.agreementId}`);
    assert.equal(provRec?.mode, 'SIMULATED_ONLY');
    assert.equal(provRec?.enrollmentStatus, 'RELEASED');
    assert.equal(provRec?.realRestrictionsEnabled, false);
  });
});


