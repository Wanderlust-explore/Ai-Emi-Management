import { strict as assert } from 'node:assert';
import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { describe, it } from 'node:test';
import { allocatePaymentOldestFirst, calculateEmiSchedule } from '../src/emiEngine';
import { InMemoryTransactionalStore } from '../src/inMemoryStore';
import { EmiGuardBackendService } from '../src/services';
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
