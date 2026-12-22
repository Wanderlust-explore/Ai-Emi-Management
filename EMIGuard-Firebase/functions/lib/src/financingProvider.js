"use strict";
Object.defineProperty(exports, "__esModule", { value: true });
exports.SimulatedFinancingProvider = exports.REAL_DEVICE_RESTRICTIONS_ENABLED = void 0;
const types_1 = require("./types");
exports.REAL_DEVICE_RESTRICTIONS_ENABLED = false;
class SimulatedFinancingProvider {
    providerId = 'emiguard-dev-simulator-v1';
    mode = 'SIMULATED_ONLY';
    reconcileStatus(params) {
        if (exports.REAL_DEVICE_RESTRICTIONS_ENABLED) {
            throw new types_1.DomainError('failed-precondition', 'Real device restrictions are not authorized in this environment');
        }
        let enrollmentStatus;
        let deviceStatusLabel;
        let note;
        if (!params.consentCaptured) {
            enrollmentStatus = 'CONSENT_PENDING';
            deviceStatusLabel = 'Simulated: Waiting for customer consent';
            note = 'No enrollment recorded. Customer consent is mandatory.';
        }
        else if (params.outstandingPaise === 0) {
            enrollmentStatus = 'RELEASED';
            deviceStatusLabel = 'Simulated: Released (Repayment Complete)';
            note = 'Agreement completed. Simulated status permanently released.';
        }
        else if (params.hasOpenDispute) {
            enrollmentStatus = 'DISPUTE_PAUSED';
            deviceStatusLabel = 'Simulated: Protected (Open Dispute)';
            note = 'Dispute protection active. No simulated reminder escalations.';
        }
        else {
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
exports.SimulatedFinancingProvider = SimulatedFinancingProvider;
//# sourceMappingURL=financingProvider.js.map