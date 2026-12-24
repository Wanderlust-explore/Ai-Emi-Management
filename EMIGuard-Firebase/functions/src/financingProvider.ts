import { REAL_DEVICE_RESTRICTIONS_ENABLED } from './featureFlags';
import { DomainError, ProviderStatusRecord } from './types';

/**
 * Modular device-financing provider boundary.
 * Real device restrictions are HARD-DISABLED until official Android/OEM platform
 * authorization, independent legal review, explicit customer consent, and physical
 * safety testing are documented and approved.
 */
export interface FinancingProviderAdapter {
  readonly providerId: string;
  readonly mode: 'SIMULATED_ONLY';
  reconcileStatus(params: {
    recordId: string;
    organizationId: string;
    agreementId: string;
    deviceId: string;
    linkedUserId: string | null;
    consentCaptured: boolean;
    hasOpenDispute: boolean;
    outstandingPaise: number;
    nowIso: string;
  }): ProviderStatusRecord;
}

export { REAL_DEVICE_RESTRICTIONS_ENABLED };

export class SimulatedFinancingProvider implements FinancingProviderAdapter {
  readonly providerId = 'emiguard-dev-simulator-v1';
  readonly mode = 'SIMULATED_ONLY' as const;

  reconcileStatus(params: {
    recordId: string;
    organizationId: string;
    agreementId: string;
    deviceId: string;
    linkedUserId: string | null;
    consentCaptured: boolean;
    hasOpenDispute: boolean;
    outstandingPaise: number;
    nowIso: string;
  }): ProviderStatusRecord {
    if (REAL_DEVICE_RESTRICTIONS_ENABLED) {
      throw new DomainError(
        'failed-precondition',
        'Real device restrictions are not authorized in this environment'
      );
    }

    let enrollmentStatus: ProviderStatusRecord['enrollmentStatus'];
    let deviceStatusLabel: string;
    let note: string;

    if (!params.consentCaptured) {
      enrollmentStatus = 'CONSENT_PENDING';
      deviceStatusLabel = 'Simulated: Waiting for customer consent';
      note = 'No enrollment recorded. Customer consent is mandatory.';
    } else if (params.outstandingPaise === 0) {
      enrollmentStatus = 'RELEASED';
      deviceStatusLabel = 'Simulated: Released (Repayment Complete)';
      note = 'Agreement completed. Simulated status permanently released.';
    } else if (params.hasOpenDispute) {
      enrollmentStatus = 'DISPUTE_PAUSED';
      deviceStatusLabel = 'Simulated: Protected (Open Dispute)';
      note = 'Dispute protection active. No simulated reminder escalations.';
    } else {
      enrollmentStatus = 'SIMULATED_ENROLLED';
      deviceStatusLabel = 'Simulated: Active Monitoring (No OS Control)';
      note = 'SIMULATED_ONLY — does not represent real OS device management.';
    }

    return {
      recordId: params.recordId,
      organizationId: params.organizationId,
      agreementId: params.agreementId,
      deviceId: params.deviceId,
      linkedUserId: params.linkedUserId,
      providerId: this.providerId,
      mode: 'SIMULATED_ONLY',
      realRestrictionsEnabled: false,
      consentCaptured: params.consentCaptured,
      enrollmentStatus,
      deviceStatusLabel,
      lastSyncedAt: params.nowIso,
      note,
    };
  }
}
