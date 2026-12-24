import { FormEvent, useCallback, useEffect, useState } from 'react';
import {
  GoogleAuthProvider,
  MultiFactorResolver,
  TotpMultiFactorGenerator,
  TotpSecret,
  User,
  createUserWithEmailAndPassword,
  getMultiFactorResolver,
  multiFactor,
  onAuthStateChanged,
  sendEmailVerification,
  sendPasswordResetEmail,
  signInWithEmailAndPassword,
  signInWithPopup,
  signOut,
} from 'firebase/auth';
import { ArrowLeft, LogOut, Menu, RefreshCw, X } from 'lucide-react';
import {
  EmiScheduleResult,
  FirebaseServices,
  InterestMethod,
  OnboardingMembership,
  OnboardingStatusResponse,
  PaymentMethod,
  StaffRole,
  StaffSessionResponse,
  callCloudFunction,
  formatInrFromPaise,
  getFirebaseServices,
  hasControlTier,
  mapStaffRoleToWebRole,
  readFirebaseConfigFromEnv,
  testConnection,
} from '../lib/firebase';
import {
  ApprovalsPage,
  AuditLogPage,
  ControlsPage,
  LocationAlertsPage,
  OfflineReleasePage,
  RestorationMonitorPage,
  SettingsPage,
} from './admin/PagesControlsAndWorkflows';
import {
  CustomersAgreementsPage,
  DashboardPage,
  DeviceHealthPage,
  DisputesPage,
} from './admin/PagesOverviewAndRecords';
import { extractErrorMessage } from './admin/SharedStates';
import type { AdminNavSection } from './admin/types';

const SESSION_IDLE_TIMEOUT_MS = 15 * 60 * 1000;

const INVITABLE_ROLES: StaffRole[] = [
  'BRANCH_MANAGER',
  'SALES_EXECUTIVE',
  'ACCOUNTANT',
  'COLLECTION_EXECUTIVE',
  'AUDITOR',
];

const NAV_ITEMS: Array<{ id: AdminNavSection; label: string; group: 'Controls' | 'Operations' }> = [
  { id: 'dashboard', label: 'Dashboard', group: 'Controls' },
  { id: 'customers', label: 'Customers & Agreements', group: 'Controls' },
  { id: 'health', label: 'Device Health', group: 'Controls' },
  { id: 'controls', label: 'Controls', group: 'Controls' },
  { id: 'approvals', label: 'Approvals', group: 'Controls' },
  { id: 'disputes', label: 'Disputes', group: 'Controls' },
  { id: 'location', label: 'Location & Alerts', group: 'Controls' },
  { id: 'restoration', label: 'Restoration Monitor', group: 'Controls' },
  { id: 'offline_release', label: 'Offline Release', group: 'Controls' },
  { id: 'audit', label: 'Audit Log', group: 'Controls' },
  { id: 'settings', label: 'Settings', group: 'Controls' },
  { id: 'payments', label: 'Payments & Reversals', group: 'Operations' },
  { id: 'emi', label: 'EMI Preview', group: 'Operations' },
];

export function AdminPortal({ onExit }: { onExit: () => void }) {
  const [services] = useState<FirebaseServices | null>(() => getFirebaseServices());
  const rawConfig = readFirebaseConfigFromEnv();

  const [user, setUser] = useState<User | null>(null);
  const [authReady, setAuthReady] = useState(false);
  const [authMode, setAuthMode] = useState<'signin' | 'signup' | 'reset'>('signin');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [authBusy, setAuthBusy] = useState(false);
  const [notice, setNotice] = useState<{ kind: 'error' | 'info' | 'success'; text: string } | null>(null);

  // MFA sign-in challenge state
  const [mfaResolver, setMfaResolver] = useState<MultiFactorResolver | null>(null);
  const [mfaCode, setMfaCode] = useState('');

  // MFA enrollment state inside Settings
  const [totpSecret, setTotpSecret] = useState<TotpSecret | null>(null);
  const [enrollCode, setEnrollCode] = useState('');
  const [mfaBusy, setMfaBusy] = useState(false);

  const [memberships, setMemberships] = useState<OnboardingMembership[]>([]);
  const [activeOrgId, setActiveOrgId] = useState('');
  const [session, setSession] = useState<(StaffSessionResponse & { organizationId: string }) | null>(null);
  const [loadingOrg, setLoadingOrg] = useState(false);
  const [section, setSection] = useState<AdminNavSection>('dashboard');
  const [selectedAgreementId, setSelectedAgreementId] = useState('');
  const [mobileNavOpen, setMobileNavOpen] = useState(false);
  const [refreshTick, setRefreshTick] = useState(0);

  // Shop onboarding form
  const [shopName, setShopName] = useState('');
  const [shopSlug, setShopSlug] = useState('');
  const [supportPhone, setSupportPhone] = useState('');
  const [supportEmail, setSupportEmail] = useState('');
  const [mainBranchName, setMainBranchName] = useState('Main Branch');
  const [mainBranchCode, setMainBranchCode] = useState('MAIN');
  const [shopAddress, setShopAddress] = useState('');

  // Branch & Staff invite forms (kept inside Settings)
  const [branchName, setBranchName] = useState('');
  const [branchCode, setBranchCode] = useState('');
  const [branchAddress, setBranchAddress] = useState('');
  const [inviteRole, setInviteRole] = useState<StaffRole>('SALES_EXECUTIVE');
  const [inviteEmail, setInviteEmail] = useState('');
  const [issuedInvite, setIssuedInvite] = useState<{ inviteCode: string; inviteHash: string } | null>(null);
  const [revokeCodeHash, setRevokeCodeHash] = useState('');

  // Payment & Reversal forms
  const [payAgreementId, setPayAgreementId] = useState('');
  const [payAmountRupees, setPayAmountRupees] = useState('');
  const [payMethod, setPayMethod] = useState<PaymentMethod>('UPI_VERIFIED');
  const [payReference, setPayReference] = useState('');
  const [payProviderVerified, setPayProviderVerified] = useState(false);
  const [revPaymentId, setRevPaymentId] = useState('');
  const [revReason, setRevReason] = useState('');

  // EMI preview form
  const [emiPrice, setEmiPrice] = useState('20000');
  const [emiDown, setEmiDown] = useState('5000');
  const [emiRatePct, setEmiRatePct] = useState('12');
  const [emiTenure, setEmiTenure] = useState('6');
  const [emiFee, setEmiFee] = useState('0');
  const [emiMethod, setEmiMethod] = useState<InterestMethod>('FLAT_RATE');
  const [emiFirstDue, setEmiFirstDue] = useState(() => {
    const d = new Date();
    d.setMonth(d.getMonth() + 1);
    return d.toISOString().slice(0, 10);
  });
  const [emiResult, setEmiResult] = useState<EmiScheduleResult | null>(null);
  const [actionBusy, setActionBusy] = useState(false);

  // Track auth state and run startup Firestore connectivity probe
  useEffect(() => {
    if (!services) {
      setAuthReady(true);
      return;
    }
    void testConnection(services);
    const unsub = onAuthStateChanged(services.auth, (nextUser) => {
      setUser(nextUser);
      setAuthReady(true);
    });
    return unsub;
  }, [services]);

  // Mandatory idle session timeout (15 minutes)
  useEffect(() => {
    if (!services || !user) return;
    let timeoutId: number;
    const resetTimer = () => {
      window.clearTimeout(timeoutId);
      timeoutId = window.setTimeout(() => {
        void signOut(services.auth).then(() => {
          setNotice({
            kind: 'info',
            text: 'Signed out automatically after 15 minutes of inactivity.',
          });
        });
      }, SESSION_IDLE_TIMEOUT_MS);
    };
    const events: Array<keyof WindowEventMap> = ['pointerdown', 'keydown', 'scroll'];
    events.forEach((ev) => window.addEventListener(ev, resetTimer, { passive: true }));
    resetTimer();
    return () => {
      window.clearTimeout(timeoutId);
      events.forEach((ev) => window.removeEventListener(ev, resetTimer));
    };
  }, [services, user]);

  const loadOnboardingAndSession = useCallback(
    async (currentUser: User, preferredOrgId?: string) => {
      if (!services || !currentUser.emailVerified) {
        setMemberships([]);
        setSession(null);
        return;
      }
      setLoadingOrg(true);
      try {
        const status = await callCloudFunction<Record<string, never>, OnboardingStatusResponse>(
          services,
          'getOnboardingStatus',
          {}
        );
        const active = status.activeOrganizations ?? [];
        setMemberships(active);
        const chosen =
          preferredOrgId && active.some((m) => m.organizationId === preferredOrgId)
            ? preferredOrgId
            : active[0]?.organizationId ?? '';
        setActiveOrgId(chosen);

        if (chosen) {
          const verified = await callCloudFunction<{ organizationId: string }, StaffSessionResponse>(
            services,
            'validateStaffSession',
            { organizationId: chosen }
          );
          setSession({ ...verified, organizationId: chosen });
        } else {
          setSession(null);
        }
      } catch (err) {
        const msg = extractErrorMessage(err);
        if (
          msg.toLowerCase().includes('not-found') ||
          msg.toLowerCase().includes('cors') ||
          msg.toLowerCase().includes('internal') ||
          msg.toLowerCase().includes('network')
        ) {
          setNotice({
            kind: 'error',
            text: services.config.useEmulators
              ? `Local Functions emulator (${services.config.region}) is unreachable. Start the Firebase emulator suite and retry. (${msg})`
              : `Cloud Functions are not yet deployed or reachable on ${services.config.projectId} (${services.config.region}). Deploy EMIGuard-Firebase/functions with FIRESTORE_DATABASE_ID=${services.config.firestoreDatabaseId || '(default)'}, or switch to emulator mode (VITE_USE_FIREBASE_EMULATORS="true"). (${msg})`,
          });
        } else {
          setNotice({ kind: 'error', text: msg });
        }
      } finally {
        setLoadingOrg(false);
      }
    },
    [services]
  );

  useEffect(() => {
    if (user && services && user.emailVerified) {
      void loadOnboardingAndSession(user);
    } else {
      setMemberships([]);
      setSession(null);
    }
  }, [user, services, loadOnboardingAndSession]);

  const handleAuthSubmit = async (e: FormEvent) => {
    e.preventDefault();
    if (!services) return;
    setAuthBusy(true);
    setNotice(null);
    try {
      if (authMode === 'signin') {
        await signInWithEmailAndPassword(services.auth, email.trim(), password);
      } else if (authMode === 'signup') {
        const cred = await createUserWithEmailAndPassword(services.auth, email.trim(), password);
        await sendEmailVerification(cred.user);
        setNotice({
          kind: 'success',
          text: 'Account created. Verification email sent — verify before entering the Admin Console.',
        });
      } else {
        await sendPasswordResetEmail(services.auth, email.trim());
        setNotice({ kind: 'success', text: 'Password reset link sent to your email address.' });
      }
    } catch (err: unknown) {
      if (err && typeof err === 'object' && 'code' in err && err.code === 'auth/multi-factor-auth-required') {
        setMfaResolver(getMultiFactorResolver(services.auth, err as Parameters<typeof getMultiFactorResolver>[1]));
        setNotice({ kind: 'info', text: 'Multi-factor authentication required. Enter your 6-digit authenticator code.' });
      } else {
        setNotice({ kind: 'error', text: extractErrorMessage(err) });
      }
    } finally {
      setAuthBusy(false);
    }
  };

  const handleGoogleSignIn = async () => {
    if (!services) return;
    setAuthBusy(true);
    setNotice(null);
    try {
      const provider = new GoogleAuthProvider();
      provider.setCustomParameters({ prompt: 'select_account' });
      await signInWithPopup(services.auth, provider);
    } catch (err: unknown) {
      if (err && typeof err === 'object' && 'code' in err && err.code === 'auth/multi-factor-auth-required') {
        setMfaResolver(getMultiFactorResolver(services.auth, err as Parameters<typeof getMultiFactorResolver>[1]));
        setNotice({ kind: 'info', text: 'Multi-factor authentication required. Enter your 6-digit authenticator code.' });
      } else {
        setNotice({ kind: 'error', text: extractErrorMessage(err) });
      }
    } finally {
      setAuthBusy(false);
    }
  };

  const handleMfaChallenge = async (e: FormEvent) => {
    e.preventDefault();
    if (!mfaResolver) return;
    setAuthBusy(true);
    setNotice(null);
    try {
      const hint = mfaResolver.hints[0];
      const assertion = TotpMultiFactorGenerator.assertionForSignIn(hint.uid, mfaCode.trim());
      await mfaResolver.resolveSignIn(assertion);
      setMfaResolver(null);
      setMfaCode('');
    } catch (err) {
      setNotice({ kind: 'error', text: extractErrorMessage(err) });
    } finally {
      setAuthBusy(false);
    }
  };

  const handleStartTotpEnroll = async () => {
    if (!user) return;
    setMfaBusy(true);
    setNotice(null);
    try {
      const mfaSession = await multiFactor(user).getSession();
      const secret = await TotpMultiFactorGenerator.generateSecret(mfaSession);
      setTotpSecret(secret);
    } catch (err) {
      setNotice({ kind: 'error', text: extractErrorMessage(err) });
    } finally {
      setMfaBusy(false);
    }
  };

  const handleCompleteTotpEnroll = async (e: FormEvent) => {
    e.preventDefault();
    if (!user || !totpSecret) return;
    setMfaBusy(true);
    setNotice(null);
    try {
      const assertion = TotpMultiFactorGenerator.assertionForEnrollment(totpSecret, enrollCode.trim());
      await multiFactor(user).enroll(assertion, 'EMIGuard Staff Authenticator');
      setTotpSecret(null);
      setEnrollCode('');
      setNotice({ kind: 'success', text: 'TOTP multi-factor authentication enrolled.' });
    } catch (err) {
      setNotice({ kind: 'error', text: extractErrorMessage(err) });
    } finally {
      setMfaBusy(false);
    }
  };

  const handleCreateOrganization = async (e: FormEvent) => {
    e.preventDefault();
    if (!services || !user) return;
    const normalizedSlug = shopSlug.trim().toLowerCase();
    if (!/^[a-z0-9_-]{3,64}$/.test(normalizedSlug)) {
      setNotice({
        kind: 'error',
        text: 'Shop Slug ID must be 3–64 characters using only lowercase letters, numbers, hyphens, or underscores.',
      });
      return;
    }
    setActionBusy(true);
    setNotice(null);
    try {
      await callCloudFunction(services, 'createOrganization', {
        organizationId: normalizedSlug,
        name: shopName.trim(),
        ownerName: user.displayName || user.email || 'Owner',
        supportPhone: supportPhone.trim(),
        supportEmail: (supportEmail || user.email || '').trim(),
        mainBranchName: mainBranchName.trim(),
        mainBranchCode: mainBranchCode.trim().toUpperCase(),
        address: shopAddress.trim(),
        idempotencyKey: `org_${normalizedSlug}_${Date.now()}`,
      });
      setNotice({ kind: 'success', text: 'Organization created and OWNER (super_admin) role assigned.' });
      await loadOnboardingAndSession(user, normalizedSlug);
    } catch (err) {
      const msg = extractErrorMessage(err);
      if (
        msg.toLowerCase().includes('not-found') ||
        msg.toLowerCase().includes('cors') ||
        msg.toLowerCase().includes('internal') ||
        msg.toLowerCase().includes('network')
      ) {
        setNotice({
          kind: 'error',
          text: services.config.useEmulators
            ? `Cannot reach createOrganization on the local Functions emulator (${services.config.region}). Ensure emulators are running. (${msg})`
            : `Cannot create shop: the createOrganization Cloud Function is not deployed yet on ${services.config.projectId} (${services.config.region}). For security, browsers cannot write organizations or staff roles directly to Firestore. Deploy EMIGuard-Firebase/functions (with FIRESTORE_DATABASE_ID=${services.config.firestoreDatabaseId || '(default)'}) on a Blaze-enabled project, or run locally with VITE_USE_FIREBASE_EMULATORS="true". (${msg})`,
        });
      } else {
        setNotice({ kind: 'error', text: msg });
      }
    } finally {
      setActionBusy(false);
    }
  };

  const handleCreateBranch = async (e: FormEvent) => {
    e.preventDefault();
    if (!services || !session) return;
    setActionBusy(true);
    setNotice(null);
    try {
      await callCloudFunction(services, 'createBranch', {
        organizationId: session.organizationId,
        name: branchName.trim(),
        code: branchCode.trim().toUpperCase(),
        address: branchAddress.trim(),
      });
      setBranchName('');
      setBranchCode('');
      setBranchAddress('');
      setNotice({ kind: 'success', text: 'Branch created.' });
    } catch (err) {
      setNotice({ kind: 'error', text: extractErrorMessage(err) });
    } finally {
      setActionBusy(false);
    }
  };

  const handleCreateInvite = async (e: FormEvent) => {
    e.preventDefault();
    if (!services || !session) return;
    setActionBusy(true);
    setNotice(null);
    try {
      const res = await callCloudFunction<
        Record<string, unknown>,
        { inviteCode: string; inviteHash: string }
      >(services, 'createStaffInvitation', {
        organizationId: session.organizationId,
        role: inviteRole,
        branchIds: session.branchIds.slice(0, 1),
        intendedEmail: inviteEmail.trim() || undefined,
        ttlHours: 48,
      });
      setIssuedInvite(res);
      setRevokeCodeHash(res.inviteHash);
      setInviteEmail('');
      setNotice({ kind: 'success', text: 'One-time staff invitation created (expires in 48 hours).' });
    } catch (err) {
      setNotice({ kind: 'error', text: extractErrorMessage(err) });
    } finally {
      setActionBusy(false);
    }
  };

  const handleRevokeInvite = async (e: FormEvent) => {
    e.preventDefault();
    if (!services || !session || !revokeCodeHash.trim()) return;
    setActionBusy(true);
    setNotice(null);
    try {
      await callCloudFunction(services, 'revokeStaffInvitation', {
        organizationId: session.organizationId,
        inviteHash: revokeCodeHash.trim(),
      });
      setIssuedInvite(null);
      setRevokeCodeHash('');
      setNotice({ kind: 'success', text: 'Staff invitation revoked.' });
    } catch (err) {
      setNotice({ kind: 'error', text: extractErrorMessage(err) });
    } finally {
      setActionBusy(false);
    }
  };

  const handleRecordPayment = async (e: FormEvent) => {
    e.preventDefault();
    if (!services || !session) return;
    setActionBusy(true);
    setNotice(null);
    try {
      await callCloudFunction(services, 'recordPayment', {
        organizationId: session.organizationId,
        agreementId: payAgreementId.trim(),
        amountPaise: Math.round(Number(payAmountRupees) * 100),
        method: payMethod,
        referenceNumber: payReference.trim() || undefined,
        idempotencyKey: `web_pay_${Date.now()}_${Math.random().toString(36).slice(2, 8)}`,
        providerVerified: payMethod === 'CASH' ? true : payProviderVerified,
      });
      setPayAmountRupees('');
      setPayReference('');
      setPayProviderVerified(false);
      setNotice({ kind: 'success', text: 'Payment recorded by Cloud Functions.' });
    } catch (err) {
      setNotice({ kind: 'error', text: extractErrorMessage(err) });
    } finally {
      setActionBusy(false);
    }
  };

  const handleReversePayment = async (e: FormEvent) => {
    e.preventDefault();
    if (!services || !session) return;
    setActionBusy(true);
    setNotice(null);
    try {
      await callCloudFunction(services, 'reversePayment', {
        organizationId: session.organizationId,
        paymentId: revPaymentId.trim(),
        reason: revReason.trim(),
        idempotencyKey: `web_rev_${Date.now()}_${Math.random().toString(36).slice(2, 8)}`,
      });
      setRevPaymentId('');
      setRevReason('');
      setNotice({ kind: 'success', text: 'Payment reversed and balance recalculated by backend.' });
    } catch (err) {
      setNotice({ kind: 'error', text: extractErrorMessage(err) });
    } finally {
      setActionBusy(false);
    }
  };

  const handlePreviewEmi = async (e: FormEvent) => {
    e.preventDefault();
    if (!services) return;
    setActionBusy(true);
    setNotice(null);
    try {
      const res = await callCloudFunction<Record<string, unknown>, EmiScheduleResult>(
        services,
        'previewEmiSchedule',
        {
          productPricePaise: Math.round(Number(emiPrice) * 100),
          downPaymentPaise: Math.round(Number(emiDown) * 100),
          annualRateBps: Math.round(Number(emiRatePct) * 100),
          tenureMonths: Number(emiTenure),
          processingFeePaise: Math.round(Number(emiFee) * 100),
          method: emiMethod,
          firstDueDate: emiFirstDue,
        }
      );
      setEmiResult(res);
    } catch (err) {
      setNotice({ kind: 'error', text: extractErrorMessage(err) });
    } finally {
      setActionBusy(false);
    }
  };

  const isSuperAdmin = hasControlTier(session?.role, 'super_admin');
  const canRecordPayments = hasControlTier(session?.role, 'operator');
  const canReversePayments =
    session?.role === 'OWNER' ||
    session?.role === 'BRANCH_MANAGER' ||
    session?.role === 'ACCOUNTANT' ||
    session?.role === 'PLATFORM_ADMIN';

  // --- Unconfigured Firebase view ---
  if (!services) {
    return (
      <div className="min-h-screen bg-[#F7F8FA] text-[#111827] font-sans">
        <header className="border-b border-[#E5E7EB] bg-white">
          <div className="mx-auto flex max-w-5xl items-center justify-between gap-6 px-6 py-4">
            <button
              type="button"
              onClick={onExit}
              className="inline-flex items-center gap-2 text-sm font-medium text-[#374151] hover:text-[#111827] cursor-pointer"
            >
              <ArrowLeft className="h-4 w-4" aria-hidden="true" />
              Back to Overview
            </button>
            <span className="text-sm font-semibold text-[#111827]">EMIGuard Admin Console</span>
          </div>
        </header>
        <main className="mx-auto max-w-3xl px-6 py-16">
          <div className="rounded-xl border border-[#E5E7EB] bg-white p-8">
            <h1 className="text-2xl font-semibold tracking-tight text-[#111827]">
              Firebase web configuration required
            </h1>
            <p className="mt-3 text-sm leading-relaxed text-[#4B5563]">
              The Admin Console connects strictly to Firebase Authentication, App Check, and Cloud Functions without mock data. Set these public environment variables in <span className="font-mono text-xs text-[#111827]">.env</span> and restart Vite:
            </p>
            <pre className="mt-5 overflow-x-auto rounded-lg bg-[#111827] p-4 text-xs font-mono leading-relaxed text-[#F3F4F6]">
              <code>{`# Local Firebase Emulator Suite
VITE_FIREBASE_PROJECT_ID="demo-emiguard-test"
VITE_FIREBASE_REGION="asia-south1"
VITE_USE_FIREBASE_EMULATORS="true"

# Live staging / production (with App Check reCAPTCHA Enterprise site key)
VITE_FIREBASE_API_KEY=""
VITE_FIREBASE_AUTH_DOMAIN=""
VITE_FIREBASE_STORAGE_BUCKET=""
VITE_FIREBASE_MESSAGING_SENDER_ID=""
VITE_FIREBASE_APP_ID=""
VITE_FIREBASE_APP_CHECK_SITE_KEY=""`}</code>
            </pre>
            <p className="mt-4 text-xs text-[#6B7280]">
              Current <span className="font-mono">VITE_FIREBASE_PROJECT_ID</span>: {rawConfig.projectId || 'not set'} · Emulator mode: {rawConfig.useEmulators ? 'enabled' : 'disabled'} · All device-restriction flags remain <span className="font-mono">false</span>.
            </p>
          </div>
        </main>
      </div>
    );
  }

  if (!authReady) {
    return (
      <div className="flex min-h-screen items-center justify-center bg-[#F7F8FA] text-sm text-[#4B5563]">
        Checking Firebase session…
      </div>
    );
  }

  // --- Staff Sign-in / MFA Challenge ---
  if (!user) {
    return (
      <div className="min-h-screen bg-[#F7F8FA] text-[#111827] font-sans">
        <header className="border-b border-[#E5E7EB] bg-white">
          <div className="mx-auto flex max-w-5xl items-center justify-between gap-6 px-6 py-4">
            <button
              type="button"
              onClick={onExit}
              className="inline-flex items-center gap-2 text-sm font-medium text-[#374151] hover:text-[#111827] cursor-pointer"
            >
              <ArrowLeft className="h-4 w-4" aria-hidden="true" />
              Back to Overview
            </button>
            <span className="text-xs font-mono text-[#6B7280]">
              {services.config.projectId} · {services.config.useEmulators ? 'Emulator' : 'Live Firebase'}
            </span>
          </div>
        </header>

        <main className="mx-auto max-w-md px-6 py-16">
          <div className="rounded-xl border border-[#E5E7EB] bg-white p-8">
            <h1 className="text-xl font-semibold text-[#111827]">
              {mfaResolver
                ? 'Two-factor verification'
                : authMode === 'signin'
                  ? 'Staff sign in'
                  : authMode === 'signup'
                    ? 'Create staff account'
                    : 'Reset password'}
            </h1>
            <p className="mt-1.5 text-sm text-[#4B5563]">
              {mfaResolver
                ? 'Enter the 6-digit code from your staff authenticator app.'
                : 'Authenticate with verified email and MFA to access role-checked Cloud Functions.'}
            </p>

            {notice && (
              <div
                className={`mt-4 rounded-lg border px-3.5 py-2.5 text-sm ${
                  notice.kind === 'error'
                    ? 'border-[#FCA5A5] bg-[#FEF2F2] text-[#991B1B]'
                    : 'border-[#BBF7D0] bg-[#F0FDF4] text-[#166534]'
                }`}
              >
                {notice.text}
              </div>
            )}

            {mfaResolver ? (
              <form onSubmit={handleMfaChallenge} className="mt-6 space-y-4">
                <input
                  required
                  inputMode="numeric"
                  maxLength={6}
                  value={mfaCode}
                  onChange={(e) => setMfaCode(e.target.value)}
                  placeholder="6-digit TOTP code"
                  className="w-full rounded-lg border border-[#D1D5DB] px-3 py-2 text-sm font-mono tracking-widest"
                />
                <button
                  type="submit"
                  disabled={authBusy}
                  className="w-full rounded-lg bg-[#E65100] px-4 py-2.5 text-sm font-medium text-white hover:bg-[#CC4700] cursor-pointer"
                >
                  {authBusy ? 'Verifying…' : 'Verify code'}
                </button>
              </form>
            ) : (
              <div className="mt-6 space-y-5">
                {authMode === 'signin' && (
                  <>
                    <button
                      type="button"
                      disabled={authBusy}
                      onClick={() => void handleGoogleSignIn()}
                      className="w-full rounded-lg border border-[#D1D5DB] bg-white px-4 py-2.5 text-sm font-medium text-[#111827] hover:bg-[#F9FAFB] disabled:opacity-60 cursor-pointer"
                    >
                      {authBusy ? 'Signing in…' : 'Continue with Google'}
                    </button>
                    <div className="flex items-center gap-3 text-[11px] uppercase tracking-wider text-[#9CA3AF]">
                      <span className="h-px flex-1 bg-[#E5E7EB]" />
                      <span>or email</span>
                      <span className="h-px flex-1 bg-[#E5E7EB]" />
                    </div>
                  </>
                )}
                <form onSubmit={handleAuthSubmit} className="space-y-4">
                  <div>
                    <label className="block text-xs font-medium text-[#374151]">Staff Email</label>
                  <input
                    type="email"
                    required
                    value={email}
                    onChange={(e) => setEmail(e.target.value)}
                    className="mt-1 w-full rounded-lg border border-[#D1D5DB] px-3 py-2 text-sm"
                    placeholder="owner@shop.in"
                  />
                </div>
                {authMode !== 'reset' && (
                  <div>
                    <label className="block text-xs font-medium text-[#374151]">Password</label>
                    <input
                      type="password"
                      required
                      minLength={6}
                      value={password}
                      onChange={(e) => setPassword(e.target.value)}
                      className="mt-1 w-full rounded-lg border border-[#D1D5DB] px-3 py-2 text-sm"
                      placeholder="Minimum 6 characters"
                    />
                  </div>
                )}
                <button
                  type="submit"
                  disabled={authBusy}
                  className="w-full rounded-lg bg-[#E65100] px-4 py-2.5 text-sm font-medium text-white hover:bg-[#CC4700] disabled:opacity-60 cursor-pointer"
                >
                  {authBusy
                    ? 'Please wait…'
                    : authMode === 'signin'
                      ? 'Sign in'
                      : authMode === 'signup'
                        ? 'Create account'
                        : 'Send reset email'}
                </button>
              </form>
              <p className="text-[11px] leading-relaxed text-[#6B7280]">
                Google Sign-In is enabled on <span className="font-mono">{services.config.projectId}</span>. To use Email/Password or TOTP MFA, enable those providers under Firebase Console → Authentication → Sign-in method.
              </p>
              </div>
            )}

            {!mfaResolver && (
              <div className="mt-5 flex items-center justify-between text-xs text-[#4B5563]">
                <button
                  type="button"
                  onClick={() => setAuthMode(authMode === 'signin' ? 'signup' : 'signin')}
                  className="hover:text-[#111827] cursor-pointer"
                >
                  {authMode === 'signin' ? 'Create account' : 'Back to sign in'}
                </button>
                <button
                  type="button"
                  onClick={() => setAuthMode(authMode === 'reset' ? 'signin' : 'reset')}
                  className="hover:text-[#111827] cursor-pointer"
                >
                  {authMode === 'reset' ? 'Sign in' : 'Forgot password'}
                </button>
              </div>
            )}
          </div>
        </main>
      </div>
    );
  }

  // --- Email Verification Gate ---
  if (!user.emailVerified) {
    return (
      <div className="min-h-screen bg-[#F7F8FA] text-[#111827] font-sans">
        <main className="mx-auto max-w-lg px-6 py-20">
          <div className="rounded-xl border border-[#E5E7EB] bg-white p-8">
            <h1 className="text-xl font-semibold text-[#111827]">Verify your email</h1>
            <p className="mt-2 text-sm text-[#4B5563]">
              Signed in as <span className="font-mono text-[#111827]">{user.email}</span>. Cloud Functions require a verified email before opening the Admin Console.
            </p>
            {notice && <p className="mt-3 text-sm text-[#374151]">{notice.text}</p>}
            <div className="mt-6 flex flex-wrap gap-3">
              <button
                type="button"
                onClick={async () => {
                  try {
                    await sendEmailVerification(user);
                    setNotice({ kind: 'success', text: 'Verification email resent.' });
                  } catch (err) {
                    setNotice({ kind: 'error', text: extractErrorMessage(err) });
                  }
                }}
                className="rounded-lg bg-[#E65100] px-4 py-2 text-sm font-medium text-white hover:bg-[#CC4700] cursor-pointer"
              >
                Resend email
              </button>
              <button
                type="button"
                onClick={async () => {
                  await user.reload();
                  if (services.auth.currentUser?.emailVerified) {
                    await loadOnboardingAndSession(services.auth.currentUser);
                  } else {
                    setNotice({ kind: 'error', text: 'Email is not verified yet.' });
                  }
                }}
                className="rounded-lg border border-[#D1D5DB] bg-white px-4 py-2 text-sm font-medium text-[#111827] hover:bg-[#F3F4F6] cursor-pointer"
              >
                I have verified
              </button>
              <button
                type="button"
                onClick={() => void signOut(services.auth)}
                className="rounded-lg border border-[#D1D5DB] bg-white px-4 py-2 text-sm font-medium text-[#374151] hover:bg-[#F3F4F6] cursor-pointer"
              >
                Sign out
              </button>
            </div>
          </div>
        </main>
      </div>
    );
  }

  const enrolledFactors = multiFactor(user).enrolledFactors;
  const activeLabel = NAV_ITEMS.find((n) => n.id === section)?.label ?? 'Dashboard';

  const renderSidebarNav = () => (
    <div className="flex h-full flex-col">
      <div className="flex items-center justify-between gap-2">
        <button
          type="button"
          onClick={onExit}
          className="text-left text-base font-bold tracking-tight text-[#111827] cursor-pointer"
        >
          EMIGuard Admin
        </button>
        <button
          type="button"
          onClick={() => setMobileNavOpen(false)}
          className="lg:hidden text-[#6B7280] hover:text-[#111827] cursor-pointer"
          aria-label="Close navigation"
        >
          <X className="h-5 w-5" />
        </button>
      </div>
      <p className="mt-1 text-xs font-mono text-[#6B7280] truncate">{services.config.projectId}</p>

      <nav className="mt-6 flex-1 space-y-5 overflow-y-auto text-sm">
        {(['Controls', 'Operations'] as const).map((group) => (
          <div key={group}>
            <div className="px-3 text-[11px] font-medium uppercase tracking-wider text-[#9CA3AF]">
              {group}
            </div>
            <div className="mt-1.5 flex flex-col gap-0.5">
              {NAV_ITEMS.filter((item) => item.group === group).map((item) => (
                <button
                  key={item.id}
                  type="button"
                  onClick={() => {
                    setSection(item.id);
                    setMobileNavOpen(false);
                  }}
                  className={`rounded-lg px-3 py-2 text-left text-[13px] font-medium transition-colors cursor-pointer ${
                    section === item.id
                      ? 'bg-[#F3F4F6] text-[#111827]'
                      : 'text-[#4B5563] hover:bg-[#F9FAFB] hover:text-[#111827]'
                  }`}
                >
                  {item.label}
                </button>
              ))}
            </div>
          </div>
        ))}
      </nav>

      <div className="mt-4 border-t border-[#E5E7EB] pt-4 text-xs text-[#4B5563]">
        <p className="truncate font-mono text-[#111827]">{user.email}</p>
        <p className="mt-0.5">
          {session ? `${mapStaffRoleToWebRole(session.role)} (${session.role})` : 'No active shop'}
        </p>
        <p className="mt-0.5 text-[11px] text-[#6B7280]">
          MFA: {enrolledFactors.length > 0 ? 'Enabled' : 'Recommended'} · 15m idle timeout
        </p>
        <button
          type="button"
          onClick={() => void signOut(services.auth)}
          className="mt-3 inline-flex items-center gap-1.5 font-medium text-[#374151] hover:text-[#111827] cursor-pointer"
        >
          <LogOut className="h-3.5 w-3.5" aria-hidden="true" />
          Sign out
        </button>
      </div>
    </div>
  );

  const mfaPanel = (
    <div className="rounded-xl border border-[#E5E7EB] bg-white p-6">
      <h2 className="text-base font-semibold text-[#111827]">Multi-factor authentication (TOTP)</h2>
      <p className="mt-1 text-xs text-[#6B7280]">
        Enrolled factors: <span className="font-mono text-[#111827]">{enrolledFactors.length}</span> · App Check: <span className="font-mono text-[#111827]">{services.appCheck ? 'active' : services.config.useEmulators ? 'emulator' : 'not configured'}</span>
      </p>
      {enrolledFactors.length === 0 && !totpSecret && (
        <button
          type="button"
          disabled={mfaBusy}
          onClick={() => void handleStartTotpEnroll()}
          className="mt-4 rounded-lg bg-[#111827] px-4 py-2 text-xs font-medium text-white hover:bg-[#1F2937] cursor-pointer"
        >
          {mfaBusy ? 'Preparing…' : 'Set up TOTP authenticator'}
        </button>
      )}
      {totpSecret && (
        <form onSubmit={handleCompleteTotpEnroll} className="mt-4 space-y-3">
          <p className="text-xs text-[#374151]">
            Add secret key in your authenticator app: <span className="font-mono font-semibold text-[#111827]">{totpSecret.secretKey}</span>
          </p>
          <div className="flex flex-wrap gap-2">
            <input
              required
              maxLength={6}
              value={enrollCode}
              onChange={(e) => setEnrollCode(e.target.value)}
              placeholder="6-digit code"
              className="rounded-lg border border-[#D1D5DB] px-3 py-2 text-sm font-mono"
            />
            <button
              type="submit"
              disabled={mfaBusy}
              className="rounded-lg bg-[#E65100] px-4 py-2 text-xs font-medium text-white hover:bg-[#CC4700] cursor-pointer"
            >
              Confirm MFA
            </button>
          </div>
        </form>
      )}
    </div>
  );

  const orgManagementPanel = isSuperAdmin && session ? (
    <div className="grid grid-cols-1 gap-6 lg:grid-cols-2">
      <form onSubmit={handleCreateBranch} className="rounded-xl border border-[#E5E7EB] bg-white p-6 space-y-3">
        <h2 className="text-base font-semibold text-[#111827]">Create branch</h2>
        <input required placeholder="Branch name" value={branchName} onChange={(e) => setBranchName(e.target.value)} className="w-full rounded-lg border border-[#D1D5DB] px-3 py-2 text-sm" />
        <div className="grid grid-cols-2 gap-3">
          <input required placeholder="Code (WEST)" value={branchCode} onChange={(e) => setBranchCode(e.target.value)} className="rounded-lg border border-[#D1D5DB] px-3 py-2 text-sm font-mono" />
          <input required placeholder="Address" value={branchAddress} onChange={(e) => setBranchAddress(e.target.value)} className="rounded-lg border border-[#D1D5DB] px-3 py-2 text-sm" />
        </div>
        <button type="submit" disabled={actionBusy} className="rounded-lg bg-[#E65100] px-4 py-2 text-xs font-medium text-white hover:bg-[#CC4700] cursor-pointer">
          Create branch
        </button>
      </form>

      <div className="rounded-xl border border-[#E5E7EB] bg-white p-6 space-y-4">
        <h2 className="text-base font-semibold text-[#111827]">Staff invitations</h2>
        <form onSubmit={handleCreateInvite} className="space-y-3">
          <div className="grid grid-cols-2 gap-3">
            <select value={inviteRole} onChange={(e) => setInviteRole(e.target.value as StaffRole)} className="rounded-lg border border-[#D1D5DB] bg-white px-3 py-2 text-sm">
              {INVITABLE_ROLES.map((r) => (
                <option key={r} value={r}>
                  {r} ({mapStaffRoleToWebRole(r)})
                </option>
              ))}
            </select>
            <input type="email" placeholder="Intended email" value={inviteEmail} onChange={(e) => setInviteEmail(e.target.value)} className="rounded-lg border border-[#D1D5DB] px-3 py-2 text-sm" />
          </div>
          <button type="submit" disabled={actionBusy} className="rounded-lg bg-[#111827] px-4 py-2 text-xs font-medium text-white hover:bg-[#1F2937] cursor-pointer">
            Generate invite
          </button>
        </form>
        {issuedInvite && (
          <div className="rounded-lg border border-[#E5E7EB] bg-[#F7F8FA] p-3 text-xs font-mono">
            <div>Code: {issuedInvite.inviteCode}</div>
            <div className="mt-1 truncate text-[#6B7280]">Hash: {issuedInvite.inviteHash}</div>
          </div>
        )}
        <form onSubmit={handleRevokeInvite} className="flex gap-2">
          <input placeholder="Invite hash to revoke" value={revokeCodeHash} onChange={(e) => setRevokeCodeHash(e.target.value)} className="min-w-0 flex-1 rounded-lg border border-[#D1D5DB] px-3 py-2 text-xs font-mono" />
          <button type="submit" disabled={actionBusy} className="rounded-lg border border-[#D1D5DB] bg-white px-3 py-2 text-xs font-medium hover:bg-[#F3F4F6] cursor-pointer">
            Revoke
          </button>
        </form>
      </div>
    </div>
  ) : null;

  return (
    <div className="flex min-h-screen bg-[#F7F8FA] text-[#111827] font-sans">
      {/* Desktop Sidebar */}
      <aside className="hidden w-64 shrink-0 border-r border-[#E5E7EB] bg-white p-5 lg:block">
        {renderSidebarNav()}
      </aside>

      {/* Mobile / Tablet Drawer */}
      {mobileNavOpen && (
        <div className="fixed inset-0 z-40 flex lg:hidden">
          <div className="w-72 border-r border-[#E5E7EB] bg-white p-5 shadow-lg">{renderSidebarNav()}</div>
          <button
            type="button"
            className="flex-1 bg-black/30"
            aria-label="Dismiss navigation"
            onClick={() => setMobileNavOpen(false)}
          />
        </div>
      )}

      <div className="flex min-w-0 flex-1 flex-col">
        <header className="flex items-center justify-between gap-4 border-b border-[#E5E7EB] bg-white px-4 py-3.5 sm:px-6">
          <div className="flex min-w-0 items-center gap-3 text-sm">
            <button
              type="button"
              onClick={() => setMobileNavOpen(true)}
              className="lg:hidden rounded-lg border border-[#D1D5DB] p-1.5 text-[#374151] cursor-pointer"
              aria-label="Open menu"
            >
              <Menu className="h-4 w-4" />
            </button>
            <div className="min-w-0 truncate text-[#4B5563]">
              <span>{activeLabel}</span>
              <span className="mx-2" aria-hidden="true">/</span>
              <span className="font-medium text-[#111827]">{session?.organizationId ?? 'Onboarding'}</span>
            </div>
          </div>

          <div className="flex items-center gap-2 shrink-0">
            {memberships.length > 1 && (
              <select
                value={activeOrgId}
                onChange={(e) => void loadOnboardingAndSession(user, e.target.value)}
                className="rounded-lg border border-[#D1D5DB] bg-white px-2.5 py-1.5 text-xs font-medium text-[#111827]"
              >
                {memberships.map((m) => (
                  <option key={m.organizationId} value={m.organizationId}>
                    {m.organizationName} ({mapStaffRoleToWebRole(m.role)})
                  </option>
                ))}
              </select>
            )}
            <button
              type="button"
              onClick={() => setRefreshTick((t) => t + 1)}
              className="inline-flex items-center gap-1.5 rounded-lg border border-[#D1D5DB] bg-white px-3 py-1.5 text-xs font-medium text-[#111827] hover:bg-[#F3F4F6] cursor-pointer whitespace-nowrap"
            >
              <RefreshCw className="h-3.5 w-3.5" aria-hidden="true" />
              Refresh
            </button>
          </div>
        </header>

        <main className="mx-auto w-full max-w-6xl px-4 py-6 sm:px-6 sm:py-8">
          {notice && (
            <div
              className={`mb-6 rounded-lg border px-4 py-3 text-sm ${
                notice.kind === 'error'
                  ? 'border-[#FCA5A5] bg-[#FEF2F2] text-[#991B1B]'
                  : 'border-[#BBF7D0] bg-[#F0FDF4] text-[#166534]'
              }`}
            >
              {notice.text}
            </div>
          )}

          {loadingOrg ? (
            <p className="text-sm text-[#4B5563]">Verifying staff session with Cloud Functions…</p>
          ) : !session ? (
            <div className="max-w-xl rounded-xl border border-[#E5E7EB] bg-white p-6">
              <h1 className="text-lg font-semibold text-[#111827]">Create your shop organization</h1>
              <p className="mt-1 text-sm text-[#4B5563]">
                No active staff membership found. Register your shop via <span className="font-mono text-xs text-[#111827]">createOrganization</span>.
              </p>
              <form onSubmit={handleCreateOrganization} className="mt-5 grid grid-cols-1 gap-4 sm:grid-cols-2">
                <input required placeholder="Shop name" value={shopName} onChange={(e) => setShopName(e.target.value)} className="rounded-lg border border-[#D1D5DB] px-3 py-2 text-sm" />
                <input required placeholder="Slug ID (e.g. shivam-electronics)" value={shopSlug} onChange={(e) => setShopSlug(e.target.value)} className="rounded-lg border border-[#D1D5DB] px-3 py-2 text-sm font-mono" />
                <input required placeholder="Support phone" value={supportPhone} onChange={(e) => setSupportPhone(e.target.value)} className="rounded-lg border border-[#D1D5DB] px-3 py-2 text-sm" />
                <input required type="email" placeholder="Support email" value={supportEmail} onChange={(e) => setSupportEmail(e.target.value)} className="rounded-lg border border-[#D1D5DB] px-3 py-2 text-sm" />
                <input required placeholder="Main branch name" value={mainBranchName} onChange={(e) => setMainBranchName(e.target.value)} className="rounded-lg border border-[#D1D5DB] px-3 py-2 text-sm" />
                <input required placeholder="Branch code (MAIN)" value={mainBranchCode} onChange={(e) => setMainBranchCode(e.target.value)} className="rounded-lg border border-[#D1D5DB] px-3 py-2 text-sm font-mono" />
                <input required placeholder="Full shop address" value={shopAddress} onChange={(e) => setShopAddress(e.target.value)} className="rounded-lg border border-[#D1D5DB] px-3 py-2 text-sm sm:col-span-2" />
                <button
                  type="submit"
                  disabled={actionBusy}
                  className="rounded-lg bg-[#E65100] px-4 py-2 text-sm font-medium text-white hover:bg-[#CC4700] disabled:opacity-60 sm:col-span-2 cursor-pointer"
                >
                  {actionBusy ? 'Creating…' : 'Create organization'}
                </button>
              </form>
            </div>
          ) : section === 'dashboard' ? (
            <DashboardPage
              key={`dash-${refreshTick}`}
              services={services}
              organizationId={session.organizationId}
              onNavigate={setSection}
            />
          ) : section === 'customers' ? (
            <CustomersAgreementsPage
              key={`cust-${refreshTick}`}
              services={services}
              organizationId={session.organizationId}
              onSelectAgreement={(id) => {
                setSelectedAgreementId(id);
                setSection('controls');
              }}
            />
          ) : section === 'health' ? (
            <DeviceHealthPage
              key={`health-${refreshTick}`}
              services={services}
              organizationId={session.organizationId}
            />
          ) : section === 'controls' ? (
            <ControlsPage
              key={`ctrl-${selectedAgreementId}-${refreshTick}`}
              services={services}
              organizationId={session.organizationId}
              staffRole={session.role}
              initialAgreementId={selectedAgreementId}
            />
          ) : section === 'approvals' ? (
            <ApprovalsPage
              key={`apr-${refreshTick}`}
              services={services}
              organizationId={session.organizationId}
              currentUid={user.uid}
              staffRole={session.role}
            />
          ) : section === 'disputes' ? (
            <DisputesPage
              key={`disp-${refreshTick}`}
              services={services}
              organizationId={session.organizationId}
              staffRole={session.role}
            />
          ) : section === 'location' ? (
            <LocationAlertsPage
              key={`loc-${refreshTick}`}
              services={services}
              organizationId={session.organizationId}
              staffRole={session.role}
            />
          ) : section === 'restoration' ? (
            <RestorationMonitorPage
              key={`rest-${refreshTick}`}
              services={services}
              organizationId={session.organizationId}
            />
          ) : section === 'offline_release' ? (
            <OfflineReleasePage
              key={`off-${refreshTick}`}
              services={services}
              organizationId={session.organizationId}
              staffRole={session.role}
            />
          ) : section === 'audit' ? (
            <AuditLogPage
              key={`aud-${refreshTick}`}
              services={services}
              organizationId={session.organizationId}
            />
          ) : section === 'settings' ? (
            <SettingsPage
              key={`set-${refreshTick}`}
              services={services}
              organizationId={session.organizationId}
              mfaPanel={mfaPanel}
              orgManagementPanel={orgManagementPanel}
            />
          ) : section === 'payments' ? (
            <div className="grid grid-cols-1 gap-6 lg:grid-cols-2">
              {canRecordPayments && (
                <form onSubmit={handleRecordPayment} className="rounded-xl border border-[#E5E7EB] bg-white p-6 space-y-3">
                  <h2 className="text-base font-semibold text-[#111827]">Record payment</h2>
                  <input required placeholder="Agreement ID" value={payAgreementId} onChange={(e) => setPayAgreementId(e.target.value)} className="w-full rounded-lg border border-[#D1D5DB] px-3 py-2 text-sm font-mono" />
                  <div className="grid grid-cols-2 gap-3">
                    <input required type="number" step="0.01" min="1" placeholder="Amount (INR)" value={payAmountRupees} onChange={(e) => setPayAmountRupees(e.target.value)} className="rounded-lg border border-[#D1D5DB] px-3 py-2 text-sm tabular-nums" />
                    <select value={payMethod} onChange={(e) => setPayMethod(e.target.value as PaymentMethod)} className="rounded-lg border border-[#D1D5DB] bg-white px-3 py-2 text-sm">
                      <option value="CASH">Cash</option>
                      <option value="UPI_VERIFIED">UPI Verified</option>
                      <option value="BANK_TRANSFER">Bank Transfer</option>
                    </select>
                  </div>
                  <input placeholder="Reference number (optional)" value={payReference} onChange={(e) => setPayReference(e.target.value)} className="w-full rounded-lg border border-[#D1D5DB] px-3 py-2 text-sm" />
                  {payMethod === 'UPI_VERIFIED' && (
                    <label className="flex items-center gap-2 text-xs text-[#374151]">
                      <input type="checkbox" checked={payProviderVerified} onChange={(e) => setPayProviderVerified(e.target.checked)} />
                      Manually reconciled with payment provider / bank statement
                    </label>
                  )}
                  <button type="submit" disabled={actionBusy} className="rounded-lg bg-[#E65100] px-4 py-2 text-sm font-medium text-white hover:bg-[#CC4700] cursor-pointer">
                    Submit payment
                  </button>
                </form>
              )}
              {canReversePayments && (
                <form onSubmit={handleReversePayment} className="rounded-xl border border-[#E5E7EB] bg-white p-6 space-y-3">
                  <h2 className="text-base font-semibold text-[#111827]">Reverse payment</h2>
                  <input required placeholder="Payment ID" value={revPaymentId} onChange={(e) => setRevPaymentId(e.target.value)} className="w-full rounded-lg border border-[#D1D5DB] px-3 py-2 text-sm font-mono" />
                  <input required placeholder="Audit reason" value={revReason} onChange={(e) => setRevReason(e.target.value)} className="w-full rounded-lg border border-[#D1D5DB] px-3 py-2 text-sm" />
                  <button type="submit" disabled={actionBusy} className="rounded-lg border border-[#D1D5DB] bg-white px-4 py-2 text-sm font-medium hover:bg-[#F3F4F6] cursor-pointer">
                    Reverse payment
                  </button>
                </form>
              )}
            </div>
          ) : (
            <div className="space-y-6">
              <form onSubmit={handlePreviewEmi} className="grid grid-cols-2 gap-4 rounded-xl border border-[#E5E7EB] bg-white p-6 md:grid-cols-4">
                <div>
                  <label className="block text-xs font-medium text-[#6B7280]">Price (INR)</label>
                  <input type="number" required value={emiPrice} onChange={(e) => setEmiPrice(e.target.value)} className="mt-1 w-full rounded-lg border border-[#D1D5DB] px-3 py-2 text-sm tabular-nums" />
                </div>
                <div>
                  <label className="block text-xs font-medium text-[#6B7280]">Down payment</label>
                  <input type="number" required value={emiDown} onChange={(e) => setEmiDown(e.target.value)} className="mt-1 w-full rounded-lg border border-[#D1D5DB] px-3 py-2 text-sm tabular-nums" />
                </div>
                <div>
                  <label className="block text-xs font-medium text-[#6B7280]">Annual rate (%)</label>
                  <input type="number" step="0.01" required value={emiRatePct} onChange={(e) => setEmiRatePct(e.target.value)} className="mt-1 w-full rounded-lg border border-[#D1D5DB] px-3 py-2 text-sm tabular-nums" />
                </div>
                <div>
                  <label className="block text-xs font-medium text-[#6B7280]">Tenure (months)</label>
                  <input type="number" required value={emiTenure} onChange={(e) => setEmiTenure(e.target.value)} className="mt-1 w-full rounded-lg border border-[#D1D5DB] px-3 py-2 text-sm tabular-nums" />
                </div>
                <div>
                  <label className="block text-xs font-medium text-[#6B7280]">Fees (INR)</label>
                  <input type="number" required value={emiFee} onChange={(e) => setEmiFee(e.target.value)} className="mt-1 w-full rounded-lg border border-[#D1D5DB] px-3 py-2 text-sm tabular-nums" />
                </div>
                <div>
                  <label className="block text-xs font-medium text-[#6B7280]">Method</label>
                  <select value={emiMethod} onChange={(e) => setEmiMethod(e.target.value as InterestMethod)} className="mt-1 w-full rounded-lg border border-[#D1D5DB] bg-white px-3 py-2 text-sm">
                    <option value="FLAT_RATE">Flat rate</option>
                    <option value="REDUCING_BALANCE">Reducing balance</option>
                    <option value="ZERO_INTEREST">Zero interest</option>
                  </select>
                </div>
                <div>
                  <label className="block text-xs font-medium text-[#6B7280]">First due date</label>
                  <input type="date" required value={emiFirstDue} onChange={(e) => setEmiFirstDue(e.target.value)} className="mt-1 w-full rounded-lg border border-[#D1D5DB] px-3 py-2 text-sm" />
                </div>
                <div className="flex items-end">
                  <button type="submit" disabled={actionBusy} className="w-full rounded-lg bg-[#E65100] px-4 py-2 text-sm font-medium text-white hover:bg-[#CC4700] cursor-pointer">
                    Preview schedule
                  </button>
                </div>
              </form>

              {emiResult && (
                <div className="overflow-x-auto rounded-xl border border-[#E5E7EB] bg-white">
                  <div className="grid grid-cols-2 gap-4 border-b border-[#E5E7EB] p-5 text-sm md:grid-cols-4">
                    <div>
                      <span className="text-xs text-[#6B7280]">Principal</span>
                      <div className="font-mono font-semibold tabular-nums">{formatInrFromPaise(emiResult.principalPaise)}</div>
                    </div>
                    <div>
                      <span className="text-xs text-[#6B7280]">Total interest</span>
                      <div className="font-mono font-semibold tabular-nums">{formatInrFromPaise(emiResult.totalInterestPaise)}</div>
                    </div>
                    <div>
                      <span className="text-xs text-[#6B7280]">Monthly EMI</span>
                      <div className="font-mono font-semibold tabular-nums">{formatInrFromPaise(emiResult.regularInstallmentPaise)}</div>
                    </div>
                    <div>
                      <span className="text-xs text-[#6B7280]">Total repayment</span>
                      <div className="font-mono font-semibold tabular-nums">{formatInrFromPaise(emiResult.totalRepaymentPaise)}</div>
                    </div>
                  </div>
                  <table className="w-full min-w-[640px] border-collapse text-left text-sm">
                    <thead>
                      <tr className="border-b border-[#E5E7EB] text-xs font-medium text-[#6B7280]">
                        <th className="px-5 py-3">#</th>
                        <th className="px-5 py-3">Due date</th>
                        <th className="px-5 py-3 text-right">Amount</th>
                        <th className="px-5 py-3 text-right">Principal</th>
                        <th className="px-5 py-3 text-right">Interest</th>
                      </tr>
                    </thead>
                    <tbody className="divide-y divide-[#F3F4F6] font-mono text-xs tabular-nums">
                      {emiResult.installments.map((inst) => (
                        <tr key={inst.installmentNumber}>
                          <td className="px-5 py-2.5">{inst.installmentNumber}</td>
                          <td className="px-5 py-2.5">{inst.dueDate}</td>
                          <td className="px-5 py-2.5 text-right">{formatInrFromPaise(inst.amountDuePaise)}</td>
                          <td className="px-5 py-2.5 text-right">{formatInrFromPaise(inst.principalComponentPaise)}</td>
                          <td className="px-5 py-2.5 text-right">{formatInrFromPaise(inst.interestComponentPaise)}</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              )}
            </div>
          )}
        </main>
      </div>
    </div>
  );
}
