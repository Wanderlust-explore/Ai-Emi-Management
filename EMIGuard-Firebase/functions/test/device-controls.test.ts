import { strict as assert } from 'node:assert';
import * as fs from 'node:fs';
import * as os from 'node:os';
import * as path from 'node:path';
import { describe, it } from 'node:test';
import {
  ClockSource,
  DeviceControlEngine,
  ESSENTIAL_SERVICES_ALWAYS_ALLOWED,
  FakeDeviceControlProvider,
  FileReplayNonceStore,
  PublicKeyRing,
  ecdsaSignPayload,
  generateEcdsaP256KeyPair,
  verifyEcdsaSignature,
} from '../src/deviceControlEngine';
import { DEVICE_RESTRICTION_CONFIG } from '../src/featureFlags';
import { SharedDeviceRestrictionConfig } from '../src/generatedRestrictionConfig';

class FakeClock implements ClockSource {
  private currentMs: number;
  constructor(startIso: string) {
    this.currentMs = Date.parse(startIso);
  }
  now(): Date {
    return new Date(this.currentMs);
  }
  nowIso(): string {
    return new Date(this.currentMs).toISOString();
  }
  advanceMinutes(minutes: number): void {
    this.currentMs += minutes * 60_000;
  }
  advanceHours(hours: number): void {
    this.currentMs += hours * 3600_000;
  }
  advanceDays(days: number): void {
    this.currentMs += days * 86_400_000;
  }
}

const TEST_KEYPAIR = generateEcdsaP256KeyPair();
const ATTACKER_KEYPAIR = generateEcdsaP256KeyPair();

function allFlagsEnabledTestConfig(
  overrides: Partial<SharedDeviceRestrictionConfig['features']> = {}
): SharedDeviceRestrictionConfig {
  return {
    ...DEVICE_RESTRICTION_CONFIG,
    realDeviceRestrictionsEnabled: true,
    providerMode: 'SIMULATED_ONLY',
    features: {
      lock: true,
      location: true,
      relocationAlert: true,
      ring: true,
      factoryResetBlock: true,
      reminders: true,
      ...overrides,
    },
  };
}

describe('Device-Financing Controls — Phase 2 (Fake Providers & Fake Clock)', () => {
  it('blocks all restrictions when default central flags are OFF, while never blocking UNLOCK/STOP_RING/RELEASE', () => {
    const clock = new FakeClock('2027-01-01T09:00:00.000Z');
    const engine = new DeviceControlEngine(clock, TEST_KEYPAIR, 'k1', DEVICE_RESTRICTION_CONFIG);
    engine.registerAgreementDevice({
      agreementId: 'agr-off',
      organizationId: 'org-1',
      deviceId: 'dev-off',
      customerUid: 'cust-1',
      outstandingPaise: 1590000,
      consentCaptured: true,
      isDeviceFinancingLoan: true,
    });
    engine.updateDpd('agr-off', 65);

    assert.throws(
      () =>
        engine.applyPartialRestriction({
          agreementId: 'agr-off',
          actorUid: 'owner-1',
          actorRole: 'OWNER',
          reason: 'Should fail because flags are OFF',
        }),
      /disabled/i
    );
    assert.throws(
      () => engine.requestCustomerRing('agr-off', 'cust-1'),
      /disabled/i
    );
    // Unlock, stop-ring, and release are NEVER blocked by flags
    const unlock = engine.unlockDevice({
      agreementId: 'agr-off',
      actorUid: 'owner-1',
      actorRole: 'OWNER',
      reason: 'Customer support unlock',
    });
    assert.equal(unlock.command.action, 'UNLOCK');
    const stop = engine.stopRing('agr-off', 'cust-1');
    assert.equal(stop.command.action, 'STOP_RING');
    const rel = engine.initiateRelease({
      agreementId: 'agr-off',
      actorUid: 'owner-1',
      actorRole: 'OWNER',
      reason: 'Admin manual release',
    });
    assert.equal(rel.record.state, 'RELEASE_PENDING');
    assert.equal(rel.offlineToken.action, 'RELEASE');
  });

  it('rejects non-device-financing loans per RBI 6 August 2026 mandate', () => {
    const clock = new FakeClock('2027-01-01T09:00:00.000Z');
    const engine = new DeviceControlEngine(clock, TEST_KEYPAIR, 'k1', allFlagsEnabledTestConfig());
    assert.throws(
      () =>
        engine.registerAgreementDevice({
          agreementId: 'agr-personal',
          organizationId: 'org-1',
          deviceId: 'dev-p',
          customerUid: 'cust-1',
          outstandingPaise: 5000000,
          consentCaptured: true,
          isDeviceFinancingLoan: false,
        }),
      /non-device-financing/i
    );
  });

  it('enforces exact fake-clock RBI DPD gates (days 29, 30, 59, 60), notices, 2-person approval & essentials', () => {
    const clock = new FakeClock('2027-01-01T09:00:00.000Z');
    const engine = new DeviceControlEngine(clock, TEST_KEYPAIR, 'k1', allFlagsEnabledTestConfig());
    const rec0 = engine.registerAgreementDevice({
      agreementId: 'agr-rbi',
      organizationId: 'org-1',
      deviceId: 'dev-rbi',
      customerUid: 'cust-1',
      outstandingPaise: 1590000,
      consentCaptured: false,
      isDeviceFinancingLoan: true,
    });
    assert.equal(rec0.state, 'CONSENT_PENDING');
    assert.deepEqual(rec0.essentialServices, ESSENTIAL_SERVICES_ALWAYS_ALLOWED);

    engine.captureConsent('agr-rbi', 'cust-1');
    assert.equal(engine.getRecord('agr-rbi')?.state, 'ENROLLED');

    // Day 29: NO restriction allowed
    clock.advanceDays(29);
    engine.updateDpd('agr-rbi', 29);
    const n30 = engine.sendNotice({
      agreementId: 'agr-rbi',
      actorUid: 'owner-1',
      actorRole: 'OWNER',
      kind: 'WARNING_30_DPD',
      channel: 'SMS',
      message: 'Overdue warning notice',
    });
    engine.markNoticeDelivered(n30.noticeId);
    assert.throws(
      () =>
        engine.applyPartialRestriction({
          agreementId: 'agr-rbi',
          actorUid: 'owner-1',
          actorRole: 'OWNER',
          reason: 'Too early day 29',
        }),
      /before 30 DPD/i
    );

    // Day 30: Partial restriction ALLOWED (with delivered 30-DPD notice)
    clock.advanceDays(1);
    engine.updateDpd('agr-rbi', 30);
    const partial = engine.applyPartialRestriction({
      agreementId: 'agr-rbi',
      actorUid: 'owner-1',
      actorRole: 'OWNER',
      reason: 'Graduated partial restriction at 30 DPD',
    });
    assert.equal(partial.record.state, 'PARTLY_RESTRICTED');
    assert.ok(partial.record.activeRestrictions.includes('PARTIAL_LOCK'));

    // Day 59: Full restriction BLOCKED
    clock.advanceDays(29);
    engine.updateDpd('agr-rbi', 59);
    const n60 = engine.sendNotice({
      agreementId: 'agr-rbi',
      actorUid: 'owner-1',
      actorRole: 'OWNER',
      kind: 'FINAL_WARNING_60_DPD',
      channel: 'PUSH',
      message: 'Final 60 DPD notice',
    });
    engine.markNoticeDelivered(n60.noticeId);
    assert.throws(
      () =>
        engine.requestFullRestrictionApproval({
          agreementId: 'agr-rbi',
          requesterUid: 'mgr-1',
          requesterRole: 'BRANCH_MANAGER',
          reason: 'Too early day 59',
        }),
      /from 60 DPD/i
    );

    // Day 60: Full restriction requires TWO distinct authorized approvers
    clock.advanceDays(1);
    engine.updateDpd('agr-rbi', 60);
    const req = engine.requestFullRestrictionApproval({
      agreementId: 'agr-rbi',
      requesterUid: 'mgr-1',
      requesterRole: 'BRANCH_MANAGER',
      reason: '60 DPD reached with delivered notices',
    });
    // Self-approval blocked
    assert.throws(
      () =>
        engine.reviewFullRestrictionApproval({
          requestId: req.requestId,
          approverUid: 'mgr-1',
          approverRole: 'BRANCH_MANAGER',
          decision: 'APPROVE',
          note: 'Self approve attempt',
        }),
      /Two-person approval/i
    );
    // Second authorized person approves
    const approved = engine.reviewFullRestrictionApproval({
      requestId: req.requestId,
      approverUid: 'owner-1',
      approverRole: 'OWNER',
      decision: 'APPROVE',
      note: 'Reviewed notices and overdue ledger',
    });
    assert.equal(approved.record.state, 'RESTRICTED');
    assert.equal(approved.command?.approverUid, 'owner-1');
    assert.ok(engine.getTransitionLogs('agr-rbi').length >= 5);
  });

  it('pauses escalation and unlocks immediately on dispute', () => {
    const clock = new FakeClock('2027-01-01T09:00:00.000Z');
    const engine = new DeviceControlEngine(clock, TEST_KEYPAIR, 'k1', allFlagsEnabledTestConfig());
    engine.registerAgreementDevice({
      agreementId: 'agr-disp',
      organizationId: 'org-1',
      deviceId: 'dev-disp',
      customerUid: 'cust-1',
      outstandingPaise: 1000000,
      consentCaptured: true,
      isDeviceFinancingLoan: true,
    });
    const n30 = engine.sendNotice({
      agreementId: 'agr-disp',
      actorUid: 'owner-1',
      actorRole: 'OWNER',
      kind: 'WARNING_30_DPD',
      channel: 'SMS',
      message: '30 DPD notice',
    });
    engine.markNoticeDelivered(n30.noticeId);
    engine.updateDpd('agr-disp', 35);
    engine.applyPartialRestriction({
      agreementId: 'agr-disp',
      actorUid: 'owner-1',
      actorRole: 'OWNER',
      reason: '35 DPD',
    });

    const disp = engine.openDispute('agr-disp', 'cust-1', 'Payment receipt mismatch');
    assert.equal(disp.record.state, 'DISPUTE_PAUSED');
    assert.equal(disp.unlockCommand?.action, 'UNLOCK');
    assert.deepEqual(disp.record.activeRestrictions, []);
  });

  it('tracks 1-hour restoration SLA and calculates ₹250/hr breach liability on delayed confirmation', () => {
    const clock = new FakeClock('2027-01-01T10:00:00.000Z');
    const engine = new DeviceControlEngine(clock, TEST_KEYPAIR, 'k1', allFlagsEnabledTestConfig());
    engine.registerAgreementDevice({
      agreementId: 'agr-sla',
      organizationId: 'org-1',
      deviceId: 'dev-sla',
      customerUid: 'cust-1',
      outstandingPaise: 1590000,
      consentCaptured: true,
      isDeviceFinancingLoan: true,
    });
    engine.recordVerifiedPayment({
      agreementId: 'agr-sla',
      newOutstandingPaise: 1000000,
      actorUid: 'owner-1',
    });
    clock.advanceMinutes(125); // 65 min past 1-hour SLA -> 2h rounded up -> ₹500
    const confirmed = engine.confirmRestoration('agr-sla');
    assert.equal(confirmed.estimatedCompensationRupees, 500);
    assert.ok(engine.getAlerts('agr-sla').some((a) => a.type === 'RESTORE_SLA_BREACH'));
  });

  it('validates command signatures, expiry, replay/duplicates, wrong device, and offline retries', () => {
    const clock = new FakeClock('2027-01-01T10:00:00.000Z');
    const provider = new FakeDeviceControlProvider('SIMULATED_ONLY');
    const engine = new DeviceControlEngine(clock, TEST_KEYPAIR, 'k1', allFlagsEnabledTestConfig());
    engine.registerAgreementDevice({
      agreementId: 'agr-cmd',
      organizationId: 'org-1',
      deviceId: 'dev-cmd',
      customerUid: 'cust-1',
      outstandingPaise: 1000000,
      consentCaptured: true,
      isDeviceFinancingLoan: true,
    });
    const { command } = engine.unlockDevice({
      agreementId: 'agr-cmd',
      actorUid: 'owner-1',
      actorRole: 'OWNER',
      reason: 'Test signed command',
    });

    // Wrong device rejected
    assert.deepEqual(engine.verifyAndDeliverCommand('other-dev', command, provider), {
      accepted: false,
      reason: 'WRONG_DEVICE',
    });
    // Tampered signature rejected
    assert.deepEqual(
      engine.verifyAndDeliverCommand('dev-cmd', { ...command, signature: '0'.repeat(64) }, provider),
      { accepted: false, reason: 'INVALID_SIGNATURE' }
    );
    // Transient offline/provider failure marks FAILED (not consumed) so retry succeeds
    provider.failNextCount = 1;
    assert.deepEqual(engine.verifyAndDeliverCommand('dev-cmd', command, provider), {
      accepted: false,
      reason: 'PROVIDER_FAILED',
    });
    // Valid retry succeeds
    assert.deepEqual(engine.verifyAndDeliverCommand('dev-cmd', command, provider), {
      accepted: true,
    });
    // Replay/duplicate rejected
    assert.deepEqual(engine.verifyAndDeliverCommand('dev-cmd', command, provider), {
      accepted: false,
      reason: 'REPLAY_DETECTED',
    });
    // Expiry rejected
    const { command: expCmd } = engine.unlockDevice({
      agreementId: 'agr-cmd',
      actorUid: 'owner-1',
      actorRole: 'OWNER',
      reason: 'Expiry check',
    });
    clock.advanceMinutes(20);
    assert.deepEqual(engine.verifyAndDeliverCommand('dev-cmd', expCmd, provider), {
      accepted: false,
      reason: 'COMMAND_EXPIRED',
    });
  });

  it('handles customer-only ring timeout, TTL location, alert-only relocation, and factory reset authority', () => {
    const clock = new FakeClock('2027-01-01T10:00:00.000Z');
    const engine = new DeviceControlEngine(clock, TEST_KEYPAIR, 'k1', allFlagsEnabledTestConfig());
    engine.registerAgreementDevice({
      agreementId: 'agr-feat',
      organizationId: 'org-1',
      deviceId: 'dev-feat',
      customerUid: 'cust-1',
      outstandingPaise: 1000000,
      consentCaptured: true,
      authorityMode: 'AUTHORIZED_DEVICE_LOCK_MANAGER',
      isDeviceFinancingLoan: true,
    });

    // Unauthorized collector cannot trigger ring (even with customerRequested=true)
    assert.throws(
      () =>
        engine.requestCustomerRing('agr-feat', 'collector-1', {
          actorRole: 'COLLECTION_EXECUTIVE',
          customerRequested: true,
          reason: 'Claimed request',
        }),
      /customer request/i
    );
    // Authorized admin WITHOUT customerRequested=true cannot trigger ring
    assert.throws(
      () =>
        engine.requestCustomerRing('agr-feat', 'owner-1', {
          actorRole: 'OWNER',
          customerRequested: false,
          reason: 'Collections attempt',
        }),
      /customerRequested=true/i
    );
    // Authorized admin AT CUSTOMER REQUEST with reason succeeds & is logged
    const adminRing = engine.requestCustomerRing('agr-feat', 'owner-1', {
      actorRole: 'OWNER',
      customerRequested: true,
      reason: 'Customer called support to locate misplaced phone',
    });
    assert.ok(adminRing.record.activeRestrictions.includes('RINGING'));
    // Unauthorized random user cannot stop ring
    assert.throws(
      () => engine.stopRing('agr-feat', 'random-user', { actorRole: 'SALES_EXECUTIVE' }),
      /Only the linked customer/i
    );
    // Customer can stop ring started by admin
    const custStop = engine.stopRing('agr-feat', 'cust-1', { reason: 'Found phone' });
    assert.equal(custStop.command.action, 'STOP_RING');
    assert.ok(!custStop.record.activeRestrictions.includes('RINGING'));

    // Customer starts ring, authorized admin stops it
    const ring = engine.requestCustomerRing('agr-feat', 'cust-1');
    assert.ok(ring.record.activeRestrictions.includes('RINGING'));
    const adminStop = engine.stopRing('agr-feat', 'owner-1', {
      actorRole: 'OWNER',
      reason: 'Customer confirmed found via call',
    });
    assert.equal(adminStop.command.action, 'STOP_RING');

    // Auto-timeout stops ring and records audit entry
    engine.requestCustomerRing('agr-feat', 'cust-1');
    clock.advanceMinutes(3);
    const autoStops = engine.expireTimedOutRings();
    assert.equal(autoStops.length, 1);
    assert.equal(autoStops[0].action, 'STOP_RING');
    const ringLogs = engine.getRingLogs('agr-feat');
    assert.equal(ringLogs.length, 6);
    assert.equal(ringLogs[0].initiatorType, 'ADMIN_AT_CUSTOMER_REQUEST');
    assert.equal(ringLogs[0].customerRequested, true);

    // Location requires consent + visible notification
    assert.throws(
      () =>
        engine.recordLocationUpdate({
          agreementId: 'agr-feat',
          latitude: 23.0225,
          longitude: 72.5714,
          accuracyMeters: 15,
          visibleNotificationActive: true,
        }),
      /location consent/i
    );
    engine.setLocationConsent('agr-feat', 'cust-1', true);
    assert.throws(
      () =>
        engine.recordLocationUpdate({
          agreementId: 'agr-feat',
          latitude: 23.0225,
          longitude: 72.5714,
          accuracyMeters: 15,
          visibleNotificationActive: false,
        }),
      /visible notification/i
    );
    engine.recordLocationUpdate({
      agreementId: 'agr-feat',
      latitude: 23.0225,
      longitude: 72.5714,
      accuracyMeters: 15,
      visibleNotificationActive: true,
    });
    // Moved ~100m (< 5km threshold) -> NO relocation alert
    const smallMove = engine.recordLocationUpdate({
      agreementId: 'agr-feat',
      latitude: 23.0234,
      longitude: 72.5714,
      accuracyMeters: 15,
      visibleNotificationActive: true,
    });
    assert.equal(smallMove.relocationAlert, null);

    // Moved ~10km -> relocation alert emitted, NO auto-lock!
    const moved = engine.recordLocationUpdate({
      agreementId: 'agr-feat',
      latitude: 23.1225,
      longitude: 72.5714,
      accuracyMeters: 15,
      visibleNotificationActive: true,
    });
    assert.ok(moved.relocationAlert);
    assert.equal(moved.relocationAlert?.autoLockTriggered, false);
    assert.equal(engine.getRecord('agr-feat')?.state, 'ENROLLED');

    // Short retention pruning
    clock.advanceHours(73);
    assert.equal(engine.pruneExpiredLocations(), 3);

    // Public DLC mode does not expose DISALLOW_FACTORY_RESET
    assert.throws(
      () =>
        engine.applyFactoryResetBlock({
          agreementId: 'agr-feat',
          actorUid: 'owner-1',
          actorRole: 'OWNER',
        }),
      /unavailable under authority mode/i
    );

    // Device health recorded accurately
    const health = engine.recordDeviceHealth({
      agreementId: 'agr-feat',
      deviceId: 'dev-feat',
      appVersion: '1.0.0',
      permissions: { NOTIFICATIONS: true, LOCATION: true },
      connectivity: 'ONLINE',
      pendingCommandCount: 0,
      failedCommandCount: 0,
      activeRestrictions: [],
      providerMode: 'SIMULATED_ONLY',
    });
    assert.equal(health.appVersion, '1.0.0');
  });

  it('automatically lifts active restrictions when a feature flag turns OFF and enforces permanent release + offline token', () => {
    const clock = new FakeClock('2027-01-01T10:00:00.000Z');
    const engine = new DeviceControlEngine(clock, TEST_KEYPAIR, 'k1', allFlagsEnabledTestConfig());
    engine.registerAgreementDevice({
      agreementId: 'agr-rel',
      organizationId: 'org-1',
      deviceId: 'dev-rel',
      customerUid: 'cust-1',
      outstandingPaise: 1590000,
      consentCaptured: true,
      authorityMode: 'DEVICE_OWNER_TEST',
      isDeviceFinancingLoan: true,
    });
    engine.updateDpd('agr-rel', 31);
    assert.throws(
      () =>
        engine.applyPartialRestriction({
          agreementId: 'agr-rel',
          actorUid: 'owner-1',
          actorRole: 'OWNER',
          reason: 'No notice delivered yet',
        }),
      /notice must be delivered/i
    );
    const n30 = engine.sendNotice({
      agreementId: 'agr-rel',
      actorUid: 'owner-1',
      actorRole: 'OWNER',
      kind: 'WARNING_30_DPD',
      channel: 'SMS',
      message: '30 DPD notice',
    });
    engine.markNoticeDelivered(n30.noticeId);
    engine.applyPartialRestriction({
      agreementId: 'agr-rel',
      actorUid: 'owner-1',
      actorRole: 'OWNER',
      reason: '31 DPD',
    });
    engine.applyFactoryResetBlock({
      agreementId: 'agr-rel',
      actorUid: 'owner-1',
      actorRole: 'OWNER',
    });

    const lifts = engine.updateConfig(
      allFlagsEnabledTestConfig({ lock: false, factoryResetBlock: false }),
      'ops-admin'
    );
    assert.ok(lifts.some((c) => c.action === 'UNLOCK'));
    assert.ok(lifts.some((c) => c.action === 'CLEAR_FACTORY_RESET_BLOCK'));
    assert.deepEqual(engine.getRecord('agr-rel')?.activeRestrictions, []);

    const release = engine.recordVerifiedPayment({
      agreementId: 'agr-rel',
      newOutstandingPaise: 0,
      actorUid: 'owner-1',
    });
    assert.equal(release.record.state, 'RELEASE_PENDING');
    const retryCmd = engine.retryReleaseUntilConfirmed('agr-rel', 'system');
    assert.equal(retryCmd.action, 'RELEASE');

    const offlineToken = engine.initiateRelease({
      agreementId: 'agr-rel',
      actorUid: 'owner-1',
      actorRole: 'OWNER',
      reason: 'Issue fresh offline release token',
    }).offlineToken;

    assert.throws(
      () =>
        engine.redeemOfflineReleaseToken('dev-rel', {
          ...offlineToken,
          signature: 'f'.repeat(64),
        }),
      /Invalid offline release token signature/i
    );
    assert.throws(
      () => engine.redeemOfflineReleaseToken('wrong-dev', offlineToken),
      /does not match/i
    );
    const released = engine.redeemOfflineReleaseToken('dev-rel', offlineToken);
    assert.equal(released.state, 'RELEASED');
    assert.equal(released.isPermanentlyReleased, true);

    assert.throws(
      () => engine.redeemOfflineReleaseToken('dev-rel', offlineToken),
      /already used/i
    );
    const expiredToken = engine.initiateRelease({
      agreementId: 'agr-rel',
      actorUid: 'owner-1',
      actorRole: 'OWNER',
      reason: 'Expiry test token',
    }).offlineToken;
    clock.advanceHours(73);
    assert.throws(
      () => engine.redeemOfflineReleaseToken('dev-rel', expiredToken),
      /expired/i
    );
    engine.updateConfig(allFlagsEnabledTestConfig(), 'ops-admin');
    assert.throws(
      () =>
        engine.applyPartialRestriction({
          agreementId: 'agr-rel',
          actorUid: 'owner-1',
          actorRole: 'OWNER',
          reason: 'Attempt re-lock after release',
        }),
      /permanently released/i
    );
  });

  it('guarantees unlock, stop-ring, and zero-balance release never depend on flags', () => {
    const clock = new FakeClock('2027-01-01T10:00:00.000Z');
    const engine = new DeviceControlEngine(clock, TEST_KEYPAIR, 'k1', allFlagsEnabledTestConfig());
    engine.registerAgreementDevice({
      agreementId: 'agr-flagfree',
      organizationId: 'org-1',
      deviceId: 'dev-flagfree',
      customerUid: 'cust-1',
      outstandingPaise: 100000,
      consentCaptured: true,
      isDeviceFinancingLoan: true,
    });
    const n30 = engine.sendNotice({
      agreementId: 'agr-flagfree',
      actorUid: 'owner-1',
      actorRole: 'OWNER',
      kind: 'WARNING_30_DPD',
      channel: 'SMS',
      message: '30 DPD notice',
    });
    engine.markNoticeDelivered(n30.noticeId);
    engine.updateDpd('agr-flagfree', 32);
    engine.applyPartialRestriction({
      agreementId: 'agr-flagfree',
      actorUid: 'owner-1',
      actorRole: 'OWNER',
      reason: '32 DPD',
    });
    engine.requestCustomerRing('agr-flagfree', 'cust-1');

    const lifts = engine.updateConfig(DEVICE_RESTRICTION_CONFIG, 'ops-admin');
    assert.ok(lifts.some((c) => c.action === 'UNLOCK'));
    assert.ok(lifts.some((c) => c.action === 'STOP_RING'));

    assert.equal(
      engine.unlockDevice({
        agreementId: 'agr-flagfree',
        actorUid: 'owner-1',
        actorRole: 'OWNER',
        reason: 'Emergency manual unlock',
      }).command.action,
      'UNLOCK'
    );
    assert.equal(
      engine.stopRing('agr-flagfree', 'owner-1', { actorRole: 'OWNER' }).command.action,
      'STOP_RING'
    );
    const rel = engine.recordVerifiedPayment({
      agreementId: 'agr-flagfree',
      newOutstandingPaise: 0,
      actorUid: 'owner-1',
    });
    assert.equal(rel.record.state, 'RELEASE_PENDING');
    assert.equal(rel.command.action, 'RELEASE');
  });

  it('uses asymmetric ECDSA P-256 so public-key verification succeeds and attacker keys cannot forge commands or tokens', () => {
    const clock = new FakeClock('2027-01-01T10:00:00.000Z');
    const provider = new FakeDeviceControlProvider('SIMULATED_ONLY');
    const engine = new DeviceControlEngine(clock, TEST_KEYPAIR, 'ecdsa-test-v1', allFlagsEnabledTestConfig());
    engine.registerAgreementDevice({
      agreementId: 'agr-ecdsa',
      organizationId: 'org-1',
      deviceId: 'dev-ecdsa',
      customerUid: 'cust-1',
      outstandingPaise: 1590000,
      consentCaptured: true,
      isDeviceFinancingLoan: true,
    });
    const n30 = engine.sendNotice({
      agreementId: 'agr-ecdsa',
      actorUid: 'owner-1',
      actorRole: 'OWNER',
      kind: 'WARNING_30_DPD',
      channel: 'SMS',
      message: '30 DPD notice',
    });
    engine.markNoticeDelivered(n30.noticeId);
    engine.updateDpd('agr-ecdsa', 60);

    // Missing 60-DPD delivered notice blocks full restriction approval
    assert.throws(
      () =>
        engine.requestFullRestrictionApproval({
          agreementId: 'agr-ecdsa',
          requesterUid: 'mgr-1',
          requesterRole: 'BRANCH_MANAGER',
          reason: 'Missing 60 DPD notice',
        }),
      /60-DPD final advance notice/i
    );
    const n60 = engine.sendNotice({
      agreementId: 'agr-ecdsa',
      actorUid: 'owner-1',
      actorRole: 'OWNER',
      kind: 'FINAL_WARNING_60_DPD',
      channel: 'PUSH',
      message: 'Final 60 DPD notice',
    });
    engine.markNoticeDelivered(n60.noticeId);

    // Unauthorized role cannot approve 2-person full restriction
    const req = engine.requestFullRestrictionApproval({
      agreementId: 'agr-ecdsa',
      requesterUid: 'mgr-1',
      requesterRole: 'BRANCH_MANAGER',
      reason: '60 DPD check',
    });
    assert.throws(
      () =>
        engine.reviewFullRestrictionApproval({
          requestId: req.requestId,
          approverUid: 'collector-1',
          approverRole: 'COLLECTION_EXECUTIVE',
          decision: 'APPROVE',
          note: 'Unauthorized approval',
        }),
      /not authorized/i
    );

    const { command } = engine.applyPartialRestriction({
      agreementId: 'agr-ecdsa',
      actorUid: 'owner-1',
      actorRole: 'OWNER',
      reason: 'Test ECDSA signed restriction',
    });
    const canonicalCmd = [
      command.commandId,
      command.agreementId,
      command.deviceId,
      command.action,
      command.issuedAt,
      command.expiresAt,
      command.nonce,
      command.keyId,
      command.issuerUid,
      command.approverUid ?? '',
      command.autoStopAt ?? '',
    ].join('|');

    // Public key verifies valid server signature
    assert.equal(verifyEcdsaSignature(engine.publicKeyPem, canonicalCmd, command.signature), true);
    // Public key cannot be used to sign
    assert.throws(() => ecdsaSignPayload(engine.publicKeyPem, canonicalCmd));
    // Forged signature signed with attacker's ECDSA private key is rejected
    const forgedSig = ecdsaSignPayload(ATTACKER_KEYPAIR.privateKeyPem, canonicalCmd);
    assert.equal(verifyEcdsaSignature(engine.publicKeyPem, canonicalCmd, forgedSig), false);
    assert.deepEqual(
      engine.verifyAndDeliverCommand('dev-ecdsa', { ...command, signature: forgedSig }, provider),
      { accepted: false, reason: 'INVALID_SIGNATURE' }
    );

    // Issue offline release token, verify tampering agreementId fails, then release permanently
    const { offlineToken } = engine.initiateRelease({
      agreementId: 'agr-ecdsa',
      actorUid: 'owner-1',
      actorRole: 'OWNER',
      reason: 'Permanent release',
    });
    assert.throws(
      () =>
        engine.redeemOfflineReleaseToken('dev-ecdsa', {
          ...offlineToken,
          agreementId: 'agr-other',
        }),
      /Invalid offline release token signature/i
    );
    const released = engine.redeemOfflineReleaseToken('dev-ecdsa', offlineToken);
    assert.equal(released.state, 'RELEASED');

    // Pre-issued restriction command CANNOT be delivered after permanent release
    assert.deepEqual(engine.verifyAndDeliverCommand('dev-ecdsa', command, provider), {
      accepted: false,
      reason: 'ALREADY_RELEASED',
    });
    // Full-restriction request is also blocked on a released device
    assert.throws(
      () =>
        engine.requestFullRestrictionApproval({
          agreementId: 'agr-ecdsa',
          requesterUid: 'mgr-1',
          requesterRole: 'BRANCH_MANAGER',
          reason: 'Should fail on released device',
        }),
      /permanently released/i
    );
  });

  it('rejects missing or retired keys even for UNLOCK/RELEASE/offline release and supports seamless key rotation', () => {
    const clock = new FakeClock('2027-01-01T10:00:00.000Z');
    const provider = new FakeDeviceControlProvider('SIMULATED_ONLY');
    const kp1 = generateEcdsaP256KeyPair();
    const kp2 = generateEcdsaP256KeyPair();
    const engine = new DeviceControlEngine(clock, kp1, 'k1', allFlagsEnabledTestConfig());
    engine.registerAgreementDevice({
      agreementId: 'agr-rot',
      organizationId: 'org-1',
      deviceId: 'dev-rot',
      customerUid: 'cust-1',
      outstandingPaise: 1000000,
      consentCaptured: true,
      isDeviceFinancingLoan: true,
    });

    const unlockK1 = engine.unlockDevice({
      agreementId: 'agr-rot',
      actorUid: 'owner-1',
      actorRole: 'OWNER',
      reason: 'Unlock signed with k1',
    }).command;
    const relK1 = engine.initiateRelease({
      agreementId: 'agr-rot',
      actorUid: 'owner-1',
      actorRole: 'OWNER',
      reason: 'Release signed with k1',
    });

    // Empty/missing public key ring MUST reject everything (no signature bypass)
    const emptyRing = new PublicKeyRing({}, '');
    assert.deepEqual(engine.verifyAndDeliverCommand('dev-rot', unlockK1, provider, emptyRing), {
      accepted: false,
      reason: 'KEY_MISSING_OR_UNKNOWN',
    });
    assert.deepEqual(engine.verifyAndDeliverCommand('dev-rot', relK1.command, provider, emptyRing), {
      accepted: false,
      reason: 'KEY_MISSING_OR_UNKNOWN',
    });
    assert.throws(
      () => engine.redeemOfflineReleaseToken('dev-rot', relK1.offlineToken, emptyRing),
      /KEY_MISSING_OR_UNKNOWN/
    );

    // Rotate server to k2 keeping k1 in overlap ring: BOTH k1 and k2 succeed
    engine.rotateSigningKey(kp2, 'k2', true);
    const unlockK2 = engine.unlockDevice({
      agreementId: 'agr-rot',
      actorUid: 'owner-1',
      actorRole: 'OWNER',
      reason: 'Unlock signed with k2',
    }).command;
    assert.deepEqual(engine.verifyAndDeliverCommand('dev-rot', unlockK1, provider), {
      accepted: true,
    });
    assert.deepEqual(engine.verifyAndDeliverCommand('dev-rot', unlockK2, provider), {
      accepted: true,
    });

    // Retire k1: old k1 command + offline token fail, new k2 UNLOCK/RELEASE/offline token succeed
    engine.publicKeyRing.retireKey('k1');
    const staleK1Unlock = { ...unlockK1, commandId: 'cmd_stale_k1', nonce: 'nonce_stale_k1' };
    assert.deepEqual(engine.verifyAndDeliverCommand('dev-rot', staleK1Unlock, provider), {
      accepted: false,
      reason: 'KEY_MISSING_OR_UNKNOWN',
    });
    assert.throws(
      () => engine.redeemOfflineReleaseToken('dev-rot', relK1.offlineToken),
      /KEY_MISSING_OR_UNKNOWN/
    );
    const relK2 = engine.initiateRelease({
      agreementId: 'agr-rot',
      actorUid: 'owner-1',
      actorRole: 'OWNER',
      reason: 'Release signed with k2 after k1 retired',
    });
    assert.deepEqual(engine.verifyAndDeliverCommand('dev-rot', relK2.command, provider), {
      accepted: true,
    });
    const released = engine.redeemOfflineReleaseToken('dev-rot', relK2.offlineToken);
    assert.equal(released.state, 'RELEASED');
  });

  it('persists used command IDs, nonces, and offline release codes across restarts and reboots', () => {
    const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), 'emiguard-replay-'));
    const storeFile = path.join(tmpDir, 'replay-nonces.json');
    try {
      const clock = new FakeClock('2027-01-01T10:00:00.000Z');
      const provider = new FakeDeviceControlProvider('SIMULATED_ONLY');
      const kp = generateEcdsaP256KeyPair();

      // Session 1: before app restart / phone reboot
      const store1 = new FileReplayNonceStore(storeFile);
      const engine1 = new DeviceControlEngine(clock, kp, 'k1', allFlagsEnabledTestConfig(), {
        replayStore: store1,
      });
      engine1.registerAgreementDevice({
        agreementId: 'agr-reboot',
        organizationId: 'org-1',
        deviceId: 'dev-reboot',
        customerUid: 'cust-1',
        outstandingPaise: 1000000,
        consentCaptured: true,
        isDeviceFinancingLoan: true,
      });
      const cmd = engine1.unlockDevice({
        agreementId: 'agr-reboot',
        actorUid: 'owner-1',
        actorRole: 'OWNER',
        reason: 'Pre-reboot unlock',
      }).command;
      const offTok = engine1.initiateRelease({
        agreementId: 'agr-reboot',
        actorUid: 'owner-1',
        actorRole: 'OWNER',
        reason: 'Pre-reboot release',
      }).offlineToken;

      assert.deepEqual(engine1.verifyAndDeliverCommand('dev-reboot', cmd, provider), {
        accepted: true,
      });
      assert.equal(engine1.redeemOfflineReleaseToken('dev-reboot', offTok).state, 'RELEASED');

      // Session 2: brand-new FileReplayNonceStore & DeviceControlEngine simulating full reboot
      const store2 = new FileReplayNonceStore(storeFile);
      const engine2 = new DeviceControlEngine(clock, kp, 'k1', allFlagsEnabledTestConfig(), {
        replayStore: store2,
      });
      engine2.registerAgreementDevice({
        agreementId: 'agr-reboot',
        organizationId: 'org-1',
        deviceId: 'dev-reboot',
        customerUid: 'cust-1',
        outstandingPaise: 1000000,
        consentCaptured: true,
        isDeviceFinancingLoan: true,
      });

      // Used command rejected by ID & nonce after reboot
      assert.deepEqual(engine2.verifyAndDeliverCommand('dev-reboot', cmd, provider), {
        accepted: false,
        reason: 'REPLAY_DETECTED',
      });
      // Re-using commandId with a fresh nonce also blocked
      assert.deepEqual(
        engine2.verifyAndDeliverCommand('dev-reboot', { ...cmd, nonce: 'fresh-nonce-999' }, provider),
        { accepted: false, reason: 'REPLAY_DETECTED' }
      );
      // Used offline release code rejected after reboot
      assert.throws(
        () => engine2.redeemOfflineReleaseToken('dev-reboot', offTok),
        /already used/i
      );
      // Re-using tokenId with fresh nonce also blocked
      assert.throws(
        () => engine2.redeemOfflineReleaseToken('dev-reboot', { ...offTok, nonce: 'fresh-tok-nonce' }),
        /already used/i
      );
    } finally {
      fs.rmSync(tmpDir, { recursive: true, force: true });
    }
  });
});
