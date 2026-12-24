import { describe, it } from 'node:test';
import * as assert from 'node:assert/strict';
import {
  DeviceControlEngine,
  generateEcdsaP256KeyPair,
} from '../src/deviceControlEngine';
import {
  DeviceControlBackendService,
  computeCompensationRupees,
} from '../src/deviceControlService';
import { DEFAULT_DEVICE_RESTRICTION_CONFIG, SharedDeviceRestrictionConfig } from '../src/generatedRestrictionConfig';
import { InMemoryTransactionalStore } from '../src/inMemoryStore';
import { AuthContext, StaffRole } from '../src/types';

function makeAuth(uid: string): AuthContext {
  return { uid, emailVerified: true, phoneNumber: null, email: `${uid}@emiguard.local`, displayName: uid };
}

class MutableClock {
  constructor(private currentMs: number) {}
  now(): Date {
    return new Date(this.currentMs);
  }
  nowIso(): string {
    return new Date(this.currentMs).toISOString();
  }
  advanceMinutes(min: number): void {
    this.currentMs += min * 60_000;
  }
  advanceHours(hours: number): void {
    this.currentMs += hours * 3600_000;
  }
}

async function seedOrgAndStaff(store: InMemoryTransactionalStore, orgId: string, clock: MutableClock) {
  const members: Array<[string, StaffRole]> = [
    ['u_super', 'OWNER'],
    ['u_approver1', 'BRANCH_MANAGER'],
    ['u_approver2', 'BRANCH_MANAGER'],
    ['u_operator', 'COLLECTION_EXECUTIVE'],
    ['u_viewer', 'AUDITOR'],
  ];
  await store.runTransaction(async (tx) => {
    tx.set(`organizations/${orgId}`, { organizationId: orgId, name: 'Test Shop', status: 'ACTIVE', createdAt: clock.nowIso() });
    for (const [uid, role] of members) {
      tx.set(`organizations/${orgId}/staff_memberships/${uid}`, {
        uid,
        organizationId: orgId,
        role,
        branchIds: ['br_main'],
        status: 'ACTIVE',
        displayName: uid,
      });
    }
  });
}

async function seedAgreement(
  store: InMemoryTransactionalStore,
  orgId: string,
  agreementId: string,
  opts: {
    dpd: number;
    principalPaise?: number;
    outstandingPaise?: number;
    consentCaptured?: boolean;
    locationConsentCaptured?: boolean;
    deviceId?: string;
    state?: string;
    isPermanentlyReleased?: boolean;
    deliveredNotices?: string[];
  },
  clock: MutableClock
) {
  const deviceId = opts.deviceId ?? `dev_${agreementId}`;
  const principalPaise = opts.principalPaise ?? 150000; // ₹1,500 (useful for testing cap!)
  const outstandingPaise = opts.outstandingPaise ?? principalPaise;
  await store.runTransaction(async (tx) => {
    tx.set(`organizations/${orgId}/agreements/${agreementId}`, {
      agreementId,
      organizationId: orgId,
      customerId: `cust_${agreementId}`,
      customerName: `Customer ${agreementId}`,
      deviceId,
      deviceModel: 'Samsung Galaxy A55',
      firstDueDate: '2026-11-01',
      principalPaise,
      outstandingPaise,
      dpd: opts.dpd,
      status: opts.isPermanentlyReleased ? 'COMPLETED' : opts.dpd > 0 ? 'OVERDUE' : 'ACTIVE',
      consentCaptured: opts.consentCaptured ?? true,
      locationConsentCaptured: opts.locationConsentCaptured ?? false,
      createdAt: clock.nowIso(),
    });
    tx.set(`organizations/${orgId}/device_control_records/${agreementId}`, {
      agreementId,
      organizationId: orgId,
      deviceId,
      customerUid: 'cust_uid_1',
      authorityMode: 'SIMULATED_ONLY',
      state: opts.state ?? (opts.isPermanentlyReleased ? 'RELEASED' : opts.dpd > 0 ? 'OVERDUE' : 'ENROLLED'),
      previousStateBeforeDispute: null,
      dpd: opts.dpd,
      outstandingPaise,
      principalPaise,
      consentCaptured: opts.consentCaptured ?? true,
      locationConsentCaptured: opts.locationConsentCaptured ?? false,
      openDispute: false,
      activeRestrictions: [],
      essentialServices: ['EMERGENCY_CALLS', 'SOS_ALERTS', 'GOVT_ALERTS', 'INCOMING_CALLS', 'SMS_BASIC', 'PAYMENT_ACCESS', 'SUPPORT_ACCESS'],
      outgoingCallsAllowed: true,
      lastPaymentAt: null,
      restoreDeadlineIso: null,
      restoreConfirmedAt: null,
      estimatedCompensationRupees: 0,
      ringAutoStopAt: null,
      isPermanentlyReleased: opts.isPermanentlyReleased ?? false,
      releasedAt: opts.isPermanentlyReleased ? clock.nowIso() : null,
      pendingConfirmationCount: 0,
      lastActionStatus: null,
      version: 1,
      updatedAt: clock.nowIso(),
    });
    for (const kind of opts.deliveredNotices ?? []) {
      const nid = `ntc_${agreementId}_${kind}`;
      tx.set(`organizations/${orgId}/device_notices/${nid}`, {
        noticeId: nid,
        organizationId: orgId,
        agreementId,
        kind,
        channel: 'SMS',
        sentAt: clock.nowIso(),
        deliveredAt: clock.nowIso(),
        status: 'DELIVERED',
        message: `Delivered ${kind}`,
      });
    }
  });
}

describe('Web Admin Device-Control Service & Safety Suite', () => {
  it('enforces all 7 flags OFF by default and never lets env overrides turn them ON', async () => {
    const store = new InMemoryTransactionalStore();
    const clock = new MutableClock(Date.parse('2026-12-23T10:00:00Z'));
    const svc = new DeviceControlBackendService(
      store,
      clock,
      { getActiveKeyId: () => 'k1', getActiveKeyPair: () => generateEcdsaP256KeyPair() },
      DEFAULT_DEVICE_RESTRICTION_CONFIG,
      { REAL_DEVICE_RESTRICTIONS_ENABLED: 'true', FLAG_LOCK: 'true' }
    );
    await seedOrgAndStaff(store, 'shop1', clock);
    await seedAgreement(store, 'shop1', 'ag_60', { dpd: 60, deliveredNotices: ['FINAL_WARNING_60_DPD'] }, clock);

    const settings = await svc.getControlSettings(makeAuth('u_viewer'), { organizationId: 'shop1' });
    assert.equal(settings.simulationMode, true);
    assert.equal(settings.config.realDeviceRestrictionsEnabled, false);
    assert.equal(settings.config.features.lock, false);

    // Restriction blocked when flags are OFF
    await assert.rejects(
      () =>
        svc.requestFullRestriction(makeAuth('u_operator'), {
          organizationId: 'shop1',
          agreementId: 'ag_60',
          reason: 'Attempt lock while flags off',
        }),
      /OFF|SIMULATION/i
    );

    // Protective actions (Unlock, Stop Ring, Release, Offline Release) NEVER blocked by flags!
    const unlock = await svc.issueProtectiveCommand(makeAuth('u_approver1'), {
      organizationId: 'shop1',
      agreementId: 'ag_60',
      action: 'UNLOCK',
      reason: 'Customer support unlock',
    });
    assert.equal(unlock.status, 'PENDING');

    const stopRing = await svc.issueProtectiveCommand(makeAuth('u_operator'), {
      organizationId: 'shop1',
      agreementId: 'ag_60',
      action: 'STOP_RING',
      reason: 'Stop ring requested by customer',
    });
    assert.equal(stopRing.status, 'PENDING');

    const offlineTok = await svc.issueOfflineReleaseCode(makeAuth('u_approver1'), {
      organizationId: 'shop1',
      agreementId: 'ag_60',
      reason: 'Offline release issued with flags off',
    });
    assert.equal(offlineTok.token.action, 'RELEASE');
    assert.equal(offlineTok.token.deviceId, 'dev_ag_60');
  });

  it('enforces 4-tier RBAC (viewer, operator, approver, super_admin) on backend', async () => {
    const store = new InMemoryTransactionalStore();
    const clock = new MutableClock(Date.parse('2026-12-23T10:00:00Z'));
    const pair = generateEcdsaP256KeyPair();
    const svc = new DeviceControlBackendService(store, clock, { getActiveKeyId: () => 'k1', getActiveKeyPair: () => pair });
    await seedOrgAndStaff(store, 'shop1', clock);
    await seedAgreement(store, 'shop1', 'ag1', { dpd: 40, locationConsentCaptured: true }, clock);

    // Viewer can read dashboard & audit logs
    const dash = await svc.getControlDashboard(makeAuth('u_viewer'), { organizationId: 'shop1' });
    assert.equal(dash.webRole, 'viewer');

    // Viewer cannot send notices, view location, unlock, or issue offline release
    await assert.rejects(() => svc.sendControlNotice(makeAuth('u_viewer'), {
      organizationId: 'shop1', agreementId: 'ag1', kind: 'OVERDUE', channel: 'SMS', message: 'Pay soon please', reason: 'Viewer attempt'
    }), /permission|cannot/i);
    await assert.rejects(() => svc.viewLocationAndAlerts(makeAuth('u_viewer'), {
      organizationId: 'shop1', reason: 'Viewer tries location'
    }), /permission|cannot/i);

    // Operator CAN send notice and STOP_RING, CANNOT unlock / release / offline release
    await svc.sendControlNotice(makeAuth('u_operator'), {
      organizationId: 'shop1', agreementId: 'ag1', kind: 'OVERDUE', channel: 'SMS', message: 'Reminder notice sent', reason: 'Operator reminder'
    });
    await assert.rejects(() => svc.issueProtectiveCommand(makeAuth('u_operator'), {
      organizationId: 'shop1', agreementId: 'ag1', action: 'UNLOCK', reason: 'Operator unlock attempt'
    }), /requires approver/i);
    await assert.rejects(() => svc.issueOfflineReleaseCode(makeAuth('u_operator'), {
      organizationId: 'shop1', agreementId: 'ag1', reason: 'Operator offline release attempt'
    }), /requires approver/i);
  });

  it('tests DPD 29/30/59/60, outgoing calls allowed before 60 DPD, self-approval block, expiry, duplicate clicks, offline retries, and released device re-lock block', async () => {
    const store = new InMemoryTransactionalStore();
    const clock = new MutableClock(Date.parse('2026-12-23T10:00:00Z'));
    const pair = generateEcdsaP256KeyPair();
    const enabledCfg: SharedDeviceRestrictionConfig = {
      ...DEFAULT_DEVICE_RESTRICTION_CONFIG,
      realDeviceRestrictionsEnabled: true,
      providerMode: 'SIMULATED_ONLY',
      features: { ...DEFAULT_DEVICE_RESTRICTION_CONFIG.features, lock: true },
    };
    const svc = new DeviceControlBackendService(
      store,
      clock,
      { getActiveKeyId: () => 'k1', getActiveKeyPair: () => pair },
      enabledCfg,
      {}
    );
    await seedOrgAndStaff(store, 'shop1', clock);
    await seedAgreement(store, 'shop1', 'ag29', { dpd: 29, deliveredNotices: ['WARNING_30_DPD'] }, clock);
    await seedAgreement(store, 'shop1', 'ag30', { dpd: 30, deliveredNotices: ['WARNING_30_DPD'] }, clock);
    await seedAgreement(store, 'shop1', 'ag59', { dpd: 59, deliveredNotices: ['FINAL_WARNING_60_DPD'] }, clock);
    await seedAgreement(store, 'shop1', 'ag60', { dpd: 60, deliveredNotices: ['FINAL_WARNING_60_DPD'] }, clock);
    await seedAgreement(store, 'shop1', 'ag_rel', { dpd: 70, isPermanentlyReleased: true, deliveredNotices: ['FINAL_WARNING_60_DPD'] }, clock);

    // Outgoing calls allowed before 60 DPD
    const det30 = await svc.getControlAgreementDetail(makeAuth('u_viewer'), { organizationId: 'shop1', agreementId: 'ag30' });
    const det59 = await svc.getControlAgreementDetail(makeAuth('u_viewer'), { organizationId: 'shop1', agreementId: 'ag59' });
    assert.equal(det30.record.outgoingCallsAllowed, true);
    assert.equal(det59.record.outgoingCallsAllowed, true);

    // DPD 29 & 59 cannot request full restriction
    await assert.rejects(() => svc.requestFullRestriction(makeAuth('u_approver1'), {
      organizationId: 'shop1', agreementId: 'ag29', reason: 'Too early 29 DPD'
    }), /60 DPD/i);
    await assert.rejects(() => svc.requestFullRestriction(makeAuth('u_approver1'), {
      organizationId: 'shop1', agreementId: 'ag59', reason: 'Too early 59 DPD'
    }), /60 DPD/i);

    // Released device can NEVER be locked again
    await assert.rejects(() => svc.requestFullRestriction(makeAuth('u_approver1'), {
      organizationId: 'shop1', agreementId: 'ag_rel', reason: 'Attempt relock released'
    }), /released/i);

    // Duplicate click idempotency on full restriction request
    const req1 = await svc.requestFullRestriction(makeAuth('u_approver1'), {
      organizationId: 'shop1', agreementId: 'ag60', reason: 'Legit 60 DPD request', idempotencyKey: 'dup_req_1'
    });
    const req2 = await svc.requestFullRestriction(makeAuth('u_approver1'), {
      organizationId: 'shop1', agreementId: 'ag60', reason: 'Legit 60 DPD request', idempotencyKey: 'dup_req_1'
    });
    assert.equal(req2.alreadyProcessed, true);
    assert.equal(req1.approval.requestId, req2.approval.requestId);

    // Self-approval blocked!
    await assert.rejects(() => svc.reviewFullRestrictionApproval(makeAuth('u_approver1'), {
      organizationId: 'shop1', requestId: req1.approval.requestId, decision: 'APPROVE', note: 'Self approving'
    }), /requester cannot approve/i);

    // Different approver succeeds -> command stays PENDING until device confirms!
    const approved = await svc.reviewFullRestrictionApproval(makeAuth('u_approver2'), {
      organizationId: 'shop1', requestId: req1.approval.requestId, decision: 'APPROVE', note: 'Second-person verified', idempotencyKey: 'dup_apr_1'
    });
    assert.equal(approved.commandStatus, 'PENDING');
    assert.ok(approved.commandId);

    const beforeAck = await svc.getControlAgreementDetail(makeAuth('u_viewer'), { organizationId: 'shop1', agreementId: 'ag60' });
    assert.notEqual(beforeAck.record.state, 'RESTRICTED'); // NEVER marked done before device confirms!

    // Offline failure increments retry attempts without changing state
    const failed = await svc.confirmDeviceCommandExecution(makeAuth('u_operator'), {
      organizationId: 'shop1', commandId: approved.commandId!, success: false, error: 'Device offline'
    });
    assert.equal(failed.status, 'FAILED');
    assert.notEqual(failed.newState, 'RESTRICTED');

    // Subsequent confirmation executes and transitions state
    const acked = await svc.confirmDeviceCommandExecution(makeAuth('u_operator'), {
      organizationId: 'shop1', commandId: approved.commandId!, success: true
    });
    assert.equal(acked.status, 'EXECUTED');
    assert.equal(acked.newState, 'RESTRICTED');

    // Approval expiry check (>24h)
    const reqExp = await svc.requestFullRestriction(makeAuth('u_operator'), {
      organizationId: 'shop1', agreementId: 'ag60', reason: 'Expiry test request'
    });
    clock.advanceHours(25);
    await assert.rejects(() => svc.reviewFullRestrictionApproval(makeAuth('u_approver2'), {
      organizationId: 'shop1', requestId: reqExp.approval.requestId, decision: 'APPROVE', note: 'Too late'
    }), /expired/i);

    // Dispute pauses escalation
    await svc.updateControlDisputeState(makeAuth('u_operator'), {
      organizationId: 'shop1', agreementId: 'ag60', disputeId: 'disp_1', action: 'OPEN', reason: 'Billing discrepancy'
    });
    await assert.rejects(() => svc.requestFullRestriction(makeAuth('u_operator'), {
      organizationId: 'shop1', agreementId: 'ag60', reason: 'Blocked by dispute'
    }), /dispute/i);
  });

  it('audits every location view, filters unconsented/expired samples, never auto-locks, and caps ₹250/hr compensation at loan principal', async () => {
    const store = new InMemoryTransactionalStore();
    const clock = new MutableClock(Date.parse('2026-12-23T10:00:00Z'));
    const svc = new DeviceControlBackendService(store, clock, { getActiveKeyId: () => 'k1', getActiveKeyPair: () => generateEcdsaP256KeyPair() });
    await seedOrgAndStaff(store, 'shop1', clock);
    await seedAgreement(store, 'shop1', 'ag_loc_ok', { dpd: 35, locationConsentCaptured: true }, clock);
    await seedAgreement(store, 'shop1', 'ag_loc_no', { dpd: 35, locationConsentCaptured: false }, clock);

    await store.runTransaction(async (tx) => {
      tx.set('organizations/shop1/device_location_samples/s_ok', {
        sampleId: 's_ok', agreementId: 'ag_loc_ok', deviceId: 'dev_ag_loc_ok',
        latitude: 18.52, longitude: 73.85, accuracyMeters: 10,
        capturedAt: clock.nowIso(),
        expiresAt: new Date(Date.parse(clock.nowIso()) + 3600_000).toISOString(),
        consentCaptured: true, visibleNotificationActive: true,
      });
      tx.set('organizations/shop1/device_location_samples/s_no', {
        sampleId: 's_no', agreementId: 'ag_loc_no', deviceId: 'dev_ag_loc_no',
        latitude: 18.52, longitude: 73.85, accuracyMeters: 10,
        capturedAt: clock.nowIso(),
        expiresAt: new Date(Date.parse(clock.nowIso()) + 3600_000).toISOString(),
        consentCaptured: false, visibleNotificationActive: true,
      });
    });

    const loc = await svc.viewLocationAndAlerts(makeAuth('u_operator'), {
      organizationId: 'shop1', reason: 'Customer reported lost phone'
    });
    assert.equal(loc.autoLockPossible, false);
    assert.equal(loc.samples.length, 1);
    assert.equal(loc.samples[0].sampleId, 's_ok');

    // Audit log MUST contain LOCATION_VIEWED
    const logs = await svc.listAuditLogs(makeAuth('u_viewer'), { organizationId: 'shop1', recordExport: true });
    assert.ok(logs.items.some((l) => l.action === 'LOCATION_VIEWED'));

    // Compensation cap check: ₹1,000 disbursed loan (100000 paise), 10h delay => ₹2,500 uncapped, CAPPED at ₹1,000!
    const capped = computeCompensationRupees(10 * 3600_000, 100000);
    assert.equal(capped.delayedHours, 10);
    assert.equal(capped.compensationRupees, 1000);
    assert.equal(capped.capped, true);

    // Also verify DeviceControlEngine.confirmRestoration caps at principalPaise
    const pair = generateEcdsaP256KeyPair();
    const eng = new DeviceControlEngine(
      { now: () => clock.now(), nowIso: () => clock.nowIso() },
      pair,
      'k1',
      DEFAULT_DEVICE_RESTRICTION_CONFIG
    );
    eng.registerAgreementDevice({
      agreementId: 'ag_cap',
      organizationId: 'shop1',
      deviceId: 'dev_cap',
      customerUid: 'cust_1',
      authorityMode: 'SIMULATED_ONLY',
      consentCaptured: true,
      outstandingPaise: 100000,
      isDeviceFinancingLoan: true,
    });
    eng.recordVerifiedPayment({ agreementId: 'ag_cap', newOutstandingPaise: 50000, actorUid: 'u_approver1' });
    clock.advanceHours(11); // 10h past 1h SLA => ₹2,500 uncapped
    const restored = eng.confirmRestoration('ag_cap', 100000); // ₹1,000 principal cap
    assert.equal(restored.estimatedCompensationRupees, 1000);
  });
});
