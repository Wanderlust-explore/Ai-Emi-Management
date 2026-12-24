import { FirebaseApp, getApps, initializeApp } from 'firebase/app';
import { AppCheck, ReCaptchaEnterpriseProvider, initializeAppCheck } from 'firebase/app-check';
import { Auth, connectAuthEmulator, getAuth } from 'firebase/auth';
import {
  Firestore,
  connectFirestoreEmulator,
  doc,
  getDocFromServer,
  getFirestore,
} from 'firebase/firestore';
import {
  Functions,
  connectFunctionsEmulator,
  getFunctions,
  httpsCallable,
} from 'firebase/functions';
import { FirebaseStorage, connectStorageEmulator, getStorage } from 'firebase/storage';
import firebaseAppletConfig from '../../firebase-applet-config.json';

export type StaffRole =
  | 'PLATFORM_ADMIN'
  | 'OWNER'
  | 'BRANCH_MANAGER'
  | 'SALES_EXECUTIVE'
  | 'COLLECTION_EXECUTIVE'
  | 'ACCOUNTANT'
  | 'AUDITOR';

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

export function hasControlTier(role: StaffRole | undefined, minimum: WebControlRole): boolean {
  if (!role) return false;
  return TIER_RANK[mapStaffRoleToWebRole(role)] >= TIER_RANK[minimum];
}

export type InterestMethod = 'FLAT_RATE' | 'REDUCING_BALANCE' | 'ZERO_INTEREST';
export type PaymentMethod = 'CASH' | 'UPI_VERIFIED' | 'BANK_TRANSFER';

export enum OperationType {
  CREATE = 'create',
  UPDATE = 'update',
  DELETE = 'delete',
  LIST = 'list',
  GET = 'get',
  WRITE = 'write',
}

export interface FirestoreErrorInfo {
  error: string;
  operationType: OperationType;
  path: string | null;
  authInfo: {
    userId?: string | null;
    email?: string | null;
    emailVerified?: boolean | null;
    isAnonymous?: boolean | null;
    tenantId?: string | null;
    providerInfo?: {
      providerId?: string | null;
      email?: string | null;
    }[];
  };
}

export interface FirebaseRuntimeConfig {
  apiKey: string;
  authDomain: string;
  projectId: string;
  firestoreDatabaseId: string;
  storageBucket: string;
  messagingSenderId: string;
  appId: string;
  region: string;
  appCheckSiteKey: string;
  useEmulators: boolean;
}

export function readFirebaseConfigFromEnv(): FirebaseRuntimeConfig {
  const env = import.meta.env;
  const useEmulators =
    String(env.VITE_USE_FIREBASE_EMULATORS ?? '').trim().toLowerCase() === 'true';

  if (useEmulators) {
    return {
      apiKey: String(env.VITE_FIREBASE_API_KEY ?? '').trim(),
      authDomain: String(env.VITE_FIREBASE_AUTH_DOMAIN ?? '').trim(),
      projectId: String(env.VITE_FIREBASE_PROJECT_ID ?? 'demo-emiguard-test').trim(),
      firestoreDatabaseId: String(env.VITE_FIREBASE_DATABASE_ID ?? '').trim(),
      storageBucket: String(env.VITE_FIREBASE_STORAGE_BUCKET ?? '').trim(),
      messagingSenderId: String(env.VITE_FIREBASE_MESSAGING_SENDER_ID ?? '').trim(),
      appId: String(env.VITE_FIREBASE_APP_ID ?? '').trim(),
      region: String(env.VITE_FIREBASE_REGION ?? 'asia-south1').trim() || 'asia-south1',
      appCheckSiteKey: String(env.VITE_FIREBASE_APP_CHECK_SITE_KEY ?? '').trim(),
      useEmulators: true,
    };
  }

  return {
    apiKey: String(env.VITE_FIREBASE_API_KEY || firebaseAppletConfig.apiKey || '').trim(),
    authDomain: String(env.VITE_FIREBASE_AUTH_DOMAIN || firebaseAppletConfig.authDomain || '').trim(),
    projectId: String(env.VITE_FIREBASE_PROJECT_ID || firebaseAppletConfig.projectId || '').trim(),
    firestoreDatabaseId: String(
      env.VITE_FIREBASE_DATABASE_ID || firebaseAppletConfig.firestoreDatabaseId || ''
    ).trim(),
    storageBucket: String(
      env.VITE_FIREBASE_STORAGE_BUCKET || firebaseAppletConfig.storageBucket || ''
    ).trim(),
    messagingSenderId: String(
      env.VITE_FIREBASE_MESSAGING_SENDER_ID || firebaseAppletConfig.messagingSenderId || ''
    ).trim(),
    appId: String(env.VITE_FIREBASE_APP_ID || firebaseAppletConfig.appId || '').trim(),
    region: String(env.VITE_FIREBASE_REGION || 'asia-south1').trim() || 'asia-south1',
    appCheckSiteKey: String(
      env.VITE_FIREBASE_APP_CHECK_SITE_KEY || firebaseAppletConfig.recaptchaSiteKey || ''
    ).trim(),
    useEmulators: false,
  };
}

export function isFirebaseConfigComplete(cfg: FirebaseRuntimeConfig): boolean {
  if (!cfg.projectId) return false;
  if (cfg.useEmulators) return true;
  return Boolean(cfg.apiKey && cfg.authDomain && cfg.appId);
}

export interface FirebaseServices {
  app: FirebaseApp;
  appCheck: AppCheck | null;
  auth: Auth;
  db: Firestore;
  functions: Functions;
  storage: FirebaseStorage;
  config: FirebaseRuntimeConfig;
}

let cachedServices: FirebaseServices | null = null;
let emulatorsConnected = false;

export function getFirebaseServices(): FirebaseServices | null {
  if (cachedServices) return cachedServices;

  const raw = readFirebaseConfigFromEnv();
  if (!isFirebaseConfigComplete(raw)) {
    return null;
  }

  // Emulator mode accepts dummy public web config strictly when explicitly opted in.
  const sdkConfig = raw.useEmulators
    ? {
        apiKey: raw.apiKey || 'demo-emulator-api-key',
        authDomain: raw.authDomain || `${raw.projectId}.firebaseapp.com`,
        projectId: raw.projectId,
        storageBucket: raw.storageBucket || `${raw.projectId}.appspot.com`,
        messagingSenderId: raw.messagingSenderId || '000000000000',
        appId: raw.appId || '1:000000000000:web:emiguard-emulator',
      }
    : {
        apiKey: raw.apiKey,
        authDomain: raw.authDomain,
        projectId: raw.projectId,
        storageBucket: raw.storageBucket,
        messagingSenderId: raw.messagingSenderId,
        appId: raw.appId,
      };

  const app = getApps().length > 0 ? getApps()[0] : initializeApp(sdkConfig);
  let appCheck: AppCheck | null = null;
  if (!raw.useEmulators && raw.appCheckSiteKey) {
    appCheck = initializeAppCheck(app, {
      provider: new ReCaptchaEnterpriseProvider(raw.appCheckSiteKey),
      isTokenAutoRefreshEnabled: true,
    });
  }

  const auth = getAuth(app);
  // Explicitly target the provisioned Enterprise Firestore databaseId when present.
  const db = raw.firestoreDatabaseId
    ? getFirestore(app, raw.firestoreDatabaseId)
    : getFirestore(app);
  const functions = getFunctions(app, raw.region);
  const storage = getStorage(app);

  if (raw.useEmulators && !emulatorsConnected) {
    connectAuthEmulator(auth, 'http://127.0.0.1:9099', { disableWarnings: true });
    connectFirestoreEmulator(db, '127.0.0.1', 8080);
    connectFunctionsEmulator(functions, '127.0.0.1', 5001);
    connectStorageEmulator(storage, '127.0.0.1', 9199);
    emulatorsConnected = true;
  }

  cachedServices = { app, appCheck, auth, db, functions, storage, config: raw };
  return cachedServices;
}

export function handleFirestoreError(
  services: FirebaseServices,
  error: unknown,
  operationType: OperationType,
  path: string | null
): never {
  const currentUser = services.auth.currentUser;
  const errInfo: FirestoreErrorInfo = {
    error: error instanceof Error ? error.message : String(error),
    authInfo: {
      userId: currentUser?.uid,
      email: currentUser?.email,
      emailVerified: currentUser?.emailVerified,
      isAnonymous: currentUser?.isAnonymous,
      tenantId: currentUser?.tenantId,
      providerInfo:
        currentUser?.providerData?.map((provider) => ({
          providerId: provider.providerId,
          email: provider.email,
        })) || [],
    },
    operationType,
    path,
  };
  console.error('Firestore Error: ', JSON.stringify(errInfo));
  throw new Error(JSON.stringify(errInfo));
}

export async function testConnection(services: FirebaseServices): Promise<void> {
  try {
    await getDocFromServer(doc(services.db, 'test', 'connection'));
  } catch (error) {
    if (error instanceof Error && error.message.includes('the client is offline')) {
      console.error('Please check your Firebase configuration.');
    }
  }
}

export interface OnboardingMembership {
  organizationId: string;
  organizationName: string;
  role: StaffRole;
  branchIds: string[];
  displayName: string;
}

export interface OnboardingStatusResponse {
  uid: string;
  email: string | null;
  emailVerified: boolean;
  phoneNumber: string | null;
  requiresShopSetup: boolean;
  revokedOrganizationIds: string[];
  activeOrganizations: OnboardingMembership[];
}

export interface StaffSessionResponse {
  authorized: boolean;
  organizationId?: string;
  role: StaffRole;
  branchIds: string[];
  displayName: string;
  organizationName: string;
}

export interface EmiScheduleResult {
  principalPaise: number;
  downPaymentPaise: number;
  processingFeePaise: number;
  totalInterestPaise: number;
  totalRepaymentPaise: number;
  totalCostOfPurchasePaise: number;
  regularInstallmentPaise: number;
  finalInstallmentPaise: number;
  method: InterestMethod;
  annualRateBps: number;
  tenureMonths: number;
  installments: Array<{
    installmentNumber: number;
    dueDate: string;
    amountDuePaise: number;
    principalComponentPaise: number;
    interestComponentPaise: number;
    remainingPrincipalAfterPaise: number;
  }>;
}

export function callCloudFunction<TReq, TRes>(
  services: FirebaseServices,
  name: string,
  payload: TReq
): Promise<TRes> {
  const fn = httpsCallable<TReq, TRes>(services.functions, name);
  return fn(payload).then((res) => res.data);
}

export function newIdempotencyKey(prefix: string): string {
  const rand =
    typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function'
      ? crypto.randomUUID().replace(/-/g, '').slice(0, 16)
      : Math.random().toString(36).slice(2, 14);
  return `${prefix}_${Date.now()}_${rand}`.replace(/[^a-zA-Z0-9_-]/g, '').slice(0, 64);
}

export function formatInrFromPaise(paise: number): string {
  const rupees = paise / 100;
  return new Intl.NumberFormat('en-IN', {
    style: 'currency',
    currency: 'INR',
    maximumFractionDigits: rupees % 1 === 0 ? 0 : 2,
  }).format(rupees);
}
