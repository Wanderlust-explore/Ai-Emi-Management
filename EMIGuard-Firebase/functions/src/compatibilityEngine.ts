import { DomainError } from './types';

export type TargetManufacturer =
  | 'SAMSUNG'
  | 'GOOGLE_PIXEL'
  | 'MOTOROLA'
  | 'ONEPLUS'
  | 'OPPO'
  | 'REALME'
  | 'VIVO'
  | 'IQOO'
  | 'NOTHING'
  | 'XIAOMI'
  | 'REDMI'
  | 'POCO'
  | 'INFINIX'
  | 'TECNO'
  | 'OTHER';

export const TARGET_MANUFACTURERS: TargetManufacturer[] = [
  'SAMSUNG',
  'GOOGLE_PIXEL',
  'MOTOROLA',
  'ONEPLUS',
  'OPPO',
  'REALME',
  'VIVO',
  'IQOO',
  'NOTHING',
  'XIAOMI',
  'REDMI',
  'POCO',
  'INFINIX',
  'TECNO',
];

export type CompatibilityStatus =
  | 'UNTESTED'
  | 'TESTING_IN_PROGRESS'
  | 'COMPATIBLE_ORDINARY_MANAGEMENT'
  | 'AUTHORIZED_FINANCING_COMPATIBLE'
  | 'PARTIALLY_SUPPORTED'
  | 'UNSUPPORTED'
  | 'REGRESSION_DETECTED';

export type TestOutcome = 'UNTESTED' | 'PASS' | 'FAIL' | 'PARTIAL' | 'BLOCKED';

export type ProviderKind =
  | 'COMPANY_OWNED_MANAGED_TEST'
  | 'AUTHORIZED_DEVICE_LOCK_MANAGER'
  | 'AUTHORIZED_OEM_FINANCING'
  | 'SIMULATED_DEV'
  | 'UNSUPPORTED_DEVICE';

export type OfficialDlcPartner = 'GLOBETEK' | 'TRUSTONIC' | 'UNSPECIFIED';

export const OFFICIAL_DLC_PARTNERS: OfficialDlcPartner[] = ['GLOBETEK', 'TRUSTONIC'];

export interface DeviceCapabilityReport {
  manufacturer: string;
  brand: string;
  normalizedManufacturer: TargetManufacturer;
  model: string;
  sdkInt: number;
  androidRelease: string;
  firmwareVersion: string;
  supportsDeviceAdminFeature: boolean;
  supportsManagedUsersFeature: boolean;
  supportsOfficialDeviceLockApi: boolean;
  deviceLockServicePresent: boolean;
  officialFinancingAuthorized: boolean;
  oemProviderAuthorized: boolean;
  appVersion: string;
  isOnline: boolean;
}

export interface CompatibilityRegistryRecord {
  entryId: string;
  organizationId: string;
  manufacturer: TargetManufacturer;
  model: string;
  androidVersion: string;
  sdkInt: number;
  firmwareVersion: string;
  supportedFeatures: string[];
  enrollmentTest: TestOutcome;
  emergencyAccessTest: TestOutcome;
  restorationTest: TestOutcome;
  offlineRecoveryTest: TestOutcome;
  permanentReleaseTest: TestOutcome;
  compatibilityStatus: CompatibilityStatus;
  authorizationVerified: boolean;
  authorizationSource: string;
  recommendedProvider: ProviderKind;
  lastTestedDate: string | null;
  appVersion: string;
  evidenceSummary: string;
  knownLimitations: string[];
  updatedAt: string;
}

export interface CompatibilityGateResult {
  allowedForAuthorizedFinancing: boolean;
  selectedProvider: ProviderKind;
  isSimulated: boolean;
  blockingReasons: string[];
  firmwareDriftDetected: boolean;
}

export function normalizeManufacturer(manufacturer: string, brand: string): TargetManufacturer {
  const m = manufacturer.trim().toLowerCase();
  const b = brand.trim().toLowerCase();
  if (b.includes('poco')) return 'POCO';
  if (b.includes('redmi')) return 'REDMI';
  if (b.includes('iqoo')) return 'IQOO';
  if (b.includes('realme') || m.includes('realme')) return 'REALME';
  if (m.includes('samsung')) return 'SAMSUNG';
  if (m.includes('google') || b.includes('pixel')) return 'GOOGLE_PIXEL';
  if (m.includes('motorola') || b.includes('moto')) return 'MOTOROLA';
  if (m.includes('oneplus')) return 'ONEPLUS';
  if (m.includes('oppo')) return 'OPPO';
  if (m.includes('vivo')) return 'VIVO';
  if (m.includes('nothing')) return 'NOTHING';
  if (m.includes('xiaomi') || b.includes('xiaomi')) return 'XIAOMI';
  if (m.includes('infinix') || b.includes('infinix')) return 'INFINIX';
  if (m.includes('tecno') || b.includes('tecno')) return 'TECNO';
  return 'OTHER';
}

/**
 * Validates whether a device record may enter an authorized financing workflow.
 * Never marks untested models compatible, never substitutes ordinary enterprise management,
 * and rejects firmware drift until re-tested.
 */
export function evaluateCompatibilityGate(params: {
  report: DeviceCapabilityReport;
  registryEntry: CompatibilityRegistryRecord | null;
  realRestrictionsEnabled: boolean;
  allowSimulatedProvider: boolean;
  isOrdinaryManagedTestDevice?: boolean;
}): CompatibilityGateResult {
  const blockers: string[] = [];
  const { report, registryEntry } = params;

  const firmwareDriftDetected =
    registryEntry !== null &&
    registryEntry.firmwareVersion !== '' &&
    registryEntry.firmwareVersion !== report.firmwareVersion;

  if (firmwareDriftDetected) {
    blockers.push(
      `Firmware changed (${registryEntry!.firmwareVersion} -> ${report.firmwareVersion}); re-test required.`
    );
  }

  if (params.isOrdinaryManagedTestDevice) {
    return {
      allowedForAuthorizedFinancing: false,
      selectedProvider:
        report.supportsManagedUsersFeature || report.supportsDeviceAdminFeature
          ? 'COMPANY_OWNED_MANAGED_TEST'
          : 'UNSUPPORTED_DEVICE',
      isSimulated: false,
      blockingReasons: [
        ...blockers,
        'Ordinary company-owned managed-device testing cannot substitute for authorized consumer financing.',
      ],
      firmwareDriftDetected,
    };
  }

  if (
    params.allowSimulatedProvider &&
    !report.officialFinancingAuthorized &&
    !report.oemProviderAuthorized
  ) {
    if (registryEntry?.compatibilityStatus === 'UNSUPPORTED') {
      return {
        allowedForAuthorizedFinancing: false,
        selectedProvider: 'UNSUPPORTED_DEVICE',
        isSimulated: false,
        blockingReasons: [...blockers, 'Model is marked UNSUPPORTED in compatibility registry.'],
        firmwareDriftDetected,
      };
    }
    return {
      allowedForAuthorizedFinancing: false,
      selectedProvider: 'SIMULATED_DEV',
      isSimulated: true,
      blockingReasons: [
        ...blockers,
        'SIMULATED_ONLY mode — real financing restrictions remain disabled until authorized.',
      ],
      firmwareDriftDetected,
    };
  }

  if (!params.realRestrictionsEnabled) {
    blockers.push('Commercial financing restrictions are hard-disabled pending authorization.');
  }
  if (!registryEntry || registryEntry.compatibilityStatus === 'UNTESTED') {
    blockers.push('Device model is UNTESTED — cannot enter authorized financing workflow.');
  } else if (registryEntry.compatibilityStatus !== 'AUTHORIZED_FINANCING_COMPATIBLE') {
    blockers.push(`Registry status is ${registryEntry.compatibilityStatus} (not authorized financing compatible).`);
  }
  if (!registryEntry?.authorizationVerified) {
    blockers.push('Registry entry lacks verified authorization evidence.');
  }
  if (!report.officialFinancingAuthorized && !report.oemProviderAuthorized) {
    blockers.push('Neither DeviceLockManager nor OEM financing authorization is active.');
  }

  const eligible = blockers.length === 0;
  if (eligible) {
    return {
      allowedForAuthorizedFinancing: true,
      selectedProvider:
        report.supportsOfficialDeviceLockApi &&
        report.deviceLockServicePresent &&
        report.officialFinancingAuthorized
          ? 'AUTHORIZED_DEVICE_LOCK_MANAGER'
          : 'AUTHORIZED_OEM_FINANCING',
      isSimulated: false,
      blockingReasons: [],
      firmwareDriftDetected: false,
    };
  }

  return {
    allowedForAuthorizedFinancing: false,
    selectedProvider: 'UNSUPPORTED_DEVICE',
    isSimulated: false,
    blockingReasons: blockers,
    firmwareDriftDetected,
  };
}

/**
 * Enforces that a registry entry can NEVER be saved as AUTHORIZED_FINANCING_COMPATIBLE
 * without PASS evidence on all 5 safety tests and verified authorization metadata.
 */
export function validateCompatibilityRegistryEntry(entry: CompatibilityRegistryRecord): void {
  if (!TARGET_MANUFACTURERS.includes(entry.manufacturer) && entry.manufacturer !== 'OTHER') {
    throw new DomainError('invalid-argument', `Unsupported manufacturer enum: ${entry.manufacturer}`);
  }
  if (!entry.model.trim() || !entry.firmwareVersion.trim() || !entry.androidVersion.trim()) {
    throw new DomainError('invalid-argument', 'Model, Android version, and firmware version are required');
  }
  if (entry.compatibilityStatus === 'AUTHORIZED_FINANCING_COMPATIBLE') {
    const allPass =
      entry.enrollmentTest === 'PASS' &&
      entry.emergencyAccessTest === 'PASS' &&
      entry.restorationTest === 'PASS' &&
      entry.offlineRecoveryTest === 'PASS' &&
      entry.permanentReleaseTest === 'PASS';
    if (!allPass || !entry.authorizationVerified || !entry.evidenceSummary.trim()) {
      throw new DomainError(
        'failed-precondition',
        'Cannot mark AUTHORIZED_FINANCING_COMPATIBLE without all 5 tests PASS, verified authorization, and evidence summary.'
      );
    }
  }
}

/**
 * Never reports restoration confirmed unless actual device state confirms release.
 */
export function evaluateRestorationConfirmation(params: {
  repaymentVerifiedByServer: boolean;
  networkAvailable: boolean;
  actualDeviceReportsRestored: boolean;
  authExpired: boolean;
}): { confirmed: boolean; status: string; reason: string } {
  if (params.authExpired) {
    return {
      confirmed: false,
      status: 'VERIFICATION_PENDING_AUTH',
      reason: 'Authentication expired; re-authenticate before confirming restoration.',
    };
  }
  if (!params.repaymentVerifiedByServer) {
    return {
      confirmed: false,
      status: 'REPAYMENT_UNVERIFIED',
      reason: 'Server has not verified full repayment.',
    };
  }
  if (!params.networkAvailable) {
    return {
      confirmed: false,
      status: 'PENDING_DEVICE_SYNC',
      reason: 'Device offline; confirmation pending reconnection.',
    };
  }
  if (!params.actualDeviceReportsRestored) {
    return {
      confirmed: false,
      status: 'RESTORATION_NOT_CONFIRMED',
      reason: 'Actual device state has not confirmed restoration yet.',
    };
  }
  return {
    confirmed: true,
    status: 'RESTORED_CONFIRMED',
    reason: 'Actual device state confirmed full release.',
  };
}
