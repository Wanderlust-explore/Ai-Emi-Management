import * as admin from 'firebase-admin';
import { onCall, HttpsError, CallableRequest } from 'firebase-functions/v2/https';
import { setGlobalOptions } from 'firebase-functions/v2';
import { EmiGuardBackendService, DataStore, DocData, TxContext } from './services';
import { AuthContext, DomainError } from './types';
import { calculateEmiSchedule } from './emiEngine';

admin.initializeApp();

// Cost-control: bounded default concurrency & region near Indian users (asia-south1)
setGlobalOptions({
  region: 'asia-south1',
  maxInstances: 10,
  memory: '256MiB',
  timeoutSeconds: 30,
});

const firestoreDb = admin.firestore();
const storageBucket = admin.storage().bucket();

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

function toAuth(req: CallableRequest<unknown>): AuthContext | null {
  if (!req.auth) return null;
  return {
    uid: req.auth.uid,
    emailVerified: Boolean(req.auth.token.email_verified),
    phoneNumber:
      typeof req.auth.token.phone_number === 'string' ? req.auth.token.phone_number : null,
  };
}

function handleError(err: unknown): never {
  if (err instanceof DomainError) {
    throw new HttpsError(err.code, err.message);
  }
  throw new HttpsError('internal', 'Unexpected server error');
}

export const previewEmiSchedule = onCall(async (req) => {
  try {
    return calculateEmiSchedule(req.data);
  } catch (err) {
    handleError(err);
  }
});

export const createOrganization = onCall(async (req) => {
  try {
    return await service.createOrganization(toAuth(req), req.data);
  } catch (err) {
    handleError(err);
  }
});

export const inviteOrUpdateStaff = onCall(async (req) => {
  try {
    return await service.inviteOrUpdateStaff(toAuth(req), req.data);
  } catch (err) {
    handleError(err);
  }
});

export const createCustomer = onCall(async (req) => {
  try {
    return await service.createCustomer(toAuth(req), req.data);
  } catch (err) {
    handleError(err);
  }
});

export const registerProductAndDevice = onCall(async (req) => {
  try {
    return await service.registerProductAndDevice(toAuth(req), req.data);
  } catch (err) {
    handleError(err);
  }
});

export const createSaleAtomic = onCall(async (req) => {
  try {
    return await service.createSaleAtomic(toAuth(req), req.data);
  } catch (err) {
    handleError(err);
  }
});

export const createCustomerInvitation = onCall(async (req) => {
  try {
    return await service.createCustomerInvitation(toAuth(req), req.data);
  } catch (err) {
    handleError(err);
  }
});

export const revokeCustomerInvitation = onCall(async (req) => {
  try {
    await service.revokeCustomerInvitation(toAuth(req), req.data);
    return { ok: true };
  } catch (err) {
    handleError(err);
  }
});

export const redeemCustomerInvitation = onCall(async (req) => {
  try {
    return await service.redeemCustomerInvitation(toAuth(req), req.data);
  } catch (err) {
    handleError(err);
  }
});

export const recordPayment = onCall(async (req) => {
  try {
    return await service.recordPayment(toAuth(req), req.data);
  } catch (err) {
    handleError(err);
  }
});

export const reversePayment = onCall(async (req) => {
  try {
    return await service.reversePayment(toAuth(req), req.data);
  } catch (err) {
    handleError(err);
  }
});

export const createOrResolveDispute = onCall(async (req) => {
  try {
    return await service.createOrResolveDispute(toAuth(req), req.data);
  } catch (err) {
    handleError(err);
  }
});

export const generateFinancialDocument = onCall(async (req) => {
  try {
    const result = await service.generateDocumentPdf(toAuth(req), req.data);
    const agreement = await firestoreDb
      .doc(`organizations/${req.data.organizationId}/agreements/${req.data.agreementId}`)
      .get();
    const customerId = agreement.get('customerId') as string;
    const storagePath = `organizations/${req.data.organizationId}/customers/${customerId}/documents/${result.fileName}`;
    await storageBucket.file(storagePath).save(result.pdfBuffer, {
      contentType: 'application/pdf',
      resumable: false,
      metadata: {
        cacheControl: 'private, max-age=0, no-store',
      },
    });
    return {
      fileName: result.fileName,
      storagePath,
      sizeBytes: result.pdfBuffer.byteLength,
    };
  } catch (err) {
    handleError(err);
  }
});

export const upsertCompatibilityEntry = onCall(async (req) => {
  try {
    return await service.upsertCompatibilityEntry(toAuth(req), req.data);
  } catch (err) {
    handleError(err);
  }
});

export const evaluateDeviceCompatibility = onCall(async (req) => {
  try {
    return await service.evaluateDeviceCompatibility(toAuth(req), req.data);
  } catch (err) {
    handleError(err);
  }
});
