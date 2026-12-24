import { randomBytes } from 'node:crypto';
import {
  ActiveRestrictionKind,
  AdminAlertRecord,
  DeviceCommandAction,
  DeviceCommandKeyPair,
  DeviceControlRecord,
  DeviceControlState,
  DeviceHealthSnapshot,
  ESSENTIAL_SERVICES_ALWAYS_ALLOWED,
  FullRestrictionApproval,
  LocationSample,
  NoticeKind,
  NoticeRecord,
  OfflineReleaseToken,
  SignedDeviceCommand,
  StateTransitionLog,
  ecdsaSignPayload,
  generateEcdsaP256KeyPair,
} from './deviceControlEngine';
import { isCommandActionPermittedByFlags, resolveDeviceRestrictionConfig } from './featureFlags';
import { SharedDeviceRestrictionConfig } from './generatedRestrictionConfig';
import { DataStore, DocData, TxContext, assertVerifiedAuth } from './services';
import { AuthContext, DomainError, StaffRole } from './types';

function assertValidId(value: unknown, field: string): string {
  if (typeof value !== 'string' || !/^[a-zA-Z0-9_-]{1,128}$/.test(value.trim())) {
    throw new DomainError('invalid-argument', `Invalid ${field}: must be 1–128 alphanumeric, _ or - characters`);
  }
  return value.trim();
}

export type WebControlRole = 'viewer' | 'operator' | 'approver' | 'super_admin';

export const ROLE_TO_WEB_TIER: Record<StaffRole, WebControlRole> = {
  PLATFORM_ADMIN: 'super_admin',
  OWNER: 'super_admin',
  BRANCH_MANAGER: 'approver',
  COLLECTION_EXECUTIVE: 'operator',
  SALES_EXECUTIVE: 'viewer',
  ACCOUNTANT: 'viewer',
  AUDITOR: 'viewer',
};

const TIER_RANK: Record<WebControlRole, number> = {
  viewer: 1,
  operator: 2,
  approver: 3,
  super_admin: 4,
};

export function mapStaffRoleToWebRole(role: StaffRole): WebControlRole {
  return ROLE_TO_WEB_TIER[role] ?? 'viewer';
}

export function hasControlTier(role: StaffRole, minimum: WebControlRole): boolean {
  return TIER_RANK[mapStaffRoleToWebRole(role)] >= TIER_RANK[minimum];
}

export interface ControlClock {
  nowIso(): string;
}

export interface ControlKeyProvider {
  getActiveKeyPair(): DeviceCommandKeyPair;
  getActiveKeyId(): string;
}

/**
 * Loads the server-only ECDSA P-256 signing key from environment (Cloud Secret Manager).
 * Falls back to an ephemeral in-process test key ONLY inside the official Firebase Emulator
 * or explicit unit tests when no secret is provisioned; NEVER hardcodes a private key.
 */
export function createEnvKeyProvider(env: NodeJS.ProcessEnv = process.env): ControlKeyProvider {
  let cached: { keyId: string; pair: DeviceCommandKeyPair } | null = null;
  return {
    getActiveKeyId(): string {
      if (cached) return cached.keyId;
      return env.DEVICE_COMMAND_KEY_ID?.trim() || 'emiguard-cmd-v1';
    },
    getActiveKeyPair(): DeviceCommandKeyPair {
      if (cached) return cached.pair;
      const privateKeyPem = env.DEVICE_COMMAND_PRIVATE_KEY?.trim();
      const publicKeyPem = env.DEVICE_COMMAND_PUBLIC_KEY?.trim();
      if (privateKeyPem && publicKeyPem) {
        cached = {
          keyId: env.DEVICE_COMMAND_KEY_ID?.trim() || 'emiguard-cmd-v1',
          pair: { privateKeyPem, publicKeyPem },
        };
        return cached.pair;
      }
      const isEmulator = env.FUNCTIONS_EMULATOR === 'true' || env.NODE_ENV === 'test';
      if (!isEmulator) {
        throw new DomainError(
          'failed-precondition',
          'Server signing key DEVICE_COMMAND_PRIVATE_KEY is not configured in Secret Manager'
        );
      }
      cached = {
        keyId: env.DEVICE_COMMAND_KEY_ID?.trim() || 'emulator-ephemeral-v1',
        pair: generateEcdsaP256KeyPair(),
      };
      return cached.pair;
    },
  };
}

function assertReason(reason: unknown, minLen = 5): string {
  const clean = typeof reason === 'string' ? reason.trim() : '';
  if (clean.length < minLen || clean.length > 500) {
    throw new DomainError(
      'invalid-argument',
      `A clear reason (${minLen}–500 characters) is mandatory for this action`
    );
  }
  return clean;
}

function assertIdempotencyKey(key: unknown): string | null {
  if (key === undefined || key === null || key === '') return null;
  if (typeof key !== 'string') {
    throw new DomainError('invalid-argument', 'idempotencyKey must be a string');
  }
  return assertValidId(key.trim(), 'idempotencyKey');
}

function computeCanonicalCommandPayload(cmd: {
  commandId: string;
  agreementId: string;
  deviceId: string;
  action: DeviceCommandAction;
  issuedAt: string;
  expiresAt: string;
  nonce: string;
  keyId: string;
}): string {
  return [
    cmd.commandId,
    cmd.agreementId,
    cmd.deviceId,
    cmd.action,
    cmd.issuedAt,
    cmd.expiresAt,
    cmd.nonce,
    cmd.keyId,
  ].join('|');
}

function computeCanonicalOfflineTokenPayload(tok: {
  tokenId: string;
  agreementId: string;
  deviceId: string;
  action: 'RELEASE';
  issuedAt: string;
  expiresAt: string;
  nonce: string;
  keyId: string;
}): string {
  return [
    tok.tokenId,
    tok.agreementId,
    tok.deviceId,
    tok.action,
    tok.issuedAt,
    tok.expiresAt,
    tok.nonce,
    tok.keyId,
  ].join('|');
}

export function computeCompensationRupees(
  delayMs: number,
  disbursedPrincipalPaise: number
): { delayedHours: number; compensationRupees: number; capped: boolean } {
  if (delayMs <= 0) return { delayedHours: 0, compensationRupees: 0, capped: false };
  const delayedHours = Math.ceil(delayMs / (60 * 60_000));
  const uncapped = delayedHours * 250;
  const capRupees =
    Number.isFinite(disbursedPrincipalPaise) && disbursedPrincipalPaise > 0
      ? Math.floor(disbursedPrincipalPaise / 100)
      : uncapped;
  return {
    delayedHours,
    compensationRupees: Math.min(uncapped, capRupees),
    capped: capRupees < uncapped,
  };
}

export interface ExtendedDeviceControlRecord extends DeviceControlRecord {
  outgoingCallsAllowed: boolean;
  principalPaise: number;
  pendingConfirmationCount: number;
  lastActionStatus: string | null;
}

export interface AdminControlDashboardResponse {
  organizationId: string;
  role: StaffRole;
  webRole: WebControlRole;
  simulationMode: boolean;
  flags: SharedDeviceRestrictionConfig;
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

export interface ControlAgreementSummary {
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
  activeRestrictions: ActiveRestrictionKind[];
}

export class DeviceControlBackendService {
  constructor(
    private readonly store: DataStore,
    private readonly clock: ControlClock = { nowIso: () => store.nowIso() },
    private readonly keyProvider: ControlKeyProvider = createEnvKeyProvider(),
    private readonly baseConfig?: SharedDeviceRestrictionConfig,
    private readonly envOverrides: NodeJS.ProcessEnv = process.env
  ) {}

  getEffectiveConfig(): SharedDeviceRestrictionConfig {
    return resolveDeviceRestrictionConfig(this.envOverrides, this.baseConfig);
  }

  private isSimulationMode(cfg: SharedDeviceRestrictionConfig): boolean {
    return !cfg.realDeviceRestrictionsEnabled || !cfg.features.lock;
  }

  private async requireControlRole(
    tx: TxContext,
    orgId: string,
    auth: AuthContext,
    minimum: WebControlRole,
    actionLabel: string
  ): Promise<{ role: StaffRole; webRole: WebControlRole; displayName: string }> {
    const member = await tx.get(`organizations/${orgId}/staff_memberships/${auth.uid}`);
    if (!member || member.status !== 'ACTIVE') {
      throw new DomainError('permission-denied', 'Active staff membership required');
    }
    const role = member.role as StaffRole;
    const webRole = mapStaffRoleToWebRole(role);
    if (!hasControlTier(role, minimum)) {
      throw new DomainError(
        'permission-denied',
        `Role ${webRole} (${role}) cannot ${actionLabel} (requires ${minimum})`
      );
    }
    return {
      role,
      webRole,
      displayName: typeof member.displayName === 'string' && member.displayName ? member.displayName : auth.uid,
    };
  }

  private writeAudit(
    tx: TxContext,
    orgId: string,
    actorUid: string,
    actorRole: StaffRole,
    action: string,
    entityType: string,
    entityId: string,
    summary: string,
    extra?: DocData
  ): void {
    const logId = this.store.generateId('aud');
    tx.set(`organizations/${orgId}/audit_logs/${logId}`, {
      logId,
      organizationId: orgId,
      actorUid,
      actorRole,
      webRole: mapStaffRoleToWebRole(actorRole),
      action,
      entityType,
      entityId,
      summary,
      ...(extra ?? {}),
      timestamp: this.clock.nowIso(),
    });
  }

  private writeTransition(
    tx: TxContext,
    orgId: string,
    rec: ExtendedDeviceControlRecord,
    toState: DeviceControlState,
    reason: string,
    actorUid: string,
    approverUid: string | null,
    commandId: string | null
  ): void {
    const fromState = rec.state;
    rec.state = toState;
    rec.version = (rec.version ?? 0) + 1;
    rec.updatedAt = this.clock.nowIso();
    const logId = this.store.generateId('tr');
    const log: StateTransitionLog & { organizationId: string } = {
      logId,
      organizationId: orgId,
      agreementId: rec.agreementId,
      deviceId: rec.deviceId,
      fromState,
      toState,
      reason,
      actorUid,
      approverUid,
      dpd: rec.dpd,
      commandId,
      timestamp: rec.updatedAt,
    };
    tx.set(`organizations/${orgId}/state_transition_logs/${logId}`, log as unknown as DocData);
  }

  private defaultRecordFromAgreement(
    orgId: string,
    agreementId: string,
    agreement: DocData,
    nowIso: string
  ): ExtendedDeviceControlRecord {
    const consentCaptured = Boolean(agreement.consentCaptured ?? true);
    const outstandingPaise = typeof agreement.outstandingPaise === 'number' ? agreement.outstandingPaise : 0;
    const principalPaise =
      typeof agreement.principalPaise === 'number'
        ? agreement.principalPaise
        : typeof agreement.totalRepaymentPaise === 'number'
          ? agreement.totalRepaymentPaise
          : outstandingPaise;
    const dpd = typeof agreement.dpd === 'number' ? Math.max(0, agreement.dpd) : 0;
    const openDispute = agreement.status === 'DISPUTED' || Boolean(agreement.openDispute);
    const released = agreement.status === 'COMPLETED' && outstandingPaise === 0;
    const state: DeviceControlState = released
      ? 'RELEASED'
      : openDispute
        ? 'DISPUTE_PAUSED'
        : !consentCaptured
          ? 'CONSENT_PENDING'
          : dpd > 0
            ? 'OVERDUE'
            : 'ENROLLED';

    return {
      agreementId,
      organizationId: orgId,
      deviceId: typeof agreement.deviceId === 'string' && agreement.deviceId ? agreement.deviceId : `dev_${agreementId}`,
      customerUid: typeof agreement.linkedUserId === 'string' ? agreement.linkedUserId : null,
      authorityMode: 'SIMULATED_ONLY',
      state,
      previousStateBeforeDispute: openDispute ? 'ENROLLED' : null,
      dpd,
      outstandingPaise,
      principalPaise,
      consentCaptured,
      locationConsentCaptured: Boolean(agreement.locationConsentCaptured),
      openDispute,
      activeRestrictions: [],
      essentialServices: [...ESSENTIAL_SERVICES_ALWAYS_ALLOWED],
      outgoingCallsAllowed: true,
      lastPaymentAt: null,
      restoreDeadlineIso: null,
      restoreConfirmedAt: null,
      estimatedCompensationRupees: 0,
      ringAutoStopAt: null,
      isPermanentlyReleased: released,
      releasedAt: released ? nowIso : null,
      pendingConfirmationCount: 0,
      lastActionStatus: null,
      version: 1,
      updatedAt: nowIso,
    };
  }

  private buildSignedCommand(
    orgId: string,
    rec: ExtendedDeviceControlRecord,
    action: DeviceCommandAction,
    issuerUid: string,
    approverUid: string | null,
    reason: string,
    cfg: SharedDeviceRestrictionConfig
  ): SignedDeviceCommand & { organizationId: string; reason: string } {
    const now = new Date(this.clock.nowIso());
    const expiresAt = new Date(now.getTime() + cfg.policy.commandExpiryMinutes * 60_000).toISOString();
    const commandId = this.store.generateId('cmd');
    const nonce = randomBytes(16).toString('hex');
    const keyId = this.keyProvider.getActiveKeyId();
    const pair = this.keyProvider.getActiveKeyPair();
    const canonical = computeCanonicalCommandPayload({
      commandId,
      agreementId: rec.agreementId,
      deviceId: rec.deviceId,
      action,
      issuedAt: now.toISOString(),
      expiresAt,
      nonce,
      keyId,
    });
    const signature = ecdsaSignPayload(pair.privateKeyPem, canonical);
    return {
      commandId,
      organizationId: orgId,
      agreementId: rec.agreementId,
      deviceId: rec.deviceId,
      action,
      issuedAt: now.toISOString(),
      expiresAt,
      nonce,
      keyId,
      issuerUid,
      approverUid,
      signature,
      status: 'PENDING',
      attempts: 0,
      lastError: null,
      executedAt: null,
      autoStopAt:
        action === 'RING'
          ? new Date(now.getTime() + cfg.policy.ringMaxDurationSeconds * 1000).toISOString()
          : null,
      reason,
    };
  }

  // =========================================================================
  // READ ENDPOINTS (Browser calls Cloud Functions — never direct writes)
  // =========================================================================

  async getControlDashboard(
    authRaw: AuthContext | null,
    input: { organizationId: string }
  ): Promise<AdminControlDashboardResponse> {
    const auth = assertVerifiedAuth(authRaw);
    const orgId = assertValidId(input.organizationId, 'organizationId');
    const cfg = this.getEffectiveConfig();

    return this.store.runTransaction(async (tx) => {
      const { role, webRole } = await this.requireControlRole(tx, orgId, auth, 'viewer', 'view control dashboard');
      const [agreements, records, approvals, commands, alerts, disputes] = await Promise.all([
        tx.list(`organizations/${orgId}/agreements`),
        tx.list(`organizations/${orgId}/device_control_records`),
        tx.list(`organizations/${orgId}/full_restriction_approvals`),
        tx.list(`organizations/${orgId}/device_commands`),
        tx.list(`organizations/${orgId}/device_admin_alerts`),
        tx.list(`organizations/${orgId}/disputes`),
      ]);

      const recMap = new Map(records.map((r) => [r.id, r.data]));
      const nowMs = Date.parse(this.clock.nowIso());
      const dpdBuckets = { dpd0: 0, dpd1To29: 0, dpd30To59: 0, dpd60Plus: 0 };
      let overdueAccounts = 0;
      let activeRestorationTimers = 0;
      let restorationBreaches = 0;

      for (const ag of agreements) {
        const rec = recMap.get(ag.id);
        const dpd = typeof rec?.dpd === 'number' ? rec.dpd : typeof ag.data.dpd === 'number' ? ag.data.dpd : 0;
        if (dpd <= 0) dpdBuckets.dpd0 += 1;
        else if (dpd <= 29) dpdBuckets.dpd1To29 += 1;
        else if (dpd <= 59) dpdBuckets.dpd30To59 += 1;
        else dpdBuckets.dpd60Plus += 1;

        if (dpd > 0) overdueAccounts += 1;
        const deadline = typeof rec?.restoreDeadlineIso === 'string' ? rec.restoreDeadlineIso : null;
        const confirmed = typeof rec?.restoreConfirmedAt === 'string' ? rec.restoreConfirmedAt : null;
        if (deadline && !confirmed) {
          activeRestorationTimers += 1;
          if (nowMs > Date.parse(deadline)) restorationBreaches += 1;
        }
      }

      const pendingApprovals = approvals.filter((a) => {
        if (a.data.status !== 'PENDING') return false;
        const exp = typeof a.data.expiresAt === 'string' ? Date.parse(a.data.expiresAt) : 0;
        return exp > nowMs;
      }).length;

      const failedCommands = commands.filter((c) => c.data.status === 'FAILED').length;
      const pendingConfirmations = commands.filter(
        (c) => c.data.status === 'PENDING' || c.data.status === 'ACKNOWLEDGED'
      ).length;
      const openDisputes = disputes.filter(
        (d) => d.data.status === 'OPEN' || d.data.status === 'UNDER_REVIEW'
      ).length;

      return {
        organizationId: orgId,
        role,
        webRole,
        simulationMode: this.isSimulationMode(cfg),
        flags: cfg,
        counts: {
          totalAgreements: agreements.length,
          overdueAccounts,
          dpdBuckets,
          pendingApprovals,
          failedCommands,
          pendingConfirmations,
          activeRestorationTimers,
          restorationBreaches,
          openDisputes,
          activeAlerts: alerts.length,
        },
        generatedAt: this.clock.nowIso(),
      };
    });
  }

  async listControlAgreements(
    authRaw: AuthContext | null,
    input: {
      organizationId: string;
      search?: string;
      dpdGroup?: 'ALL' | '0' | '1-29' | '30-59' | '60+';
      stateFilter?: DeviceControlState | 'ALL';
      page?: number;
      pageSize?: number;
    }
  ): Promise<{ items: ControlAgreementSummary[]; total: number; page: number; pageSize: number }> {
    const auth = assertVerifiedAuth(authRaw);
    const orgId = assertValidId(input.organizationId, 'organizationId');
    const search = (input.search ?? '').trim().toLowerCase();
    const dpdGroup = input.dpdGroup ?? 'ALL';
    const stateFilter = input.stateFilter ?? 'ALL';
    const page = Math.max(1, Math.floor(input.page ?? 1));
    const pageSize = Math.min(Math.max(Math.floor(input.pageSize ?? 20), 1), 100);

    return this.store.runTransaction(async (tx) => {
      await this.requireControlRole(tx, orgId, auth, 'viewer', 'list agreements');
      const [agreements, records, commands] = await Promise.all([
        tx.list(`organizations/${orgId}/agreements`),
        tx.list(`organizations/${orgId}/device_control_records`),
        tx.list(`organizations/${orgId}/device_commands`),
      ]);
      const recMap = new Map(records.map((r) => [r.id, r.data]));
      const pendingByAgreement = new Map<string, number>();
      for (const c of commands) {
        if (c.data.status === 'PENDING' || c.data.status === 'ACKNOWLEDGED') {
          const aid = String(c.data.agreementId ?? '');
          pendingByAgreement.set(aid, (pendingByAgreement.get(aid) ?? 0) + 1);
        }
      }

      const nowIso = this.clock.nowIso();
      let items: ControlAgreementSummary[] = agreements.map((ag) => {
        const rec = (recMap.get(ag.id) ??
          this.defaultRecordFromAgreement(orgId, ag.id, ag.data, nowIso)) as DocData;
        const dpd = typeof rec.dpd === 'number' ? rec.dpd : 0;
        return {
          agreementId: ag.id,
          customerId: String(ag.data.customerId ?? ''),
          customerName: String(ag.data.customerName ?? '—'),
          deviceId: String(rec.deviceId ?? ag.data.deviceId ?? `dev_${ag.id}`),
          deviceModel: String(ag.data.deviceModel ?? '—'),
          dueDate: String(ag.data.nextDueDate ?? ag.data.firstDueDate ?? '—'),
          outstandingPaise: typeof rec.outstandingPaise === 'number' ? rec.outstandingPaise : typeof ag.data.outstandingPaise === 'number' ? ag.data.outstandingPaise : 0,
          principalPaise: typeof rec.principalPaise === 'number' ? rec.principalPaise : typeof ag.data.principalPaise === 'number' ? ag.data.principalPaise : 0,
          dpd,
          consentCaptured: Boolean(rec.consentCaptured),
          locationConsentCaptured: Boolean(rec.locationConsentCaptured),
          controlState: (rec.state as DeviceControlState) ?? 'ENROLLED',
          agreementStatus: String(ag.data.status ?? 'ACTIVE'),
          openDispute: Boolean(rec.openDispute),
          outgoingCallsAllowed: dpd < 60 ? true : Boolean(rec.outgoingCallsAllowed ?? true),
          isPermanentlyReleased: Boolean(rec.isPermanentlyReleased),
          pendingConfirmationCount: pendingByAgreement.get(ag.id) ?? 0,
          restoreDeadlineIso: typeof rec.restoreDeadlineIso === 'string' ? rec.restoreDeadlineIso : null,
          restoreConfirmedAt: typeof rec.restoreConfirmedAt === 'string' ? rec.restoreConfirmedAt : null,
          estimatedCompensationRupees: typeof rec.estimatedCompensationRupees === 'number' ? rec.estimatedCompensationRupees : 0,
          activeRestrictions: Array.isArray(rec.activeRestrictions) ? (rec.activeRestrictions as ActiveRestrictionKind[]) : [],
        };
      });

      if (search) {
        items = items.filter(
          (item) =>
            item.agreementId.toLowerCase().includes(search) ||
            item.customerName.toLowerCase().includes(search) ||
            item.deviceId.toLowerCase().includes(search) ||
            item.deviceModel.toLowerCase().includes(search)
        );
      }
      if (dpdGroup === '0') items = items.filter((i) => i.dpd <= 0);
      else if (dpdGroup === '1-29') items = items.filter((i) => i.dpd >= 1 && i.dpd <= 29);
      else if (dpdGroup === '30-59') items = items.filter((i) => i.dpd >= 30 && i.dpd <= 59);
      else if (dpdGroup === '60+') items = items.filter((i) => i.dpd >= 60);

      if (stateFilter !== 'ALL') {
        items = items.filter((i) => i.controlState === stateFilter);
      }

      items.sort((a, b) => b.dpd - a.dpd || a.agreementId.localeCompare(b.agreementId));
      const total = items.length;
      const start = (page - 1) * pageSize;
      return { items: items.slice(start, start + pageSize), total, page, pageSize };
    });
  }

  async getControlAgreementDetail(
    authRaw: AuthContext | null,
    input: { organizationId: string; agreementId: string }
  ): Promise<{
    record: ExtendedDeviceControlRecord;
    timeline: StateTransitionLog[];
    notices: NoticeRecord[];
    commands: Array<Omit<SignedDeviceCommand, 'signature'> & { hasSignature: boolean }>;
    health: DeviceHealthSnapshot | null;
    approvals: FullRestrictionApproval[];
    alerts: AdminAlertRecord[];
    simulationMode: boolean;
  }> {
    const auth = assertVerifiedAuth(authRaw);
    const orgId = assertValidId(input.organizationId, 'organizationId');
    const agreementId = assertValidId(input.agreementId, 'agreementId');
    const cfg = this.getEffectiveConfig();

    return this.store.runTransaction(async (tx) => {
      await this.requireControlRole(tx, orgId, auth, 'viewer', 'view agreement controls');
      const ag = await tx.get(`organizations/${orgId}/agreements/${agreementId}`);
      if (!ag) throw new DomainError('not-found', 'Agreement not found');
      const existingRec = await tx.get(`organizations/${orgId}/device_control_records/${agreementId}`);
      const rec = (existingRec ??
        this.defaultRecordFromAgreement(orgId, agreementId, ag, this.clock.nowIso())) as unknown as ExtendedDeviceControlRecord;
      // Guarantee outgoing calls cannot be reported restricted before 60 DPD
      if (rec.dpd < 60) rec.outgoingCallsAllowed = true;

      const [logs, notices, commands, health, approvals, alerts] = await Promise.all([
        tx.queryByField(`organizations/${orgId}/state_transition_logs`, 'agreementId', agreementId, 100),
        tx.queryByField(`organizations/${orgId}/device_notices`, 'agreementId', agreementId, 100),
        tx.queryByField(`organizations/${orgId}/device_commands`, 'agreementId', agreementId, 100),
        tx.get(`organizations/${orgId}/device_health_snapshots/${rec.deviceId}`),
        tx.queryByField(`organizations/${orgId}/full_restriction_approvals`, 'agreementId', agreementId, 50),
        tx.queryByField(`organizations/${orgId}/device_admin_alerts`, 'agreementId', agreementId, 50),
      ]);

      return {
        record: rec,
        timeline: logs
          .map((d) => d.data as unknown as StateTransitionLog)
          .sort((a, b) => b.timestamp.localeCompare(a.timestamp)),
        notices: notices
          .map((d) => d.data as unknown as NoticeRecord)
          .sort((a, b) => b.sentAt.localeCompare(a.sentAt)),
        commands: commands
          .map((d) => {
            const { signature, ...safe } = d.data as unknown as SignedDeviceCommand;
            return { ...safe, hasSignature: Boolean(signature) };
          })
          .sort((a, b) => b.issuedAt.localeCompare(a.issuedAt)),
        health: (health as unknown as DeviceHealthSnapshot) ?? null,
        approvals: approvals
          .map((d) => d.data as unknown as FullRestrictionApproval)
          .sort((a, b) => b.createdAt.localeCompare(a.createdAt)),
        alerts: alerts
          .map((d) => d.data as unknown as AdminAlertRecord)
          .sort((a, b) => b.createdAt.localeCompare(a.createdAt)),
        simulationMode: this.isSimulationMode(cfg),
      };
    });
  }

  async listDeviceHealth(
    authRaw: AuthContext | null,
    input: { organizationId: string }
  ): Promise<{
    items: Array<DeviceHealthSnapshot & { commandQueueSize: number; maxRetries: number; failedCount: number }>;
  }> {
    const auth = assertVerifiedAuth(authRaw);
    const orgId = assertValidId(input.organizationId, 'organizationId');

    return this.store.runTransaction(async (tx) => {
      await this.requireControlRole(tx, orgId, auth, 'viewer', 'view device health');
      const [snapshots, commands] = await Promise.all([
        tx.list(`organizations/${orgId}/device_health_snapshots`),
        tx.list(`organizations/${orgId}/device_commands`),
      ]);
      const statsByDevice = new Map<string, { queue: number; maxRetries: number; failed: number }>();
      for (const c of commands) {
        const devId = String(c.data.deviceId ?? '');
        const entry = statsByDevice.get(devId) ?? { queue: 0, maxRetries: 0, failed: 0 };
        if (c.data.status === 'PENDING' || c.data.status === 'ACKNOWLEDGED') entry.queue += 1;
        if (c.data.status === 'FAILED') entry.failed += 1;
        const attempts = typeof c.data.attempts === 'number' ? c.data.attempts : 0;
        if (attempts > entry.maxRetries) entry.maxRetries = attempts;
        statsByDevice.set(devId, entry);
      }
      return {
        items: snapshots.map((s) => {
          const snap = s.data as unknown as DeviceHealthSnapshot;
          const st = statsByDevice.get(snap.deviceId) ?? { queue: 0, maxRetries: 0, failed: 0 };
          return {
            ...snap,
            commandQueueSize: st.queue,
            maxRetries: st.maxRetries,
            failedCount: st.failed,
          };
        }),
      };
    });
  }

  async listApprovals(
    authRaw: AuthContext | null,
    input: { organizationId: string }
  ): Promise<{ items: FullRestrictionApproval[] }> {
    const auth = assertVerifiedAuth(authRaw);
    const orgId = assertValidId(input.organizationId, 'organizationId');
    const nowMs = Date.parse(this.clock.nowIso());

    return this.store.runTransaction(async (tx) => {
      await this.requireControlRole(tx, orgId, auth, 'viewer', 'list approvals');
      const rows = await tx.list(`organizations/${orgId}/full_restriction_approvals`);
      const items = rows
        .map((r) => {
          const a = r.data as unknown as FullRestrictionApproval;
          if (a.status === 'PENDING' && Date.parse(a.expiresAt) <= nowMs) {
            return { ...a, status: 'EXPIRED' as const };
          }
          return a;
        })
        .sort((a, b) => b.createdAt.localeCompare(a.createdAt));
      return { items };
    });
  }

  async listDisputesAdmin(
    authRaw: AuthContext | null,
    input: { organizationId: string }
  ): Promise<{ items: DocData[] }> {
    const auth = assertVerifiedAuth(authRaw);
    const orgId = assertValidId(input.organizationId, 'organizationId');

    return this.store.runTransaction(async (tx) => {
      await this.requireControlRole(tx, orgId, auth, 'viewer', 'list disputes');
      const rows = await tx.list(`organizations/${orgId}/disputes`);
      return {
        items: rows
          .map((r) => ({ ...r.data, disputeId: r.id } as DocData))
          .sort((a, b) => String(b.createdAt ?? '').localeCompare(String(a.createdAt ?? ''))),
      };
    });
  }

  /**
   * Location & relocation alert read — STRICTLY checks customer location consent,
   * filters out expired samples, enforces never-auto-lock, and writes an immutable audit log
   * for EVERY staff view of location data!
   */
  async viewLocationAndAlerts(
    authRaw: AuthContext | null,
    input: { organizationId: string; agreementId?: string; reason: string }
  ): Promise<{
    samples: LocationSample[];
    alerts: AdminAlertRecord[];
    autoLockPossible: false;
  }> {
    const auth = assertVerifiedAuth(authRaw);
    const orgId = assertValidId(input.organizationId, 'organizationId');
    const reason = assertReason(input.reason, 5);
    const filterAgreement = input.agreementId ? assertValidId(input.agreementId, 'agreementId') : null;
    const nowMs = Date.parse(this.clock.nowIso());

    return this.store.runTransaction(async (tx) => {
      const { role } = await this.requireControlRole(tx, orgId, auth, 'operator', 'view location data');
      const [records, sampleDocs, alertDocs] = await Promise.all([
        tx.list(`organizations/${orgId}/device_control_records`),
        filterAgreement
          ? tx.queryByField(`organizations/${orgId}/device_location_samples`, 'agreementId', filterAgreement, 50)
          : tx.list(`organizations/${orgId}/device_location_samples`),
        filterAgreement
          ? tx.queryByField(`organizations/${orgId}/device_admin_alerts`, 'agreementId', filterAgreement, 50)
          : tx.list(`organizations/${orgId}/device_admin_alerts`),
      ]);
      const consentMap = new Map(records.map((r) => [r.id, Boolean(r.data.locationConsentCaptured)]));

      const samples = sampleDocs
        .map((d) => d.data as unknown as LocationSample)
        .filter((s) => {
          const consented = Boolean(s.consentCaptured) && consentMap.get(s.agreementId) === true;
          const notExpired = Date.parse(s.expiresAt) > nowMs;
          return consented && notExpired;
        })
        .sort((a, b) => b.capturedAt.localeCompare(a.capturedAt));

      const alerts = alertDocs
        .map((d) => ({ ...(d.data as unknown as AdminAlertRecord), autoLockTriggered: false as const }))
        .sort((a, b) => b.createdAt.localeCompare(a.createdAt));

      // Mandatory audit entry for every staff location view
      this.writeAudit(
        tx,
        orgId,
        auth.uid,
        role,
        'LOCATION_VIEWED',
        'location',
        filterAgreement ?? 'ALL',
        `Viewed ${samples.length} consented location sample(s) and ${alerts.length} alert(s). Reason: ${reason}`
      );

      return { samples, alerts, autoLockPossible: false };
    });
  }

  async listRestorationTimers(
    authRaw: AuthContext | null,
    input: { organizationId: string }
  ): Promise<{
    items: Array<{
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
    }>;
  }> {
    const auth = assertVerifiedAuth(authRaw);
    const orgId = assertValidId(input.organizationId, 'organizationId');
    const nowMs = Date.parse(this.clock.nowIso());

    return this.store.runTransaction(async (tx) => {
      await this.requireControlRole(tx, orgId, auth, 'viewer', 'view restoration monitor');
      const records = await tx.list(`organizations/${orgId}/device_control_records`);
      const items = records
        .filter((r) => Boolean(r.data.restoreDeadlineIso))
        .map((r) => {
          const deadlineIso = String(r.data.restoreDeadlineIso);
          const confirmedIso = typeof r.data.restoreConfirmedAt === 'string' ? r.data.restoreConfirmedAt : null;
          const deadlineMs = Date.parse(deadlineIso);
          const compareMs = confirmedIso ? Date.parse(confirmedIso) : nowMs;
          const delayMs = compareMs - deadlineMs;
          const principalPaise = typeof r.data.principalPaise === 'number' ? r.data.principalPaise : 0;
          const comp = computeCompensationRupees(delayMs, principalPaise);
          return {
            agreementId: r.id,
            deviceId: String(r.data.deviceId ?? ''),
            lastPaymentAt: typeof r.data.lastPaymentAt === 'string' ? r.data.lastPaymentAt : null,
            restoreDeadlineIso: deadlineIso,
            restoreConfirmedAt: confirmedIso,
            principalPaise,
            remainingSeconds: confirmedIso ? 0 : Math.floor((deadlineMs - nowMs) / 1000),
            breached: delayMs > 0,
            delayedHours: comp.delayedHours,
            estimatedCompensationRupees: comp.compensationRupees,
            capped: comp.capped,
          };
        })
        .sort((a, b) => Number(b.breached) - Number(a.breached) || a.remainingSeconds - b.remainingSeconds);
      return { items };
    });
  }

  async listAuditLogs(
    authRaw: AuthContext | null,
    input: { organizationId: string; search?: string; limitCount?: number; recordExport?: boolean }
  ): Promise<{ items: DocData[] }> {
    const auth = assertVerifiedAuth(authRaw);
    const orgId = assertValidId(input.organizationId, 'organizationId');
    const search = (input.search ?? '').trim().toLowerCase();
    const limitCount = Math.min(Math.max(Math.floor(input.limitCount ?? 100), 1), 200);

    return this.store.runTransaction(async (tx) => {
      const { role } = await this.requireControlRole(tx, orgId, auth, 'viewer', 'view audit logs');
      const rows = await tx.list(`organizations/${orgId}/audit_logs`);
      let items: DocData[] = rows
        .map((r) => ({ ...r.data, logId: r.id } as DocData))
        .sort((a, b) => String(b.timestamp ?? '').localeCompare(String(a.timestamp ?? '')));
      if (search) {
        items = items.filter((item) => JSON.stringify(item).toLowerCase().includes(search));
      }
      items = items.slice(0, limitCount);
      if (input.recordExport) {
        this.writeAudit(
          tx,
          orgId,
          auth.uid,
          role,
          'AUDIT_LOG_EXPORTED',
          'audit_log',
          orgId,
          `Exported ${items.length} audit log row(s)`
        );
      }
      return { items };
    });
  }

  async getControlSettings(
    authRaw: AuthContext | null,
    input: { organizationId: string }
  ): Promise<{
    config: SharedDeviceRestrictionConfig;
    simulationMode: boolean;
    essentialServices: readonly string[];
    role: StaffRole;
    webRole: WebControlRole;
  }> {
    const auth = assertVerifiedAuth(authRaw);
    const orgId = assertValidId(input.organizationId, 'organizationId');
    const cfg = this.getEffectiveConfig();

    return this.store.runTransaction(async (tx) => {
      const { role, webRole } = await this.requireControlRole(tx, orgId, auth, 'viewer', 'view control settings');
      return {
        config: cfg,
        simulationMode: this.isSimulationMode(cfg),
        essentialServices: [...ESSENTIAL_SERVICES_ALWAYS_ALLOWED],
        role,
        webRole,
      };
    });
  }

  // =========================================================================
  // MUTATION ENDPOINTS (Strict RBAC, reason, idempotency, pending-until-confirmed)
  // =========================================================================

  async sendControlNotice(
    authRaw: AuthContext | null,
    input: {
      organizationId: string;
      agreementId: string;
      kind: NoticeKind;
      channel: 'PUSH' | 'SMS' | 'EMAIL' | 'IN_APP';
      message: string;
      reason: string;
      idempotencyKey?: string;
    }
  ): Promise<{ notice: NoticeRecord; alreadyProcessed: boolean }> {
    const auth = assertVerifiedAuth(authRaw);
    const orgId = assertValidId(input.organizationId, 'organizationId');
    const agreementId = assertValidId(input.agreementId, 'agreementId');
    const reason = assertReason(input.reason);
    const idempKey = assertIdempotencyKey(input.idempotencyKey);
    const validKinds: NoticeKind[] = [
      'PRE_DUE',
      'OVERDUE',
      'WARNING_30_DPD',
      'FINAL_WARNING_60_DPD',
      'RESTORATION_NOTICE',
    ];
    if (!validKinds.includes(input.kind)) {
      throw new DomainError('invalid-argument', 'Unsupported notice kind');
    }
    const cleanMsg = typeof input.message === 'string' ? input.message.trim() : '';
    if (cleanMsg.length < 5 || cleanMsg.length > 500) {
      throw new DomainError('invalid-argument', 'Notice message must be 5–500 characters');
    }

    return this.store.runTransaction(async (tx) => {
      const { role } = await this.requireControlRole(tx, orgId, auth, 'operator', 'send notices');
      const idempPath = idempKey ? `organizations/${orgId}/unique_reservations/ctrl_notice_${idempKey}` : null;
      const existingIdemp = idempPath ? await tx.get(idempPath) : null;
      const ag = await tx.get(`organizations/${orgId}/agreements/${agreementId}`);
      const existingRec = await tx.get(`organizations/${orgId}/device_control_records/${agreementId}`);
      if (existingIdemp && existingIdemp.notice) {
        return { notice: existingIdemp.notice as NoticeRecord, alreadyProcessed: true };
      }
      if (!ag) throw new DomainError('not-found', 'Agreement not found');

      const nowIso = this.clock.nowIso();
      const rec = (existingRec ??
        this.defaultRecordFromAgreement(orgId, agreementId, ag, nowIso)) as unknown as ExtendedDeviceControlRecord;
      if (rec.isPermanentlyReleased) {
        throw new DomainError('failed-precondition', 'Device is permanently released');
      }

      const noticeId = this.store.generateId('ntc');
      const notice: NoticeRecord & { organizationId: string } = {
        noticeId,
        organizationId: orgId,
        agreementId,
        kind: input.kind,
        channel: input.channel,
        sentAt: nowIso,
        deliveredAt: null,
        status: 'SENT',
        message: cleanMsg,
      };
      tx.set(`organizations/${orgId}/device_notices/${noticeId}`, notice as unknown as DocData);

      if (
        (input.kind === 'WARNING_30_DPD' || input.kind === 'FINAL_WARNING_60_DPD') &&
        !rec.openDispute &&
        (rec.state === 'ENROLLED' || rec.state === 'OVERDUE')
      ) {
        this.writeTransition(tx, orgId, rec, 'WARNED', `Notice ${input.kind}: ${reason}`, auth.uid, null, null);
      }
      tx.set(`organizations/${orgId}/device_control_records/${agreementId}`, rec as unknown as DocData);

      if (idempPath) {
        tx.set(idempPath, { notice, createdAt: nowIso });
      }
      this.writeAudit(
        tx,
        orgId,
        auth.uid,
        role,
        'CONTROL_NOTICE_SENT',
        'agreement',
        agreementId,
        `Sent ${input.kind} notice via ${input.channel}. Reason: ${reason}`
      );
      return { notice, alreadyProcessed: false };
    });
  }

  async requestFullRestriction(
    authRaw: AuthContext | null,
    input: {
      organizationId: string;
      agreementId: string;
      reason: string;
      idempotencyKey?: string;
    }
  ): Promise<{ approval: FullRestrictionApproval; alreadyProcessed: boolean }> {
    const auth = assertVerifiedAuth(authRaw);
    const orgId = assertValidId(input.organizationId, 'organizationId');
    const agreementId = assertValidId(input.agreementId, 'agreementId');
    const reason = assertReason(input.reason);
    const idempKey = assertIdempotencyKey(input.idempotencyKey);
    const cfg = this.getEffectiveConfig();

    return this.store.runTransaction(async (tx) => {
      const { role } = await this.requireControlRole(tx, orgId, auth, 'operator', 'request full restriction');
      const idempPath = idempKey ? `organizations/${orgId}/unique_reservations/ctrl_reqfull_${idempKey}` : null;
      const existingIdemp = idempPath ? await tx.get(idempPath) : null;
      const ag = await tx.get(`organizations/${orgId}/agreements/${agreementId}`);
      const existingRec = await tx.get(`organizations/${orgId}/device_control_records/${agreementId}`);
      const notices = await tx.queryByField(`organizations/${orgId}/device_notices`, 'agreementId', agreementId, 50);

      if (existingIdemp && existingIdemp.approval) {
        return { approval: existingIdemp.approval as FullRestrictionApproval, alreadyProcessed: true };
      }
      if (!ag) throw new DomainError('not-found', 'Agreement not found');

      const nowIso = this.clock.nowIso();
      const rec = (existingRec ??
        this.defaultRecordFromAgreement(orgId, agreementId, ag, nowIso)) as unknown as ExtendedDeviceControlRecord;
      if (rec.isPermanentlyReleased) {
        throw new DomainError('failed-precondition', 'A permanently released device can never be locked again');
      }
      if (!isCommandActionPermittedByFlags('RESTRICT_FULL', cfg)) {
        throw new DomainError('failed-precondition', 'Lock feature flags are OFF (SIMULATION MODE)');
      }
      if (!rec.consentCaptured) {
        throw new DomainError('failed-precondition', 'Explicit customer consent is mandatory before restriction');
      }
      if (rec.openDispute || rec.state === 'DISPUTE_PAUSED') {
        throw new DomainError('failed-precondition', 'Open dispute pauses escalation — cannot request restriction');
      }
      if (rec.dpd < cfg.policy.fullRestrictionMinDpd) {
        throw new DomainError(
          'failed-precondition',
          `Full restriction allowed only from ${cfg.policy.fullRestrictionMinDpd} DPD (current: ${rec.dpd})`
        );
      }
      const hasFinalNotice = notices.some(
        (n) => n.data.kind === 'FINAL_WARNING_60_DPD' && n.data.status === 'DELIVERED'
      );
      if (!hasFinalNotice) {
        throw new DomainError(
          'failed-precondition',
          'Delivered FINAL_WARNING_60_DPD advance notice is required before requesting full restriction'
        );
      }

      const requestId = this.store.generateId('apr');
      const approval: FullRestrictionApproval & { organizationId: string } = {
        requestId,
        organizationId: orgId,
        agreementId,
        deviceId: rec.deviceId,
        requesterUid: auth.uid,
        requesterRole: role,
        approverUid: null,
        approverRole: null,
        reason,
        status: 'PENDING',
        createdAt: nowIso,
        expiresAt: new Date(Date.parse(nowIso) + 24 * 60 * 60_000).toISOString(),
        decidedAt: null,
        decisionNote: null,
      };
      tx.set(`organizations/${orgId}/full_restriction_approvals/${requestId}`, approval as unknown as DocData);
      if (idempPath) tx.set(idempPath, { approval, createdAt: nowIso });
      this.writeAudit(
        tx,
        orgId,
        auth.uid,
        role,
        'FULL_RESTRICTION_REQUESTED',
        'approval',
        requestId,
        `Requested two-person approval for full restriction on ${agreementId}. Reason: ${reason}`
      );
      return { approval, alreadyProcessed: false };
    });
  }

  async reviewFullRestrictionApproval(
    authRaw: AuthContext | null,
    input: {
      organizationId: string;
      requestId: string;
      decision: 'APPROVE' | 'REJECT';
      note: string;
      idempotencyKey?: string;
    }
  ): Promise<{
    approval: FullRestrictionApproval;
    commandStatus: 'PENDING' | 'NONE';
    commandId: string | null;
    alreadyProcessed: boolean;
  }> {
    const auth = assertVerifiedAuth(authRaw);
    const orgId = assertValidId(input.organizationId, 'organizationId');
    const requestId = assertValidId(input.requestId, 'requestId');
    const note = assertReason(input.note);
    const idempKey = assertIdempotencyKey(input.idempotencyKey);
    const cfg = this.getEffectiveConfig();

    return this.store.runTransaction(async (tx) => {
      const { role } = await this.requireControlRole(tx, orgId, auth, 'approver', 'review restriction approvals');
      const idempPath = idempKey ? `organizations/${orgId}/unique_reservations/ctrl_revapr_${idempKey}` : null;
      const existingIdemp = idempPath ? await tx.get(idempPath) : null;
      const aprDoc = await tx.get(`organizations/${orgId}/full_restriction_approvals/${requestId}`);
      if (existingIdemp && existingIdemp.approval) {
        return {
          approval: existingIdemp.approval as FullRestrictionApproval,
          commandStatus: existingIdemp.commandStatus as 'PENDING' | 'NONE',
          commandId: (existingIdemp.commandId as string | null) ?? null,
          alreadyProcessed: true,
        };
      }
      if (!aprDoc) throw new DomainError('not-found', 'Approval request not found');
      const apr = aprDoc as unknown as FullRestrictionApproval & { organizationId: string };
      if (apr.status !== 'PENDING') {
        throw new DomainError('failed-precondition', `Approval request is already ${apr.status}`);
      }
      const nowIso = this.clock.nowIso();
      if (Date.parse(apr.expiresAt) <= Date.parse(nowIso)) {
        tx.update(`organizations/${orgId}/full_restriction_approvals/${requestId}`, {
          status: 'EXPIRED',
          decidedAt: nowIso,
          decisionNote: 'Expired before review',
        });
        throw new DomainError('failed-precondition', 'Approval request has expired');
      }
      if (apr.requesterUid === auth.uid) {
        throw new DomainError(
          'permission-denied',
          'Two-person rule: requester cannot approve or reject their own request'
        );
      }

      const existingRec = await tx.get(`organizations/${orgId}/device_control_records/${apr.agreementId}`);
      const ag = await tx.get(`organizations/${orgId}/agreements/${apr.agreementId}`);
      if (!ag) throw new DomainError('not-found', 'Agreement not found');
      const rec = (existingRec ??
        this.defaultRecordFromAgreement(orgId, apr.agreementId, ag, nowIso)) as unknown as ExtendedDeviceControlRecord;

      let commandId: string | null = null;
      let commandStatus: 'PENDING' | 'NONE' = 'NONE';
      if (input.decision === 'REJECT') {
        apr.status = 'REJECTED';
      } else {
        if (rec.isPermanentlyReleased) {
          throw new DomainError('failed-precondition', 'Cannot lock a permanently released device');
        }
        if (rec.openDispute || rec.state === 'DISPUTE_PAUSED') {
          throw new DomainError('failed-precondition', 'Cannot approve restriction while dispute is open');
        }
        if (!isCommandActionPermittedByFlags('RESTRICT_FULL', cfg)) {
          throw new DomainError('failed-precondition', 'Lock feature flags are OFF — cannot issue restriction command');
        }
        apr.status = 'APPROVED';
        const cmd = this.buildSignedCommand(orgId, rec, 'RESTRICT_FULL', apr.requesterUid, auth.uid, note, cfg);
        tx.set(`organizations/${orgId}/device_commands/${cmd.commandId}`, cmd as unknown as DocData);
        commandId = cmd.commandId;
        commandStatus = 'PENDING';
        rec.pendingConfirmationCount = (rec.pendingConfirmationCount ?? 0) + 1;
        rec.lastActionStatus = 'RESTRICT_FULL: PENDING_DEVICE_CONFIRMATION';
        tx.set(`organizations/${orgId}/device_control_records/${apr.agreementId}`, rec as unknown as DocData);
      }

      apr.approverUid = auth.uid;
      apr.approverRole = role;
      apr.decidedAt = nowIso;
      apr.decisionNote = note;
      tx.set(`organizations/${orgId}/full_restriction_approvals/${requestId}`, apr as unknown as DocData);
      if (idempPath) {
        tx.set(idempPath, { approval: apr, commandStatus, commandId, createdAt: nowIso });
      }
      this.writeAudit(
        tx,
        orgId,
        auth.uid,
        role,
        input.decision === 'APPROVE' ? 'FULL_RESTRICTION_APPROVED' : 'FULL_RESTRICTION_REJECTED',
        'approval',
        requestId,
        `${input.decision} full restriction for ${apr.agreementId}. Note: ${note}`,
        { commandId, commandStatus }
      );
      return { approval: apr, commandStatus, commandId, alreadyProcessed: false };
    });
  }

  /**
   * Protective action — NEVER blocked by feature flags!
   * Command stays PENDING until the device confirms execution.
   */
  async issueProtectiveCommand(
    authRaw: AuthContext | null,
    input: {
      organizationId: string;
      agreementId: string;
      action: 'UNLOCK' | 'STOP_RING' | 'RELEASE';
      reason: string;
      idempotencyKey?: string;
    }
  ): Promise<{
    commandId: string;
    action: 'UNLOCK' | 'STOP_RING' | 'RELEASE';
    status: 'PENDING';
    alreadyProcessed: boolean;
  }> {
    const auth = assertVerifiedAuth(authRaw);
    const orgId = assertValidId(input.organizationId, 'organizationId');
    const agreementId = assertValidId(input.agreementId, 'agreementId');
    const reason = assertReason(input.reason);
    const idempKey = assertIdempotencyKey(input.idempotencyKey);
    const minRole: WebControlRole = input.action === 'STOP_RING' ? 'operator' : 'approver';
    const cfg = this.getEffectiveConfig();

    if (!['UNLOCK', 'STOP_RING', 'RELEASE'].includes(input.action)) {
      throw new DomainError('invalid-argument', 'Unsupported protective action');
    }

    return this.store.runTransaction(async (tx) => {
      const { role } = await this.requireControlRole(tx, orgId, auth, minRole, `issue ${input.action}`);
      const idempPath = idempKey ? `organizations/${orgId}/unique_reservations/ctrl_cmd_${idempKey}` : null;
      const existingIdemp = idempPath ? await tx.get(idempPath) : null;
      const ag = await tx.get(`organizations/${orgId}/agreements/${agreementId}`);
      const existingRec = await tx.get(`organizations/${orgId}/device_control_records/${agreementId}`);
      if (existingIdemp && existingIdemp.commandId) {
        return {
          commandId: String(existingIdemp.commandId),
          action: input.action,
          status: 'PENDING',
          alreadyProcessed: true,
        };
      }
      if (!ag) throw new DomainError('not-found', 'Agreement not found');

      const nowIso = this.clock.nowIso();
      const rec = (existingRec ??
        this.defaultRecordFromAgreement(orgId, agreementId, ag, nowIso)) as unknown as ExtendedDeviceControlRecord;

      const cmd = this.buildSignedCommand(orgId, rec, input.action, auth.uid, null, reason, cfg);
      tx.set(`organizations/${orgId}/device_commands/${cmd.commandId}`, cmd as unknown as DocData);

      rec.pendingConfirmationCount = (rec.pendingConfirmationCount ?? 0) + 1;
      rec.lastActionStatus = `${input.action}: PENDING_DEVICE_CONFIRMATION`;
      if (input.action === 'RELEASE' && !rec.isPermanentlyReleased && rec.state !== 'RELEASE_PENDING') {
        this.writeTransition(tx, orgId, rec, 'RELEASE_PENDING', reason, auth.uid, null, cmd.commandId);
      } else {
        rec.updatedAt = nowIso;
      }
      tx.set(`organizations/${orgId}/device_control_records/${agreementId}`, rec as unknown as DocData);
      if (idempPath) {
        tx.set(idempPath, { commandId: cmd.commandId, action: input.action, createdAt: nowIso });
      }
      this.writeAudit(
        tx,
        orgId,
        auth.uid,
        role,
        `COMMAND_QUEUED_${input.action}`,
        'device_command',
        cmd.commandId,
        `Queued ${input.action} (pending device confirmation) for ${agreementId}. Reason: ${reason}`
      );
      return { commandId: cmd.commandId, action: input.action, status: 'PENDING', alreadyProcessed: false };
    });
  }

  /**
   * Issues a single-use, device-bound, expiring ECDSA-signed offline release token.
   * NEVER blocked by feature flags!
   */
  async issueOfflineReleaseCode(
    authRaw: AuthContext | null,
    input: {
      organizationId: string;
      agreementId: string;
      reason: string;
      idempotencyKey?: string;
    }
  ): Promise<{
    token: OfflineReleaseToken;
    alreadyProcessed: boolean;
  }> {
    const auth = assertVerifiedAuth(authRaw);
    const orgId = assertValidId(input.organizationId, 'organizationId');
    const agreementId = assertValidId(input.agreementId, 'agreementId');
    const reason = assertReason(input.reason);
    const idempKey = assertIdempotencyKey(input.idempotencyKey);
    const cfg = this.getEffectiveConfig();

    return this.store.runTransaction(async (tx) => {
      const { role } = await this.requireControlRole(tx, orgId, auth, 'approver', 'issue offline release code');
      const idempPath = idempKey ? `organizations/${orgId}/unique_reservations/ctrl_offrel_${idempKey}` : null;
      const existingIdemp = idempPath ? await tx.get(idempPath) : null;
      const ag = await tx.get(`organizations/${orgId}/agreements/${agreementId}`);
      const existingRec = await tx.get(`organizations/${orgId}/device_control_records/${agreementId}`);
      if (existingIdemp && existingIdemp.token) {
        return { token: existingIdemp.token as OfflineReleaseToken, alreadyProcessed: true };
      }
      if (!ag) throw new DomainError('not-found', 'Agreement not found');

      const nowIso = this.clock.nowIso();
      const rec = (existingRec ??
        this.defaultRecordFromAgreement(orgId, agreementId, ag, nowIso)) as unknown as ExtendedDeviceControlRecord;
      const tokenId = this.store.generateId('reltok');
      const nonce = randomBytes(16).toString('hex');
      const keyId = this.keyProvider.getActiveKeyId();
      const pair = this.keyProvider.getActiveKeyPair();
      const expiresAt = new Date(
        Date.parse(nowIso) + cfg.policy.offlineReleaseTokenExpiryHours * 3600_000
      ).toISOString();
      const canonical = computeCanonicalOfflineTokenPayload({
        tokenId,
        agreementId,
        deviceId: rec.deviceId,
        action: 'RELEASE',
        issuedAt: nowIso,
        expiresAt,
        nonce,
        keyId,
      });
      const signature = ecdsaSignPayload(pair.privateKeyPem, canonical);
      const token: OfflineReleaseToken = {
        tokenId,
        agreementId,
        deviceId: rec.deviceId,
        action: 'RELEASE',
        issuedAt: nowIso,
        expiresAt,
        nonce,
        keyId,
        signature,
        redeemedAt: null,
      };
      tx.set(`organizations/${orgId}/offline_release_tokens/${tokenId}`, {
        ...token,
        organizationId: orgId,
        issuedByUid: auth.uid,
        reason,
      } as unknown as DocData);

      if (idempPath) tx.set(idempPath, { token, createdAt: nowIso });
      this.writeAudit(
        tx,
        orgId,
        auth.uid,
        role,
        'OFFLINE_RELEASE_CODE_ISSUED',
        'offline_release_token',
        tokenId,
        `Issued single-use offline release code bound to ${rec.deviceId}. Reason: ${reason}`
      );
      return { token, alreadyProcessed: false };
    });
  }

  /**
   * Called by the authenticated device / simulator when it confirms execution of a queued command.
   * Only upon confirmation does the state transition to ENROLLED / RELEASED / etc.
   */
  async confirmDeviceCommandExecution(
    authRaw: AuthContext | null,
    input: {
      organizationId: string;
      commandId: string;
      success: boolean;
      error?: string;
    }
  ): Promise<{ commandId: string; status: 'EXECUTED' | 'FAILED'; newState: DeviceControlState }> {
    const auth = assertVerifiedAuth(authRaw);
    const orgId = assertValidId(input.organizationId, 'organizationId');
    const commandId = assertValidId(input.commandId, 'commandId');

    return this.store.runTransaction(async (tx) => {
      const { role } = await this.requireControlRole(tx, orgId, auth, 'operator', 'confirm command execution');
      const cmdDoc = await tx.get(`organizations/${orgId}/device_commands/${commandId}`);
      if (!cmdDoc) throw new DomainError('not-found', 'Device command not found');
      const agreementId = String(cmdDoc.agreementId);
      const recDoc = await tx.get(`organizations/${orgId}/device_control_records/${agreementId}`);
      const ag = await tx.get(`organizations/${orgId}/agreements/${agreementId}`);
      const nowIso = this.clock.nowIso();
      const rec = (recDoc ??
        this.defaultRecordFromAgreement(orgId, agreementId, ag ?? {}, nowIso)) as unknown as ExtendedDeviceControlRecord;

      if (cmdDoc.status === 'EXECUTED') {
        return { commandId, status: 'EXECUTED', newState: rec.state };
      }

      const attempts = (typeof cmdDoc.attempts === 'number' ? cmdDoc.attempts : 0) + 1;
      if (!input.success) {
        tx.update(`organizations/${orgId}/device_commands/${commandId}`, {
          status: 'FAILED',
          attempts,
          lastError: (input.error ?? 'Device reported execution failure').slice(0, 300),
        });
        rec.lastActionStatus = `${String(cmdDoc.action)}: FAILED`;
        rec.updatedAt = nowIso;
        tx.set(`organizations/${orgId}/device_control_records/${agreementId}`, rec as unknown as DocData);
        return { commandId, status: 'FAILED', newState: rec.state };
      }

      tx.update(`organizations/${orgId}/device_commands/${commandId}`, {
        status: 'EXECUTED',
        attempts,
        executedAt: nowIso,
        lastError: null,
      });

      const action = String(cmdDoc.action) as DeviceCommandAction;
      rec.pendingConfirmationCount = Math.max(0, (rec.pendingConfirmationCount ?? 1) - 1);
      rec.lastActionStatus = `${action}: CONFIRMED_BY_DEVICE`;

      if (action === 'UNLOCK') {
        rec.activeRestrictions = rec.activeRestrictions.filter(
          (r) => r !== 'PARTIAL_LOCK' && r !== 'FULL_LOCK'
        );
        if (rec.restoreDeadlineIso && !rec.restoreConfirmedAt) {
          rec.restoreConfirmedAt = nowIso;
          const delayMs = Date.parse(nowIso) - Date.parse(rec.restoreDeadlineIso);
          const comp = computeCompensationRupees(delayMs, rec.principalPaise);
          rec.estimatedCompensationRupees = comp.compensationRupees;
          if (delayMs > 0) {
            const alertId = this.store.generateId('alt');
            tx.set(`organizations/${orgId}/device_admin_alerts/${alertId}`, {
              alertId,
              organizationId: orgId,
              agreementId,
              deviceId: rec.deviceId,
              type: 'RESTORE_SLA_BREACH',
              message: `1-hour restore SLA breached by ${comp.delayedHours}h (₹${comp.compensationRupees}${comp.capped ? ', capped at principal' : ''})`,
              distanceMeters: null,
              autoLockTriggered: false,
              createdAt: nowIso,
            });
          }
        }
        if (!rec.isPermanentlyReleased && (rec.state === 'PARTLY_RESTRICTED' || rec.state === 'RESTRICTED')) {
          this.writeTransition(tx, orgId, rec, 'ENROLLED', 'Device confirmed unlock', auth.uid, null, commandId);
        }
      } else if (action === 'RELEASE') {
        rec.activeRestrictions = [];
        rec.isPermanentlyReleased = true;
        rec.releasedAt = nowIso;
        this.writeTransition(tx, orgId, rec, 'RELEASED', 'Device confirmed permanent release', auth.uid, null, commandId);
      } else if (action === 'STOP_RING') {
        rec.activeRestrictions = rec.activeRestrictions.filter((r) => r !== 'RINGING');
        rec.ringAutoStopAt = null;
      } else if (action === 'RESTRICT_FULL' && !rec.isPermanentlyReleased) {
        if (!rec.activeRestrictions.includes('FULL_LOCK')) rec.activeRestrictions.push('FULL_LOCK');
        this.writeTransition(tx, orgId, rec, 'RESTRICTED', 'Device confirmed full restriction', auth.uid, (cmdDoc.approverUid as string | null) ?? null, commandId);
      }
      tx.set(`organizations/${orgId}/device_control_records/${agreementId}`, rec as unknown as DocData);

      this.writeAudit(
        tx,
        orgId,
        auth.uid,
        role,
        `COMMAND_CONFIRMED_${action}`,
        'device_command',
        commandId,
        `Device confirmed ${action} on ${agreementId}`
      );
      return { commandId, status: 'EXECUTED', newState: rec.state };
    });
  }

  /**
   * Resolves or updates a dispute inside the control state machine (open dispute pauses escalation).
   */
  async updateControlDisputeState(
    authRaw: AuthContext | null,
    input: {
      organizationId: string;
      agreementId: string;
      disputeId: string;
      action: 'OPEN' | 'RESOLVE';
      reason: string;
    }
  ): Promise<{ state: DeviceControlState; openDispute: boolean }> {
    const auth = assertVerifiedAuth(authRaw);
    const orgId = assertValidId(input.organizationId, 'organizationId');
    const agreementId = assertValidId(input.agreementId, 'agreementId');
    const disputeId = assertValidId(input.disputeId, 'disputeId');
    const reason = assertReason(input.reason);
    const minRole: WebControlRole = input.action === 'RESOLVE' ? 'approver' : 'operator';

    return this.store.runTransaction(async (tx) => {
      const { role } = await this.requireControlRole(tx, orgId, auth, minRole, `${input.action.toLowerCase()} dispute`);
      const ag = await tx.get(`organizations/${orgId}/agreements/${agreementId}`);
      const existingRec = await tx.get(`organizations/${orgId}/device_control_records/${agreementId}`);
      const dispute = await tx.get(`organizations/${orgId}/disputes/${disputeId}`);
      if (!ag) throw new DomainError('not-found', 'Agreement not found');

      const nowIso = this.clock.nowIso();
      const rec = (existingRec ??
        this.defaultRecordFromAgreement(orgId, agreementId, ag, nowIso)) as unknown as ExtendedDeviceControlRecord;
      if (rec.isPermanentlyReleased) {
        throw new DomainError('failed-precondition', 'Released device cannot change dispute control state');
      }

      if (input.action === 'OPEN') {
        rec.openDispute = true;
        if (rec.state !== 'DISPUTE_PAUSED') {
          rec.previousStateBeforeDispute = rec.state;
          this.writeTransition(tx, orgId, rec, 'DISPUTE_PAUSED', `Dispute ${disputeId} opened: ${reason}`, auth.uid, null, null);
        }
        if (dispute) {
          tx.update(`organizations/${orgId}/disputes/${disputeId}`, { status: 'UNDER_REVIEW', updatedAt: nowIso });
        }
      } else {
        rec.openDispute = false;
        const restore = rec.previousStateBeforeDispute ?? (rec.dpd > 0 ? 'OVERDUE' : 'ENROLLED');
        rec.previousStateBeforeDispute = null;
        this.writeTransition(tx, orgId, rec, restore, `Dispute ${disputeId} resolved: ${reason}`, auth.uid, null, null);
        if (dispute) {
          tx.update(`organizations/${orgId}/disputes/${disputeId}`, {
            status: 'RESOLVED',
            resolutionNote: reason,
            resolvedByUid: auth.uid,
            resolvedAt: nowIso,
            updatedAt: nowIso,
          });
        }
      }
      tx.set(`organizations/${orgId}/device_control_records/${agreementId}`, rec as unknown as DocData);
      this.writeAudit(
        tx,
        orgId,
        auth.uid,
        role,
        input.action === 'OPEN' ? 'DISPUTE_ESCALATION_PAUSED' : 'DISPUTE_RESOLVED',
        'dispute',
        disputeId,
        `${input.action} dispute on ${agreementId}. Reason: ${reason}`
      );
      return { state: rec.state, openDispute: rec.openDispute };
    });
  }
}
