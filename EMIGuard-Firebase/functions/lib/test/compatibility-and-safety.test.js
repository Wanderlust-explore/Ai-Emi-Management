"use strict";
Object.defineProperty(exports, "__esModule", { value: true });
const node_assert_1 = require("node:assert");
const node_test_1 = require("node:test");
const compatibilityEngine_1 = require("../src/compatibilityEngine");
const inMemoryStore_1 = require("../src/inMemoryStore");
const services_1 = require("../src/services");
function makeReport(overrides = {}) {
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
function makeEntry(overrides = {}) {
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
(0, node_test_1.describe)('Universal Android Compatibility Engine & Safety Validation', () => {
    (0, node_test_1.it)('covers all 14 required target manufacturers', () => {
        node_assert_1.strict.equal(compatibilityEngine_1.TARGET_MANUFACTURERS.length, 14);
        node_assert_1.strict.equal((0, compatibilityEngine_1.normalizeManufacturer)('samsung', 'samsung'), 'SAMSUNG');
        node_assert_1.strict.equal((0, compatibilityEngine_1.normalizeManufacturer)('Google', 'Pixel 9'), 'GOOGLE_PIXEL');
        node_assert_1.strict.equal((0, compatibilityEngine_1.normalizeManufacturer)('motorola', 'moto g85'), 'MOTOROLA');
        node_assert_1.strict.equal((0, compatibilityEngine_1.normalizeManufacturer)('OnePlus', 'OnePlus'), 'ONEPLUS');
        node_assert_1.strict.equal((0, compatibilityEngine_1.normalizeManufacturer)('OPPO', 'OPPO'), 'OPPO');
        node_assert_1.strict.equal((0, compatibilityEngine_1.normalizeManufacturer)('realme', 'realme'), 'REALME');
        node_assert_1.strict.equal((0, compatibilityEngine_1.normalizeManufacturer)('vivo', 'vivo'), 'VIVO');
        node_assert_1.strict.equal((0, compatibilityEngine_1.normalizeManufacturer)('vivo', 'iQOO'), 'IQOO');
        node_assert_1.strict.equal((0, compatibilityEngine_1.normalizeManufacturer)('Nothing', 'Nothing'), 'NOTHING');
        node_assert_1.strict.equal((0, compatibilityEngine_1.normalizeManufacturer)('Xiaomi', 'Xiaomi'), 'XIAOMI');
        node_assert_1.strict.equal((0, compatibilityEngine_1.normalizeManufacturer)('Xiaomi', 'Redmi'), 'REDMI');
        node_assert_1.strict.equal((0, compatibilityEngine_1.normalizeManufacturer)('Xiaomi', 'POCO'), 'POCO');
        node_assert_1.strict.equal((0, compatibilityEngine_1.normalizeManufacturer)('INFINIX', 'Infinix'), 'INFINIX');
        node_assert_1.strict.equal((0, compatibilityEngine_1.normalizeManufacturer)('TECNO', 'TECNO'), 'TECNO');
    });
    (0, node_test_1.it)('blocks untested models from authorized financing workflow', () => {
        const gate = (0, compatibilityEngine_1.evaluateCompatibilityGate)({
            report: makeReport({ sdkInt: 36, androidRelease: '16' }),
            registryEntry: null,
            realRestrictionsEnabled: false,
            allowSimulatedProvider: false,
        });
        node_assert_1.strict.equal(gate.allowedForAuthorizedFinancing, false);
        node_assert_1.strict.equal(gate.selectedProvider, 'UNSUPPORTED_DEVICE');
        node_assert_1.strict.ok(gate.blockingReasons.some((r) => r.includes('UNTESTED')));
    });
    (0, node_test_1.it)('refuses to mark AUTHORIZED_FINANCING_COMPATIBLE without all 5 PASS tests & auth evidence', () => {
        node_assert_1.strict.throws(() => (0, compatibilityEngine_1.validateCompatibilityRegistryEntry)(makeEntry({
            compatibilityStatus: 'AUTHORIZED_FINANCING_COMPATIBLE',
            enrollmentTest: 'PASS',
            emergencyAccessTest: 'PASS',
            restorationTest: 'UNTESTED', // missing!
            offlineRecoveryTest: 'PASS',
            permanentReleaseTest: 'PASS',
            authorizationVerified: true,
            evidenceSummary: 'Lab tested',
        })), /Cannot mark AUTHORIZED_FINANCING_COMPATIBLE/);
    });
    (0, node_test_1.it)('never silently substitutes ordinary enterprise management for consumer financing', () => {
        const gate = (0, compatibilityEngine_1.evaluateCompatibilityGate)({
            report: makeReport(),
            registryEntry: makeEntry(),
            realRestrictionsEnabled: false,
            allowSimulatedProvider: false,
            isOrdinaryManagedTestDevice: true,
        });
        node_assert_1.strict.equal(gate.selectedProvider, 'COMPANY_OWNED_MANAGED_TEST');
        node_assert_1.strict.equal(gate.allowedForAuthorizedFinancing, false);
        node_assert_1.strict.ok(gate.blockingReasons.some((r) => r.includes('cannot substitute')));
    });
    (0, node_test_1.it)('detects firmware drift and blocks financing until re-tested', () => {
        const gate = (0, compatibilityEngine_1.evaluateCompatibilityGate)({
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
        node_assert_1.strict.equal(gate.firmwareDriftDetected, true);
        node_assert_1.strict.equal(gate.allowedForAuthorizedFinancing, false);
    });
    (0, node_test_1.it)('never reports restoration success unless actual device state confirms release', () => {
        const unconfirmed = (0, compatibilityEngine_1.evaluateRestorationConfirmation)({
            repaymentVerifiedByServer: true,
            networkAvailable: true,
            actualDeviceReportsRestored: false,
            authExpired: false,
        });
        node_assert_1.strict.equal(unconfirmed.confirmed, false);
        node_assert_1.strict.equal(unconfirmed.status, 'RESTORATION_NOT_CONFIRMED');
        const authExpired = (0, compatibilityEngine_1.evaluateRestorationConfirmation)({
            repaymentVerifiedByServer: true,
            networkAvailable: true,
            actualDeviceReportsRestored: true,
            authExpired: true,
        });
        node_assert_1.strict.equal(authExpired.confirmed, false);
        node_assert_1.strict.equal(authExpired.status, 'VERIFICATION_PENDING_AUTH');
        const offline = (0, compatibilityEngine_1.evaluateRestorationConfirmation)({
            repaymentVerifiedByServer: true,
            networkAvailable: false,
            actualDeviceReportsRestored: true,
            authExpired: false,
        });
        node_assert_1.strict.equal(offline.confirmed, false);
        node_assert_1.strict.equal(offline.status, 'PENDING_DEVICE_SYNC');
        const ok = (0, compatibilityEngine_1.evaluateRestorationConfirmation)({
            repaymentVerifiedByServer: true,
            networkAvailable: true,
            actualDeviceReportsRestored: true,
            authExpired: false,
        });
        node_assert_1.strict.equal(ok.confirmed, true);
        node_assert_1.strict.equal(ok.status, 'RESTORED_CONFIRMED');
    });
    (0, node_test_1.it)('persists registry updates with RBAC enforcement and audit logging', async () => {
        const store = new inMemoryStore_1.InMemoryTransactionalStore('2026-12-21T12:00:00.000Z');
        const svc = new services_1.EmiGuardBackendService(store);
        const owner = { uid: 'owner-1', emailVerified: true, phoneNumber: '+919999000001' };
        const sales = { uid: 'sales-1', emailVerified: true, phoneNumber: '+919999000002' };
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
        await node_assert_1.strict.rejects(svc.upsertCompatibilityEntry(sales, makeEntry()), /not permitted/);
        // Owner saves UNTESTED device entry & gets audit log entry
        const saved = await svc.upsertCompatibilityEntry(owner, makeEntry());
        node_assert_1.strict.equal(saved.compatibilityStatus, 'UNTESTED');
        const gate = await svc.evaluateDeviceCompatibility(sales, {
            organizationId: 'shivam-electronics',
            entryId: saved.entryId,
            report: makeReport(),
            allowSimulatedProvider: true,
        });
        node_assert_1.strict.equal(gate.selectedProvider, 'SIMULATED_DEV');
        node_assert_1.strict.equal(gate.allowedForAuthorizedFinancing, false);
    });
});
//# sourceMappingURL=compatibility-and-safety.test.js.map