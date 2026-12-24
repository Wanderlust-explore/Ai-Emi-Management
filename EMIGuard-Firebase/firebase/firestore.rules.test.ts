import {
  assertFails,
  assertSucceeds,
  initializeTestEnvironment,
  RulesTestEnvironment,
} from '@firebase/rules-unit-testing';
import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { doc, getDoc, setDoc, collection, query, where, getDocs, serverTimestamp } from 'firebase/firestore';
import { ref, uploadBytes, getBytes } from 'firebase/storage';
import { afterAll, beforeAll, beforeEach, describe, it } from 'vitest';

const PROJECT_ID = 'demo-emiguard-test';
const ORG_A = 'shivam-electronics';
const ORG_B = 'other-retailer';

let testEnv: RulesTestEnvironment;

describe('EMIGuard Firestore & Storage Security Rules', () => {
  beforeAll(async () => {
    testEnv = await initializeTestEnvironment({
      projectId: PROJECT_ID,
      firestore: {
        rules: readFileSync(resolve(__dirname, 'firestore.rules'), 'utf8'),
      },
      storage: {
        rules: readFileSync(resolve(__dirname, 'storage.rules'), 'utf8'),
      },
    });
  });

  beforeEach(async () => {
    await testEnv.clearFirestore();
    await testEnv.clearStorage();

    await testEnv.withSecurityRulesDisabled(async (ctx) => {
      const db = ctx.firestore();
      await setDoc(doc(db, `organizations/${ORG_A}`), {
        organizationId: ORG_A,
        name: 'Shivam Electronics',
        status: 'ACTIVE',
        schemaVersion: 1,
      });
      await setDoc(doc(db, `organizations/${ORG_A}/staff_memberships/owner-a`), {
        uid: 'owner-a',
        organizationId: ORG_A,
        role: 'OWNER',
        status: 'ACTIVE',
      });
      await setDoc(doc(db, `organizations/${ORG_A}/staff_memberships/sales-a`), {
        uid: 'sales-a',
        organizationId: ORG_A,
        role: 'SALES_EXECUTIVE',
        status: 'ACTIVE',
      });
      await setDoc(doc(db, `organizations/${ORG_A}/staff_memberships/revoked-a`), {
        uid: 'revoked-a',
        organizationId: ORG_A,
        role: 'OWNER',
        status: 'REVOKED',
      });
      await setDoc(doc(db, `organizations/${ORG_A}/customers/cust-1`), {
        customerId: 'cust-1',
        organizationId: ORG_A,
        branchId: 'main',
        fullName: 'Aarav Patel',
        phone: '+919876543210',
        linkedUserId: 'user-cust-1',
        totalOutstandingPaise: 1590000,
      });
      await setDoc(doc(db, `organizations/${ORG_A}/agreements/agr-1`), {
        agreementId: 'agr-1',
        agreementNumber: 'SE-2026-0001',
        organizationId: ORG_A,
        branchId: 'main',
        customerId: 'cust-1',
        linkedUserId: 'user-cust-1',
        status: 'ACTIVE',
        principalPaise: 1500000,
        totalRepaymentPaise: 1590000,
        outstandingPaise: 1590000,
        guarantorUserIds: [],
      });
      await setDoc(doc(db, `organizations/${ORG_A}/audit_logs/log-1`), {
        organizationId: ORG_A,
        entityId: 'agr-1',
        action: 'SALE_CREATED',
      });
      await setDoc(doc(db, `user_links/user-cust-1/tenants/${ORG_A}`), {
        organizationId: ORG_A,
        customerId: 'cust-1',
      });
      await setDoc(doc(db, `organizations/${ORG_B}/staff_memberships/owner-b`), {
        uid: 'owner-b',
        organizationId: ORG_B,
        role: 'OWNER',
        status: 'ACTIVE',
      });
    });
  });

  afterAll(async () => {
    await testEnv.cleanup();
  });

  it('denies anonymous read and write everywhere', async () => {
    const anonDb = testEnv.unauthenticatedContext().firestore();
    await assertFails(getDoc(doc(anonDb, `organizations/${ORG_A}`)));
    await assertFails(getDoc(doc(anonDb, `organizations/${ORG_A}/customers/cust-1`)));
    await assertFails(setDoc(doc(anonDb, `organizations/${ORG_A}/payments/pay-1`), { amountPaise: 10000 }));
  });

  it('enforces cross-tenant isolation between retailers', async () => {
    const ownerBDb = testEnv.authenticatedContext('owner-b', { email_verified: true }).firestore();
    await assertFails(getDoc(doc(ownerBDb, `organizations/${ORG_A}/customers/cust-1`)));
    await assertFails(getDoc(doc(ownerBDb, `organizations/${ORG_A}/agreements/agr-1`)));
    await assertFails(getDoc(doc(ownerBDb, `organizations/${ORG_A}/audit_logs/log-1`)));
  });

  it('immediately revokes access for revoked staff members', async () => {
    const revokedDb = testEnv.authenticatedContext('revoked-a', { email_verified: true }).firestore();
    await assertFails(getDoc(doc(revokedDb, `organizations/${ORG_A}/customers/cust-1`)));
    await assertFails(getDoc(doc(revokedDb, `organizations/${ORG_A}/agreements/agr-1`)));
  });

  it('enforces customer isolation (own allowed, other denied)', async () => {
    const cust1Db = testEnv.authenticatedContext('user-cust-1', { phone_number: '+919876543210' }).firestore();
    const cust2Db = testEnv.authenticatedContext('user-cust-2', { phone_number: '+919811112222' }).firestore();

    await assertSucceeds(getDoc(doc(cust1Db, `organizations/${ORG_A}/agreements/agr-1`)));
    await assertFails(getDoc(doc(cust2Db, `organizations/${ORG_A}/agreements/agr-1`)));
    await assertFails(getDoc(doc(cust2Db, `organizations/${ORG_A}/customers/cust-1`)));
  });

  it('blocks direct client writes to financial records and audit logs even by Owner', async () => {
    const ownerDb = testEnv.authenticatedContext('owner-a', { email_verified: true }).firestore();
    await assertFails(setDoc(doc(ownerDb, `organizations/${ORG_A}/payments/pay-hack`), { amountPaise: 100 }));
    await assertFails(setDoc(doc(ownerDb, `organizations/${ORG_A}/agreements/agr-1`), { outstandingPaise: 0 }));
    await assertFails(setDoc(doc(ownerDb, `organizations/${ORG_A}/audit_logs/log-fake`), { action: 'FAKE' }));
    await assertFails(setDoc(doc(ownerDb, `organizations/${ORG_A}/staff_memberships/sales-a`), { role: 'OWNER', status: 'ACTIVE' }));
  });

  it('restricts audit logs from sales executives', async () => {
    const salesDb = testEnv.authenticatedContext('sales-a', { email_verified: true }).firestore();
    await assertFails(getDoc(doc(salesDb, `organizations/${ORG_A}/audit_logs/log-1`)));
  });

  it('allows owner to read bounded tenant agreements query', async () => {
    const ownerDb = testEnv.authenticatedContext('owner-a', { email_verified: true }).firestore();
    const q = query(
      collection(ownerDb, `organizations/${ORG_A}/agreements`),
      where('organizationId', '==', ORG_A)
    );
    await assertSucceeds(getDocs(q));
  });

  it('allows customer to create own valid support request with server timestamp', async () => {
    const cust1Db = testEnv.authenticatedContext('user-cust-1', { phone_number: '+919876543210' }).firestore();
    await assertSucceeds(
      setDoc(doc(cust1Db, `organizations/${ORG_A}/support_requests/req-1`), {
        requestId: 'req-1',
        organizationId: ORG_A,
        createdByUid: 'user-cust-1',
        category: 'PAYMENT_HELP',
        subject: 'Receipt copy',
        description: 'Please share my latest verified receipt.',
        status: 'OPEN',
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      })
    );
  });

  it('rejects ID poisoning and shadow fields on user profile create', async () => {
    const userDb = testEnv.authenticatedContext('user-x', { email_verified: true }).firestore();
    await assertFails(
      setDoc(doc(userDb, 'users/user-x'), {
        uid: 'user-x',
        displayName: 'Test User',
        preferredLanguage: 'en',
        themeMode: 'LIGHT',
        active: true,
        schemaVersion: 1,
        role: 'OWNER', // Shadow privilege field must fail
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      })
    );
  });

  it('protects private customer KYC files in Cloud Storage', async () => {
    const bytes = new Uint8Array([137, 80, 78, 71]);
    await testEnv.withSecurityRulesDisabled(async (ctx) => {
      await uploadBytes(
        ref(ctx.storage(), `organizations/${ORG_A}/customers/cust-1/kyc/id.png`),
        bytes,
        { contentType: 'image/png' }
      );
      await uploadBytes(
        ref(ctx.storage(), `organizations/${ORG_A}/customers/cust-1/documents/receipt-1.pdf`),
        bytes,
        { contentType: 'application/pdf' }
      );
    });

    const ownerStorage = testEnv.authenticatedContext('owner-a', { email_verified: true }).storage();
    const cust1Storage = testEnv.authenticatedContext('user-cust-1', { phone_number: '+919876543210' }).storage();
    const cust2Storage = testEnv.authenticatedContext('user-cust-2', { phone_number: '+919811112222' }).storage();

    await assertSucceeds(getBytes(ref(ownerStorage, `organizations/${ORG_A}/customers/cust-1/kyc/id.png`)));
    await assertFails(getBytes(ref(cust1Storage, `organizations/${ORG_A}/customers/cust-1/kyc/id.png`)));
    await assertSucceeds(getBytes(ref(cust1Storage, `organizations/${ORG_A}/customers/cust-1/documents/receipt-1.pdf`)));
    await assertFails(getBytes(ref(cust2Storage, `organizations/${ORG_A}/customers/cust-1/documents/receipt-1.pdf`)));
  });

  it('enforces read-only tenant isolation on device_compatibility_registry', async () => {
    await testEnv.withSecurityRulesDisabled(async (ctx) => {
      await setDoc(doc(ctx.firestore(), `organizations/${ORG_A}/device_compatibility_registry/reg-1`), {
        entryId: 'reg-1',
        organizationId: ORG_A,
        manufacturer: 'SAMSUNG',
        model: 'SM-A556E',
        androidVersion: '15',
        compatibilityStatus: 'UNTESTED',
      });
    });

    const ownerADb = testEnv.authenticatedContext('owner-a', { email_verified: true }).firestore();
    const ownerBDb = testEnv.authenticatedContext('owner-b', { email_verified: true }).firestore();
    const cust1Db = testEnv.authenticatedContext('user-cust-1', { phone_number: '+919876543210' }).firestore();

    await assertSucceeds(getDoc(doc(ownerADb, `organizations/${ORG_A}/device_compatibility_registry/reg-1`)));
    await assertFails(getDoc(doc(ownerBDb, `organizations/${ORG_A}/device_compatibility_registry/reg-1`)));
    await assertFails(getDoc(doc(cust1Db, `organizations/${ORG_A}/device_compatibility_registry/reg-1`)));
    await assertFails(
      setDoc(doc(ownerADb, `organizations/${ORG_A}/device_compatibility_registry/reg-1`), {
        compatibilityStatus: 'AUTHORIZED_FINANCING_COMPATIBLE',
      })
    );
  });

  it('denies client reads and writes to customer_invitations and invitation_rate_limits', async () => {
    const ownerADb = testEnv.authenticatedContext('owner-a', { email_verified: true }).firestore();
    const cust1Db = testEnv.authenticatedContext('user-cust-1', { phone_number: '+919876543210' }).firestore();

    await assertFails(getDoc(doc(ownerADb, `organizations/${ORG_A}/customer_invitations/hash-1`)));
    await assertFails(setDoc(doc(ownerADb, `organizations/${ORG_A}/customer_invitations/hash-1`), { status: 'ACTIVE' }));
    await assertFails(getDoc(doc(cust1Db, `organizations/${ORG_A}/invitation_rate_limits/bucket-1`)));
    await assertFails(setDoc(doc(cust1Db, `organizations/${ORG_A}/invitation_rate_limits/bucket-1`), { failedAttempts: 0 }));
  });

  it('blocks direct client writes to disputes and customer_consents even by customer or owner', async () => {
    const ownerADb = testEnv.authenticatedContext('owner-a', { email_verified: true }).firestore();
    const cust1Db = testEnv.authenticatedContext('user-cust-1', { phone_number: '+919876543210' }).firestore();

    await assertFails(
      setDoc(doc(ownerADb, `organizations/${ORG_A}/disputes/disp-hack`), {
        status: 'RESOLVED',
        agreementId: 'agr-1',
      })
    );
    await assertFails(
      setDoc(doc(cust1Db, `organizations/${ORG_A}/customer_consents/consent-fake`), {
        accepted: true,
        linkedUserId: 'user-cust-1',
      })
    );
  });

  it('enforces customer-scoped reads on payment_reversals and receipts', async () => {
    await testEnv.withSecurityRulesDisabled(async (ctx) => {
      const db = ctx.firestore();
      await setDoc(doc(db, `organizations/${ORG_A}/receipts/rcpt-1`), {
        receiptId: 'rcpt-1',
        organizationId: ORG_A,
        linkedUserId: 'user-cust-1',
        amountPaise: 10000,
      });
      await setDoc(doc(db, `organizations/${ORG_A}/payment_reversals/rev-1`), {
        reversalId: 'rev-1',
        organizationId: ORG_A,
        linkedUserId: 'user-cust-1',
        amountPaise: 10000,
      });
    });

    const cust1Db = testEnv.authenticatedContext('user-cust-1', { phone_number: '+919876543210' }).firestore();
    const cust2Db = testEnv.authenticatedContext('user-cust-2', { phone_number: '+919811112222' }).firestore();

    await assertSucceeds(getDoc(doc(cust1Db, `organizations/${ORG_A}/receipts/rcpt-1`)));
    await assertFails(getDoc(doc(cust2Db, `organizations/${ORG_A}/receipts/rcpt-1`)));
    await assertSucceeds(getDoc(doc(cust1Db, `organizations/${ORG_A}/payment_reversals/rev-1`)));
    await assertFails(getDoc(doc(cust2Db, `organizations/${ORG_A}/payment_reversals/rev-1`)));
  });

  it('blocks unverified email users from active staff access', async () => {
    const unverifiedOwnerDb = testEnv.authenticatedContext('owner-a', { email_verified: false }).firestore();
    await assertFails(getDoc(doc(unverifiedOwnerDb, `organizations/${ORG_A}/customers/cust-1`)));
    await assertFails(getDoc(doc(unverifiedOwnerDb, `organizations/${ORG_A}/agreements/agr-1`)));
  });

  it('prevents customers, other orgs, and even owners from changing device control state directly', async () => {
    await testEnv.withSecurityRulesDisabled(async (ctx) => {
      await setDoc(doc(ctx.firestore(), `organizations/${ORG_A}/device_control_records/agr-1`), {
        agreementId: 'agr-1',
        organizationId: ORG_A,
        deviceId: 'dev-1',
        linkedUserId: 'user-cust-1',
        state: 'ENROLLED',
        dpd: 0,
      });
    });

    const cust1Db = testEnv.authenticatedContext('user-cust-1', { phone_number: '+919876543210' }).firestore();
    const cust2Db = testEnv.authenticatedContext('user-cust-2', { phone_number: '+919811112222' }).firestore();
    const ownerADb = testEnv.authenticatedContext('owner-a', { email_verified: true }).firestore();
    const ownerBDb = testEnv.authenticatedContext('owner-b', { email_verified: true }).firestore();

    await assertSucceeds(getDoc(doc(cust1Db, `organizations/${ORG_A}/device_control_records/agr-1`)));
    await assertSucceeds(getDoc(doc(ownerADb, `organizations/${ORG_A}/device_control_records/agr-1`)));
    await assertFails(getDoc(doc(cust2Db, `organizations/${ORG_A}/device_control_records/agr-1`)));
    await assertFails(getDoc(doc(ownerBDb, `organizations/${ORG_A}/device_control_records/agr-1`)));
    await assertFails(setDoc(doc(cust1Db, `organizations/${ORG_A}/device_control_records/agr-1`), { state: 'RELEASED' }));
    await assertFails(setDoc(doc(ownerBDb, `organizations/${ORG_A}/device_control_records/agr-1`), { state: 'RESTRICTED' }));
    await assertFails(setDoc(doc(ownerADb, `organizations/${ORG_A}/device_control_records/agr-1`), { state: 'RESTRICTED' }));
  });

  it('blocks customers, other orgs, and clients from reading or writing device_commands and offline_release_tokens', async () => {
    await testEnv.withSecurityRulesDisabled(async (ctx) => {
      await setDoc(doc(ctx.firestore(), `organizations/${ORG_A}/device_commands/cmd-1`), {
        commandId: 'cmd-1',
        organizationId: ORG_A,
        agreementId: 'agr-1',
        action: 'RESTRICT_FULL',
      });
      await setDoc(doc(ctx.firestore(), `organizations/${ORG_A}/offline_release_tokens/tok-1`), {
        tokenId: 'tok-1',
        organizationId: ORG_A,
        agreementId: 'agr-1',
        action: 'RELEASE',
      });
    });

    const cust1Db = testEnv.authenticatedContext('user-cust-1', { phone_number: '+919876543210' }).firestore();
    const ownerADb = testEnv.authenticatedContext('owner-a', { email_verified: true }).firestore();
    const ownerBDb = testEnv.authenticatedContext('owner-b', { email_verified: true }).firestore();

    await assertFails(getDoc(doc(cust1Db, `organizations/${ORG_A}/device_commands/cmd-1`)));
    await assertFails(getDoc(doc(ownerBDb, `organizations/${ORG_A}/device_commands/cmd-1`)));
    await assertFails(getDoc(doc(ownerADb, `organizations/${ORG_A}/device_commands/cmd-1`)));
    await assertFails(setDoc(doc(cust1Db, `organizations/${ORG_A}/device_commands/cmd-hack`), { action: 'UNLOCK' }));
    await assertFails(setDoc(doc(ownerBDb, `organizations/${ORG_A}/device_commands/cmd-hack2`), { action: 'RESTRICT_FULL' }));
    await assertFails(setDoc(doc(ownerADb, `organizations/${ORG_A}/device_commands/cmd-hack3`), { action: 'RESTRICT_FULL' }));

    await assertFails(getDoc(doc(cust1Db, `organizations/${ORG_A}/offline_release_tokens/tok-1`)));
    await assertFails(getDoc(doc(ownerBDb, `organizations/${ORG_A}/offline_release_tokens/tok-1`)));
    await assertFails(getDoc(doc(ownerADb, `organizations/${ORG_A}/offline_release_tokens/tok-1`)));
    await assertFails(setDoc(doc(cust1Db, `organizations/${ORG_A}/offline_release_tokens/tok-hack`), { action: 'RELEASE' }));
  });

  it('blocks customers, other orgs, and clients from reading or writing device_location_samples', async () => {
    await testEnv.withSecurityRulesDisabled(async (ctx) => {
      await setDoc(doc(ctx.firestore(), `organizations/${ORG_A}/device_location_samples/loc-1`), {
        sampleId: 'loc-1',
        organizationId: ORG_A,
        agreementId: 'agr-1',
        linkedUserId: 'user-cust-1',
        latitude: 23.0225,
        longitude: 72.5714,
      });
    });

    const cust1Db = testEnv.authenticatedContext('user-cust-1', { phone_number: '+919876543210' }).firestore();
    const cust2Db = testEnv.authenticatedContext('user-cust-2', { phone_number: '+919811112222' }).firestore();
    const ownerBDb = testEnv.authenticatedContext('owner-b', { email_verified: true }).firestore();
    const salesADb = testEnv.authenticatedContext('sales-a', { email_verified: true }).firestore();

    await assertFails(getDoc(doc(cust1Db, `organizations/${ORG_A}/device_location_samples/loc-1`)));
    await assertFails(getDoc(doc(cust2Db, `organizations/${ORG_A}/device_location_samples/loc-1`)));
    await assertFails(getDoc(doc(ownerBDb, `organizations/${ORG_A}/device_location_samples/loc-1`)));
    await assertFails(getDoc(doc(salesADb, `organizations/${ORG_A}/device_location_samples/loc-1`)));
    await assertFails(setDoc(doc(cust1Db, `organizations/${ORG_A}/device_location_samples/loc-fake`), { latitude: 0 }));
    await assertFails(setDoc(doc(ownerBDb, `organizations/${ORG_A}/device_location_samples/loc-fake2`), { latitude: 0 }));
  });

  it('protects approvals, alerts, notices, transition logs, health snapshots, ring audit logs, and cross-org Storage', async () => {
    const bytes = new Uint8Array([137, 80, 78, 71]);
    await testEnv.withSecurityRulesDisabled(async (ctx) => {
      const db = ctx.firestore();
      await setDoc(doc(db, `organizations/${ORG_A}/full_restriction_approvals/apr-1`), {
        requestId: 'apr-1', organizationId: ORG_A, status: 'PENDING',
      });
      await setDoc(doc(db, `organizations/${ORG_A}/state_transition_logs/tr-1`), {
        logId: 'tr-1', organizationId: ORG_A, toState: 'ENROLLED',
      });
      await setDoc(doc(db, `organizations/${ORG_A}/device_admin_alerts/alt-1`), {
        alertId: 'alt-1', organizationId: ORG_A, type: 'RELOCATION_ALERT',
      });
      await setDoc(doc(db, `organizations/${ORG_A}/device_health_snapshots/dev-1`), {
        deviceId: 'dev-1', organizationId: ORG_A, appVersion: '1.0.0',
      });
      await setDoc(doc(db, `organizations/${ORG_A}/device_notices/ntc-1`), {
        noticeId: 'ntc-1', organizationId: ORG_A, linkedUserId: 'user-cust-1', status: 'DELIVERED',
      });
      await setDoc(doc(db, `organizations/${ORG_A}/ring_audit_logs/rng-1`), {
        logId: 'rng-1', organizationId: ORG_A, linkedUserId: 'user-cust-1', action: 'RING_STARTED',
      });
      await uploadBytes(
        ref(ctx.storage(), `organizations/${ORG_A}/customers/cust-1/kyc/id.png`),
        bytes,
        { contentType: 'image/png' }
      );
    });

    const ownerADb = testEnv.authenticatedContext('owner-a', { email_verified: true }).firestore();
    const ownerBDb = testEnv.authenticatedContext('owner-b', { email_verified: true }).firestore();
    const cust1Db = testEnv.authenticatedContext('user-cust-1', { phone_number: '+919876543210' }).firestore();
    const salesADb = testEnv.authenticatedContext('sales-a', { email_verified: true }).firestore();
    const ownerBStorage = testEnv.authenticatedContext('owner-b', { email_verified: true }).storage();

    await assertSucceeds(getDoc(doc(ownerADb, `organizations/${ORG_A}/full_restriction_approvals/apr-1`)));
    await assertSucceeds(getDoc(doc(ownerADb, `organizations/${ORG_A}/state_transition_logs/tr-1`)));
    await assertSucceeds(getDoc(doc(ownerADb, `organizations/${ORG_A}/device_admin_alerts/alt-1`)));
    await assertSucceeds(getDoc(doc(ownerADb, `organizations/${ORG_A}/device_health_snapshots/dev-1`)));
    await assertSucceeds(getDoc(doc(cust1Db, `organizations/${ORG_A}/device_notices/ntc-1`)));
    await assertSucceeds(getDoc(doc(cust1Db, `organizations/${ORG_A}/ring_audit_logs/rng-1`)));

    await assertFails(getDoc(doc(cust1Db, `organizations/${ORG_A}/full_restriction_approvals/apr-1`)));
    await assertFails(getDoc(doc(salesADb, `organizations/${ORG_A}/full_restriction_approvals/apr-1`)));
    await assertFails(getDoc(doc(ownerBDb, `organizations/${ORG_A}/full_restriction_approvals/apr-1`)));
    await assertFails(getDoc(doc(cust1Db, `organizations/${ORG_A}/state_transition_logs/tr-1`)));
    await assertFails(getDoc(doc(ownerBDb, `organizations/${ORG_A}/state_transition_logs/tr-1`)));
    await assertFails(getDoc(doc(cust1Db, `organizations/${ORG_A}/device_admin_alerts/alt-1`)));
    await assertFails(getDoc(doc(ownerBDb, `organizations/${ORG_A}/device_admin_alerts/alt-1`)));
    await assertFails(getDoc(doc(cust1Db, `organizations/${ORG_A}/device_health_snapshots/dev-1`)));
    await assertFails(getDoc(doc(ownerBDb, `organizations/${ORG_A}/device_notices/ntc-1`)));
    await assertFails(getDoc(doc(ownerBDb, `organizations/${ORG_A}/ring_audit_logs/rng-1`)));

    await assertFails(setDoc(doc(ownerADb, `organizations/${ORG_A}/full_restriction_approvals/apr-1`), { status: 'APPROVED' }));
    await assertFails(setDoc(doc(ownerADb, `organizations/${ORG_A}/state_transition_logs/tr-hack`), { toState: 'RELEASED' }));
    await assertFails(setDoc(doc(ownerADb, `organizations/${ORG_A}/ring_audit_logs/rng-hack`), { action: 'RING_STOPPED' }));

    await assertFails(getBytes(ref(ownerBStorage, `organizations/${ORG_A}/customers/cust-1/kyc/id.png`)));
  });
});
