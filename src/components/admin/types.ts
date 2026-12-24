import type { StaffRole, WebControlRole } from '../../lib/firebase';

export type AdminNavSection =
  | 'dashboard'
  | 'customers'
  | 'health'
  | 'controls'
  | 'approvals'
  | 'disputes'
  | 'location'
  | 'restoration'
  | 'offline_release'
  | 'audit'
  | 'settings'
  | 'payments'
  | 'emi';

export type DeviceControlState =
  | 'CONSENT_PENDING'
  | 'ENROLLED'
  | 'OVERDUE'
  | 'WARNED'
  | 'PARTLY_RESTRICTED'
  | 'RESTRICTED'
  | 'DISPUTE_PAUSED'
  | 'RELEASE_PENDING'
  | 'RELEASED';

export type NoticeKind =
  | 'PRE_DUE'
  | 'OVERDUE'
  | 'WARNING_30_DPD'
  | 'FINAL_WARNING_60_DPD'
  | 'RESTORATION_NOTICE';

export interface SharedRestrictionConfig {
  realDeviceRestrictionsEnabled: boolean;
  requireDocumentedPlatformAuthorization: boolean;
  requireExplicitCustomerConsent: boolean;
  emergencyAccessAlwaysAllowed: boolean;
  providerMode: string;
  features: {
    lock: boolean;
    location: boolean;
    relocationAlert: boolean;
    ring: boolean;
    factoryResetBlock: boolean;
    reminders: boolean;
  };
  policy: {
    partialRestrictionMinDpd: number;
    fullRestrictionMinDpd: number;
    restoreSlaMinutes: number;
    locationRetentionHours: number;
    ringMaxDurationSeconds: number;
    relocationThresholdMeters: number;
    commandExpiryMinutes: number;
    offlineReleaseTokenExpiryHours: number;
  };
}

export interface ControlDashboardData {
  organizationId: string;
  role: StaffRole;
  webRole: WebControlRole;
  simulationMode: boolean;
  flags: SharedRestrictionConfig;
  counts: {
    totalAgreements: number;
    overdueAccounts: number;
    dpdBuckets: { dpd0: number; dpd1To29: number; dpd30To59: number; dpd60Plus: number };
    pendingApprovals: number;
    failedCommands: number;
    pendingConfirmations: number;
    activeRestorationTimers: number;
    restorationBreaches: number;
    openDisputes: number;
    activeAlerts: number;
  };
  generatedAt: string;
}

export interface AgreementSummary {
  agreementId: string;
  customerId: string;
  customerName: string;
  deviceId: string;
  deviceModel: string;
  dueDate: string;
  outstandingPaise: number;
  principalPaise: number;
  dpd: number;
  consentCaptured: boolean;
  locationConsentCaptured: boolean;
  controlState: DeviceControlState;
  agreementStatus: string;
  openDispute: boolean;
  outgoingCallsAllowed: boolean;
  isPermanentlyReleased: boolean;
  pendingConfirmationCount: number;
  restoreDeadlineIso: string | null;
  restoreConfirmedAt: string | null;
  estimatedCompensationRupees: number;
  activeRestrictions: string[];
}

export interface TransitionLog {
  logId: string;
  fromState: DeviceControlState;
  toState: DeviceControlState;
  reason: string;
  actorUid: string;
  approverUid: string | null;
  dpd: number;
  commandId: string | null;
  timestamp: string;
}

export interface NoticeRecord {
  noticeId: string;
  agreementId: string;
  kind: NoticeKind;
  channel: 'PUSH' | 'SMS' | 'EMAIL' | 'IN_APP';
  sentAt: string;
  deliveredAt: string | null;
  status: 'SENT' | 'DELIVERED' | 'FAILED';
  message: string;
}

export interface DeviceCommandSummary {
  commandId: string;
  agreementId: string;
  deviceId: string;
  action: string;
  issuedAt: string;
  expiresAt: string;
  issuerUid: string;
  approverUid: string | null;
  status: 'PENDING' | 'ACKNOWLEDGED' | 'EXECUTED' | 'FAILED' | 'EXPIRED' | 'CANCELLED';
  attempts: number;
  lastError: string | null;
  executedAt: string | null;
  hasSignature: boolean;
}

export interface DeviceHealthItem {
  agreementId: string;
  deviceId: string;
  lastSeenAt: string;
  appVersion: string;
  permissions: Record<string, boolean>;
  connectivity: 'ONLINE' | 'OFFLINE';
  pendingCommandCount: number;
  failedCommandCount: number;
  activeRestrictions: string[];
  providerMode: string;
  commandQueueSize: number;
  maxRetries: number;
  failedCount: number;
}

export interface ApprovalItem {
  requestId: string;
  agreementId: string;
  deviceId: string;
  requesterUid: string;
  requesterRole: StaffRole;
  approverUid: string | null;
  approverRole: StaffRole | null;
  reason: string;
  status: 'PENDING' | 'APPROVED' | 'REJECTED' | 'EXPIRED';
  createdAt: string;
  expiresAt: string;
  decidedAt: string | null;
  decisionNote: string | null;
}

export interface DisputeItem {
  disputeId: string;
  agreementId?: string;
  category?: string;
  subject?: string;
  description?: string;
  status?: string;
  createdAt?: string;
  resolutionNote?: string;
}

export interface LocationSampleItem {
  sampleId: string;
  agreementId: string;
  deviceId: string;
  latitude: number;
  longitude: number;
  accuracyMeters: number;
  capturedAt: string;
  expiresAt: string;
  consentCaptured: true;
  visibleNotificationActive: true;
}

export interface AdminAlertItem {
  alertId: string;
  agreementId: string;
  deviceId: string;
  type: 'RELOCATION_ALERT' | 'RESTORE_SLA_BREACH' | 'RELEASE_RETRY_PENDING';
  message: string;
  distanceMeters: number | null;
  autoLockTriggered: false;
  createdAt: string;
}

export interface RestorationTimerItem {
  agreementId: string;
  deviceId: string;
  lastPaymentAt: string | null;
  restoreDeadlineIso: string | null;
  restoreConfirmedAt: string | null;
  principalPaise: number;
  remainingSeconds: number;
  breached: boolean;
  delayedHours: number;
  estimatedCompensationRupees: number;
  capped: boolean;
}

export interface AuditLogItem {
  logId: string;
  timestamp?: string;
  actorUid?: string;
  actorRole?: string;
  webRole?: string;
  action?: string;
  entityType?: string;
  entityId?: string;
  summary?: string;
}

export interface AgreementDetailResponse {
  record: {
    agreementId: string;
    deviceId: string;
    state: DeviceControlState;
    dpd: number;
    outstandingPaise: number;
    principalPaise: number;
    consentCaptured: boolean;
    locationConsentCaptured: boolean;
    openDispute: boolean;
    outgoingCallsAllowed: boolean;
    isPermanentlyReleased: boolean;
    releasedAt: string | null;
    pendingConfirmationCount: number;
    lastActionStatus: string | null;
    activeRestrictions: string[];
    essentialServices: string[];
  };
  timeline: TransitionLog[];
  notices: NoticeRecord[];
  commands: DeviceCommandSummary[];
  health: DeviceHealthItem | null;
  approvals: ApprovalItem[];
  alerts: AdminAlertItem[];
  simulationMode: boolean;
}

export interface OfflineReleaseToken {
  tokenId: string;
  agreementId: string;
  deviceId: string;
  action: 'RELEASE';
  issuedAt: string;
  expiresAt: string;
  nonce: string;
  keyId: string;
  signature: string;
}
