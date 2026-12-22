import { createHash, randomBytes } from 'node:crypto';
import {
  CompatibilityRegistryRecord,
  DeviceCapabilityReport,
  evaluateCompatibilityGate,
  validateCompatibilityRegistryEntry,
} from './compatibilityEngine';
import { allocatePaymentOldestFirst, calculateEmiSchedule } from './emiEngine';
import { FinancingProviderAdapter, REAL_DEVICE_RESTRICTIONS_ENABLED, SimulatedFinancingProvider } from './financingProvider';
import {
  buildDocumentStoragePath,
  DocumentKind,
  formatPaiseAsInr,
  generateFinancialPdfBuffer,
} from './pdfGenerator';
import {
  AgreementStatus,
  AuthContext,
  DomainError,
  InterestMethod,
  PaymentMethod,
  StaffRole,
  StoredInstallment,
} from './types';

export type DocData = Record<string, unknown>;

export interface TxContext {
  get(path: string): Promise<DocData | null>;
  list(collectionPath: string): Promise<Array<{ id: string; data: DocData }>>;
  queryByField(
    collectionPath: string,
    field: string,
    value: string | number | boolean,
    limitCount?: number
  ): Promise<Array<{ id: string; data: DocData }>>;
  set(path: string, data: DocData): void;
  update(path: string, partial: DocData): void;
  delete(path: string): void;
}

export interface DataStore {
  runTransaction<T>(fn: (tx: TxContext) => Promise<T>): Promise<T>;
  nowIso(): string;
  generateId(prefix: string): string;
}

function sha256Hex(value: string): string {
  return createHash('sha256').update(value).digest('hex');
}

function assertValidId(value: string, label: string): string {
  if (typeof value !== 'string' || !/^[a-zA-Z0-9_\-]{1,128}$/.test(value)) {
    throw new DomainError('invalid-argument', `Invalid ${label}`);
  }
  return value;
}

export function parseAndValidateQrInvitePayload(
  rawPayload: string
): { organizationId: string; inviteCode: string } | null {
  if (typeof rawPayload !== 'string') return null;
  const trimmed = rawPayload.trim();
  if (!trimmed.startsWith('emiguard://invite?')) return null;

  // Reject any Android Enterprise/MDM provisioning extras or embedded PII keys
  const lower = trimmed.toLowerCase();
  const forbidden = ['provisioning', 'dpc', 'admin_component', 'phone=', 'email=', 'aadhaar', 'pan=', 'amount='];
  if (forbidden.some((f) => lower.includes(f))) {
    return null;
  }

  const query = trimmed.slice('emiguard://invite?'.length);
  const params = new Map<string, string>();
  try {
    for (const part of query.split('&')) {
      const idx = part.indexOf('=');
      if (idx <= 0) continue;
      const key = decodeURIComponent(part.slice(0, idx));
      const val = decodeURIComponent(part.slice(idx + 1));
      if (key !== 'org' && key !== 'code') return null;
      params.set(key, val);
    }
  } catch {
    return null;
  }
  const org = params.get('org') ?? '';
  const code = (params.get('code') ?? '').toUpperCase();
  if (!/^[a-zA-Z0-9_\-]{1,128}$/.test(org)) return null;
  if (!/^EG-[A-Z0-9]{8,40}$/.test(code)) return null;
  return { organizationId: org, inviteCode: code };
}

export function parseAndValidateStaffInvitePayload(
  rawPayload: string
): { organizationId: string; inviteCode: string } | null {
  if (typeof rawPayload !== 'string') return null;
  const trimmed = rawPayload.trim();
  if (!trimmed.startsWith('emiguard://staff-invite?')) return null;

  const query = trimmed.slice('emiguard://staff-invite?'.length);
  const params = new Map<string, string>();
  try {
    for (const part of query.split('&')) {
      const idx = part.indexOf('=');
      if (idx <= 0) continue;
      const key = decodeURIComponent(part.slice(0, idx));
      const val = decodeURIComponent(part.slice(idx + 1));
      if (key !== 'org' && key !== 'code') return null;
      params.set(key, val);
    }
  } catch {
    return null;
  }
  const org = params.get('org') ?? '';
  const code = (params.get('code') ?? '').toUpperCase();
  if (!/^[a-zA-Z0-9_\-]{1,128}$/.test(org)) return null;
  if (!/^ST-[A-Z0-9]{8,40}$/.test(code)) return null;
  return { organizationId: org, inviteCode: code };
}

export function assertVerifiedAuth(auth: AuthContext | null): AuthContext {
  if (!auth || !auth.uid) {
    throw new DomainError('unauthenticated', 'Authentication required');
  }
  if (!auth.emailVerified && !auth.phoneNumber) {
    throw new DomainError('permission-denied', 'Verified email or phone number required');
  }
  return auth;
}

async function requireStaffRole(
  tx: TxContext,
  orgId: string,
  auth: AuthContext,
  allowedRoles: StaffRole[]
): Promise<{ role: StaffRole; branchIds: string[] }> {
  const member = await tx.get(`organizations/${orgId}/staff_memberships/${auth.uid}`);
  if (!member || member.status !== 'ACTIVE') {
    throw new DomainError('permission-denied', 'Active staff membership required');
  }
  const role = member.role as StaffRole;
  if (!allowedRoles.includes(role)) {
    throw new DomainError('permission-denied', `Role ${role} is not permitted for this operation`);
  }
  const branchIds = Array.isArray(member.branchIds) ? (member.branchIds as string[]) : [];
  return { role, branchIds };
}

function writeAuditLog(
  tx: TxContext,
  store: DataStore,
  orgId: string,
  actorUid: string,
  action: string,
  entityType: string,
  entityId: string,
  summary: string,
  metadata: Record<string, unknown> = {}
): void {
  const logId = store.generateId('log');
  tx.set(`organizations/${orgId}/audit_logs/${logId}`, {
    logId,
    organizationId: orgId,
    actorUid,
    action,
    entityType,
    entityId,
    summary,
    metadata,
    timestamp: store.nowIso(),
    schemaVersion: 1,
  });
}

export class EmiGuardBackendService {
  constructor(
    private readonly store: DataStore,
    private readonly provider: FinancingProviderAdapter = new SimulatedFinancingProvider()
  ) {}

  async createOrganization(
    authRaw: AuthContext | null,
    input: {
      organizationId: string;
      name: string;
      ownerName?: string;
      gstin?: string;
      supportPhone: string;
      supportEmail: string;
      mainBranchName: string;
      mainBranchCode: string;
      address: string;
      city?: string;
      state?: string;
      pinCode?: string;
      upiId?: string;
      shopLogoUrl?: string;
      idempotencyKey?: string;
    }
  ): Promise<{ organizationId: string; branchId: string; role: StaffRole; alreadyCreated: boolean }> {
    const auth = assertVerifiedAuth(authRaw);
    const orgId = assertValidId(input.organizationId.trim().toLowerCase(), 'organizationId');
    if (orgId.length < 3 || orgId.length > 64) {
      throw new DomainError('invalid-argument', 'Organization ID must be 3 to 64 characters');
    }
    const name = typeof input.name === 'string' ? input.name.trim() : '';
    const supportPhone = typeof input.supportPhone === 'string' ? input.supportPhone.trim() : '';
    const supportEmail = typeof input.supportEmail === 'string' ? input.supportEmail.trim() : '';
    const mainBranchName =
      typeof input.mainBranchName === 'string' && input.mainBranchName.trim().length > 0
        ? input.mainBranchName.trim()
        : `${name} — Main Branch`;
    const mainBranchCode =
      typeof input.mainBranchCode === 'string' && input.mainBranchCode.trim().length > 0
        ? input.mainBranchCode.trim().toUpperCase().slice(0, 16)
        : 'MAIN';
    const address = typeof input.address === 'string' ? input.address.trim() : '';
    const ownerName =
      typeof input.ownerName === 'string' && input.ownerName.trim().length > 0
        ? input.ownerName.trim()
        : (auth.displayName?.trim() || auth.email?.trim() || auth.phoneNumber || auth.uid);
    const city = typeof input.city === 'string' ? input.city.trim() : '';
    const state = typeof input.state === 'string' ? input.state.trim() : '';
    const pinCode = typeof input.pinCode === 'string' ? input.pinCode.trim() : '';
    const upiId = typeof input.upiId === 'string' ? input.upiId.trim() : '';
    const shopLogoUrl = typeof input.shopLogoUrl === 'string' ? input.shopLogoUrl.trim() : '';
    const idempotencyKey =
      typeof input.idempotencyKey === 'string' && input.idempotencyKey.trim().length > 0
        ? input.idempotencyKey.trim().slice(0, 128)
        : null;

    if (name.length < 2 || name.length > 120) {
      throw new DomainError('invalid-argument', 'Shop name must be between 2 and 120 characters');
    }
    if (pinCode && !/^\d{6}$/.test(pinCode)) {
      throw new DomainError('invalid-argument', 'PIN code must be exactly 6 digits');
    }
    if (shopLogoUrl && !shopLogoUrl.startsWith('https://')) {
      throw new DomainError('invalid-argument', 'Shop logo URL must use HTTPS');
    }
    const now = this.store.nowIso();

    return this.store.runTransaction(async (tx) => {
      // Strict read-before-write (ISS-023)
      const existingOrg = await tx.get(`organizations/${orgId}`);
      const existingMembership = await tx.get(`organizations/${orgId}/staff_memberships/${auth.uid}`);
      const branchId = `${orgId}-main`;

      if (existingOrg) {
        const sameOwner =
          existingOrg.ownerUid === auth.uid &&
          existingMembership?.role === 'OWNER' &&
          existingMembership?.status === 'ACTIVE';
        const sameRetry =
          idempotencyKey !== null &&
          existingOrg.idempotencyKey === idempotencyKey;
        if (sameOwner && sameRetry) {
          return {
            organizationId: orgId,
            branchId,
            role: 'OWNER' as StaffRole,
            alreadyCreated: true,
          };
        }
        throw new DomainError(
          'already-exists',
          `Organization ${orgId} already exists. Please choose a unique shop ID.`
        );
      }

      tx.set(`organizations/${orgId}`, {
        organizationId: orgId,
        name,
        ownerUid: auth.uid,
        ownerName,
        gstin: input.gstin?.trim() ?? '',
        supportPhone,
        supportEmail,
        address,
        city,
        state,
        pinCode,
        shopLogoUrl,
        idempotencyKey,
        status: 'ACTIVE',
        schemaVersion: 2,
        createdAt: now,
        updatedAt: now,
      });

      tx.set(`organizations/${orgId}/branches/${branchId}`, {
        branchId,
        organizationId: orgId,
        name: mainBranchName,
        code: mainBranchCode,
        address,
        city,
        state,
        pinCode,
        active: true,
        createdAt: now,
      });

      tx.set(`organizations/${orgId}/staff_memberships/${auth.uid}`, {
        uid: auth.uid,
        organizationId: orgId,
        role: 'OWNER' as StaffRole,
        branchIds: [branchId],
        status: 'ACTIVE',
        displayName: ownerName,
        email: auth.email ?? null,
        phone: auth.phoneNumber ?? null,
        createdAt: now,
        updatedAt: now,
      });

      tx.set(`user_staff_links/${auth.uid}/tenants/${orgId}`, {
        organizationId: orgId,
        organizationName: name,
        role: 'OWNER' as StaffRole,
        branchIds: [branchId],
        status: 'ACTIVE',
        updatedAt: now,
      });

      tx.set(`organizations/${orgId}/shop_settings/public`, {
        organizationId: orgId,
        shopName: name,
        shopAddress: address,
        city,
        state,
        pinCode,
        supportPhone,
        supportEmail,
        upiId,
        shopLogoUrl,
        defaultInterestMethod: 'FLAT_RATE',
        defaultAnnualRateBps: 1200,
        defaultTenureMonths: 6,
        roundToRupee: true,
        upiVerified: false,
        updatedAt: now,
      });

      writeAuditLog(
        tx,
        this.store,
        orgId,
        auth.uid,
        'ORGANIZATION_CREATED',
        'organization',
        orgId,
        `Created organization ${name} with initial OWNER ${auth.uid}`
      );
      return { organizationId: orgId, branchId, role: 'OWNER' as StaffRole, alreadyCreated: false };
    });
  }

  async getOnboardingStatus(
    authRaw: AuthContext | null
  ): Promise<{
    uid: string;
    email: string | null;
    emailVerified: boolean;
    phoneNumber: string | null;
    requiresShopSetup: boolean;
    revokedOrganizationIds: string[];
    activeOrganizations: Array<{
      organizationId: string;
      organizationName: string;
      role: StaffRole;
      branchIds: string[];
      displayName: string;
    }>;
  }> {
    const auth = assertVerifiedAuth(authRaw);
    return this.store.runTransaction(async (tx) => {
      const linkDocs = await tx.list(`user_staff_links/${auth.uid}/tenants`);
      const activeOrganizations: Array<{
        organizationId: string;
        organizationName: string;
        role: StaffRole;
        branchIds: string[];
        displayName: string;
      }> = [];
      const revokedOrganizationIds: string[] = [];

      // Read all linked organizations and memberships before returning (strict read-only tx)
      for (const link of linkDocs.slice(0, 50)) {
        const orgId = link.id;
        const org = await tx.get(`organizations/${orgId}`);
        const mem = await tx.get(`organizations/${orgId}/staff_memberships/${auth.uid}`);
        if (!org || org.status !== 'ACTIVE' || !mem) continue;
        if (mem.status === 'ACTIVE') {
          activeOrganizations.push({
            organizationId: orgId,
            organizationName: (org.name as string) ?? orgId,
            role: mem.role as StaffRole,
            branchIds: Array.isArray(mem.branchIds) ? (mem.branchIds as string[]) : [],
            displayName: (mem.displayName as string) ?? auth.uid,
          });
        } else if (mem.status === 'REVOKED') {
          revokedOrganizationIds.push(orgId);
        }
      }

      return {
        uid: auth.uid,
        email: auth.email ?? null,
        emailVerified: auth.emailVerified,
        phoneNumber: auth.phoneNumber,
        requiresShopSetup: activeOrganizations.length === 0,
        revokedOrganizationIds,
        activeOrganizations,
      };
    });
  }

  async inviteOrUpdateStaff(
    authRaw: AuthContext | null,
    input: {
      organizationId: string;
      targetUid: string;
      role: StaffRole;
      branchIds: string[];
      status: 'INVITED' | 'ACTIVE' | 'REVOKED';
      displayName: string;
    }
  ): Promise<{ uid: string; role: StaffRole; status: string }> {
    const auth = assertVerifiedAuth(authRaw);
    const orgId = assertValidId(input.organizationId, 'organizationId');
    const targetUid = assertValidId(input.targetUid, 'targetUid');
    const now = this.store.nowIso();

    return this.store.runTransaction(async (tx) => {
      const caller = await requireStaffRole(tx, orgId, auth, ['PLATFORM_ADMIN', 'OWNER']);
      const org = await tx.get(`organizations/${orgId}`);
      if (input.role === 'PLATFORM_ADMIN' && caller.role !== 'PLATFORM_ADMIN') {
        throw new DomainError(
          'permission-denied',
          'Only a PLATFORM_ADMIN can grant the PLATFORM_ADMIN role'
        );
      }
      tx.set(`organizations/${orgId}/staff_memberships/${targetUid}`, {
        uid: targetUid,
        organizationId: orgId,
        role: input.role,
        branchIds: input.branchIds,
        status: input.status,
        displayName: input.displayName.trim(),
        updatedAt: now,
      });
      tx.set(`user_staff_links/${targetUid}/tenants/${orgId}`, {
        organizationId: orgId,
        organizationName: (org?.name as string) ?? orgId,
        role: input.role,
        branchIds: input.branchIds,
        status: input.status,
        updatedAt: now,
      });
      writeAuditLog(
        tx,
        this.store,
        orgId,
        auth.uid,
        input.status === 'REVOKED' ? 'STAFF_REVOKED' : 'STAFF_ROLE_UPDATED',
        'staff_membership',
        targetUid,
        `Set ${targetUid} to ${input.role} (${input.status})`
      );
      return { uid: targetUid, role: input.role, status: input.status };
    });
  }

  async createStaffInvitation(
    authRaw: AuthContext | null,
    input: {
      organizationId: string;
      role: StaffRole;
      branchIds: string[];
      intendedEmail?: string;
      intendedPhone?: string;
      displayName?: string;
      ttlHours?: number;
    }
  ): Promise<{
    inviteCode: string;
    inviteHash: string;
    qrPayload: string;
    expiresAt: string;
    role: StaffRole;
  }> {
    const auth = assertVerifiedAuth(authRaw);
    const orgId = assertValidId(input.organizationId, 'organizationId');
    const allowedInviteRoles: StaffRole[] = [
      'BRANCH_MANAGER',
      'SALES_EXECUTIVE',
      'COLLECTION_EXECUTIVE',
      'ACCOUNTANT',
      'AUDITOR',
    ];
    if (!allowedInviteRoles.includes(input.role)) {
      throw new DomainError(
        'permission-denied',
        `Role ${input.role} cannot be assigned via staff invitation`
      );
    }
    const intendedEmail =
      typeof input.intendedEmail === 'string' && input.intendedEmail.trim().length > 0
        ? input.intendedEmail.trim().toLowerCase()
        : null;
    const intendedPhone =
      typeof input.intendedPhone === 'string' && input.intendedPhone.trim().length > 0
        ? input.intendedPhone.trim()
        : null;
    const nowIso = this.store.nowIso();
    const nowMs = Date.parse(nowIso);
    const ttlHours = Math.min(Math.max(input.ttlHours ?? 48, 1), 168);
    const expiresAt = new Date(nowMs + ttlHours * 3600 * 1000).toISOString();
    const rawCode = `ST-${randomBytes(16).toString('hex').toUpperCase()}`;
    const inviteHash = sha256Hex(rawCode);

    return this.store.runTransaction(async (tx) => {
      // Strict read-before-write
      await requireStaffRole(tx, orgId, auth, ['PLATFORM_ADMIN', 'OWNER']);
      const org = await tx.get(`organizations/${orgId}`);
      if (!org || org.status !== 'ACTIVE') {
        throw new DomainError('not-found', 'Active organization not found');
      }
      const requestedBranches = Array.isArray(input.branchIds) ? input.branchIds : [];
      const validatedBranches: string[] = [];
      for (const bId of requestedBranches.slice(0, 20)) {
        const cleanBranchId = assertValidId(bId, 'branchId');
        const branch = await tx.get(`organizations/${orgId}/branches/${cleanBranchId}`);
        if (!branch) {
          throw new DomainError('not-found', `Branch ${cleanBranchId} not found in organization`);
        }
        validatedBranches.push(cleanBranchId);
      }

      tx.set(`organizations/${orgId}/staff_invitations/${inviteHash}`, {
        inviteHash,
        organizationId: orgId,
        organizationName: (org.name as string) ?? orgId,
        role: input.role,
        branchIds: validatedBranches.length > 0 ? validatedBranches : [`${orgId}-main`],
        displayName: (input.displayName ?? '').trim(),
        intendedEmail,
        intendedPhone,
        status: 'ACTIVE',
        expiresAt,
        createdByUid: auth.uid,
        createdAt: nowIso,
        redeemedByUid: null,
        redeemedAt: null,
      });

      writeAuditLog(
        tx,
        this.store,
        orgId,
        auth.uid,
        'STAFF_INVITE_CREATED',
        'staff_invitation',
        inviteHash.slice(0, 8),
        `Created ${input.role} invitation (ref ${inviteHash.slice(0, 8)})`
      );

      return {
        inviteCode: rawCode,
        inviteHash,
        qrPayload: `emiguard://staff-invite?org=${encodeURIComponent(orgId)}&code=${encodeURIComponent(rawCode)}`,
        expiresAt,
        role: input.role,
      };
    });
  }

  async revokeStaffInvitation(
    authRaw: AuthContext | null,
    input: { organizationId: string; inviteHash: string }
  ): Promise<void> {
    const auth = assertVerifiedAuth(authRaw);
    const orgId = assertValidId(input.organizationId, 'organizationId');
    const inviteHash = assertValidId(input.inviteHash, 'inviteHash');
    const now = this.store.nowIso();

    await this.store.runTransaction(async (tx) => {
      await requireStaffRole(tx, orgId, auth, ['PLATFORM_ADMIN', 'OWNER']);
      const invite = await tx.get(`organizations/${orgId}/staff_invitations/${inviteHash}`);
      if (!invite) throw new DomainError('not-found', 'Staff invitation not found');
      tx.update(`organizations/${orgId}/staff_invitations/${inviteHash}`, {
        status: 'REVOKED',
        revokedAt: now,
        revokedByUid: auth.uid,
      });
      writeAuditLog(
        tx,
        this.store,
        orgId,
        auth.uid,
        'STAFF_INVITE_REVOKED',
        'staff_invitation',
        inviteHash.slice(0, 8),
        `Revoked staff invitation (ref ${inviteHash.slice(0, 8)})`
      );
    });
  }

  async acceptStaffInvitation(
    authRaw: AuthContext | null,
    input: { organizationId: string; inviteCode: string }
  ): Promise<{ organizationId: string; organizationName: string; role: StaffRole; branchIds: string[] }> {
    const auth = assertVerifiedAuth(authRaw);
    let orgId = assertValidId(input.organizationId, 'organizationId');
    let normalizedCode = (input.inviteCode ?? '').trim();
    if (normalizedCode.startsWith('emiguard://')) {
      const parsed = parseAndValidateStaffInvitePayload(normalizedCode);
      if (!parsed) {
        throw new DomainError('invalid-argument', 'Invalid or unsafe staff invitation URI');
      }
      if (parsed.organizationId !== orgId) {
        throw new DomainError('permission-denied', 'Staff invitation belongs to a different organization');
      }
      orgId = parsed.organizationId;
      normalizedCode = parsed.inviteCode;
    } else {
      normalizedCode = normalizedCode.toUpperCase();
    }
    if (!/^ST-[A-Z0-9]{8,40}$/.test(normalizedCode)) {
      throw new DomainError('invalid-argument', 'Invalid staff invitation code format (expected ST-...)');
    }

    const inviteHash = sha256Hex(normalizedCode);
    const now = this.store.nowIso();
    const nowMs = Date.parse(now);
    const rateLimitPath = `organizations/${orgId}/staff_invitation_rate_limits/${sha256Hex(auth.uid).slice(0, 32)}`;
    const WINDOW_MS = 15 * 60 * 1000;
    const MAX_FAILED_ATTEMPTS = 5;

    const outcome = await this.store.runTransaction(
      async (tx): Promise<
        | { ok: true; organizationId: string; organizationName: string; role: StaffRole; branchIds: string[] }
        | { ok: false; code: DomainError['code']; message: string }
      > => {
        // Strict read-before-write
        const rateDoc = await tx.get(rateLimitPath);
        const invite = await tx.get(`organizations/${orgId}/staff_invitations/${inviteHash}`);
        const org = await tx.get(`organizations/${orgId}`);
        const existingMember = await tx.get(`organizations/${orgId}/staff_memberships/${auth.uid}`);

        const windowStart =
          typeof rateDoc?.windowStartMs === 'number' ? rateDoc.windowStartMs : nowMs;
        const inWindow = nowMs - windowStart < WINDOW_MS;
        const attempts = inWindow ? Number(rateDoc?.failedAttempts ?? 0) : 0;

        if (attempts >= MAX_FAILED_ATTEMPTS) {
          return {
            ok: false,
            code: 'resource-exhausted',
            message: 'Too many invalid staff invite attempts. Please wait 15 minutes.',
          };
        }

        const recordFailure = (code: DomainError['code'], message: string) => {
          tx.set(rateLimitPath, {
            uidHash: sha256Hex(auth.uid).slice(0, 16),
            organizationId: orgId,
            windowStartMs: inWindow ? windowStart : nowMs,
            failedAttempts: attempts + 1,
            updatedAt: now,
          });
          return { ok: false as const, code, message };
        };

        if (!invite || invite.organizationId !== orgId || !org || org.status !== 'ACTIVE') {
          return recordFailure('not-found', 'Invalid or unavailable staff invitation');
        }
        if (invite.status !== 'ACTIVE') {
          return recordFailure('failed-precondition', `Staff invitation is ${String(invite.status)}`);
        }
        if (Date.parse(invite.expiresAt as string) < nowMs) {
          tx.update(`organizations/${orgId}/staff_invitations/${inviteHash}`, { status: 'EXPIRED' });
          return recordFailure('failed-precondition', 'Staff invitation has expired');
        }
        if (existingMember?.status === 'REVOKED') {
          return recordFailure(
            'permission-denied',
            'Your previous access to this shop was revoked. Contact the owner.'
          );
        }
        const intendedEmail = typeof invite.intendedEmail === 'string' ? invite.intendedEmail : null;
        if (intendedEmail && (auth.email ?? '').trim().toLowerCase() !== intendedEmail) {
          return recordFailure('permission-denied', 'This staff invitation is restricted to another email address');
        }
        const intendedPhone = typeof invite.intendedPhone === 'string' ? invite.intendedPhone : null;
        if (intendedPhone && (auth.phoneNumber ?? '').trim() !== intendedPhone) {
          return recordFailure('permission-denied', 'This staff invitation is restricted to another phone number');
        }

        const role = invite.role as StaffRole;
        const branchIds = Array.isArray(invite.branchIds) ? (invite.branchIds as string[]) : [`${orgId}-main`];
        const displayName =
          (typeof invite.displayName === 'string' && invite.displayName.trim().length > 0
            ? invite.displayName.trim()
            : null) ??
          auth.displayName?.trim() ??
          auth.email ??
          auth.phoneNumber ??
          auth.uid;

        tx.delete(rateLimitPath);
        tx.update(`organizations/${orgId}/staff_invitations/${inviteHash}`, {
          status: 'REDEEMED',
          redeemedByUid: auth.uid,
          redeemedAt: now,
        });
        tx.set(`organizations/${orgId}/staff_memberships/${auth.uid}`, {
          uid: auth.uid,
          organizationId: orgId,
          role,
          branchIds,
          status: 'ACTIVE',
          displayName,
          email: auth.email ?? null,
          phone: auth.phoneNumber ?? null,
          invitedByUid: invite.createdByUid ?? null,
          createdAt: now,
          updatedAt: now,
        });
        tx.set(`user_staff_links/${auth.uid}/tenants/${orgId}`, {
          organizationId: orgId,
          organizationName: (org.name as string) ?? orgId,
          role,
          branchIds,
          status: 'ACTIVE',
          updatedAt: now,
        });
        writeAuditLog(
          tx,
          this.store,
          orgId,
          auth.uid,
          'STAFF_INVITE_ACCEPTED',
          'staff_membership',
          auth.uid,
          `Accepted ${role} invite ref ${inviteHash.slice(0, 8)}`
        );

        return {
          ok: true,
          organizationId: orgId,
          organizationName: (org.name as string) ?? orgId,
          role,
          branchIds,
        };
      }
    );

    if (!outcome.ok) {
      throw new DomainError(outcome.code, outcome.message);
    }
    return {
      organizationId: outcome.organizationId,
      organizationName: outcome.organizationName,
      role: outcome.role,
      branchIds: outcome.branchIds,
    };
  }

  async createCustomer(
    authRaw: AuthContext | null,
    input: {
      organizationId: string;
      branchId: string;
      customerId?: string;
      fullName: string;
      phone: string;
      email?: string;
      address: string;
      consentGiven: boolean;
      consentPurpose?: string;
    }
  ): Promise<{ customerId: string }> {
    const auth = assertVerifiedAuth(authRaw);
    const orgId = assertValidId(input.organizationId, 'organizationId');
    const branchId = assertValidId(input.branchId, 'branchId');
    const customerId = input.customerId
      ? assertValidId(input.customerId, 'customerId')
      : this.store.generateId('cust');
    const now = this.store.nowIso();

    if (!input.fullName.trim() || !/^\+?\d{10,15}$/.test(input.phone.trim())) {
      throw new DomainError('invalid-argument', 'Valid customer full name and phone required');
    }
    if (input.consentGiven !== true) {
      throw new DomainError(
        'failed-precondition',
        'Explicit customer consent is mandatory before customer registration'
      );
    }

    return this.store.runTransaction(async (tx) => {
      await requireStaffRole(tx, orgId, auth, [
        'PLATFORM_ADMIN',
        'OWNER',
        'BRANCH_MANAGER',
        'SALES_EXECUTIVE',
      ]);

      const phoneKey = `phone_${sha256Hex(input.phone.trim()).slice(0, 24)}`;
      const existingPhone = await tx.get(`organizations/${orgId}/unique_reservations/${phoneKey}`);
      if (existingPhone) {
        throw new DomainError('already-exists', 'Customer phone number already registered');
      }

      tx.set(`organizations/${orgId}/unique_reservations/${phoneKey}`, {
        type: 'CUSTOMER_PHONE',
        entityId: customerId,
        organizationId: orgId,
        createdAt: now,
      });

      tx.set(`organizations/${orgId}/customers/${customerId}`, {
        customerId,
        organizationId: orgId,
        branchId,
        fullName: input.fullName.trim(),
        phone: input.phone.trim(),
        email: input.email?.trim() ?? '',
        address: input.address.trim(),
        linkedUserId: null,
        totalOutstandingPaise: 0,
        activeAgreementCount: 0,
        createdByUid: auth.uid,
        createdAt: now,
        updatedAt: now,
        schemaVersion: 1,
      });

      const consentId = this.store.generateId('consent');
      tx.set(`organizations/${orgId}/customer_consents/${consentId}`, {
        consentId,
        organizationId: orgId,
        customerId,
        linkedUserId: null,
        purpose: input.consentPurpose ?? 'EMI_FINANCING_AND_COMMUNICATION',
        accepted: true,
        capturedByUid: auth.uid,
        capturedAt: now,
      });

      writeAuditLog(
        tx,
        this.store,
        orgId,
        auth.uid,
        'CUSTOMER_CREATED',
        'customer',
        customerId,
        `Registered customer ${input.fullName.trim()}`
      );
      return { customerId };
    });
  }

  async registerProductAndDevice(
    authRaw: AuthContext | null,
    input: {
      organizationId: string;
      branchId: string;
      productId: string;
      category: string;
      brand: string;
      modelName: string;
      purchasePricePaise: number;
      sellingPricePaise: number;
      deviceId?: string;
      imei1?: string;
      imei2?: string;
      serialNumber?: string;
    }
  ): Promise<{ productId: string; deviceId: string }> {
    const auth = assertVerifiedAuth(authRaw);
    const orgId = assertValidId(input.organizationId, 'organizationId');
    const branchId = assertValidId(input.branchId, 'branchId');
    const productId = assertValidId(input.productId, 'productId');
    const deviceId = input.deviceId
      ? assertValidId(input.deviceId, 'deviceId')
      : this.store.generateId('dev');
    const now = this.store.nowIso();

    if (!input.imei1 && !input.serialNumber) {
      throw new DomainError('invalid-argument', 'Either IMEI1 or serialNumber is required');
    }
    if (input.imei1 && !/^\d{15}$/.test(input.imei1)) {
      throw new DomainError('invalid-argument', 'IMEI1 must be exactly 15 digits');
    }
    if (input.imei2 && !/^\d{15}$/.test(input.imei2)) {
      throw new DomainError('invalid-argument', 'IMEI2 must be exactly 15 digits');
    }

    return this.store.runTransaction(async (tx) => {
      await requireStaffRole(tx, orgId, auth, [
        'PLATFORM_ADMIN',
        'OWNER',
        'BRANCH_MANAGER',
        'SALES_EXECUTIVE',
      ]);

      // Deterministic uniqueness locks for IMEI1, IMEI2, serialNumber
      const locks: Array<{ key: string; label: string }> = [];
      if (input.imei1) {
        locks.push({ key: `imei_${input.imei1}`, label: `IMEI ${input.imei1}` });
      }
      if (input.imei2) {
        locks.push({ key: `imei_${input.imei2}`, label: `IMEI2 ${input.imei2}` });
      }
      if (input.serialNumber) {
        locks.push({
          key: `serial_${sha256Hex(input.serialNumber.trim().toUpperCase()).slice(0, 24)}`,
          label: `Serial ${input.serialNumber}`,
        });
      }

      for (const lock of locks) {
        const existing = await tx.get(`organizations/${orgId}/unique_reservations/${lock.key}`);
        if (existing) {
          throw new DomainError('already-exists', `Duplicate identifier detected: ${lock.label}`);
        }
      }

      const existingProduct = await tx.get(`organizations/${orgId}/products/${productId}`);

      for (const lock of locks) {
        tx.set(`organizations/${orgId}/unique_reservations/${lock.key}`, {
          type: 'DEVICE_IDENTIFIER',
          entityId: deviceId,
          organizationId: orgId,
          createdAt: now,
        });
      }

      if (!existingProduct) {
        tx.set(`organizations/${orgId}/products/${productId}`, {
          productId,
          organizationId: orgId,
          category: input.category.trim(),
          brand: input.brand.trim(),
          modelName: input.modelName.trim(),
          purchasePricePaise: input.purchasePricePaise,
          sellingPricePaise: input.sellingPricePaise,
          active: true,
          createdAt: now,
        });
      }

      tx.set(`organizations/${orgId}/devices/${deviceId}`, {
        deviceId,
        organizationId: orgId,
        branchId,
        productId,
        imei1: input.imei1 ?? null,
        imei2: input.imei2 ?? null,
        serialNumber: input.serialNumber?.trim().toUpperCase() ?? null,
        status: 'AVAILABLE',
        createdAt: now,
        updatedAt: now,
      });

      const invId = this.store.generateId('inv');
      tx.set(`organizations/${orgId}/inventory/${invId}`, {
        inventoryId: invId,
        organizationId: orgId,
        branchId,
        productId,
        deviceId,
        movementType: 'STOCK_IN',
        recordedByUid: auth.uid,
        timestamp: now,
      });

      writeAuditLog(
        tx,
        this.store,
        orgId,
        auth.uid,
        'DEVICE_REGISTERED',
        'device',
        deviceId,
        `Added ${input.brand} ${input.modelName} (${input.imei1 ?? input.serialNumber})`
      );
      return { productId, deviceId };
    });
  }

  async createSaleAtomic(
    authRaw: AuthContext | null,
    input: {
      organizationId: string;
      branchId: string;
      customerId: string;
      deviceId: string;
      agreementNumber: string;
      downPaymentPaise: number;
      annualRateBps: number;
      tenureMonths: number;
      processingFeePaise: number;
      method: InterestMethod;
      firstDueDate: string;
      roundToRupee?: boolean;
      guarantorId?: string;
      idempotencyKey: string;
      customerConsentAccepted: boolean;
      kfsAccepted: boolean;
    }
  ): Promise<{
    saleId: string;
    agreementId: string;
    agreementNumber: string;
    totalRepaymentPaise: number;
    regularInstallmentPaise: number;
    totalInterestPaise: number;
  }> {
    const auth = assertVerifiedAuth(authRaw);
    const orgId = assertValidId(input.organizationId, 'organizationId');
    const branchId = assertValidId(input.branchId, 'branchId');
    const customerId = assertValidId(input.customerId, 'customerId');
    const deviceId = assertValidId(input.deviceId, 'deviceId');
    const idempKey = assertValidId(input.idempotencyKey, 'idempotencyKey');
    const now = this.store.nowIso();

    if (!input.customerConsentAccepted || !input.kfsAccepted) {
      throw new DomainError(
        'failed-precondition',
        'Customer consent and Key Facts Statement acceptance are mandatory'
      );
    }

    return this.store.runTransaction(async (tx) => {
      await requireStaffRole(tx, orgId, auth, [
        'PLATFORM_ADMIN',
        'OWNER',
        'BRANCH_MANAGER',
        'SALES_EXECUTIVE',
      ]);

      // Idempotency lock — prevents duplicate sales on retried requests
      const idempPath = `organizations/${orgId}/unique_reservations/sale_idemp_${idempKey}`;
      const existingIdemp = await tx.get(idempPath);
      if (existingIdemp) {
        const prevAgreement = await tx.get(
          `organizations/${orgId}/agreements/${existingIdemp.agreementId as string}`
        );
        if (prevAgreement) {
          return {
            saleId: existingIdemp.saleId as string,
            agreementId: prevAgreement.agreementId as string,
            agreementNumber: prevAgreement.agreementNumber as string,
            totalRepaymentPaise: prevAgreement.totalRepaymentPaise as number,
            regularInstallmentPaise: prevAgreement.regularInstallmentPaise as number,
            totalInterestPaise: prevAgreement.interestPaise as number,
          };
        }
      }

      // Unique agreement number lock
      const agrNumKey = `agrnum_${sha256Hex(input.agreementNumber.trim().toUpperCase()).slice(0, 24)}`;
      const existingAgrNum = await tx.get(`organizations/${orgId}/unique_reservations/${agrNumKey}`);
      if (existingAgrNum) {
        throw new DomainError('already-exists', `Agreement number ${input.agreementNumber} already exists`);
      }

      const customer = await tx.get(`organizations/${orgId}/customers/${customerId}`);
      if (!customer) throw new DomainError('not-found', 'Customer not found');

      const device = await tx.get(`organizations/${orgId}/devices/${deviceId}`);
      if (!device) throw new DomainError('not-found', 'Device not found');
      if (device.status !== 'AVAILABLE') {
        throw new DomainError('failed-precondition', `Device is not available (status: ${device.status})`);
      }

      const product = await tx.get(`organizations/${orgId}/products/${device.productId as string}`);
      if (!product) throw new DomainError('not-found', 'Product not found');

      // Server-authoritative EMI calculation (never trust client totals)
      const schedule = calculateEmiSchedule({
        productPricePaise: product.sellingPricePaise as number,
        downPaymentPaise: input.downPaymentPaise,
        annualRateBps: input.annualRateBps,
        tenureMonths: input.tenureMonths,
        processingFeePaise: input.processingFeePaise,
        method: input.method,
        firstDueDate: input.firstDueDate,
        roundToRupee: input.roundToRupee ?? true,
      });

      const saleId = this.store.generateId('sale');
      const agreementId = this.store.generateId('agr');
      const linkedUserId = (customer.linkedUserId as string | null) ?? null;

      tx.set(idempPath, {
        type: 'SALE_IDEMPOTENCY',
        saleId,
        agreementId,
        organizationId: orgId,
        createdAt: now,
      });

      tx.set(`organizations/${orgId}/unique_reservations/${agrNumKey}`, {
        type: 'AGREEMENT_NUMBER',
        agreementId,
        organizationId: orgId,
        createdAt: now,
      });

      // Mark serialized device as SOLD atomically (prevents double-selling)
      tx.update(`organizations/${orgId}/devices/${deviceId}`, {
        status: 'SOLD',
        soldAgreementId: agreementId,
        updatedAt: now,
      });

      tx.set(`organizations/${orgId}/sales/${saleId}`, {
        saleId,
        organizationId: orgId,
        branchId,
        customerId,
        productId: product.productId,
        deviceId,
        agreementId,
        productPricePaise: product.sellingPricePaise,
        downPaymentPaise: input.downPaymentPaise,
        createdByUid: auth.uid,
        createdAt: now,
      });

      const status: AgreementStatus = linkedUserId ? 'ACTIVE' : 'PENDING_ACCEPTANCE';
      tx.set(`organizations/${orgId}/agreements/${agreementId}`, {
        agreementId,
        agreementNumber: input.agreementNumber.trim().toUpperCase(),
        organizationId: orgId,
        branchId,
        saleId,
        customerId,
        customerName: customer.fullName,
        linkedUserId,
        guarantorId: input.guarantorId ?? null,
        guarantorUserIds: [],
        productId: product.productId,
        productLabel: `${product.brand} ${product.modelName}`,
        deviceId,
        imei1: device.imei1 ?? null,
        status,
        method: schedule.method,
        annualRateBps: schedule.annualRateBps,
        tenureMonths: schedule.tenureMonths,
        productPricePaise: product.sellingPricePaise,
        downPaymentPaise: schedule.downPaymentPaise,
        principalPaise: schedule.principalPaise,
        interestPaise: schedule.totalInterestPaise,
        processingFeePaise: schedule.processingFeePaise,
        totalRepaymentPaise: schedule.totalRepaymentPaise,
        totalPaidPaise: 0,
        outstandingPaise: schedule.totalRepaymentPaise,
        regularInstallmentPaise: schedule.regularInstallmentPaise,
        finalInstallmentPaise: schedule.finalInstallmentPaise,
        termsLockedAt: now,
        createdByUid: auth.uid,
        createdAt: now,
        updatedAt: now,
        schemaVersion: 1,
      });

      for (const item of schedule.installments) {
        const instId = `inst_${String(item.installmentNumber).padStart(2, '0')}`;
        tx.set(`organizations/${orgId}/agreements/${agreementId}/installments/${instId}`, {
          ...item,
          installmentId: instId,
          organizationId: orgId,
          agreementId,
          linkedUserId,
          amountPaidPaise: 0,
          status: 'PENDING',
          paidAt: null,
        });
      }

      tx.update(`organizations/${orgId}/customers/${customerId}`, {
        totalOutstandingPaise:
          ((customer.totalOutstandingPaise as number) ?? 0) + schedule.totalRepaymentPaise,
        activeAgreementCount: ((customer.activeAgreementCount as number) ?? 0) + 1,
        updatedAt: now,
      });

      // Simulated financing-provider record (clearly SIMULATED_ONLY)
      const providerRecord = this.provider.reconcileStatus({
        recordId: `prov_${agreementId}`,
        organizationId: orgId,
        agreementId,
        deviceId,
        linkedUserId,
        consentCaptured: input.customerConsentAccepted,
        hasOpenDispute: false,
        outstandingPaise: schedule.totalRepaymentPaise,
        nowIso: now,
      });
      tx.set(`organizations/${orgId}/financing_provider_records/${providerRecord.recordId}`, {
        ...providerRecord,
      });

      writeAuditLog(
        tx,
        this.store,
        orgId,
        auth.uid,
        'SALE_CREATED',
        'agreement',
        agreementId,
        `Created EMI sale ${input.agreementNumber} (${formatPaiseAsInr(schedule.totalRepaymentPaise)})`
      );

      return {
        saleId,
        agreementId,
        agreementNumber: input.agreementNumber.trim().toUpperCase(),
        totalRepaymentPaise: schedule.totalRepaymentPaise,
        regularInstallmentPaise: schedule.regularInstallmentPaise,
        totalInterestPaise: schedule.totalInterestPaise,
      };
    });
  }

  async createCustomerInvitation(
    authRaw: AuthContext | null,
    input: {
      organizationId: string;
      customerId: string;
      agreementId: string;
      ttlHours?: number;
    }
  ): Promise<{ inviteCode: string; qrPayload: string; expiresAt: string; inviteHash: string }> {
    const auth = assertVerifiedAuth(authRaw);
    const orgId = assertValidId(input.organizationId, 'organizationId');
    const customerId = assertValidId(input.customerId, 'customerId');
    const agreementId = assertValidId(input.agreementId, 'agreementId');
    const nowMs = Date.parse(this.store.nowIso());
    // Short default TTL (24h, bounded 1..72h) to limit exposure window
    const ttlHours = Math.min(Math.max(input.ttlHours ?? 24, 1), 72);
    const expiresAt = new Date(nowMs + ttlHours * 3600 * 1000).toISOString();

    // Cryptographically secure 128-bit high-entropy token (zero PII inside QR payload)
    const rawCode = `EG-${randomBytes(16).toString('hex').toUpperCase()}`;
    const inviteHash = sha256Hex(rawCode);

    return this.store.runTransaction(async (tx) => {
      await requireStaffRole(tx, orgId, auth, [
        'PLATFORM_ADMIN',
        'OWNER',
        'BRANCH_MANAGER',
        'SALES_EXECUTIVE',
      ]);

      const customer = await tx.get(`organizations/${orgId}/customers/${customerId}`);
      const agreement = await tx.get(`organizations/${orgId}/agreements/${agreementId}`);
      if (!customer || !agreement) {
        throw new DomainError('not-found', 'Customer or agreement not found');
      }
      if (agreement.organizationId !== orgId || agreement.customerId !== customerId) {
        throw new DomainError(
          'permission-denied',
          'Agreement does not belong to the specified customer and organization'
        );
      }

      tx.set(`organizations/${orgId}/customer_invitations/${inviteHash}`, {
        inviteHash,
        organizationId: orgId,
        customerId,
        agreementId,
        status: 'ACTIVE',
        expiresAt,
        createdByUid: auth.uid,
        createdAt: this.store.nowIso(),
        redeemedByUid: null,
        redeemedAt: null,
      });

      writeAuditLog(
        tx,
        this.store,
        orgId,
        auth.uid,
        'CUSTOMER_INVITE_CREATED',
        'customer',
        customerId,
        `Generated single-use onboarding invite (ref ${inviteHash.slice(0, 8)}) for ${agreement.agreementNumber}`
      );

      // Minimal QR URI: NO sensitive financial totals, KYC, or PII embedded
      const qrPayload = `emiguard://invite?org=${encodeURIComponent(orgId)}&code=${encodeURIComponent(rawCode)}`;
      return { inviteCode: rawCode, qrPayload, expiresAt, inviteHash };
    });
  }

  async revokeCustomerInvitation(
    authRaw: AuthContext | null,
    input: { organizationId: string; inviteHash: string }
  ): Promise<void> {
    const auth = assertVerifiedAuth(authRaw);
    const orgId = assertValidId(input.organizationId, 'organizationId');
    const inviteHash = assertValidId(input.inviteHash, 'inviteHash');
    await this.store.runTransaction(async (tx) => {
      await requireStaffRole(tx, orgId, auth, ['PLATFORM_ADMIN', 'OWNER', 'BRANCH_MANAGER']);
      const invite = await tx.get(`organizations/${orgId}/customer_invitations/${inviteHash}`);
      if (!invite) throw new DomainError('not-found', 'Invitation not found');
      tx.update(`organizations/${orgId}/customer_invitations/${inviteHash}`, {
        status: 'REVOKED',
        revokedAt: this.store.nowIso(),
        revokedByUid: auth.uid,
      });
      writeAuditLog(
        tx,
        this.store,
        orgId,
        auth.uid,
        'CUSTOMER_INVITE_REVOKED',
        'customer_invitation',
        inviteHash.slice(0, 8),
        `Revoked customer onboarding invite (ref ${inviteHash.slice(0, 8)})`
      );
    });
  }

  async redeemCustomerInvitation(
    authRaw: AuthContext | null,
    input: {
      organizationId: string;
      inviteCode: string;
      acceptedAgreementAndPrivacy: boolean;
    }
  ): Promise<{ customerId: string; agreementId: string }> {
    const auth = assertVerifiedAuth(authRaw);
    let orgId = assertValidId(input.organizationId, 'organizationId');
    if (!input.acceptedAgreementAndPrivacy) {
      throw new DomainError(
        'failed-precondition',
        'Customer must accept agreement terms and privacy notice'
      );
    }

    // Support direct QR URI payloads with strict anti-PII & anti-MDM validation
    let normalizedCode = (input.inviteCode ?? '').trim();
    if (normalizedCode.startsWith('emiguard://')) {
      const parsed = parseAndValidateQrInvitePayload(normalizedCode);
      if (!parsed) {
        throw new DomainError('invalid-argument', 'Invalid or unsafe QR invitation payload');
      }
      if (parsed.organizationId !== orgId) {
        throw new DomainError('permission-denied', 'Invitation belongs to a different organization');
      }
      orgId = parsed.organizationId;
      normalizedCode = parsed.inviteCode;
    } else {
      normalizedCode = normalizedCode.toUpperCase();
    }

    if (!/^EG-[A-Z0-9]{8,40}$/.test(normalizedCode)) {
      throw new DomainError('invalid-argument', 'Invalid invitation code format');
    }

    const inviteHash = sha256Hex(normalizedCode);
    const now = this.store.nowIso();
    const nowMs = Date.parse(now);
    const rateLimitPath = `organizations/${orgId}/invitation_rate_limits/${sha256Hex(auth.uid).slice(0, 32)}`;
    const WINDOW_MS = 15 * 60 * 1000;
    const MAX_FAILED_ATTEMPTS = 5;

    // Commit rate-limit increments on failure before surfacing safe error
    const outcome = await this.store.runTransaction(
      async (tx): Promise<
        | { ok: true; customerId: string; agreementId: string }
        | { ok: false; code: DomainError['code']; message: string }
      > => {
        const rateDoc = await tx.get(rateLimitPath);
        const windowStart =
          typeof rateDoc?.windowStartMs === 'number' ? rateDoc.windowStartMs : nowMs;
        const inWindow = nowMs - windowStart < WINDOW_MS;
        const attempts = inWindow ? Number(rateDoc?.failedAttempts ?? 0) : 0;

        if (attempts >= MAX_FAILED_ATTEMPTS) {
          return {
            ok: false,
            code: 'resource-exhausted',
            message: 'Too many invalid invitation attempts. Please wait 15 minutes and try again.',
          };
        }

        const recordFailure = (code: DomainError['code'], message: string) => {
          tx.set(rateLimitPath, {
            uidHash: sha256Hex(auth.uid).slice(0, 16),
            organizationId: orgId,
            windowStartMs: inWindow ? windowStart : nowMs,
            failedAttempts: attempts + 1,
            updatedAt: now,
          });
          return { ok: false as const, code, message };
        };

        const invite = await tx.get(`organizations/${orgId}/customer_invitations/${inviteHash}`);
        if (!invite || invite.organizationId !== orgId) {
          return recordFailure('not-found', 'Invalid or unavailable invitation code');
        }
        if (invite.status !== 'ACTIVE') {
          return recordFailure('failed-precondition', `Invitation is ${String(invite.status)}`);
        }
        if (Date.parse(invite.expiresAt as string) < nowMs) {
          tx.update(`organizations/${orgId}/customer_invitations/${inviteHash}`, {
            status: 'EXPIRED',
          });
          return recordFailure('failed-precondition', 'Invitation has expired');
        }

        const customerId = invite.customerId as string;
        const agreementId = invite.agreementId as string;
        const customer = await tx.get(`organizations/${orgId}/customers/${customerId}`);
        const agreement = await tx.get(`organizations/${orgId}/agreements/${agreementId}`);
        if (!customer || !agreement) {
          return recordFailure('not-found', 'Associated customer or agreement not found');
        }
        if (agreement.customerId !== customerId || agreement.organizationId !== orgId) {
          return recordFailure('permission-denied', 'Invitation binding validation failed');
        }
        if (customer.linkedUserId && customer.linkedUserId !== auth.uid) {
          return recordFailure(
            'already-exists',
            'Customer account is already linked to another user'
          );
        }

        // Read ALL documents required for redemption before scheduling any write
        const installments = await tx.list(
          `organizations/${orgId}/agreements/${agreementId}/installments`
        );
        const providerRecordPath = `organizations/${orgId}/financing_provider_records/prov_${agreementId}`;
        const existingProviderRecord = await tx.get(providerRecordPath);

        // Success: reset rate limit bucket and consume invitation atomically
        tx.delete(rateLimitPath);
        tx.update(`organizations/${orgId}/customer_invitations/${inviteHash}`, {
          status: 'REDEEMED',
          redeemedByUid: auth.uid,
          redeemedAt: now,
        });

        tx.update(`organizations/${orgId}/customers/${customerId}`, {
          linkedUserId: auth.uid,
          updatedAt: now,
        });

        tx.update(`organizations/${orgId}/agreements/${agreementId}`, {
          linkedUserId: auth.uid,
          status: 'ACTIVE',
          customerAcceptedAt: now,
          updatedAt: now,
        });

        for (const inst of installments) {
          tx.update(
            `organizations/${orgId}/agreements/${agreementId}/installments/${inst.id}`,
            { linkedUserId: auth.uid }
          );
        }

        tx.set(`user_links/${auth.uid}/tenants/${orgId}`, {
          organizationId: orgId,
          customerId,
          linkedAt: now,
        });

        if (existingProviderRecord) {
          tx.update(providerRecordPath, {
            linkedUserId: auth.uid,
            lastSyncedAt: now,
          });
        }

        const consentId = this.store.generateId('consent');
        tx.set(`organizations/${orgId}/customer_consents/${consentId}`, {
          consentId,
          organizationId: orgId,
          customerId,
          linkedUserId: auth.uid,
          purpose: 'AGREEMENT_LINKING_AND_PRIVACY',
          accepted: true,
          capturedByUid: auth.uid,
          capturedAt: now,
        });

        writeAuditLog(
          tx,
          this.store,
          orgId,
          auth.uid,
          'CUSTOMER_INVITE_REDEEMED',
          'agreement',
          agreementId,
          `Customer ${customerId} linked account via invite ref ${inviteHash.slice(0, 8)}`
        );

        return { ok: true, customerId, agreementId };
      }
    );

    if (!outcome.ok) {
      throw new DomainError(outcome.code, outcome.message);
    }
    return { customerId: outcome.customerId, agreementId: outcome.agreementId };
  }

  async recordPayment(
    authRaw: AuthContext | null,
    input: {
      organizationId: string;
      agreementId: string;
      amountPaise: number;
      method: PaymentMethod;
      referenceNumber?: string;
      idempotencyKey: string;
      asOfIsoDate?: string;
      providerVerified?: boolean;
    }
  ): Promise<{
    paymentId: string;
    receiptId: string;
    newOutstandingPaise: number;
    agreementStatus: AgreementStatus;
    alreadyProcessed: boolean;
  }> {
    const auth = assertVerifiedAuth(authRaw);
    const orgId = assertValidId(input.organizationId, 'organizationId');
    const agreementId = assertValidId(input.agreementId, 'agreementId');
    const idempKey = assertValidId(input.idempotencyKey, 'idempotencyKey');
    const now = this.store.nowIso();
    const asOfDate = input.asOfIsoDate ?? now.slice(0, 10);

    if (input.method === 'UPI_VERIFIED' && !input.providerVerified) {
      throw new DomainError(
        'failed-precondition',
        'Online UPI payments cannot be marked verified without provider or manual reconciliation confirmation'
      );
    }

    return this.store.runTransaction(async (tx) => {
      await requireStaffRole(tx, orgId, auth, [
        'PLATFORM_ADMIN',
        'OWNER',
        'BRANCH_MANAGER',
        'COLLECTION_EXECUTIVE',
        'ACCOUNTANT',
      ]);

      const idempPath = `organizations/${orgId}/unique_reservations/pay_idemp_${idempKey}`;
      const existingIdemp = await tx.get(idempPath);
      if (existingIdemp) {
        const agreement = await tx.get(`organizations/${orgId}/agreements/${agreementId}`);
        return {
          paymentId: existingIdemp.paymentId as string,
          receiptId: existingIdemp.receiptId as string,
          newOutstandingPaise: (agreement?.outstandingPaise as number) ?? 0,
          agreementStatus: (agreement?.status as AgreementStatus) ?? 'ACTIVE',
          alreadyProcessed: true,
        };
      }

      const agreement = await tx.get(`organizations/${orgId}/agreements/${agreementId}`);
      if (!agreement) throw new DomainError('not-found', 'Agreement not found');
      if (agreement.status === 'COMPLETED' || agreement.status === 'CANCELLED') {
        throw new DomainError(
          'failed-precondition',
          `Cannot accept payment for ${agreement.status} agreement`
        );
      }

      const rawInstallments = await tx.list(
        `organizations/${orgId}/agreements/${agreementId}/installments`
      );
      const customerPath = `organizations/${orgId}/customers/${agreement.customerId as string}`;
      const customer = await tx.get(customerPath);
      const summaryPath = `organizations/${orgId}/daily_collection_summaries/${asOfDate}`;
      const existingSummary = await tx.get(summaryPath);

      const installments = rawInstallments.map((doc) => doc.data as unknown as StoredInstallment);

      // Phase 3: validate & compute all financial mutations before any write
      const { allocations } = allocatePaymentOldestFirst(installments, input.amountPaise, asOfDate);
      const paymentId = this.store.generateId('pay');
      const receiptId = this.store.generateId('rcpt');

      const newTotalPaid = ((agreement.totalPaidPaise as number) ?? 0) + input.amountPaise;
      const newOutstanding = (agreement.totalRepaymentPaise as number) - newTotalPaid;
      const newStatus: AgreementStatus = newOutstanding === 0 ? 'COMPLETED' : 'ACTIVE';
      const allocationIds: string[] = allocations.map(() => this.store.generateId('alloc'));
      const receiptPathInfo = buildDocumentStoragePath(
        orgId,
        agreement.customerId as string,
        agreement.agreementNumber as string,
        'PAYMENT_RECEIPT',
        receiptId
      );

      // Phase 4: schedule all writes strictly after all reads
      tx.set(idempPath, {
        type: 'PAYMENT_IDEMPOTENCY',
        paymentId,
        receiptId,
        organizationId: orgId,
        createdAt: now,
      });

      tx.set(`organizations/${orgId}/payments/${paymentId}`, {
        paymentId,
        organizationId: orgId,
        branchId: agreement.branchId,
        agreementId,
        customerId: agreement.customerId,
        linkedUserId: agreement.linkedUserId ?? null,
        amountPaise: input.amountPaise,
        method: input.method,
        referenceNumber: input.referenceNumber?.trim() ?? '',
        status: 'VERIFIED',
        idempotencyKey: idempKey,
        allocationIds,
        recordedByUid: auth.uid,
        recordedAt: now,
        reversedAt: null,
        reversalId: null,
      });

      for (let i = 0; i < allocations.length; i++) {
        const alloc = allocations[i];
        const allocId = allocationIds[i];
        tx.set(`organizations/${orgId}/payment_allocations/${allocId}`, {
          allocationId: allocId,
          organizationId: orgId,
          paymentId,
          agreementId,
          linkedUserId: agreement.linkedUserId ?? null,
          installmentId: alloc.installmentId,
          installmentNumber: alloc.installmentNumber,
          allocatedPaise: alloc.allocatedPaise,
          createdAt: now,
        });

        tx.update(
          `organizations/${orgId}/agreements/${agreementId}/installments/${alloc.installmentId}`,
          {
            amountPaidPaise: alloc.newAmountPaidPaise,
            status: alloc.newStatus,
            paidAt: alloc.newStatus === 'PAID' ? now : null,
          }
        );
      }

      tx.update(`organizations/${orgId}/agreements/${agreementId}`, {
        totalPaidPaise: newTotalPaid,
        outstandingPaise: newOutstanding,
        status: newStatus,
        completedAt: newStatus === 'COMPLETED' ? now : null,
        updatedAt: now,
      });

      if (customer) {
        tx.update(customerPath, {
          totalOutstandingPaise: Math.max(
            0,
            ((customer.totalOutstandingPaise as number) ?? 0) - input.amountPaise
          ),
          activeAgreementCount:
            newStatus === 'COMPLETED'
              ? Math.max(0, ((customer.activeAgreementCount as number) ?? 1) - 1)
              : (customer.activeAgreementCount as number) ?? 1,
          updatedAt: now,
        });
      }

      tx.set(`organizations/${orgId}/receipts/${receiptId}`, {
        receiptId,
        receiptNumber: `RCP-${receiptId.slice(-6).toUpperCase()}`,
        organizationId: orgId,
        agreementId,
        paymentId,
        customerId: agreement.customerId,
        linkedUserId: agreement.linkedUserId ?? null,
        amountPaise: input.amountPaise,
        method: input.method,
        issuedAt: now,
        fileName: receiptPathInfo.fileName,
        storagePath: receiptPathInfo.storagePath,
      });

      // Update server-maintained daily collection summary
      tx.set(summaryPath, {
        dateKey: asOfDate,
        organizationId: orgId,
        totalCollectedPaise:
          ((existingSummary?.totalCollectedPaise as number) ?? 0) + input.amountPaise,
        paymentCount: ((existingSummary?.paymentCount as number) ?? 0) + 1,
        reversalPaise: (existingSummary?.reversalPaise as number) ?? 0,
        updatedAt: now,
      });

      // Auto-release simulated financing provider record upon full repayment
      if (newStatus === 'COMPLETED') {
        const provRec = this.provider.reconcileStatus({
          recordId: `prov_${agreementId}`,
          organizationId: orgId,
          agreementId,
          deviceId: agreement.deviceId as string,
          linkedUserId: (agreement.linkedUserId as string | null) ?? null,
          consentCaptured: true,
          hasOpenDispute: false,
          outstandingPaise: 0,
          nowIso: now,
        });
        tx.set(`organizations/${orgId}/financing_provider_records/${provRec.recordId}`, {
          ...provRec,
        });
      }

      writeAuditLog(
        tx,
        this.store,
        orgId,
        auth.uid,
        'PAYMENT_RECORDED',
        'payment',
        paymentId,
        `Recorded ${formatPaiseAsInr(input.amountPaise)} via ${input.method}; remaining ${formatPaiseAsInr(newOutstanding)}`
      );

      return {
        paymentId,
        receiptId,
        newOutstandingPaise: newOutstanding,
        agreementStatus: newStatus,
        alreadyProcessed: false,
      };
    });
  }

  async reversePayment(
    authRaw: AuthContext | null,
    input: {
      organizationId: string;
      paymentId: string;
      reason: string;
      asOfIsoDate?: string;
      idempotencyKey?: string;
    }
  ): Promise<{
    reversalId: string;
    newOutstandingPaise: number;
    agreementStatus: AgreementStatus;
    alreadyProcessed: boolean;
  }> {
    const auth = assertVerifiedAuth(authRaw);
    const orgId = assertValidId(input.organizationId, 'organizationId');
    const paymentId = assertValidId(input.paymentId, 'paymentId');
    const revIdempKey = input.idempotencyKey
      ? assertValidId(input.idempotencyKey, 'idempotencyKey')
      : null;
    const now = this.store.nowIso();
    const asOfDate = input.asOfIsoDate ?? now.slice(0, 10);

    if (!input.reason || input.reason.trim().length < 5) {
      throw new DomainError('invalid-argument', 'A clear reversal reason (min 5 chars) is required');
    }

    return this.store.runTransaction(async (tx) => {
      await requireStaffRole(tx, orgId, auth, ['PLATFORM_ADMIN', 'OWNER', 'ACCOUNTANT']);

      const payment = await tx.get(`organizations/${orgId}/payments/${paymentId}`);
      if (!payment || payment.organizationId !== orgId) {
        throw new DomainError('not-found', 'Payment not found');
      }
      if (payment.status === 'REVERSED') {
        if (revIdempKey && payment.reversalIdempotencyKey === revIdempKey) {
          const existingAgr = await tx.get(
            `organizations/${orgId}/agreements/${payment.agreementId as string}`
          );
          return {
            reversalId: payment.reversalId as string,
            newOutstandingPaise: (existingAgr?.outstandingPaise as number) ?? 0,
            agreementStatus: (existingAgr?.status as AgreementStatus) ?? 'ACTIVE',
            alreadyProcessed: true,
          };
        }
        throw new DomainError('failed-precondition', 'Payment has already been reversed');
      }

      const agreementId = payment.agreementId as string;
      const agreement = await tx.get(`organizations/${orgId}/agreements/${agreementId}`);
      if (!agreement || agreement.organizationId !== orgId) {
        throw new DomainError('not-found', 'Agreement not found');
      }

      // Bounded authoritative allocation lookup (NEVER uses unbounded tx.list over org history):
      // 1. Primary O(k) direct tx.get using allocationIds stored immutably on the payment record.
      // 2. Fallback indexed queryByField('paymentId', paymentId) for legacy payments pre-migration.
      const targetAllocs: Array<{ id: string; data: DocData }> = [];
      const storedAllocIds = Array.isArray(payment.allocationIds)
        ? (payment.allocationIds as string[])
        : [];
      if (storedAllocIds.length > 0) {
        for (const allocId of storedAllocIds) {
          const doc = await tx.get(`organizations/${orgId}/payment_allocations/${allocId}`);
          if (!doc) {
            throw new DomainError(
              'failed-precondition',
              `Missing authoritative allocation document ${allocId}`
            );
          }
          targetAllocs.push({ id: allocId, data: doc });
        }
      } else {
        const queried = await tx.queryByField(
          `organizations/${orgId}/payment_allocations`,
          'paymentId',
          paymentId,
          120
        );
        targetAllocs.push(...queried);
      }

      const amountPaise = payment.amountPaise as number;
      let allocatedSum = 0;
      for (const allocDoc of targetAllocs) {
        if (
          allocDoc.data.organizationId !== orgId ||
          allocDoc.data.paymentId !== paymentId ||
          allocDoc.data.agreementId !== agreementId
        ) {
          throw new DomainError('failed-precondition', 'Allocation ownership mismatch detected');
        }
        allocatedSum += Number(allocDoc.data.allocatedPaise ?? 0);
      }
      if (allocatedSum !== amountPaise) {
        throw new DomainError(
          'failed-precondition',
          `Reversal invariant failed: allocated ${allocatedSum} paise != payment ${amountPaise} paise`
        );
      }

      // Phase 1 (continued): read ALL installments, disputes, customer, and summary BEFORE any write
      const installmentUpdates: Array<{
        instPath: string;
        amountPaidPaise: number;
        status: 'PAID' | 'PARTIAL' | 'PENDING' | 'OVERDUE';
        paidAt: string | null;
      }> = [];
      for (const allocDoc of targetAllocs) {
        const instId = allocDoc.data.installmentId as string;
        const allocated = allocDoc.data.allocatedPaise as number;
        const instPath = `organizations/${orgId}/agreements/${agreementId}/installments/${instId}`;
        const inst = await tx.get(instPath);
        if (inst) {
          const newPaid = Math.max(0, (inst.amountPaidPaise as number) - allocated);
          const status =
            newPaid >= (inst.amountDuePaise as number)
              ? 'PAID'
              : newPaid > 0
                ? (inst.dueDate as string) < asOfDate
                  ? 'OVERDUE'
                  : 'PARTIAL'
                : (inst.dueDate as string) < asOfDate
                  ? 'OVERDUE'
                  : 'PENDING';
          installmentUpdates.push({
            instPath,
            amountPaidPaise: newPaid,
            status,
            paidAt: status === 'PAID' ? ((inst.paidAt as string | null) ?? null) : null,
          });
        }
      }

      const agreementDisputes = await tx.queryByField(
        `organizations/${orgId}/disputes`,
        'agreementId',
        agreementId,
        20
      );
      const customerPath = `organizations/${orgId}/customers/${payment.customerId as string}`;
      const customer = await tx.get(customerPath);
      const summaryPath = `organizations/${orgId}/daily_collection_summaries/${asOfDate}`;
      const existingSummary = await tx.get(summaryPath);
      const recordedAtRaw = typeof payment.recordedAt === 'string' ? payment.recordedAt : now;
      const paymentDateKey = recordedAtRaw.slice(0, 10) || asOfDate;
      const paymentSummaryPath = `organizations/${orgId}/daily_collection_summaries/${paymentDateKey}`;
      const existingPaymentSummary =
        paymentDateKey === asOfDate ? existingSummary : await tx.get(paymentSummaryPath);

      // Phase 3: compute all financial mutations before any write
      const newTotalPaid = Math.max(0, ((agreement.totalPaidPaise as number) ?? 0) - amountPaise);
      const newOutstanding = (agreement.totalRepaymentPaise as number) - newTotalPaid;
      const wasCompleted = agreement.status === 'COMPLETED';
      const hasOpenDispute = agreementDisputes.some((d) => d.data.status === 'OPEN');
      const newStatus: AgreementStatus = hasOpenDispute
        ? 'DISPUTED'
        : newOutstanding === 0
          ? 'COMPLETED'
          : 'ACTIVE';
      const reversalId = this.store.generateId('rev');

      // Phase 4: schedule all writes strictly after all reads
      for (const upd of installmentUpdates) {
        tx.update(upd.instPath, {
          amountPaidPaise: upd.amountPaidPaise,
          status: upd.status,
          paidAt: upd.paidAt,
        });
      }

      tx.set(`organizations/${orgId}/payment_reversals/${reversalId}`, {
        reversalId,
        organizationId: orgId,
        paymentId,
        agreementId,
        customerId: payment.customerId,
        linkedUserId: payment.linkedUserId ?? null,
        amountPaise,
        reason: input.reason.trim(),
        idempotencyKey: revIdempKey,
        reversedAllocationCount: targetAllocs.length,
        reversedByUid: auth.uid,
        reversedAt: now,
      });

      tx.update(`organizations/${orgId}/payments/${paymentId}`, {
        status: 'REVERSED',
        reversalId,
        reversalIdempotencyKey: revIdempKey,
        reversedAt: now,
      });

      tx.update(`organizations/${orgId}/agreements/${agreementId}`, {
        totalPaidPaise: newTotalPaid,
        outstandingPaise: newOutstanding,
        status: newStatus,
        completedAt: newStatus === 'COMPLETED' ? agreement.completedAt : null,
        updatedAt: now,
      });

      if (customer) {
        tx.update(customerPath, {
          totalOutstandingPaise: ((customer.totalOutstandingPaise as number) ?? 0) + amountPaise,
          activeAgreementCount: wasCompleted
            ? ((customer.activeAgreementCount as number) ?? 0) + 1
            : (customer.activeAgreementCount as number) ?? 1,
          updatedAt: now,
        });
      }

      if (wasCompleted && newOutstanding > 0) {
        const provRec = this.provider.reconcileStatus({
          recordId: `prov_${agreementId}`,
          organizationId: orgId,
          agreementId,
          deviceId: agreement.deviceId as string,
          linkedUserId: (agreement.linkedUserId as string | null) ?? null,
          consentCaptured: true,
          hasOpenDispute,
          outstandingPaise: newOutstanding,
          nowIso: now,
        });
        tx.set(`organizations/${orgId}/financing_provider_records/${provRec.recordId}`, {
          ...provRec,
        });
      }

      if (paymentDateKey === asOfDate) {
        tx.set(summaryPath, {
          dateKey: asOfDate,
          organizationId: orgId,
          totalCollectedPaise: Math.max(
            0,
            ((existingSummary?.totalCollectedPaise as number) ?? 0) - amountPaise
          ),
          paymentCount: Math.max(0, ((existingSummary?.paymentCount as number) ?? 0) - 1),
          reversalPaise: ((existingSummary?.reversalPaise as number) ?? 0) + amountPaise,
          updatedAt: now,
        });
      } else {
        tx.set(paymentSummaryPath, {
          dateKey: paymentDateKey,
          organizationId: orgId,
          totalCollectedPaise: Math.max(
            0,
            ((existingPaymentSummary?.totalCollectedPaise as number) ?? 0) - amountPaise
          ),
          paymentCount: Math.max(0, ((existingPaymentSummary?.paymentCount as number) ?? 0) - 1),
          reversalPaise: (existingPaymentSummary?.reversalPaise as number) ?? 0,
          updatedAt: now,
        });
        tx.set(summaryPath, {
          dateKey: asOfDate,
          organizationId: orgId,
          totalCollectedPaise: (existingSummary?.totalCollectedPaise as number) ?? 0,
          paymentCount: (existingSummary?.paymentCount as number) ?? 0,
          reversalPaise: ((existingSummary?.reversalPaise as number) ?? 0) + amountPaise,
          updatedAt: now,
        });
      }

      writeAuditLog(
        tx,
        this.store,
        orgId,
        auth.uid,
        'PAYMENT_REVERSED',
        'payment',
        paymentId,
        `Reversed ${formatPaiseAsInr(amountPaise)} across ${targetAllocs.length} allocation(s) (Reason: ${input.reason.trim()}); restored balance ${formatPaiseAsInr(newOutstanding)}`
      );

      return {
        reversalId,
        newOutstandingPaise: newOutstanding,
        agreementStatus: newStatus,
        alreadyProcessed: false,
      };
    });
  }

  async createOrResolveDispute(
    authRaw: AuthContext | null,
    input: {
      organizationId: string;
      agreementId: string;
      disputeId?: string;
      reason?: string;
      resolutionNote?: string;
      action: 'CREATE' | 'RESOLVE';
    }
  ): Promise<{ disputeId: string; status: string }> {
    const auth = assertVerifiedAuth(authRaw);
    const orgId = assertValidId(input.organizationId, 'organizationId');
    const agreementId = assertValidId(input.agreementId, 'agreementId');
    const now = this.store.nowIso();

    if (input.action !== 'CREATE' && input.action !== 'RESOLVE') {
      throw new DomainError('invalid-argument', 'Dispute action must be CREATE or RESOLVE');
    }

    return this.store.runTransaction(async (tx) => {
      const agreement = await tx.get(`organizations/${orgId}/agreements/${agreementId}`);
      if (!agreement || agreement.organizationId !== orgId) {
        throw new DomainError('not-found', 'Agreement not found');
      }

      if (input.action === 'CREATE') {
        const isCustomer = agreement.linkedUserId === auth.uid;
        if (!isCustomer) {
          await requireStaffRole(tx, orgId, auth, [
            'PLATFORM_ADMIN',
            'OWNER',
            'BRANCH_MANAGER',
            'ACCOUNTANT',
          ]);
        }
        const reasonText = (input.reason ?? '').trim();
        if (reasonText.length < 5) {
          throw new DomainError('invalid-argument', 'A clear dispute reason (min 5 chars) is required');
        }
        const disputeId = this.store.generateId('disp');
        const previousStatus = (agreement.status as AgreementStatus) ?? 'ACTIVE';
        tx.set(`organizations/${orgId}/disputes/${disputeId}`, {
          disputeId,
          organizationId: orgId,
          agreementId,
          customerId: agreement.customerId,
          linkedUserId: agreement.linkedUserId ?? null,
          reason: reasonText,
          previousAgreementStatus: previousStatus,
          status: 'OPEN',
          createdByUid: auth.uid,
          createdAt: now,
          resolvedAt: null,
          resolutionNote: null,
        });

        tx.update(`organizations/${orgId}/agreements/${agreementId}`, {
          status: 'DISPUTED',
          updatedAt: now,
        });

        const provRec = this.provider.reconcileStatus({
          recordId: `prov_${agreementId}`,
          organizationId: orgId,
          agreementId,
          deviceId: agreement.deviceId as string,
          linkedUserId: (agreement.linkedUserId as string | null) ?? null,
          consentCaptured: true,
          hasOpenDispute: true,
          outstandingPaise: agreement.outstandingPaise as number,
          nowIso: now,
        });
        tx.set(`organizations/${orgId}/financing_provider_records/${provRec.recordId}`, {
          ...provRec,
        });

        writeAuditLog(
          tx,
          this.store,
          orgId,
          auth.uid,
          'DISPUTE_OPENED',
          'dispute',
          disputeId,
          `Dispute opened for ${agreement.agreementNumber}`
        );
        return { disputeId, status: 'OPEN' };
      }

      // RESOLVE branch: strict existence, tenant, agreement binding & single-resolve checks
      await requireStaffRole(tx, orgId, auth, ['PLATFORM_ADMIN', 'OWNER', 'BRANCH_MANAGER']);
      const disputeId = assertValidId(input.disputeId ?? '', 'disputeId');
      const noteText = (input.resolutionNote ?? '').trim();
      if (noteText.length < 5) {
        throw new DomainError(
          'invalid-argument',
          'A clear resolution note (min 5 chars) is required'
        );
      }
      const dispute = await tx.get(`organizations/${orgId}/disputes/${disputeId}`);
      if (!dispute) {
        throw new DomainError('not-found', 'Dispute not found');
      }
      if (dispute.organizationId !== orgId || dispute.agreementId !== agreementId) {
        throw new DomainError(
          'permission-denied',
          'Dispute does not belong to the specified agreement and organization'
        );
      }
      if (dispute.status !== 'OPEN') {
        throw new DomainError('failed-precondition', `Dispute is already ${String(dispute.status)}`);
      }

      // Read sibling disputes strictly BEFORE updating the target dispute
      const otherDisputes = await tx.queryByField(
        `organizations/${orgId}/disputes`,
        'agreementId',
        agreementId,
        20
      );
      const stillHasOpenDispute = otherDisputes.some(
        (d) => d.id !== disputeId && d.data.status === 'OPEN'
      );

      tx.update(`organizations/${orgId}/disputes/${disputeId}`, {
        status: 'RESOLVED',
        resolutionNote: noteText,
        resolvedByUid: auth.uid,
        resolvedAt: now,
      });

      if (!stillHasOpenDispute) {
        const restoredStatus: AgreementStatus =
          (agreement.outstandingPaise as number) === 0
            ? 'COMPLETED'
            : ((dispute.previousAgreementStatus as AgreementStatus) &&
                dispute.previousAgreementStatus !== 'DISPUTED')
              ? (dispute.previousAgreementStatus as AgreementStatus)
              : 'ACTIVE';
        tx.update(`organizations/${orgId}/agreements/${agreementId}`, {
          status: restoredStatus,
          updatedAt: now,
        });
      }

      const provRec = this.provider.reconcileStatus({
        recordId: `prov_${agreementId}`,
        organizationId: orgId,
        agreementId,
        deviceId: agreement.deviceId as string,
        linkedUserId: (agreement.linkedUserId as string | null) ?? null,
        consentCaptured: true,
        hasOpenDispute: stillHasOpenDispute,
        outstandingPaise: agreement.outstandingPaise as number,
        nowIso: now,
      });
      tx.set(`organizations/${orgId}/financing_provider_records/${provRec.recordId}`, {
        ...provRec,
      });

      writeAuditLog(
        tx,
        this.store,
        orgId,
        auth.uid,
        'DISPUTE_RESOLVED',
        'dispute',
        disputeId,
        `Dispute resolved for ${agreement.agreementNumber}`
      );
      return { disputeId, status: 'RESOLVED' };
    });
  }

  async generateDocumentPdf(
    authRaw: AuthContext | null,
    input: { organizationId: string; agreementId: string; kind: DocumentKind; paymentId?: string }
  ): Promise<{
    fileName: string;
    storagePath: string;
    organizationId: string;
    customerId: string;
    pdfBuffer: Buffer;
  }> {
    const auth = assertVerifiedAuth(authRaw);
    const orgId = assertValidId(input.organizationId, 'organizationId');
    const agreementId = assertValidId(input.agreementId, 'agreementId');

    return this.store.runTransaction(async (tx) => {
      const agreement = await tx.get(`organizations/${orgId}/agreements/${agreementId}`);
      if (!agreement) throw new DomainError('not-found', 'Agreement not found');

      const isCustomer = agreement.linkedUserId === auth.uid;
      if (!isCustomer) {
        await requireStaffRole(tx, orgId, auth, [
          'PLATFORM_ADMIN',
          'OWNER',
          'BRANCH_MANAGER',
          'SALES_EXECUTIVE',
          'COLLECTION_EXECUTIVE',
          'ACCOUNTANT',
          'AUDITOR',
        ]);
      }

      const shop = (await tx.get(`organizations/${orgId}/shop_settings/public`)) ?? {
        shopName: 'Shivam Electronics',
        shopAddress: 'Main Road Retail Store',
        supportPhone: '+91-0000000000',
      };

      const installments = (
        await tx.list(`organizations/${orgId}/agreements/${agreementId}/installments`)
      ).map((d) => d.data as unknown as StoredInstallment);

      const lines: string[] = [
        `Product: ${agreement.productLabel}`,
        `IMEI / Device ID: ${agreement.imei1 ?? agreement.deviceId}`,
        `Product Price: ${formatPaiseAsInr(agreement.productPricePaise as number)}`,
        `Down Payment: ${formatPaiseAsInr(agreement.downPaymentPaise as number)}`,
        `Financed Principal: ${formatPaiseAsInr(agreement.principalPaise as number)}`,
        `Interest (${agreement.method}, ${((agreement.annualRateBps as number) / 100).toFixed(2)}% p.a.): ${formatPaiseAsInr(agreement.interestPaise as number)}`,
        `Processing Fee: ${formatPaiseAsInr(agreement.processingFeePaise as number)}`,
        `Total Repayment: ${formatPaiseAsInr(agreement.totalRepaymentPaise as number)}`,
        `Total Paid: ${formatPaiseAsInr(agreement.totalPaidPaise as number)}`,
        `Outstanding Balance: ${formatPaiseAsInr(agreement.outstandingPaise as number)}`,
        `Status: ${agreement.status}`,
        '',
        'Installment Schedule:',
      ];

      for (const inst of installments.sort((a, b) => a.installmentNumber - b.installmentNumber)) {
        lines.push(
          `#${inst.installmentNumber} | Due ${inst.dueDate} | Due: ${formatPaiseAsInr(inst.amountDuePaise)} | Paid: ${formatPaiseAsInr(inst.amountPaidPaise)} | ${inst.status}`
        );
      }

      const pdfBuffer = generateFinancialPdfBuffer({
        kind: input.kind,
        shopName: shop.shopName as string,
        shopAddress: shop.shopAddress as string,
        supportPhone: shop.supportPhone as string,
        agreementNumber: agreement.agreementNumber as string,
        customerName: agreement.customerName as string,
        lines,
        generatedAtIso: this.store.nowIso(),
      });

      const customerId = agreement.customerId as string;
      const { fileName, storagePath } = buildDocumentStoragePath(
        orgId,
        customerId,
        agreement.agreementNumber as string,
        input.kind,
        input.paymentId
      );

      return {
        fileName,
        storagePath,
        organizationId: orgId,
        customerId,
        pdfBuffer,
      };
    });
  }

  async upsertCompatibilityEntry(
    authRaw: AuthContext | null,
    entry: CompatibilityRegistryRecord
  ): Promise<CompatibilityRegistryRecord> {
    const auth = assertVerifiedAuth(authRaw);
    const orgId = assertValidId(entry.organizationId, 'organizationId');
    const entryId = assertValidId(entry.entryId, 'entryId');
    validateCompatibilityRegistryEntry(entry);
    const now = this.store.nowIso();

    return this.store.runTransaction(async (tx) => {
      await requireStaffRole(tx, orgId, auth, ['PLATFORM_ADMIN', 'OWNER', 'BRANCH_MANAGER']);
      const saved: CompatibilityRegistryRecord = {
        ...entry,
        organizationId: orgId,
        entryId,
        updatedAt: now,
      };
      tx.set(`organizations/${orgId}/device_compatibility_registry/${entryId}`, { ...saved });
      writeAuditLog(
        tx,
        this.store,
        orgId,
        auth.uid,
        'COMPATIBILITY_ENTRY_UPDATED',
        'compatibility',
        entryId,
        `Updated ${entry.manufacturer} ${entry.model} (Android ${entry.androidVersion}, ${entry.firmwareVersion}) -> ${entry.compatibilityStatus}`
      );
      return saved;
    });
  }

  async evaluateDeviceCompatibility(
    authRaw: AuthContext | null,
    input: {
      organizationId: string;
      entryId?: string;
      report: DeviceCapabilityReport;
      allowSimulatedProvider?: boolean;
      isOrdinaryManagedTestDevice?: boolean;
    }
  ) {
    const auth = assertVerifiedAuth(authRaw);
    const orgId = assertValidId(input.organizationId, 'organizationId');
    return this.store.runTransaction(async (tx) => {
      await requireStaffRole(tx, orgId, auth, [
        'PLATFORM_ADMIN',
        'OWNER',
        'BRANCH_MANAGER',
        'SALES_EXECUTIVE',
        'AUDITOR',
      ]);
      const registryDoc = input.entryId
        ? await tx.get(`organizations/${orgId}/device_compatibility_registry/${assertValidId(input.entryId, 'entryId')}`)
        : null;
      const registryEntry = registryDoc ? (registryDoc as unknown as CompatibilityRegistryRecord) : null;
      return evaluateCompatibilityGate({
        report: input.report,
        registryEntry,
        realRestrictionsEnabled: REAL_DEVICE_RESTRICTIONS_ENABLED,
        allowSimulatedProvider: Boolean(input.allowSimulatedProvider),
        isOrdinaryManagedTestDevice: Boolean(input.isOrdinaryManagedTestDevice),
      });
    });
  }

  async createBranch(
    authRaw: AuthContext | null,
    input: {
      organizationId: string;
      branchId?: string;
      name: string;
      code: string;
      address: string;
    }
  ): Promise<{ branchId: string }> {
    const auth = assertVerifiedAuth(authRaw);
    const orgId = assertValidId(input.organizationId, 'organizationId');
    const branchId = input.branchId
      ? assertValidId(input.branchId, 'branchId')
      : this.store.generateId('br');
    const now = this.store.nowIso();
    if (!input.name?.trim() || !input.code?.trim()) {
      throw new DomainError('invalid-argument', 'Branch name and code are required');
    }

    return this.store.runTransaction(async (tx) => {
      await requireStaffRole(tx, orgId, auth, ['PLATFORM_ADMIN', 'OWNER']);
      const existing = await tx.get(`organizations/${orgId}/branches/${branchId}`);
      if (existing) {
        throw new DomainError('already-exists', `Branch ${branchId} already exists`);
      }
      tx.set(`organizations/${orgId}/branches/${branchId}`, {
        branchId,
        organizationId: orgId,
        name: input.name.trim(),
        code: input.code.trim().toUpperCase(),
        address: (input.address ?? '').trim(),
        active: true,
        createdAt: now,
      });
      writeAuditLog(
        tx,
        this.store,
        orgId,
        auth.uid,
        'BRANCH_CREATED',
        'branch',
        branchId,
        `Created branch ${input.name.trim()} (${input.code.trim().toUpperCase()})`
      );
      return { branchId };
    });
  }

  async addGuarantor(
    authRaw: AuthContext | null,
    input: {
      organizationId: string;
      customerId: string;
      fullName: string;
      phone: string;
      relationship: string;
      consentCaptured: boolean;
    }
  ): Promise<{ guarantorId: string }> {
    const auth = assertVerifiedAuth(authRaw);
    const orgId = assertValidId(input.organizationId, 'organizationId');
    const customerId = assertValidId(input.customerId, 'customerId');
    if (!input.fullName?.trim() || !/^\+?\d{10,15}$/.test((input.phone ?? '').trim())) {
      throw new DomainError('invalid-argument', 'Valid guarantor full name and phone required');
    }
    if (input.consentCaptured !== true) {
      throw new DomainError(
        'failed-precondition',
        'Explicit guarantor consent is mandatory before storing guarantor information'
      );
    }
    const now = this.store.nowIso();

    return this.store.runTransaction(async (tx) => {
      await requireStaffRole(tx, orgId, auth, [
        'PLATFORM_ADMIN',
        'OWNER',
        'BRANCH_MANAGER',
        'SALES_EXECUTIVE',
      ]);
      const customer = await tx.get(`organizations/${orgId}/customers/${customerId}`);
      if (!customer) throw new DomainError('not-found', 'Customer not found');

      const guarantorId = this.store.generateId('guar');
      tx.set(`organizations/${orgId}/guarantors/${guarantorId}`, {
        guarantorId,
        organizationId: orgId,
        customerId,
        fullName: input.fullName.trim(),
        phone: input.phone.trim(),
        relationship: (input.relationship ?? 'FAMILY').trim(),
        consentCaptured: true,
        linkedUserId: null,
        capturedByUid: auth.uid,
        createdAt: now,
      });
      writeAuditLog(
        tx,
        this.store,
        orgId,
        auth.uid,
        'GUARANTOR_ADDED',
        'guarantor',
        guarantorId,
        `Added guarantor ${input.fullName.trim()} for customer ${customerId}`
      );
      return { guarantorId };
    });
  }

  async registerCustomerDocument(
    authRaw: AuthContext | null,
    input: {
      organizationId: string;
      customerId: string;
      documentType:
        | 'KYC_ID'
        | 'CUSTOMER_PHOTO'
        | 'GUARANTOR_KYC'
        | 'SIGNATURE'
        | 'CONSENT_EVIDENCE'
        | 'OTHER';
      storagePath: string;
      contentType: string;
    }
  ): Promise<{ docId: string }> {
    const auth = assertVerifiedAuth(authRaw);
    const orgId = assertValidId(input.organizationId, 'organizationId');
    const customerId = assertValidId(input.customerId, 'customerId');
    const expectedPrefix = `organizations/${orgId}/customers/${customerId}/`;
    const allowedContentTypes = new Set([
      'image/jpeg',
      'image/png',
      'image/webp',
      'application/pdf',
    ]);
    if (
      typeof input.storagePath !== 'string' ||
      !input.storagePath.startsWith(expectedPrefix) ||
      input.storagePath.includes('..')
    ) {
      throw new DomainError('invalid-argument', 'Storage path escapes customer tenant boundary');
    }
    if (!allowedContentTypes.has(input.contentType)) {
      throw new DomainError(
        'invalid-argument',
        'Unsupported document content type. Allowed: JPEG, PNG, WebP, PDF.'
      );
    }
    const now = this.store.nowIso();

    return this.store.runTransaction(async (tx) => {
      await requireStaffRole(tx, orgId, auth, [
        'PLATFORM_ADMIN',
        'OWNER',
        'BRANCH_MANAGER',
        'SALES_EXECUTIVE',
      ]);
      const customer = await tx.get(`organizations/${orgId}/customers/${customerId}`);
      if (!customer) throw new DomainError('not-found', 'Customer not found');

      const docId = this.store.generateId('cdoc');
      tx.set(`organizations/${orgId}/customer_documents/${docId}`, {
        docId,
        organizationId: orgId,
        customerId,
        linkedUserId: (customer.linkedUserId as string | null) ?? null,
        documentType: input.documentType,
        storagePath: input.storagePath,
        contentType: input.contentType,
        uploadedByUid: auth.uid,
        createdAt: now,
      });
      writeAuditLog(
        tx,
        this.store,
        orgId,
        auth.uid,
        'CUSTOMER_DOCUMENT_REGISTERED',
        'customer_document',
        docId,
        `Registered ${input.documentType} document for ${customerId}`
      );
      return { docId };
    });
  }

  async validateStaffSession(
    authRaw: AuthContext | null,
    input: { organizationId: string }
  ): Promise<{
    authorized: boolean;
    role: StaffRole;
    branchIds: string[];
    displayName: string;
    organizationName: string;
  }> {
    const auth = assertVerifiedAuth(authRaw);
    const orgId = assertValidId(input.organizationId, 'organizationId');

    return this.store.runTransaction(async (tx) => {
      const org = await tx.get(`organizations/${orgId}`);
      if (!org || org.status !== 'ACTIVE') {
        throw new DomainError('permission-denied', 'Organization is not active');
      }
      const member = await tx.get(`organizations/${orgId}/staff_memberships/${auth.uid}`);
      if (!member || member.status !== 'ACTIVE') {
        throw new DomainError('permission-denied', 'Staff session revoked or inactive');
      }
      return {
        authorized: true,
        role: member.role as StaffRole,
        branchIds: Array.isArray(member.branchIds) ? (member.branchIds as string[]) : [],
        displayName: (member.displayName as string) ?? auth.uid,
        organizationName: (org.name as string) ?? orgId,
      };
    });
  }

  async saveNotificationPreferences(
    authRaw: AuthContext | null,
    input: {
      organizationId: string;
      upcomingReminders: boolean;
      dueTodayReminders: boolean;
      overdueReminders: boolean;
      paymentConfirmations: boolean;
      disputeUpdates: boolean;
      lockScreenSafeMode: boolean;
      fcmToken?: string;
    }
  ): Promise<{ ok: true }> {
    const auth = assertVerifiedAuth(authRaw);
    const orgId = assertValidId(input.organizationId, 'organizationId');
    const now = this.store.nowIso();

    return this.store.runTransaction(async (tx) => {
      const isStaff = await tx.get(`organizations/${orgId}/staff_memberships/${auth.uid}`);
      const isLinked = await tx.get(`user_links/${auth.uid}/tenants/${orgId}`);
      if ((!isStaff || isStaff.status !== 'ACTIVE') && !isLinked) {
        throw new DomainError('permission-denied', 'No active tenant association for notifications');
      }
      tx.set(`organizations/${orgId}/notification_preferences/${auth.uid}`, {
        uid: auth.uid,
        upcomingReminders: Boolean(input.upcomingReminders),
        dueTodayReminders: Boolean(input.dueTodayReminders),
        overdueReminders: Boolean(input.overdueReminders),
        paymentConfirmations: Boolean(input.paymentConfirmations),
        disputeUpdates: Boolean(input.disputeUpdates),
        lockScreenSafeMode: Boolean(input.lockScreenSafeMode),
        fcmTokenHash: input.fcmToken ? sha256Hex(input.fcmToken).slice(0, 32) : null,
        updatedAt: now,
      });
      return { ok: true };
    });
  }
}
