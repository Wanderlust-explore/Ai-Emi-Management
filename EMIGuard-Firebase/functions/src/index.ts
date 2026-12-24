import * as admin from 'firebase-admin';
import { getFirestore } from 'firebase-admin/firestore';
import { onCall, HttpsError, CallableRequest, CallableOptions } from 'firebase-functions/v2/https';
import { setGlobalOptions } from 'firebase-functions/v2';
import {
  assertVerifiedAuth,
  EmiGuardBackendService,
  DataStore,
  DocData,
  TxContext,
} from './services';
import { AuthContext, DomainError } from './types';
import { calculateEmiSchedule } from './emiEngine';
import { DeviceControlBackendService } from './deviceControlService';

const firebaseApp = admin.apps.length > 0 ? admin.app() : admin.initializeApp();

// Cost-control: bounded default concurrency & region near Indian users (asia-south1)
setGlobalOptions({
  region: 'asia-south1',
  maxInstances: 10,
  memory: '256MiB',
  timeoutSeconds: 30,
});

/**
 * Determines App Check enforcement safely per environment.
 * NEVER permits hardcoded debug tokens or production bypass env vars.
 * Only the official Firebase Functions Emulator runtime disables strict token verification.
 */
export function shouldEnforceAppCheck(env: NodeJS.ProcessEnv = process.env): boolean {
  const isOfficialEmulator =
    env.FUNCTIONS_EMULATOR === 'true' && Boolean(env.FIRESTORE_EMULATOR_HOST);
  return !isOfficialEmulator;
}

const CALLABLE_SECURITY_OPTIONS: CallableOptions = {
  enforceAppCheck: shouldEnforceAppCheck(),
  consumeAppCheckToken: false,
};

// Support named Enterprise Firestore databases (set FIRESTORE_DATABASE_ID in Functions env).
const configuredDatabaseId = process.env.FIRESTORE_DATABASE_ID?.trim();
const firestoreDb =
  configuredDatabaseId && configuredDatabaseId !== '(default)'
    ? getFirestore(firebaseApp, configuredDatabaseId)
    : getFirestore(firebaseApp);
function getStorageBucket() {
  return admin.storage().bucket();
}

const adminStore: DataStore = {
  nowIso: () => new Date().toISOString(),
  generateId: (prefix: string) => `${prefix}_${firestoreDb.collection('_ids').doc().id}`,
  async runTransaction<T>(fn: (tx: TxContext) => Promise<T>): Promise<T> {
    return firestoreDb.runTransaction(async (fTx) => {
      const ctx: TxContext = {
        async get(path: string): Promise<DocData | null> {
          const snap = await fTx.get(firestoreDb.doc(path));
          return snap.exists ? (snap.data() as DocData) : null;
        },
        async list(collectionPath: string): Promise<Array<{ id: string; data: DocData }>> {
          const snap = await fTx.get(firestoreDb.collection(collectionPath).limit(200));
          return snap.docs.map((d) => ({ id: d.id, data: d.data() as DocData }));
        },
        async queryByField(
          collectionPath: string,
          field: string,
          value: string | number | boolean,
          limitCount = 100
        ): Promise<Array<{ id: string; data: DocData }>> {
          const safeLimit = Math.min(Math.max(limitCount, 1), 200);
          const snap = await fTx.get(
            firestoreDb.collection(collectionPath).where(field, '==', value).limit(safeLimit)
          );
          return snap.docs.map((d) => ({ id: d.id, data: d.data() as DocData }));
        },
        set(path: string, data: DocData): void {
          fTx.set(firestoreDb.doc(path), data);
        },
        update(path: string, partial: DocData): void {
          fTx.update(firestoreDb.doc(path), partial);
        },
        delete(path: string): void {
          fTx.delete(firestoreDb.doc(path));
        },
      };
      return fn(ctx);
    });
  },
};

const service = new EmiGuardBackendService(adminStore);
const controlService = new DeviceControlBackendService(adminStore);

function toAuth(req: CallableRequest<unknown>): AuthContext | null {
  if (!req.auth) return null;
  return {
    uid: req.auth.uid,
    emailVerified: Boolean(req.auth.token.email_verified),
    phoneNumber:
      typeof req.auth.token.phone_number === 'string' ? req.auth.token.phone_number : null,
    email: typeof req.auth.token.email === 'string' ? req.auth.token.email : null,
    displayName: typeof req.auth.token.name === 'string' ? req.auth.token.name : null,
  };
}

function handleError(err: unknown): never {
  if (err instanceof DomainError) {
    throw new HttpsError(err.code, err.message);
  }
  console.error('Unhandled Cloud Function error:', err);
  throw new HttpsError('internal', 'Unexpected server error');
}

function assertObjectPayload(data: unknown): Record<string, unknown> {
  if (!data || typeof data !== 'object' || Array.isArray(data)) {
    throw new DomainError('invalid-argument', 'Request payload must be a JSON object');
  }
  return data as Record<string, unknown>;
}

/**
 * Authenticated EMI preview endpoint (protects against unauthenticated abuse).
 */
export const previewEmiSchedule = onCall(CALLABLE_SECURITY_OPTIONS, async (req) => {
  try {
    assertVerifiedAuth(toAuth(req));
    const payload = assertObjectPayload(req.data);
    return calculateEmiSchedule(payload as unknown as Parameters<typeof calculateEmiSchedule>[0]);
  } catch (err) {
    handleError(err);
  }
});

export const createOrganization = onCall(CALLABLE_SECURITY_OPTIONS, async (req) => {
  try {
    return await service.createOrganization(
      toAuth(req),
      assertObjectPayload(req.data) as Parameters<typeof service.createOrganization>[1]
    );
  } catch (err) {
    handleError(err);
  }
});

export const createBranch = onCall(CALLABLE_SECURITY_OPTIONS, async (req) => {
  try {
    return await service.createBranch(
      toAuth(req),
      assertObjectPayload(req.data) as Parameters<typeof service.createBranch>[1]
    );
  } catch (err) {
    handleError(err);
  }
});

export const inviteOrUpdateStaff = onCall(CALLABLE_SECURITY_OPTIONS, async (req) => {
  try {
    return await service.inviteOrUpdateStaff(
      toAuth(req),
      assertObjectPayload(req.data) as Parameters<typeof service.inviteOrUpdateStaff>[1]
    );
  } catch (err) {
    handleError(err);
  }
});

export const getOnboardingStatus = onCall(CALLABLE_SECURITY_OPTIONS, async (req) => {
  try {
    return await service.getOnboardingStatus(toAuth(req));
  } catch (err) {
    handleError(err);
  }
});

export const createStaffInvitation = onCall(CALLABLE_SECURITY_OPTIONS, async (req) => {
  try {
    return await service.createStaffInvitation(
      toAuth(req),
      assertObjectPayload(req.data) as Parameters<typeof service.createStaffInvitation>[1]
    );
  } catch (err) {
    handleError(err);
  }
});

export const revokeStaffInvitation = onCall(CALLABLE_SECURITY_OPTIONS, async (req) => {
  try {
    await service.revokeStaffInvitation(
      toAuth(req),
      assertObjectPayload(req.data) as Parameters<typeof service.revokeStaffInvitation>[1]
    );
    return { ok: true };
  } catch (err) {
    handleError(err);
  }
});

export const acceptStaffInvitation = onCall(CALLABLE_SECURITY_OPTIONS, async (req) => {
  try {
    return await service.acceptStaffInvitation(
      toAuth(req),
      assertObjectPayload(req.data) as Parameters<typeof service.acceptStaffInvitation>[1]
    );
  } catch (err) {
    handleError(err);
  }
});

export const validateStaffSession = onCall(CALLABLE_SECURITY_OPTIONS, async (req) => {
  try {
    return await service.validateStaffSession(
      toAuth(req),
      assertObjectPayload(req.data) as Parameters<typeof service.validateStaffSession>[1]
    );
  } catch (err) {
    handleError(err);
  }
});

export const createCustomer = onCall(CALLABLE_SECURITY_OPTIONS, async (req) => {
  try {
    return await service.createCustomer(
      toAuth(req),
      assertObjectPayload(req.data) as Parameters<typeof service.createCustomer>[1]
    );
  } catch (err) {
    handleError(err);
  }
});

export const addGuarantor = onCall(CALLABLE_SECURITY_OPTIONS, async (req) => {
  try {
    return await service.addGuarantor(
      toAuth(req),
      assertObjectPayload(req.data) as Parameters<typeof service.addGuarantor>[1]
    );
  } catch (err) {
    handleError(err);
  }
});

export const registerCustomerDocument = onCall(CALLABLE_SECURITY_OPTIONS, async (req) => {
  try {
    return await service.registerCustomerDocument(
      toAuth(req),
      assertObjectPayload(req.data) as Parameters<typeof service.registerCustomerDocument>[1]
    );
  } catch (err) {
    handleError(err);
  }
});

export const registerProductAndDevice = onCall(CALLABLE_SECURITY_OPTIONS, async (req) => {
  try {
    return await service.registerProductAndDevice(
      toAuth(req),
      assertObjectPayload(req.data) as Parameters<typeof service.registerProductAndDevice>[1]
    );
  } catch (err) {
    handleError(err);
  }
});

export const createSaleAtomic = onCall(CALLABLE_SECURITY_OPTIONS, async (req) => {
  try {
    return await service.createSaleAtomic(
      toAuth(req),
      assertObjectPayload(req.data) as Parameters<typeof service.createSaleAtomic>[1]
    );
  } catch (err) {
    handleError(err);
  }
});

export const createCustomerInvitation = onCall(CALLABLE_SECURITY_OPTIONS, async (req) => {
  try {
    return await service.createCustomerInvitation(
      toAuth(req),
      assertObjectPayload(req.data) as Parameters<typeof service.createCustomerInvitation>[1]
    );
  } catch (err) {
    handleError(err);
  }
});

export const revokeCustomerInvitation = onCall(CALLABLE_SECURITY_OPTIONS, async (req) => {
  try {
    await service.revokeCustomerInvitation(
      toAuth(req),
      assertObjectPayload(req.data) as Parameters<typeof service.revokeCustomerInvitation>[1]
    );
    return { ok: true };
  } catch (err) {
    handleError(err);
  }
});

export const redeemCustomerInvitation = onCall(CALLABLE_SECURITY_OPTIONS, async (req) => {
  try {
    return await service.redeemCustomerInvitation(
      toAuth(req),
      assertObjectPayload(req.data) as Parameters<typeof service.redeemCustomerInvitation>[1]
    );
  } catch (err) {
    handleError(err);
  }
});

export const recordPayment = onCall(CALLABLE_SECURITY_OPTIONS, async (req) => {
  try {
    return await service.recordPayment(
      toAuth(req),
      assertObjectPayload(req.data) as Parameters<typeof service.recordPayment>[1]
    );
  } catch (err) {
    handleError(err);
  }
});

export const reversePayment = onCall(CALLABLE_SECURITY_OPTIONS, async (req) => {
  try {
    return await service.reversePayment(
      toAuth(req),
      assertObjectPayload(req.data) as Parameters<typeof service.reversePayment>[1]
    );
  } catch (err) {
    handleError(err);
  }
});

export const createOrResolveDispute = onCall(CALLABLE_SECURITY_OPTIONS, async (req) => {
  try {
    return await service.createOrResolveDispute(
      toAuth(req),
      assertObjectPayload(req.data) as Parameters<typeof service.createOrResolveDispute>[1]
    );
  } catch (err) {
    handleError(err);
  }
});

export const generateFinancialDocument = onCall(CALLABLE_SECURITY_OPTIONS, async (req) => {
  try {
    const result = await service.generateDocumentPdf(
      toAuth(req),
      assertObjectPayload(req.data) as Parameters<typeof service.generateDocumentPdf>[1]
    );
    await getStorageBucket().file(result.storagePath).save(result.pdfBuffer, {
      contentType: 'application/pdf',
      resumable: false,
      metadata: {
        cacheControl: 'private, max-age=0, no-store',
      },
    });
    return {
      fileName: result.fileName,
      storagePath: result.storagePath,
      sizeBytes: result.pdfBuffer.byteLength,
    };
  } catch (err) {
    handleError(err);
  }
});

export const saveNotificationPreferences = onCall(CALLABLE_SECURITY_OPTIONS, async (req) => {
  try {
    return await service.saveNotificationPreferences(
      toAuth(req),
      assertObjectPayload(req.data) as Parameters<typeof service.saveNotificationPreferences>[1]
    );
  } catch (err) {
    handleError(err);
  }
});

export const upsertCompatibilityEntry = onCall(CALLABLE_SECURITY_OPTIONS, async (req) => {
  try {
    return await service.upsertCompatibilityEntry(
      toAuth(req),
      assertObjectPayload(req.data) as unknown as Parameters<typeof service.upsertCompatibilityEntry>[1]
    );
  } catch (err) {
    handleError(err);
  }
});

export const evaluateDeviceCompatibility = onCall(CALLABLE_SECURITY_OPTIONS, async (req) => {
  try {
    return await service.evaluateDeviceCompatibility(
      toAuth(req),
      assertObjectPayload(req.data) as Parameters<typeof service.evaluateDeviceCompatibility>[1]
    );
  } catch (err) {
    handleError(err);
  }
});

// =========================================================================
// Web Admin Device-Financing Control Callables (browser never writes state)
// =========================================================================

export const getControlDashboard = onCall(CALLABLE_SECURITY_OPTIONS, async (req) => {
  try {
    return await controlService.getControlDashboard(
      toAuth(req),
      assertObjectPayload(req.data) as Parameters<typeof controlService.getControlDashboard>[1]
    );
  } catch (err) {
    handleError(err);
  }
});

export const listControlAgreements = onCall(CALLABLE_SECURITY_OPTIONS, async (req) => {
  try {
    return await controlService.listControlAgreements(
      toAuth(req),
      assertObjectPayload(req.data) as Parameters<typeof controlService.listControlAgreements>[1]
    );
  } catch (err) {
    handleError(err);
  }
});

export const getControlAgreementDetail = onCall(CALLABLE_SECURITY_OPTIONS, async (req) => {
  try {
    return await controlService.getControlAgreementDetail(
      toAuth(req),
      assertObjectPayload(req.data) as Parameters<typeof controlService.getControlAgreementDetail>[1]
    );
  } catch (err) {
    handleError(err);
  }
});

export const listDeviceHealth = onCall(CALLABLE_SECURITY_OPTIONS, async (req) => {
  try {
    return await controlService.listDeviceHealth(
      toAuth(req),
      assertObjectPayload(req.data) as Parameters<typeof controlService.listDeviceHealth>[1]
    );
  } catch (err) {
    handleError(err);
  }
});

export const listApprovals = onCall(CALLABLE_SECURITY_OPTIONS, async (req) => {
  try {
    return await controlService.listApprovals(
      toAuth(req),
      assertObjectPayload(req.data) as Parameters<typeof controlService.listApprovals>[1]
    );
  } catch (err) {
    handleError(err);
  }
});

export const listDisputesAdmin = onCall(CALLABLE_SECURITY_OPTIONS, async (req) => {
  try {
    return await controlService.listDisputesAdmin(
      toAuth(req),
      assertObjectPayload(req.data) as Parameters<typeof controlService.listDisputesAdmin>[1]
    );
  } catch (err) {
    handleError(err);
  }
});

export const viewLocationAndAlerts = onCall(CALLABLE_SECURITY_OPTIONS, async (req) => {
  try {
    return await controlService.viewLocationAndAlerts(
      toAuth(req),
      assertObjectPayload(req.data) as Parameters<typeof controlService.viewLocationAndAlerts>[1]
    );
  } catch (err) {
    handleError(err);
  }
});

export const listRestorationTimers = onCall(CALLABLE_SECURITY_OPTIONS, async (req) => {
  try {
    return await controlService.listRestorationTimers(
      toAuth(req),
      assertObjectPayload(req.data) as Parameters<typeof controlService.listRestorationTimers>[1]
    );
  } catch (err) {
    handleError(err);
  }
});

export const listAuditLogs = onCall(CALLABLE_SECURITY_OPTIONS, async (req) => {
  try {
    return await controlService.listAuditLogs(
      toAuth(req),
      assertObjectPayload(req.data) as Parameters<typeof controlService.listAuditLogs>[1]
    );
  } catch (err) {
    handleError(err);
  }
});

export const getControlSettings = onCall(CALLABLE_SECURITY_OPTIONS, async (req) => {
  try {
    return await controlService.getControlSettings(
      toAuth(req),
      assertObjectPayload(req.data) as Parameters<typeof controlService.getControlSettings>[1]
    );
  } catch (err) {
    handleError(err);
  }
});

export const sendControlNotice = onCall(CALLABLE_SECURITY_OPTIONS, async (req) => {
  try {
    return await controlService.sendControlNotice(
      toAuth(req),
      assertObjectPayload(req.data) as Parameters<typeof controlService.sendControlNotice>[1]
    );
  } catch (err) {
    handleError(err);
  }
});

export const requestFullRestriction = onCall(CALLABLE_SECURITY_OPTIONS, async (req) => {
  try {
    return await controlService.requestFullRestriction(
      toAuth(req),
      assertObjectPayload(req.data) as Parameters<typeof controlService.requestFullRestriction>[1]
    );
  } catch (err) {
    handleError(err);
  }
});

export const reviewFullRestrictionApproval = onCall(CALLABLE_SECURITY_OPTIONS, async (req) => {
  try {
    return await controlService.reviewFullRestrictionApproval(
      toAuth(req),
      assertObjectPayload(req.data) as Parameters<typeof controlService.reviewFullRestrictionApproval>[1]
    );
  } catch (err) {
    handleError(err);
  }
});

export const issueProtectiveCommand = onCall(CALLABLE_SECURITY_OPTIONS, async (req) => {
  try {
    return await controlService.issueProtectiveCommand(
      toAuth(req),
      assertObjectPayload(req.data) as Parameters<typeof controlService.issueProtectiveCommand>[1]
    );
  } catch (err) {
    handleError(err);
  }
});

export const issueOfflineReleaseCode = onCall(CALLABLE_SECURITY_OPTIONS, async (req) => {
  try {
    return await controlService.issueOfflineReleaseCode(
      toAuth(req),
      assertObjectPayload(req.data) as Parameters<typeof controlService.issueOfflineReleaseCode>[1]
    );
  } catch (err) {
    handleError(err);
  }
});

export const confirmDeviceCommandExecution = onCall(CALLABLE_SECURITY_OPTIONS, async (req) => {
  try {
    return await controlService.confirmDeviceCommandExecution(
      toAuth(req),
      assertObjectPayload(req.data) as Parameters<typeof controlService.confirmDeviceCommandExecution>[1]
    );
  } catch (err) {
    handleError(err);
  }
});

export const updateControlDisputeState = onCall(CALLABLE_SECURITY_OPTIONS, async (req) => {
  try {
    return await controlService.updateControlDisputeState(
      toAuth(req),
      assertObjectPayload(req.data) as Parameters<typeof controlService.updateControlDisputeState>[1]
    );
  } catch (err) {
    handleError(err);
  }
});
