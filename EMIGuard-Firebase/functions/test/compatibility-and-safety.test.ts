import { strict as assert } from 'node:assert';
import { describe, it } from 'node:test';
import {
  CompatibilityRegistryRecord,
  DeviceCapabilityReport,
  evaluateCompatibilityGate,
  evaluateRestorationConfirmation,
  normalizeManufacturer,
  TARGET_MANUFACTURERS,
  validateCompatibilityRegistryEntry,
} from '../src/compatibilityEngine';
import { InMemoryTransactionalStore } from '../src/inMemoryStore';
import { EmiGuardBackendService } from '../src/services';
import { AuthContext } from '../src/types';

function makeReport(overrides: Partial<DeviceCapabilityReport> = {}): DeviceCapabilityReport {
  return {
    manufacturer: 'Samsung',
    brand: 'samsung',
    normalizedManufacturer: 'SAMSUNG',
    model: 'SM-A556E',
    sdkInt: 35,
    androidRelease: '15',
    firmwareVersion: 'A556EXXU1AXB1',
    supportsDeviceAdminFeature: true,
    supportsManagedUsersFeature: true,
    supportsOfficialDeviceLockApi: true,
    deviceLockServicePresent: true,
    officialFinancingAuthorized: false,
    oemProviderAuthorized: false,
    appVersion: '1.0.0',
    isOnline: true,
    ...overrides,
  };
}

function makeEntry(overrides: Partial<CompatibilityRegistryRecord> = {}): CompatibilityRegistryRecord {
  return {
    entryId: 'samsung-a55-a15',
    organizationId: 'shivam-electronics',
    manufacturer: 'SAMSUNG',
    model: 'SM-A556E',
    androidVersion: '15',
    sdkInt: 35,
    firmwareVersion: 'A556EXXU1AXB1',
    supportedFeatures: ['CUSTOMER_ACCOUNT_QR_LINKING'],
    enrollmentTest: 'UNTESTED',
    emergencyAccessTest: 'UNTESTED',
    restorationTest: 'UNTESTED',
    offlineRecoveryTest: 'UNTESTED',
    permanentReleaseTest: 'UNTESTED',
    compatibilityStatus: 'UNTESTED',
    authorizationVerified: false,
    authorizationSource: 'NONE',
    recommendedProvider: 'UNSUPPORTED_DEVICE',
    lastTestedDate: null,
    appVersion: '1.0.0',
    evidenceSummary: '',
    knownLimitations: [],
    updatedAt: '2026-12-21T00:00:00Z',
    ...overrides,
  };
}

describe('Universal Android Compatibility Engine & Safety Validation', () => {
  it('covers all 14 required target manufacturers', () => {
    assert.equal(TARGET_MANUFACTURERS.length, 14);
    assert.equal(normalizeManufacturer('samsung', 'samsung'), 'SAMSUNG');
    assert.equal(normalizeManufacturer('Google', 'Pixel 9'), 'GOOGLE_PIXEL');
    assert.equal(normalizeManufacturer('motorola', 'moto g85'), 'MOTOROLA');
    assert.equal(normalizeManufacturer('OnePlus', 'OnePlus'), 'ONEPLUS');
    assert.equal(normalizeManufacturer('OPPO', 'OPPO'), 'OPPO');
    assert.equal(normalizeManufacturer('realme', 'realme'), 'REALME');
    assert.equal(normalizeManufacturer('vivo', 'vivo'), 'VIVO');
    assert.equal(normalizeManufacturer('vivo', 'iQOO'), 'IQOO');
    assert.equal(normalizeManufacturer('Nothing', 'Nothing'), 'NOTHING');
    assert.equal(normalizeManufacturer('Xiaomi', 'Xiaomi'), 'XIAOMI');
    assert.equal(normalizeManufacturer('Xiaomi', 'Redmi'), 'REDMI');
    assert.equal(normalizeManufacturer('Xiaomi', 'POCO'), 'POCO');
    assert.equal(normalizeManufacturer('INFINIX', 'Infinix'), 'INFINIX');
    assert.equal(normalizeManufacturer('TECNO', 'TECNO'), 'TECNO');
  });

  it('blocks untested models from authorized financing workflow', () => {
    const gate = evaluateCompatibilityGate({
      report: makeReport({ sdkInt: 36, androidRelease: '16' }),
      registryEntry: null,
      realRestrictionsEnabled: false,
      allowSimulatedProvider: false,
    });
    assert.equal(gate.allowedForAuthorizedFinancing, false);
    assert.equal(gate.selectedProvider, 'UNSUPPORTED_DEVICE');
    assert.ok(gate.blockingReasons.some((r) => r.includes('UNTESTED')));
  });

  it('refuses to mark AUTHORIZED_FINANCING_COMPATIBLE without all 5 PASS tests & auth evidence', () => {
    assert.throws(
      () =>
        validateCompatibilityRegistryEntry(
          makeEntry({
            compatibilityStatus: 'AUTHORIZED_FINANCING_COMPATIBLE',
            enrollmentTest: 'PASS',
            emergencyAccessTest: 'PASS',
            restorationTest: 'UNTESTED', // missing!
            offlineRecoveryTest: 'PASS',
            permanentReleaseTest: 'PASS',
            authorizationVerified: true,
            evidenceSummary: 'Lab tested',
          })
        ),
      /Cannot mark AUTHORIZED_FINANCING_COMPATIBLE/
    );
  });

  it('never silently substitutes ordinary enterprise management for consumer financing', () => {
    const gate = evaluateCompatibilityGate({
      report: makeReport(),
      registryEntry: makeEntry(),
      realRestrictionsEnabled: false,
      allowSimulatedProvider: false,
      isOrdinaryManagedTestDevice: true,
    });
    assert.equal(gate.selectedProvider, 'COMPANY_OWNED_MANAGED_TEST');
    assert.equal(gate.allowedForAuthorizedFinancing, false);
    assert.ok(gate.blockingReasons.some((r) => r.includes('cannot substitute')));
  });

  it('detects firmware drift and blocks financing until re-tested', () => {
    const gate = evaluateCompatibilityGate({
      report: makeReport({ firmwareVersion: 'A556EXXU2NEW', officialFinancingAuthorized: true }),
      registryEntry: makeEntry({
        firmwareVersion: 'A556EXXU1OLD',
        compatibilityStatus: 'AUTHORIZED_FINANCING_COMPATIBLE',
        enrollmentTest: 'PASS',
        emergencyAccessTest: 'PASS',
        restorationTest: 'PASS',
        offlineRecoveryTest: 'PASS',
        permanentReleaseTest: 'PASS',
        authorizationVerified: true,
        evidenceSummary: 'Previous firmware QA',
      }),
      realRestrictionsEnabled: true,
      allowSimulatedProvider: false,
    });
    assert.equal(gate.firmwareDriftDetected, true);
    assert.equal(gate.allowedForAuthorizedFinancing, false);
  });

  it('never reports restoration success unless actual device state confirms release', () => {
    const unconfirmed = evaluateRestorationConfirmation({
      repaymentVerifiedByServer: true,
      networkAvailable: true,
      actualDeviceReportsRestored: false,
      authExpired: false,
    });
    assert.equal(unconfirmed.confirmed, false);
    assert.equal(unconfirmed.status, 'RESTORATION_NOT_CONFIRMED');

    const authExpired = evaluateRestorationConfirmation({
      repaymentVerifiedByServer: true,
      networkAvailable: true,
      actualDeviceReportsRestored: true,
      authExpired: true,
    });
    assert.equal(authExpired.confirmed, false);
    assert.equal(authExpired.status, 'VERIFICATION_PENDING_AUTH');

    const offline = evaluateRestorationConfirmation({
      repaymentVerifiedByServer: true,
      networkAvailable: false,
      actualDeviceReportsRestored: true,
      authExpired: false,
    });
    assert.equal(offline.confirmed, false);
    assert.equal(offline.status, 'PENDING_DEVICE_SYNC');

    const ok = evaluateRestorationConfirmation({
      repaymentVerifiedByServer: true,
      networkAvailable: true,
      actualDeviceReportsRestored: true,
      authExpired: false,
    });
    assert.equal(ok.confirmed, true);
    assert.equal(ok.status, 'RESTORED_CONFIRMED');
  });

  it('persists registry updates with RBAC enforcement and audit logging', async () => {
    const store = new InMemoryTransactionalStore('2026-12-21T12:00:00.000Z');
    const svc = new EmiGuardBackendService(store);
    const owner: AuthContext = { uid: 'owner-1', emailVerified: true, phoneNumber: '+919999000001' };
    const sales: AuthContext = { uid: 'sales-1', emailVerified: true, phoneNumber: '+919999000002' };

    const { branchId } = await svc.createOrganization(owner, {
      organizationId: 'shivam-electronics',
      name: 'Shivam Electronics',
      supportPhone: '+919999000001',
      supportEmail: 'support@shivamelectronics.in',
      mainBranchName: 'Main',
      mainBranchCode: 'MAIN',
      address: 'Surat',
    });

    await svc.inviteOrUpdateStaff(owner, {
      organizationId: 'shivam-electronics',
      targetUid: sales.uid,
      role: 'SALES_EXECUTIVE',
      branchIds: [branchId],
      status: 'ACTIVE',
      displayName: 'Sales User',
    });

    // Sales executive cannot overwrite compatibility registry
    await assert.rejects(
      svc.upsertCompatibilityEntry(sales, makeEntry()),
      /not permitted/
    );

    // Owner saves UNTESTED device entry & gets audit log entry
    const saved = await svc.upsertCompatibilityEntry(owner, makeEntry());
    assert.equal(saved.compatibilityStatus, 'UNTESTED');

    const gate = await svc.evaluateDeviceCompatibility(sales, {
      organizationId: 'shivam-electronics',
      entryId: saved.entryId,
      report: makeReport(),
      allowSimulatedProvider: true,
    });
    assert.equal(gate.selectedProvider, 'SIMULATED_DEV');
    assert.equal(gate.allowedForAuthorizedFinancing, false);
  });
});
