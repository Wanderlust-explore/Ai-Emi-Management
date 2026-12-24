import {
  createPrivateKey,
  createPublicKey,
  createSign,
  createVerify,
  generateKeyPairSync,
  randomBytes,
} from 'node:crypto';
import * as fs from 'node:fs';
import * as path from 'node:path';
import {
  computeRequiredLiftActions,
  isCommandActionPermittedByFlags,
  isFeatureEnabled,
  resolveDeviceRestrictionConfig,
} from './featureFlags';
import { SharedDeviceRestrictionConfig } from './generatedRestrictionConfig';
import { AuthContext, DomainError, StaffRole } from './types';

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

export type DeviceCommandAction =
  | 'REMIND'
  | 'NOTICE'
  | 'RESTRICT_PARTIAL'
  | 'RESTRICT_FULL'
  | 'UNLOCK'
  | 'ENABLE_LOCATION'
  | 'STOP_LOCATION'
  | 'RING'
  | 'STOP_RING'
  | 'BLOCK_FACTORY_RESET'
  | 'CLEAR_FACTORY_RESET_BLOCK'
  | 'RELEASE';

export type ActiveRestrictionKind =
  | 'PARTIAL_LOCK'
  | 'FULL_LOCK'
  | 'LOCATION_TRACKING'
  | 'RINGING'
  | 'FACTORY_RESET_BLOCK';

export type DeviceAuthorityMode =
  | 'NORMAL_APP'
  | 'DEVICE_OWNER_TEST'
  | 'AUTHORIZED_DEVICE_LOCK_MANAGER'
  | 'AUTHORIZED_OEM_FINANCING'
  | 'SIMULATED_ONLY';

export type NoticeKind =
  | 'PRE_DUE'
  | 'OVERDUE'
  | 'WARNING_30_DPD'
  | 'FINAL_WARNING_60_DPD'
  | 'RESTORATION_NOTICE';

export const ESSENTIAL_SERVICES_ALWAYS_ALLOWED = [
  'EMERGENCY_CALLS',
  'SOS_ALERTS',
  'GOVT_ALERTS',
  'INCOMING_CALLS',
  'SMS_BASIC',
  'PAYMENT_ACCESS',
  'SUPPORT_ACCESS',
] as const;

export const ALLOWED_RESTRICTION_APPROVERS: ReadonlySet<StaffRole> = new Set([
  'PLATFORM_ADMIN',
  'OWNER',
  'BRANCH_MANAGER',
]);

export const ALLOWED_UNLOCK_RELEASE_ROLES: ReadonlySet<StaffRole> = new Set([
  'PLATFORM_ADMIN',
  'OWNER',
  'BRANCH_MANAGER',
]);

export interface StateTransitionLog {
  logId: string;
  agreementId: string;
  deviceId: string;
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

export interface FullRestrictionApproval {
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

export interface SignedDeviceCommand {
  commandId: string;
  agreementId: string;
  deviceId: string;
  action: DeviceCommandAction;
  issuedAt: string;
  expiresAt: string;
  nonce: string;
  keyId: string;
  issuerUid: string;
  approverUid: string | null;
  signature: string;
  status: 'PENDING' | 'ACKNOWLEDGED' | 'EXECUTED' | 'FAILED' | 'EXPIRED' | 'CANCELLED';
  attempts: number;
  lastError: string | null;
  executedAt: string | null;
  autoStopAt: string | null;
}

export interface DeviceHealthSnapshot {
  agreementId: string;
  deviceId: string;
  lastSeenAt: string;
  appVersion: string;
  permissions: Record<string, boolean>;
  connectivity: 'ONLINE' | 'OFFLINE';
  pendingCommandCount: number;
  failedCommandCount: number;
  activeRestrictions: ActiveRestrictionKind[];
  providerMode: string;
}

export interface LocationSample {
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

export interface AdminAlertRecord {
  alertId: string;
  agreementId: string;
  deviceId: string;
  type: 'RELOCATION_ALERT' | 'RESTORE_SLA_BREACH' | 'RELEASE_RETRY_PENDING';
  message: string;
  distanceMeters: number | null;
  autoLockTriggered: false;
  createdAt: string;
}

export interface RingAuditLog {
  logId: string;
  agreementId: string;
  deviceId: string;
  action: 'RING_STARTED' | 'RING_STOPPED';
  actorUid: string;
  actorRole: StaffRole | 'CUSTOMER' | 'SYSTEM';
  initiatorType: 'CUSTOMER' | 'ADMIN_AT_CUSTOMER_REQUEST' | 'AUTO_TIMEOUT';
  customerRequested: boolean;
  reason: string;
  commandId: string;
  timestamp: string;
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
  redeemedAt: string | null;
}

export interface DeviceControlRecord {
  agreementId: string;
  organizationId: string;
  deviceId: string;
  customerUid: string | null;
  authorityMode: DeviceAuthorityMode;
  state: DeviceControlState;
  previousStateBeforeDispute: DeviceControlState | null;
  dpd: number;
  outstandingPaise: number;
  consentCaptured: boolean;
  locationConsentCaptured: boolean;
  openDispute: boolean;
  activeRestrictions: ActiveRestrictionKind[];
  essentialServices: readonly string[];
  lastPaymentAt: string | null;
  restoreDeadlineIso: string | null;
  restoreConfirmedAt: string | null;
  estimatedCompensationRupees: number;
  ringAutoStopAt: string | null;
  isPermanentlyReleased: boolean;
  releasedAt: string | null;
  version: number;
  updatedAt: string;
}

export interface ClockSource {
  now(): Date;
  nowIso(): string;
}

export interface DeviceControlProviderAdapter {
  readonly providerId: string;
  readonly authorityMode: DeviceAuthorityMode;
  readonly isSimulated: boolean;
  applyCommand(command: SignedDeviceCommand): { ok: boolean; error?: string };
}

/**
 * Deterministic fake provider strictly for automated testing and simulations.
 * Never performs real OS control.
 */
export class FakeDeviceControlProvider implements DeviceControlProviderAdapter {
  readonly providerId = 'fake-device-control-provider-v1';
  readonly isSimulated = true;
  public readonly appliedCommands: SignedDeviceCommand[] = [];
  public failNextCount = 0;

  constructor(public readonly authorityMode: DeviceAuthorityMode = 'SIMULATED_ONLY') {}

  applyCommand(command: SignedDeviceCommand): { ok: boolean; error?: string } {
    if (this.failNextCount > 0) {
      this.failNextCount -= 1;
      return { ok: false, error: 'Simulated transient device failure' };
    }
    this.appliedCommands.push({ ...command });
    return { ok: true };
  }
}

/**
 * Server-side asymmetric ECDSA P-256 (prime256v1 / secp256r1) keypair.
 * privateKeyPem (PKCS#8 PEM) stays strictly on the backend (Secret Manager).
 * publicKeyPem (SPKI PEM) is safe to embed/pin in Android clients (verify-only).
 */
export interface DeviceCommandKeyPair {
  privateKeyPem: string;
  publicKeyPem: string;
}

const DER_HEX_PATTERN = /^[0-9a-f]+$/i;
const UNBLOCKABLE_SAFETY_ACTIONS: ReadonlySet<DeviceCommandAction> = new Set([
  'UNLOCK',
  'STOP_RING',
  'RELEASE',
  'STOP_LOCATION',
  'CLEAR_FACTORY_RESET_BLOCK',
]);

export function generateEcdsaP256KeyPair(): DeviceCommandKeyPair {
  const { privateKey, publicKey } = generateKeyPairSync('ec', {
    namedCurve: 'prime256v1',
    publicKeyEncoding: { type: 'spki', format: 'pem' },
    privateKeyEncoding: { type: 'pkcs8', format: 'pem' },
  });
  return { privateKeyPem: privateKey, publicKeyPem: publicKey };
}

export function ecdsaSignPayload(privateKeyPem: string, canonicalPayload: string): string {
  const key = createPrivateKey({ key: privateKeyPem, format: 'pem' });
  if (key.asymmetricKeyType !== 'ec') {
    throw new DomainError('invalid-argument', 'Command signing key must be an ECDSA P-256 private key');
  }
  const signer = createSign('SHA256');
  signer.update(canonicalPayload, 'utf8');
  signer.end();
  return signer.sign(key).toString('hex');
}

export function verifyEcdsaSignature(
  publicKeyPem: string,
  canonicalPayload: string,
  providedHex: string
): boolean {
  if (!providedHex || providedHex.length % 2 !== 0 || !DER_HEX_PATTERN.test(providedHex)) {
    return false;
  }
  try {
    const pubKey = createPublicKey({ key: publicKeyPem, format: 'pem' });
    if (pubKey.asymmetricKeyType !== 'ec') return false;
    const verifier = createVerify('SHA256');
    verifier.update(canonicalPayload, 'utf8');
    verifier.end();
    return verifier.verify(pubKey, Buffer.from(providedHex, 'hex'));
  } catch {
    return false;
  }
}

/**
 * Verify-only public key ring supporting zero-downtime key rotation.
 * Apps pin ONLY public keys (never private keys).
 */
export class PublicKeyRing {
  private readonly keys = new Map<string, string>();
  public activeKeyId: string;

  constructor(initialKeys: Record<string, string> = {}, activeKeyId = '') {
    this.activeKeyId = activeKeyId;
    for (const [id, pem] of Object.entries(initialKeys)) {
      if (id.trim() && pem.trim()) this.keys.set(id, pem);
    }
  }

  hasAnyKey(): boolean {
    return this.keys.size > 0;
  }

  getPublicKey(keyId: string): string | null {
    if (!keyId) return null;
    return this.keys.get(keyId) ?? null;
  }

  addKey(keyId: string, publicKeyPem: string, makeActive = false): void {
    if (!keyId.trim() || !publicKeyPem.trim()) {
      throw new DomainError('invalid-argument', 'keyId and publicKeyPem are required');
    }
    this.keys.set(keyId, publicKeyPem);
    if (makeActive) this.activeKeyId = keyId;
  }

  retireKey(keyId: string): void {
    this.keys.delete(keyId);
    if (this.activeKeyId === keyId) {
      this.activeKeyId = [...this.keys.keys()][0] ?? '';
    }
  }
}

/**
 * Persistent replay protection store tracking BOTH IDs and nonces
 * so used commands and offline release tokens remain rejected across restarts and reboots.
 */
export interface ReplayStateSnapshot {
  commandIds: string[];
  commandNonces: string[];
  offlineTokenIds: string[];
  offlineTokenNonces: string[];
}

export interface ReplayNonceStore {
  hasCommand(commandId: string, nonce: string): boolean;
  recordCommand(commandId: string, nonce: string): void;
  hasOfflineToken(tokenId: string, nonce: string): boolean;
  recordOfflineToken(tokenId: string, nonce: string): void;
  snapshot(): ReplayStateSnapshot;
}

export class InMemoryReplayNonceStore implements ReplayNonceStore {
  private readonly commandIds = new Set<string>();
  private readonly commandNonces = new Set<string>();
  private readonly offlineTokenIds = new Set<string>();
  private readonly offlineTokenNonces = new Set<string>();

  hasCommand(commandId: string, nonce: string): boolean {
    return this.commandIds.has(commandId) || this.commandNonces.has(nonce);
  }
  recordCommand(commandId: string, nonce: string): void {
    this.commandIds.add(commandId);
    this.commandNonces.add(nonce);
  }
  hasOfflineToken(tokenId: string, nonce: string): boolean {
    return this.offlineTokenIds.has(tokenId) || this.offlineTokenNonces.has(nonce);
  }
  recordOfflineToken(tokenId: string, nonce: string): void {
    this.offlineTokenIds.add(tokenId);
    this.offlineTokenNonces.add(nonce);
  }
  snapshot(): ReplayStateSnapshot {
    return {
      commandIds: [...this.commandIds],
      commandNonces: [...this.commandNonces],
      offlineTokenIds: [...this.offlineTokenIds],
      offlineTokenNonces: [...this.offlineTokenNonces],
    };
  }
}

export class FileReplayNonceStore implements ReplayNonceStore {
  private readonly commandIds = new Set<string>();
  private readonly commandNonces = new Set<string>();
  private readonly offlineTokenIds = new Set<string>();
  private readonly offlineTokenNonces = new Set<string>();

  constructor(private readonly filePath: string) {
    this.loadFromDisk();
  }

  private loadFromDisk(): void {
    if (!fs.existsSync(this.filePath)) return;
    const raw = JSON.parse(fs.readFileSync(this.filePath, 'utf8')) as Partial<ReplayStateSnapshot>;
    for (const id of raw.commandIds ?? []) this.commandIds.add(id);
    for (const n of raw.commandNonces ?? []) this.commandNonces.add(n);
    for (const id of raw.offlineTokenIds ?? []) this.offlineTokenIds.add(id);
    for (const n of raw.offlineTokenNonces ?? []) this.offlineTokenNonces.add(n);
  }

  private persistAtomic(): void {
    fs.mkdirSync(path.dirname(this.filePath), { recursive: true });
    const tmpPath = `${this.filePath}.tmp`;
    const fd = fs.openSync(tmpPath, 'w', 0o600);
    try {
      fs.writeFileSync(fd, JSON.stringify(this.snapshot()), 'utf8');
      fs.fsyncSync(fd);
    } finally {
      fs.closeSync(fd);
    }
    fs.renameSync(tmpPath, this.filePath);
  }

  hasCommand(commandId: string, nonce: string): boolean {
    return this.commandIds.has(commandId) || this.commandNonces.has(nonce);
  }
  recordCommand(commandId: string, nonce: string): void {
    this.commandIds.add(commandId);
    this.commandNonces.add(nonce);
    this.persistAtomic();
  }
  hasOfflineToken(tokenId: string, nonce: string): boolean {
    return this.offlineTokenIds.has(tokenId) || this.offlineTokenNonces.has(nonce);
  }
  recordOfflineToken(tokenId: string, nonce: string): void {
    this.offlineTokenIds.add(tokenId);
    this.offlineTokenNonces.add(nonce);
    this.persistAtomic();
  }
  snapshot(): ReplayStateSnapshot {
    return {
      commandIds: [...this.commandIds],
      commandNonces: [...this.commandNonces],
      offlineTokenIds: [...this.offlineTokenIds],
      offlineTokenNonces: [...this.offlineTokenNonces],
    };
  }
}

function canonicalCommandPayload(cmd: Omit<SignedDeviceCommand, 'signature' | 'status' | 'attempts' | 'lastError' | 'executedAt'>): string {
  return [
    cmd.commandId,
    cmd.agreementId,
    cmd.deviceId,
    cmd.action,
    cmd.issuedAt,
    cmd.expiresAt,
    cmd.nonce,
    cmd.keyId,
    cmd.issuerUid,
    cmd.approverUid ?? '',
    cmd.autoStopAt ?? '',
  ].join('|');
}

function canonicalOfflineTokenPayload(t: Omit<OfflineReleaseToken, 'signature' | 'redeemedAt'>): string {
  return [t.tokenId, t.agreementId, t.deviceId, t.action, t.issuedAt, t.expiresAt, t.nonce, t.keyId].join('|');
}

export function haversineDistanceMeters(
  lat1: number,
  lon1: number,
  lat2: number,
  lon2: number
): number {
  const R = 6371000;
  const toRad = (deg: number) => (deg * Math.PI) / 180;
  const dLat = toRad(lat2 - lat1);
  const dLon = toRad(lon2 - lon1);
  const a =
    Math.sin(dLat / 2) * Math.sin(dLat / 2) +
    Math.cos(toRad(lat1)) * Math.cos(toRad(lat2)) * Math.sin(dLon / 2) * Math.sin(dLon / 2);
  const c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
  return R * c;
}

/**
 * Backend-only device financing control engine implementing:
 * - 9-state audit-logged lifecycle (RELEASED terminal)
 * - RBI 6 August 2026 DPD thresholds (nothing < 30, partial 30–59, full >= 60 w/ 2-person approval)
 * - Essential services preservation & 1-hour restoration SLA tracking (₹250/hr breach metric)
 * - Disable-only feature flags that NEVER block UNLOCK, STOP_RING, or RELEASE
 * - Signed, expiring, nonce replay-protected, role-checked commands
 * - Consent-gated TTL location + notify-only relocation alerts (never auto-locks)
 * - Customer-only ring with auto-timeout
 * - Permanent release with retries until confirmation + signed offline release token
 */
export class DeviceControlEngine {
  private readonly records = new Map<string, DeviceControlRecord>();
  private readonly transitionLogs: StateTransitionLog[] = [];
  private readonly notices: NoticeRecord[] = [];
  private readonly approvals = new Map<string, FullRestrictionApproval>();
  private readonly commands = new Map<string, SignedDeviceCommand>();
  private readonly healthSnapshots = new Map<string, DeviceHealthSnapshot>();
  private readonly locationSamples: LocationSample[] = [];
  private readonly anchorLocations = new Map<string, { latitude: number; longitude: number }>();
  private readonly adminAlerts: AdminAlertRecord[] = [];
  private readonly ringLogs: RingAuditLog[] = [];
  private readonly offlineTokens = new Map<string, OfflineReleaseToken>();
  private readonly replayStore: ReplayNonceStore;
  public readonly publicKeyRing: PublicKeyRing;
  private counter = 0;

  private privateKeyPem: string;
  public publicKeyPem: string;

  constructor(
    private readonly clock: ClockSource,
    keyPair: DeviceCommandKeyPair,
    private keyId: string = 'ecdsa-p256-v1',
    private config: SharedDeviceRestrictionConfig = resolveDeviceRestrictionConfig(),
    options?: { replayStore?: ReplayNonceStore; publicKeyRing?: PublicKeyRing }
  ) {
    if (!keyPair?.privateKeyPem || !keyPair?.publicKeyPem) {
      throw new DomainError(
        'invalid-argument',
        'An ECDSA P-256 private/public keypair is required for command signing'
      );
    }
    const priv = createPrivateKey({ key: keyPair.privateKeyPem, format: 'pem' });
    const pub = createPublicKey({ key: keyPair.publicKeyPem, format: 'pem' });
    if (priv.asymmetricKeyType !== 'ec' || pub.asymmetricKeyType !== 'ec') {
      throw new DomainError(
        'invalid-argument',
        'Command signing keys must be ECDSA P-256 keys'
      );
    }
    this.privateKeyPem = keyPair.privateKeyPem;
    this.publicKeyPem = keyPair.publicKeyPem;
    this.replayStore = options?.replayStore ?? new InMemoryReplayNonceStore();
    this.publicKeyRing =
      options?.publicKeyRing ?? new PublicKeyRing({ [keyId]: keyPair.publicKeyPem }, keyId);
  }

  rotateSigningKey(newKeyPair: DeviceCommandKeyPair, newKeyId: string, keepPrevious = true): void {
    const priv = createPrivateKey({ key: newKeyPair.privateKeyPem, format: 'pem' });
    const pub = createPublicKey({ key: newKeyPair.publicKeyPem, format: 'pem' });
    if (priv.asymmetricKeyType !== 'ec' || pub.asymmetricKeyType !== 'ec') {
      throw new DomainError('invalid-argument', 'Rotated signing keys must be ECDSA P-256 keys');
    }
    const oldKeyId = this.keyId;
    this.privateKeyPem = newKeyPair.privateKeyPem;
    this.publicKeyPem = newKeyPair.publicKeyPem;
    this.keyId = newKeyId;
    this.publicKeyRing.addKey(newKeyId, newKeyPair.publicKeyPem, true);
    if (!keepPrevious && oldKeyId !== newKeyId) {
      this.publicKeyRing.retireKey(oldKeyId);
    }
  }

  private nextId(prefix: string): string {
    this.counter += 1;
    return `${prefix}_${this.counter}`;
  }

  private getRecordOrThrow(agreementId: string): DeviceControlRecord {
    const rec = this.records.get(agreementId);
    if (!rec) throw new DomainError('not-found', `Device control record not found: ${agreementId}`);
    return rec;
  }

  private logTransition(
    rec: DeviceControlRecord,
    fromState: DeviceControlState,
    toState: DeviceControlState,
    reason: string,
    actorUid: string,
    approverUid: string | null = null,
    commandId: string | null = null
  ): void {
    rec.state = toState;
    rec.version += 1;
    rec.updatedAt = this.clock.nowIso();
    this.transitionLogs.push({
      logId: this.nextId('tr'),
      agreementId: rec.agreementId,
      deviceId: rec.deviceId,
      fromState,
      toState,
      reason,
      actorUid,
      approverUid,
      dpd: rec.dpd,
      commandId,
      timestamp: this.clock.nowIso(),
    });
  }

  private requireStaffRole(role: StaffRole | null, allowed: ReadonlySet<StaffRole>, label: string): void {
    if (!role || !allowed.has(role)) {
      throw new DomainError('permission-denied', `Role not authorized to ${label}`);
    }
  }

  private ensureNotReleased(rec: DeviceControlRecord, actionLabel: string): void {
    if (rec.isPermanentlyReleased || rec.state === 'RELEASED' || rec.state === 'RELEASE_PENDING') {
      throw new DomainError(
        'failed-precondition',
        `Cannot ${actionLabel}: agreement is ${rec.state} (permanently released devices cannot be re-locked)`
      );
    }
  }

  private issueSignedCommand(params: {
    rec: DeviceControlRecord;
    action: DeviceCommandAction;
    issuerUid: string;
    approverUid?: string | null;
    autoStopAt?: string | null;
  }): SignedDeviceCommand {
    if (!isCommandActionPermittedByFlags(params.action, this.config)) {
      throw new DomainError(
        'failed-precondition',
        `Action ${params.action} is disabled by centralized device-restriction flags`
      );
    }
    const issuedAtDate = this.clock.now();
    const expiresAtDate = new Date(
      issuedAtDate.getTime() + this.config.policy.commandExpiryMinutes * 60_000
    );
    const unsigned = {
      commandId: this.nextId('cmd'),
      agreementId: params.rec.agreementId,
      deviceId: params.rec.deviceId,
      action: params.action,
      issuedAt: issuedAtDate.toISOString(),
      expiresAt: expiresAtDate.toISOString(),
      nonce: randomBytes(12).toString('hex'),
      keyId: this.keyId,
      issuerUid: params.issuerUid,
      approverUid: params.approverUid ?? null,
      autoStopAt: params.autoStopAt ?? null,
    };
    const signature = ecdsaSignPayload(this.privateKeyPem, canonicalCommandPayload(unsigned));
    const cmd: SignedDeviceCommand = {
      ...unsigned,
      signature,
      status: 'PENDING',
      attempts: 0,
      lastError: null,
      executedAt: null,
    };
    this.commands.set(cmd.commandId, cmd);
    return cmd;
  }

  // --- Flag hot-update (testing & runtime disable-only sync) ---
  updateConfig(newConfig: SharedDeviceRestrictionConfig, actorUid: string): SignedDeviceCommand[] {
    this.config = newConfig;
    return this.reconcileFlagsAndLift(actorUid);
  }

  reconcileFlagsAndLift(actorUid: string): SignedDeviceCommand[] {
    const issued: SignedDeviceCommand[] = [];
    for (const rec of this.records.values()) {
      const lifts = computeRequiredLiftActions(rec.activeRestrictions, this.config);
      for (const action of lifts) {
        const cmd = this.issueSignedCommand({ rec, action, issuerUid: actorUid });
        issued.push(cmd);
        if (action === 'UNLOCK') {
          rec.activeRestrictions = rec.activeRestrictions.filter(
            (r) => r !== 'PARTIAL_LOCK' && r !== 'FULL_LOCK'
          );
          if (rec.state === 'PARTLY_RESTRICTED' || rec.state === 'RESTRICTED') {
            this.logTransition(
              rec,
              rec.state,
              rec.dpd > 0 ? 'WARNED' : 'ENROLLED',
              'Lock flag disabled — automatic unlock issued',
              actorUid,
              null,
              cmd.commandId
            );
          }
        } else if (action === 'STOP_LOCATION') {
          rec.activeRestrictions = rec.activeRestrictions.filter((r) => r !== 'LOCATION_TRACKING');
        } else if (action === 'STOP_RING') {
          rec.activeRestrictions = rec.activeRestrictions.filter((r) => r !== 'RINGING');
          rec.ringAutoStopAt = null;
        } else if (action === 'CLEAR_FACTORY_RESET_BLOCK') {
          rec.activeRestrictions = rec.activeRestrictions.filter((r) => r !== 'FACTORY_RESET_BLOCK');
        }
      }
    }
    return issued;
  }

  // --- Initialization & consent ---
  registerAgreementDevice(input: {
    agreementId: string;
    organizationId: string;
    deviceId: string;
    customerUid: string | null;
    outstandingPaise: number;
    consentCaptured: boolean;
    authorityMode?: DeviceAuthorityMode;
    isDeviceFinancingLoan: boolean;
  }): DeviceControlRecord {
    if (!input.isDeviceFinancingLoan) {
      throw new DomainError(
        'failed-precondition',
        'RBI 6 Aug 2026: device restrictions are strictly prohibited on non-device-financing loans'
      );
    }
    if (this.records.has(input.agreementId)) {
      throw new DomainError('already-exists', `Agreement already registered: ${input.agreementId}`);
    }
    const now = this.clock.nowIso();
    const initialState: DeviceControlState = input.consentCaptured ? 'ENROLLED' : 'CONSENT_PENDING';
    const rec: DeviceControlRecord = {
      agreementId: input.agreementId,
      organizationId: input.organizationId,
      deviceId: input.deviceId,
      customerUid: input.customerUid,
      authorityMode: input.authorityMode ?? 'SIMULATED_ONLY',
      state: initialState,
      previousStateBeforeDispute: null,
      dpd: 0,
      outstandingPaise: input.outstandingPaise,
      consentCaptured: input.consentCaptured,
      locationConsentCaptured: false,
      openDispute: false,
      activeRestrictions: [],
      essentialServices: ESSENTIAL_SERVICES_ALWAYS_ALLOWED,
      lastPaymentAt: null,
      restoreDeadlineIso: null,
      restoreConfirmedAt: null,
      estimatedCompensationRupees: 0,
      ringAutoStopAt: null,
      isPermanentlyReleased: false,
      releasedAt: null,
      version: 1,
      updatedAt: now,
    };
    this.records.set(rec.agreementId, rec);
    this.transitionLogs.push({
      logId: this.nextId('tr'),
      agreementId: rec.agreementId,
      deviceId: rec.deviceId,
      fromState: 'CONSENT_PENDING',
      toState: initialState,
      reason: input.consentCaptured
        ? 'Agreement enrolled with explicit customer consent'
        : 'Awaiting explicit customer consent',
      actorUid: 'system',
      approverUid: null,
      dpd: 0,
      commandId: null,
      timestamp: now,
    });
    return { ...rec };
  }

  captureConsent(agreementId: string, customerUid: string): DeviceControlRecord {
    const rec = this.getRecordOrThrow(agreementId);
    this.ensureNotReleased(rec, 'capture consent');
    rec.customerUid = customerUid;
    rec.consentCaptured = true;
    if (rec.state === 'CONSENT_PENDING') {
      this.logTransition(rec, 'CONSENT_PENDING', 'ENROLLED', 'Customer accepted financing consent', customerUid);
    }
    return { ...rec };
  }

  // --- Notices & DPD progression ---
  sendNotice(input: {
    agreementId: string;
    actorUid: string;
    actorRole: StaffRole;
    kind: NoticeKind;
    channel: NoticeRecord['channel'];
    message: string;
  }): NoticeRecord {
    this.requireStaffRole(input.actorRole, ALLOWED_RESTRICTION_APPROVERS, 'send financing notice');
    if (!isFeatureEnabled('reminders', this.config)) {
      throw new DomainError('failed-precondition', 'Reminders/notices feature flag is disabled');
    }
    const rec = this.getRecordOrThrow(input.agreementId);
    const notice: NoticeRecord = {
      noticeId: this.nextId('ntc'),
      agreementId: rec.agreementId,
      kind: input.kind,
      channel: input.channel,
      sentAt: this.clock.nowIso(),
      deliveredAt: null,
      status: 'SENT',
      message: input.message,
    };
    this.notices.push(notice);
    return { ...notice };
  }

  markNoticeDelivered(noticeId: string): NoticeRecord {
    const notice = this.notices.find((n) => n.noticeId === noticeId);
    if (!notice) throw new DomainError('not-found', `Notice not found: ${noticeId}`);
    notice.deliveredAt = this.clock.nowIso();
    notice.status = 'DELIVERED';
    const rec = this.records.get(notice.agreementId);
    if (
      rec &&
      !rec.isPermanentlyReleased &&
      !rec.openDispute &&
      (notice.kind === 'WARNING_30_DPD' || notice.kind === 'FINAL_WARNING_60_DPD') &&
      (rec.state === 'OVERDUE' || rec.state === 'ENROLLED')
    ) {
      this.logTransition(rec, rec.state, 'WARNED', `Advance notice delivered (${notice.kind})`, 'system');
    }
    return { ...notice };
  }

  private hasDeliveredNotice(agreementId: string, kind: NoticeKind): boolean {
    return this.notices.some(
      (n) => n.agreementId === agreementId && n.kind === kind && n.status === 'DELIVERED'
    );
  }

  updateDpd(agreementId: string, dpd: number, actorUid = 'scheduler'): DeviceControlRecord {
    if (!Number.isInteger(dpd) || dpd < 0) {
      throw new DomainError('invalid-argument', 'DPD must be a non-negative integer');
    }
    const rec = this.getRecordOrThrow(agreementId);
    if (rec.isPermanentlyReleased || rec.state === 'RELEASED' || rec.state === 'RELEASE_PENDING') {
      return { ...rec };
    }
    rec.dpd = dpd;
    if (rec.openDispute || rec.state === 'DISPUTE_PAUSED') {
      return { ...rec };
    }
    if (!rec.consentCaptured) {
      return { ...rec };
    }
    if (dpd === 0 && rec.state === 'OVERDUE') {
      this.logTransition(rec, rec.state, 'ENROLLED', 'DPD cleared to 0', actorUid);
    } else if (dpd > 0 && rec.state === 'ENROLLED') {
      this.logTransition(rec, 'ENROLLED', 'OVERDUE', `Installment past due (${dpd} DPD)`, actorUid);
    }
    return { ...rec };
  }

  // --- Disputes ---
  openDispute(agreementId: string, actorUid: string, reason: string): {
    record: DeviceControlRecord;
    unlockCommand: SignedDeviceCommand | null;
  } {
    const rec = this.getRecordOrThrow(agreementId);
    if (rec.isPermanentlyReleased || rec.state === 'RELEASED') {
      throw new DomainError('failed-precondition', 'Agreement already released');
    }
    if (!rec.openDispute) {
      rec.previousStateBeforeDispute = rec.state;
      rec.openDispute = true;
      let unlockCmd: SignedDeviceCommand | null = null;
      if (rec.activeRestrictions.includes('PARTIAL_LOCK') || rec.activeRestrictions.includes('FULL_LOCK')) {
        unlockCmd = this.issueSignedCommand({ rec, action: 'UNLOCK', issuerUid: actorUid });
        rec.activeRestrictions = rec.activeRestrictions.filter(
          (r) => r !== 'PARTIAL_LOCK' && r !== 'FULL_LOCK'
        );
      }
      this.logTransition(
        rec,
        rec.state,
        'DISPUTE_PAUSED',
        `Dispute opened — escalation paused: ${reason}`,
        actorUid,
        null,
        unlockCmd?.commandId ?? null
      );
      return { record: { ...rec }, unlockCommand: unlockCmd };
    }
    return { record: { ...rec }, unlockCommand: null };
  }

  resolveDispute(agreementId: string, actorUid: string, actorRole: StaffRole, note: string): DeviceControlRecord {
    this.requireStaffRole(actorRole, ALLOWED_RESTRICTION_APPROVERS, 'resolve dispute');
    const rec = this.getRecordOrThrow(agreementId);
    if (!rec.openDispute) return { ...rec };
    rec.openDispute = false;
    const restoreState: DeviceControlState =
      rec.outstandingPaise <= 0
        ? 'RELEASE_PENDING'
        : rec.dpd > 0
          ? this.hasDeliveredNotice(agreementId, 'WARNING_30_DPD')
            ? 'WARNED'
            : 'OVERDUE'
          : 'ENROLLED';
    rec.previousStateBeforeDispute = null;
    this.logTransition(rec, 'DISPUTE_PAUSED', restoreState, `Dispute resolved: ${note}`, actorUid);
    return { ...rec };
  }

  // --- Graduated lock controls ---
  applyPartialRestriction(input: {
    agreementId: string;
    actorUid: string;
    actorRole: StaffRole;
    reason: string;
  }): { record: DeviceControlRecord; command: SignedDeviceCommand } {
    this.requireStaffRole(input.actorRole, ALLOWED_RESTRICTION_APPROVERS, 'apply partial restriction');
    const rec = this.getRecordOrThrow(input.agreementId);
    this.ensureNotReleased(rec, 'apply partial restriction');
    if (!isFeatureEnabled('lock', this.config)) {
      throw new DomainError('failed-precondition', 'Lock feature flag is disabled (master AND lock required)');
    }
    if (!rec.consentCaptured) {
      throw new DomainError('failed-precondition', 'Explicit customer consent is mandatory');
    }
    if (rec.openDispute || rec.state === 'DISPUTE_PAUSED') {
      throw new DomainError('failed-precondition', 'Cannot restrict while an open dispute pauses escalation');
    }
    if (rec.dpd < this.config.policy.partialRestrictionMinDpd) {
      throw new DomainError(
        'failed-precondition',
        `RBI 6 Aug 2026: no restriction allowed before ${this.config.policy.partialRestrictionMinDpd} DPD (current: ${rec.dpd})`
      );
    }
    if (!this.hasDeliveredNotice(rec.agreementId, 'WARNING_30_DPD')) {
      throw new DomainError(
        'failed-precondition',
        'Required 30-DPD advance notice must be delivered before partial restriction'
      );
    }
    const cmd = this.issueSignedCommand({
      rec,
      action: 'RESTRICT_PARTIAL',
      issuerUid: input.actorUid,
    });
    if (!rec.activeRestrictions.includes('PARTIAL_LOCK')) {
      rec.activeRestrictions.push('PARTIAL_LOCK');
    }
    this.logTransition(
      rec,
      rec.state,
      'PARTLY_RESTRICTED',
      input.reason,
      input.actorUid,
      null,
      cmd.commandId
    );
    return { record: { ...rec }, command: cmd };
  }

  // --- Two-person approval for full restriction ---
  requestFullRestrictionApproval(input: {
    agreementId: string;
    requesterUid: string;
    requesterRole: StaffRole;
    reason: string;
  }): FullRestrictionApproval {
    this.requireStaffRole(
      input.requesterRole,
      ALLOWED_RESTRICTION_APPROVERS,
      'request full restriction'
    );
    const rec = this.getRecordOrThrow(input.agreementId);
    this.ensureNotReleased(rec, 'request full restriction');
    if (!isFeatureEnabled('lock', this.config)) {
      throw new DomainError('failed-precondition', 'Lock feature flag is disabled');
    }
    if (!rec.consentCaptured) {
      throw new DomainError('failed-precondition', 'Explicit customer consent is mandatory');
    }
    if (rec.openDispute || rec.state === 'DISPUTE_PAUSED') {
      throw new DomainError('failed-precondition', 'Cannot request restriction during open dispute');
    }
    if (rec.dpd < this.config.policy.fullRestrictionMinDpd) {
      throw new DomainError(
        'failed-precondition',
        `RBI 6 Aug 2026: full restriction allowed only from ${this.config.policy.fullRestrictionMinDpd} DPD (current: ${rec.dpd})`
      );
    }
    if (!this.hasDeliveredNotice(rec.agreementId, 'FINAL_WARNING_60_DPD')) {
      throw new DomainError(
        'failed-precondition',
        'Required 60-DPD final advance notice must be delivered before full restriction'
      );
    }
    const now = this.clock.now();
    const approval: FullRestrictionApproval = {
      requestId: this.nextId('apr'),
      agreementId: rec.agreementId,
      deviceId: rec.deviceId,
      requesterUid: input.requesterUid,
      requesterRole: input.requesterRole,
      approverUid: null,
      approverRole: null,
      reason: input.reason,
      status: 'PENDING',
      createdAt: now.toISOString(),
      expiresAt: new Date(now.getTime() + 24 * 60 * 60_000).toISOString(),
      decidedAt: null,
      decisionNote: null,
    };
    this.approvals.set(approval.requestId, approval);
    return { ...approval };
  }

  reviewFullRestrictionApproval(input: {
    requestId: string;
    approverUid: string;
    approverRole: StaffRole;
    decision: 'APPROVE' | 'REJECT';
    note: string;
  }): { approval: FullRestrictionApproval; record: DeviceControlRecord; command: SignedDeviceCommand | null } {
    this.requireStaffRole(
      input.approverRole,
      ALLOWED_RESTRICTION_APPROVERS,
      'review full restriction approval'
    );
    const approval = this.approvals.get(input.requestId);
    if (!approval) throw new DomainError('not-found', `Approval request not found: ${input.requestId}`);
    if (approval.status !== 'PENDING') {
      throw new DomainError('failed-precondition', `Approval already ${approval.status}`);
    }
    if (approval.requesterUid === input.approverUid) {
      throw new DomainError(
        'permission-denied',
        'Two-person approval violation: requester cannot approve their own full restriction request'
      );
    }
    if (this.clock.now().toISOString() > approval.expiresAt) {
      approval.status = 'EXPIRED';
      throw new DomainError('failed-precondition', 'Approval request expired');
    }

    const rec = this.getRecordOrThrow(approval.agreementId);
    approval.approverUid = input.approverUid;
    approval.approverRole = input.approverRole;
    approval.decidedAt = this.clock.nowIso();
    approval.decisionNote = input.note;

    if (input.decision === 'REJECT') {
      approval.status = 'REJECTED';
      return { approval: { ...approval }, record: { ...rec }, command: null };
    }

    // Re-check all invariants at approval time
    this.ensureNotReleased(rec, 'apply full restriction');
    if (!isFeatureEnabled('lock', this.config)) {
      throw new DomainError('failed-precondition', 'Lock feature flag is disabled');
    }
    if (rec.openDispute || rec.state === 'DISPUTE_PAUSED') {
      throw new DomainError('failed-precondition', 'Dispute opened before approval — blocked');
    }
    if (rec.dpd < this.config.policy.fullRestrictionMinDpd) {
      throw new DomainError(
        'failed-precondition',
        `DPD below ${this.config.policy.fullRestrictionMinDpd}`
      );
    }

    approval.status = 'APPROVED';
    const cmd = this.issueSignedCommand({
      rec,
      action: 'RESTRICT_FULL',
      issuerUid: approval.requesterUid,
      approverUid: input.approverUid,
    });
    rec.activeRestrictions = rec.activeRestrictions.filter((r) => r !== 'PARTIAL_LOCK');
    if (!rec.activeRestrictions.includes('FULL_LOCK')) {
      rec.activeRestrictions.push('FULL_LOCK');
    }
    this.logTransition(
      rec,
      rec.state,
      'RESTRICTED',
      `Full restriction approved (${approval.requestId}): ${input.note}`,
      approval.requesterUid,
      input.approverUid,
      cmd.commandId
    );
    return { approval: { ...approval }, record: { ...rec }, command: cmd };
  }

  // --- Single-person unlock & payment restoration SLA (1 hour / ₹250 per hr) ---
  unlockDevice(input: {
    agreementId: string;
    actorUid: string;
    actorRole: StaffRole;
    reason: string;
  }): { record: DeviceControlRecord; command: SignedDeviceCommand } {
    this.requireStaffRole(input.actorRole, ALLOWED_UNLOCK_RELEASE_ROLES, 'unlock device');
    const rec = this.getRecordOrThrow(input.agreementId);
    const cmd = this.issueSignedCommand({ rec, action: 'UNLOCK', issuerUid: input.actorUid });
    rec.activeRestrictions = rec.activeRestrictions.filter(
      (r) => r !== 'PARTIAL_LOCK' && r !== 'FULL_LOCK'
    );
    if (!rec.isPermanentlyReleased && (rec.state === 'PARTLY_RESTRICTED' || rec.state === 'RESTRICTED')) {
      this.logTransition(rec, rec.state, 'ENROLLED', `Unlocked: ${input.reason}`, input.actorUid, null, cmd.commandId);
    }
    return { record: { ...rec }, command: cmd };
  }

  recordVerifiedPayment(input: {
    agreementId: string;
    newOutstandingPaise: number;
    actorUid: string;
  }): { record: DeviceControlRecord; command: SignedDeviceCommand } {
    const rec = this.getRecordOrThrow(input.agreementId);
    const now = this.clock.now();
    rec.outstandingPaise = Math.max(0, input.newOutstandingPaise);
    rec.lastPaymentAt = now.toISOString();
    rec.restoreDeadlineIso = new Date(
      now.getTime() + this.config.policy.restoreSlaMinutes * 60_000
    ).toISOString();
    rec.dpd = 0;

    if (rec.outstandingPaise === 0) {
      return this.initiateRelease({
        agreementId: rec.agreementId,
        actorUid: input.actorUid,
        actorRole: 'PLATFORM_ADMIN',
        reason: 'Verified zero balance — permanent release initiated',
      });
    }

    const cmd = this.issueSignedCommand({ rec, action: 'UNLOCK', issuerUid: input.actorUid });
    rec.activeRestrictions = rec.activeRestrictions.filter(
      (r) => r !== 'PARTIAL_LOCK' && r !== 'FULL_LOCK'
    );
    if (!rec.isPermanentlyReleased && rec.state !== 'ENROLLED') {
      this.logTransition(
        rec,
        rec.state,
        'ENROLLED',
        'Overdue dues cleared — immediate unlock issued (1-hour SLA started)',
        input.actorUid,
        null,
        cmd.commandId
      );
    }
    return { record: { ...rec }, command: cmd };
  }

  confirmRestoration(agreementId: string, principalPaise?: number): DeviceControlRecord {
    const rec = this.getRecordOrThrow(agreementId);
    const now = this.clock.now();
    rec.restoreConfirmedAt = now.toISOString();
    if (rec.restoreDeadlineIso && now.getTime() > Date.parse(rec.restoreDeadlineIso)) {
      const delayedMs = now.getTime() - Date.parse(rec.restoreDeadlineIso);
      const delayedHours = Math.ceil(delayedMs / (60 * 60_000));
      const uncappedRupees = delayedHours * 250;
      const capRupees =
        typeof principalPaise === 'number' && Number.isFinite(principalPaise) && principalPaise > 0
          ? Math.floor(principalPaise / 100)
          : uncappedRupees;
      rec.estimatedCompensationRupees = Math.min(uncappedRupees, capRupees);
      this.adminAlerts.push({
        alertId: this.nextId('alt'),
        agreementId: rec.agreementId,
        deviceId: rec.deviceId,
        type: 'RESTORE_SLA_BREACH',
        message: `1-hour restore SLA breached by ${delayedHours}h (estimated ₹${rec.estimatedCompensationRupees} liability${capRupees < uncappedRupees ? ', capped at loan principal' : ''})`,
        distanceMeters: null,
        autoLockTriggered: false,
        createdAt: now.toISOString(),
      });
    }
    return { ...rec };
  }

  // --- Customer-or-Admin (at customer request, logged) Ring / Stop with auto-timeout ---
  requestCustomerRing(
    agreementId: string,
    callerUid: string,
    options?: {
      actorRole?: StaffRole;
      customerRequested?: boolean;
      reason?: string;
    }
  ): {
    record: DeviceControlRecord;
    command: SignedDeviceCommand;
  } {
    const rec = this.getRecordOrThrow(agreementId);
    const isLinkedCustomer = Boolean(rec.customerUid && callerUid === rec.customerUid);
    const isAuthorizedAdmin = Boolean(
      options?.actorRole && ALLOWED_RESTRICTION_APPROVERS.has(options.actorRole)
    );

    if (!isLinkedCustomer) {
      if (!isAuthorizedAdmin) {
        throw new DomainError(
          'permission-denied',
          'Ring is strictly for finding a lost device by the customer or an authorized admin at the customer request, never for collections'
        );
      }
      if (options?.customerRequested !== true) {
        throw new DomainError(
          'permission-denied',
          'Authorized admin can trigger ring ONLY when customerRequested=true (never for collections)'
        );
      }
      if (!options.reason || options.reason.trim().length < 5) {
        throw new DomainError(
          'invalid-argument',
          'A clear logged reason (min 5 chars) is required when an admin initiates ring at customer request'
        );
      }
    }

    if (!isFeatureEnabled('ring', this.config)) {
      throw new DomainError('failed-precondition', 'Ring feature flag is disabled');
    }
    const autoStopAt = new Date(
      this.clock.now().getTime() + this.config.policy.ringMaxDurationSeconds * 1000
    ).toISOString();
    const cmd = this.issueSignedCommand({
      rec,
      action: 'RING',
      issuerUid: callerUid,
      autoStopAt,
    });
    if (!rec.activeRestrictions.includes('RINGING')) {
      rec.activeRestrictions.push('RINGING');
    }
    rec.ringAutoStopAt = autoStopAt;
    this.ringLogs.push({
      logId: this.nextId('rng'),
      agreementId: rec.agreementId,
      deviceId: rec.deviceId,
      action: 'RING_STARTED',
      actorUid: callerUid,
      actorRole: isLinkedCustomer ? 'CUSTOMER' : options!.actorRole!,
      initiatorType: isLinkedCustomer ? 'CUSTOMER' : 'ADMIN_AT_CUSTOMER_REQUEST',
      customerRequested: true,
      reason: isLinkedCustomer
        ? options?.reason?.trim() || 'Customer requested lost-device ring'
        : options!.reason!.trim(),
      commandId: cmd.commandId,
      timestamp: this.clock.nowIso(),
    });
    return { record: { ...rec }, command: cmd };
  }

  stopRing(
    agreementId: string,
    actorUid: string,
    options?: { actorRole?: StaffRole; reason?: string }
  ): {
    record: DeviceControlRecord;
    command: SignedDeviceCommand;
  } {
    const rec = this.getRecordOrThrow(agreementId);
    const isLinkedCustomer = Boolean(rec.customerUid && actorUid === rec.customerUid);
    const isAuthorizedAdmin = Boolean(
      options?.actorRole && ALLOWED_UNLOCK_RELEASE_ROLES.has(options.actorRole)
    );
    const isAutoTimeout = actorUid === 'auto-timeout' || actorUid === 'system';

    if (!isLinkedCustomer && !isAuthorizedAdmin && !isAutoTimeout) {
      throw new DomainError(
        'permission-denied',
        'Only the linked customer, an authorized admin, or system auto-timeout can stop ringing'
      );
    }

    const cmd = this.issueSignedCommand({ rec, action: 'STOP_RING', issuerUid: actorUid });
    rec.activeRestrictions = rec.activeRestrictions.filter((r) => r !== 'RINGING');
    rec.ringAutoStopAt = null;
    this.ringLogs.push({
      logId: this.nextId('rng'),
      agreementId: rec.agreementId,
      deviceId: rec.deviceId,
      action: 'RING_STOPPED',
      actorUid,
      actorRole: isLinkedCustomer ? 'CUSTOMER' : isAuthorizedAdmin ? options!.actorRole! : 'SYSTEM',
      initiatorType: isAutoTimeout ? 'AUTO_TIMEOUT' : isLinkedCustomer ? 'CUSTOMER' : 'ADMIN_AT_CUSTOMER_REQUEST',
      customerRequested: isLinkedCustomer,
      reason: options?.reason?.trim() || (isAutoTimeout ? 'Auto-timeout expired' : 'Ring stopped'),
      commandId: cmd.commandId,
      timestamp: this.clock.nowIso(),
    });
    return { record: { ...rec }, command: cmd };
  }

  expireTimedOutRings(): SignedDeviceCommand[] {
    const nowIso = this.clock.nowIso();
    const issued: SignedDeviceCommand[] = [];
    for (const rec of this.records.values()) {
      if (rec.ringAutoStopAt && nowIso >= rec.ringAutoStopAt) {
        issued.push(this.stopRing(rec.agreementId, 'auto-timeout').command);
      }
    }
    return issued;
  }

  // --- Consent-gated Location (short retention) & Notify-Only Relocation Alerts ---
  setLocationConsent(agreementId: string, customerUid: string, granted: boolean): DeviceControlRecord {
    const rec = this.getRecordOrThrow(agreementId);
    if (rec.customerUid !== customerUid) {
      throw new DomainError('permission-denied', 'Only the linked customer can manage location consent');
    }
    rec.locationConsentCaptured = granted;
    if (!granted) {
      rec.activeRestrictions = rec.activeRestrictions.filter((r) => r !== 'LOCATION_TRACKING');
    }
    return { ...rec };
  }

  recordLocationUpdate(input: {
    agreementId: string;
    latitude: number;
    longitude: number;
    accuracyMeters: number;
    visibleNotificationActive: boolean;
  }): { sample: LocationSample; relocationAlert: AdminAlertRecord | null } {
    const rec = this.getRecordOrThrow(input.agreementId);
    if (!isFeatureEnabled('location', this.config)) {
      throw new DomainError('failed-precondition', 'Location feature flag is disabled');
    }
    if (!rec.locationConsentCaptured) {
      throw new DomainError('failed-precondition', 'Explicit location consent is mandatory');
    }
    if (!input.visibleNotificationActive) {
      throw new DomainError('failed-precondition', 'Hidden tracking forbidden: visible notification required');
    }
    const now = this.clock.now();
    const sample: LocationSample = {
      sampleId: this.nextId('loc'),
      agreementId: rec.agreementId,
      deviceId: rec.deviceId,
      latitude: input.latitude,
      longitude: input.longitude,
      accuracyMeters: input.accuracyMeters,
      capturedAt: now.toISOString(),
      expiresAt: new Date(
        now.getTime() + this.config.policy.locationRetentionHours * 3600_000
      ).toISOString(),
      consentCaptured: true,
      visibleNotificationActive: true,
    };
    this.locationSamples.push(sample);
    if (!rec.activeRestrictions.includes('LOCATION_TRACKING')) {
      rec.activeRestrictions.push('LOCATION_TRACKING');
    }

    let relocationAlert: AdminAlertRecord | null = null;
    const anchor = this.anchorLocations.get(rec.agreementId);
    if (!anchor) {
      this.anchorLocations.set(rec.agreementId, {
        latitude: input.latitude,
        longitude: input.longitude,
      });
    } else if (isFeatureEnabled('relocationAlert', this.config)) {
      const dist = haversineDistanceMeters(
        anchor.latitude,
        anchor.longitude,
        input.latitude,
        input.longitude
      );
      if (dist >= this.config.policy.relocationThresholdMeters) {
        relocationAlert = {
          alertId: this.nextId('alt'),
          agreementId: rec.agreementId,
          deviceId: rec.deviceId,
          type: 'RELOCATION_ALERT',
          message: `Device relocated ~${Math.round(dist)}m from registered location (notify only — no auto-lock).`,
          distanceMeters: Math.round(dist),
          autoLockTriggered: false,
          createdAt: now.toISOString(),
        };
        this.adminAlerts.push(relocationAlert);
      }
    }
    return { sample, relocationAlert };
  }

  pruneExpiredLocations(): number {
    const nowIso = this.clock.nowIso();
    let removed = 0;
    for (let i = this.locationSamples.length - 1; i >= 0; i--) {
      if (this.locationSamples[i].expiresAt <= nowIso) {
        this.locationSamples.splice(i, 1);
        removed += 1;
      }
    }
    return removed;
  }

  // --- Factory Reset Block (only where authority exists) ---
  applyFactoryResetBlock(input: {
    agreementId: string;
    actorUid: string;
    actorRole: StaffRole;
  }): { record: DeviceControlRecord; command: SignedDeviceCommand } {
    this.requireStaffRole(input.actorRole, ALLOWED_RESTRICTION_APPROVERS, 'apply factory reset block');
    const rec = this.getRecordOrThrow(input.agreementId);
    this.ensureNotReleased(rec, 'apply factory reset block');
    if (!isFeatureEnabled('factoryResetBlock', this.config)) {
      throw new DomainError('failed-precondition', 'Factory reset block flag is disabled');
    }
    if (
      rec.authorityMode !== 'DEVICE_OWNER_TEST' &&
      rec.authorityMode !== 'AUTHORIZED_OEM_FINANCING'
    ) {
      throw new DomainError(
        'failed-precondition',
        `Factory reset block unavailable under authority mode ${rec.authorityMode}`
      );
    }
    const cmd = this.issueSignedCommand({
      rec,
      action: 'BLOCK_FACTORY_RESET',
      issuerUid: input.actorUid,
    });
    if (!rec.activeRestrictions.includes('FACTORY_RESET_BLOCK')) {
      rec.activeRestrictions.push('FACTORY_RESET_BLOCK');
    }
    return { record: { ...rec }, command: cmd };
  }

  // --- Permanent Release + Offline Release Token ---
  initiateRelease(input: {
    agreementId: string;
    actorUid: string;
    actorRole: StaffRole;
    reason: string;
  }): { record: DeviceControlRecord; command: SignedDeviceCommand; offlineToken: OfflineReleaseToken } {
    this.requireStaffRole(input.actorRole, ALLOWED_UNLOCK_RELEASE_ROLES, 'release device');
    const rec = this.getRecordOrThrow(input.agreementId);

    // Cancel all pending non-release commands immediately
    for (const cmd of this.commands.values()) {
      if (cmd.agreementId === rec.agreementId && cmd.status === 'PENDING' && cmd.action !== 'RELEASE') {
        cmd.status = 'CANCELLED';
      }
    }
    const cmd = this.issueSignedCommand({ rec, action: 'RELEASE', issuerUid: input.actorUid });
    const now = this.clock.now();
    const unsignedToken = {
      tokenId: this.nextId('off'),
      agreementId: rec.agreementId,
      deviceId: rec.deviceId,
      action: 'RELEASE' as const,
      issuedAt: now.toISOString(),
      expiresAt: new Date(
        now.getTime() + this.config.policy.offlineReleaseTokenExpiryHours * 3600_000
      ).toISOString(),
      nonce: randomBytes(12).toString('hex'),
      keyId: this.keyId,
    };
    const offlineToken: OfflineReleaseToken = {
      ...unsignedToken,
      signature: ecdsaSignPayload(this.privateKeyPem, canonicalOfflineTokenPayload(unsignedToken)),
      redeemedAt: null,
    };
    this.offlineTokens.set(offlineToken.tokenId, offlineToken);

    rec.activeRestrictions = [];
    rec.ringAutoStopAt = null;
    rec.locationConsentCaptured = false;
    if (rec.state !== 'RELEASED') {
      this.logTransition(rec, rec.state, 'RELEASE_PENDING', input.reason, input.actorUid, null, cmd.commandId);
    }
    return { record: { ...rec }, command: cmd, offlineToken: { ...offlineToken } };
  }

  retryReleaseUntilConfirmed(agreementId: string, actorUid: string): SignedDeviceCommand {
    const rec = this.getRecordOrThrow(agreementId);
    if (rec.state !== 'RELEASE_PENDING') {
      throw new DomainError('failed-precondition', `Agreement is ${rec.state}, not RELEASE_PENDING`);
    }
    const cmd = this.issueSignedCommand({ rec, action: 'RELEASE', issuerUid: actorUid });
    this.adminAlerts.push({
      alertId: this.nextId('alt'),
      agreementId: rec.agreementId,
      deviceId: rec.deviceId,
      type: 'RELEASE_RETRY_PENDING',
      message: `Retrying permanent release command ${cmd.commandId} awaiting device confirmation.`,
      distanceMeters: null,
      autoLockTriggered: false,
      createdAt: this.clock.nowIso(),
    });
    return cmd;
  }

  confirmDeviceRelease(agreementId: string, commandId: string): DeviceControlRecord {
    const rec = this.getRecordOrThrow(agreementId);
    const cmd = this.commands.get(commandId);
    if (!cmd || cmd.agreementId !== agreementId || cmd.action !== 'RELEASE') {
      throw new DomainError('not-found', `Release command not found: ${commandId}`);
    }
    cmd.status = 'EXECUTED';
    cmd.executedAt = this.clock.nowIso();
    rec.activeRestrictions = [];
    rec.isPermanentlyReleased = true;
    rec.releasedAt = this.clock.nowIso();
    rec.restoreConfirmedAt = this.clock.nowIso();
    if (rec.state !== 'RELEASED') {
      this.logTransition(
        rec,
        rec.state,
        'RELEASED',
        'Device confirmed permanent release and management relinquish',
        rec.deviceId,
        null,
        cmd.commandId
      );
    }
    return { ...rec };
  }

  redeemOfflineReleaseToken(
    deviceId: string,
    token: OfflineReleaseToken,
    overrideKeyRing?: PublicKeyRing
  ): DeviceControlRecord {
    if (token.deviceId !== deviceId) {
      throw new DomainError('permission-denied', 'Offline release token does not match this device');
    }
    if (this.clock.now().toISOString() > token.expiresAt) {
      throw new DomainError('failed-precondition', 'Offline release token expired');
    }
    if (this.replayStore.hasOfflineToken(token.tokenId, token.nonce)) {
      throw new DomainError('already-exists', 'Offline release token already used (replay blocked)');
    }
    const ring = overrideKeyRing ?? this.publicKeyRing;
    const pubKey = ring.getPublicKey(token.keyId);
    if (!pubKey) {
      throw new DomainError('permission-denied', 'KEY_MISSING_OR_UNKNOWN: public key not configured or retired');
    }
    const ok = verifyEcdsaSignature(
      pubKey,
      canonicalOfflineTokenPayload(token),
      token.signature
    );
    if (!ok) {
      throw new DomainError('permission-denied', 'Invalid offline release token signature');
    }
    this.replayStore.recordOfflineToken(token.tokenId, token.nonce);
    const stored = this.offlineTokens.get(token.tokenId);
    if (stored) stored.redeemedAt = this.clock.nowIso();

    const rec = this.getRecordOrThrow(token.agreementId);
    rec.activeRestrictions = [];
    rec.ringAutoStopAt = null;
    rec.locationConsentCaptured = false;
    rec.isPermanentlyReleased = true;
    rec.releasedAt = this.clock.nowIso();
    rec.restoreConfirmedAt = this.clock.nowIso();
    if (rec.state !== 'RELEASED') {
      this.logTransition(
        rec,
        rec.state,
        'RELEASED',
        'Permanent release executed via verified offline signed token',
        deviceId,
        null,
        null
      );
    }
    return { ...rec };
  }

  // --- Signed command verification & delivery (supports reboot/offline replay protection) ---
  verifyAndDeliverCommand(
    deviceId: string,
    cmd: SignedDeviceCommand,
    provider: DeviceControlProviderAdapter,
    overrideKeyRing?: PublicKeyRing
  ): { accepted: boolean; reason?: string } {
    if (cmd.deviceId !== deviceId) {
      return { accepted: false, reason: 'WRONG_DEVICE' };
    }
    if (this.replayStore.hasCommand(cmd.commandId, cmd.nonce)) {
      return { accepted: false, reason: 'REPLAY_DETECTED' };
    }
    if (this.clock.now().toISOString() > cmd.expiresAt) {
      cmd.status = 'EXPIRED';
      return { accepted: false, reason: 'COMMAND_EXPIRED' };
    }
    const ring = overrideKeyRing ?? this.publicKeyRing;
    const pubKey = ring.getPublicKey(cmd.keyId);
    if (!pubKey) {
      return { accepted: false, reason: 'KEY_MISSING_OR_UNKNOWN' };
    }
    const sigOk = verifyEcdsaSignature(pubKey, canonicalCommandPayload(cmd), cmd.signature);
    if (!sigOk) {
      return { accepted: false, reason: 'INVALID_SIGNATURE' };
    }
    const rec = this.records.get(cmd.agreementId);
    if (rec?.isPermanentlyReleased && !UNBLOCKABLE_SAFETY_ACTIONS.has(cmd.action)) {
      cmd.status = 'CANCELLED';
      return { accepted: false, reason: 'ALREADY_RELEASED' };
    }
    if (!isCommandActionPermittedByFlags(cmd.action, this.config)) {
      cmd.status = 'CANCELLED';
      return { accepted: false, reason: 'FLAG_DISABLED' };
    }

    cmd.attempts += 1;
    const outcome = provider.applyCommand(cmd);
    if (!outcome.ok) {
      cmd.status = 'FAILED';
      cmd.lastError = outcome.error ?? 'Provider failure';
      return { accepted: false, reason: 'PROVIDER_FAILED' };
    }
    this.replayStore.recordCommand(cmd.commandId, cmd.nonce);
    cmd.status = 'EXECUTED';
    cmd.executedAt = this.clock.nowIso();
    return { accepted: true };
  }

  // --- Device Health ---
  recordDeviceHealth(snapshot: Omit<DeviceHealthSnapshot, 'lastSeenAt'>): DeviceHealthSnapshot {
    const rec = this.getRecordOrThrow(snapshot.agreementId);
    const full: DeviceHealthSnapshot = {
      ...snapshot,
      lastSeenAt: this.clock.nowIso(),
      activeRestrictions: [...rec.activeRestrictions],
      providerMode: this.config.providerMode,
    };
    this.healthSnapshots.set(snapshot.agreementId, full);
    return { ...full };
  }

  // --- Read helpers ---
  getRecord(agreementId: string): DeviceControlRecord | null {
    const rec = this.records.get(agreementId);
    return rec ? { ...rec, activeRestrictions: [...rec.activeRestrictions] } : null;
  }

  getTransitionLogs(agreementId: string): StateTransitionLog[] {
    return this.transitionLogs.filter((l) => l.agreementId === agreementId);
  }

  getNotices(agreementId: string): NoticeRecord[] {
    return this.notices.filter((n) => n.agreementId === agreementId);
  }

  getAlerts(agreementId: string): AdminAlertRecord[] {
    return this.adminAlerts.filter((a) => a.agreementId === agreementId);
  }

  getLocationSamples(agreementId: string): LocationSample[] {
    return this.locationSamples.filter((s) => s.agreementId === agreementId);
  }

  getDeviceHealth(agreementId: string): DeviceHealthSnapshot | null {
    return this.healthSnapshots.get(agreementId) ?? null;
  }

  getCommands(agreementId: string): SignedDeviceCommand[] {
    return [...this.commands.values()].filter((c) => c.agreementId === agreementId);
  }

  getPendingApprovals(agreementId: string): FullRestrictionApproval[] {
    return [...this.approvals.values()].filter(
      (a) => a.agreementId === agreementId && a.status === 'PENDING'
    );
  }

  getRingLogs(agreementId: string): RingAuditLog[] {
    return this.ringLogs.filter((l) => l.agreementId === agreementId);
  }
}

export function assertCustomerMatches(auth: AuthContext | null, customerUid: string | null): void {
  if (!auth) throw new DomainError('unauthenticated', 'Authentication required');
  if (!customerUid || auth.uid !== customerUid) {
    throw new DomainError('permission-denied', 'Customer account mismatch');
  }
}
