import { useState } from 'react';
import { ArrowUpRight, Check, Copy, ShieldCheck, Smartphone, Terminal } from 'lucide-react';
import { AdminPortal } from './components/AdminPortal';

type OnboardingFlowKey = 'owner' | 'staff' | 'customer';

const ONBOARDING_FLOWS: Record<
  OnboardingFlowKey,
  {
    label: string;
    title: string;
    summary: string;
    steps: Array<{ index: string; heading: string; detail: string }>;
  }
> = {
  owner: {
    label: 'Owner Setup',
    title: 'First-time shop owner registration without login deadlocks',
    summary:
      'Verified email or phone accounts without an active staff membership enter a restricted onboarding state with zero access to other shops. Completing the setup wizard atomically creates the organization, initial branch, and scoped OWNER role.',
    steps: [
      {
        index: '01',
        heading: 'Create account & verify identity',
        detail:
          'Register with email/password (confirmation and visibility toggle included) or Phone OTP. Email verification is enforced before onboarding opens.',
      },
      {
        index: '02',
        heading: 'Complete persistent shop wizard',
        detail:
          'Enter shop name, unique slug ID, owner name, address, city, state, 6-digit PIN code, optional GSTIN, main branch, and support/UPI info. Drafts persist in DataStore across restarts.',
      },
      {
        index: '03',
        heading: 'Atomic backend bootstrap',
        detail:
          'Cloud Function createOrganization validates inputs, checks idempotency keys, prevents duplicate org hijacking, writes user_staff_links, and logs ORGANIZATION_CREATED.',
      },
      {
        index: '04',
        heading: 'Verified Admin Console access',
        detail:
          'Only after backend confirmation does the app clear the draft, set active tenant context, verify staff session, and navigate to the Admin Dashboard.',
      },
    ],
  },
  staff: {
    label: 'Staff Invite',
    title: 'Role-scoped staff onboarding via expiring one-time tokens',
    summary:
      'Owners and platform admins generate single-use ST-... invitation codes restricted to non-privileged roles, specific branches, and optional intended email or phone numbers.',
    steps: [
      {
        index: '01',
        heading: 'Generate invitation in Settings',
        detail:
          'Owner selects role (Branch Manager, Sales Executive, Accountant, Collection Executive, or Auditor), branch, and optional email restriction. Only the SHA-256 hash is stored.',
      },
      {
        index: '02',
        heading: 'Staff verifies account',
        detail:
          'The invited team member installs EMIGuard Admin, creates their own account, and verifies email or mobile number via OTP.',
      },
      {
        index: '03',
        heading: 'Redeem code with rate limiting',
        detail:
          'Under Join With Invite, acceptStaffInvitation verifies org match, expiry (48h default), email/phone lock, and 5-attempt rate limits before activating membership.',
      },
      {
        index: '04',
        heading: 'Instant revocation support',
        detail:
          'Revoking a member immediately updates staff_memberships and user_staff_links, blocking future sessions and surfacing revocation notices cleanly.',
      },
    ],
  },
  customer: {
    label: 'Customer QR',
    title: 'Agreement linking separated from device-control enrollment',
    summary:
      'Customers can scan their shop invitation QR before or after creating an account. Pending invites are retained safely through email verification and linked strictly through Cloud Functions.',
    steps: [
      {
        index: '01',
        heading: 'Shop creates sale & QR invite',
        detail:
          'Admin registers customer, smartphone IMEI, and EMI agreement, then calls createCustomerInvitation to issue a 128-bit single-use EG-... token with zero embedded PII.',
      },
      {
        index: '02',
        heading: 'Customer scans QR or registers',
        detail:
          'Customer opens EMIGuard, scans the QR (or enters code manually), and completes email registration + verification or Phone OTP sign-in.',
      },
      {
        index: '03',
        heading: 'Consent & atomic redemption',
        detail:
          'After accepting agreement terms and privacy notice, redeemCustomerInvitation binds customer, agreement, installments, and user_links atomically.',
      },
      {
        index: '04',
        heading: 'Live schedule & clear safety mode',
        detail:
          'Customer sees real installment dues, receipts, and disputes. OS-level commercial device locks remain hard-disabled pending authorized partner integration.',
      },
    ],
  },
};

const CONFIG_STATUS = [
  {
    item: 'Admin Staging Config',
    location: 'app-admin/src/staging/google-services.json',
    state: 'Template only',
    note: 'Add real Firebase staging file (in.emiguard.admin.staging)',
  },
  {
    item: 'Customer Staging Config',
    location: 'app-customer/src/staging/google-services.json',
    state: 'Template only',
    note: 'Add real Firebase staging file (in.emiguard.customer.staging)',
  },
  {
    item: 'Cloud Functions Region',
    location: 'functions/src/index.ts',
    state: 'Configured',
    note: 'asia-south1 · App Check enforced outside official emulator',
  },
  {
    item: 'Firestore Security Rules',
    location: 'firebase/firestore.rules',
    state: 'Hardened',
    note: 'Global default-deny · hashed invites & rate-limit buckets blocked',
  },
  {
    item: 'Command & Token Signing',
    location: 'functions/src/deviceControlEngine.ts',
    state: 'ECDSA P-256',
    note: 'Private key server-side only; verify-only public key ring in Kotlin',
  },
  {
    item: 'Device Restrictions Kill Switch',
    location: 'shared/device-restriction-config.json',
    state: 'Disabled (false)',
    note: 'All 7 flags false; simulated provider only pending partner authorization',
  },
  {
    item: 'Gradle Wrapper JAR',
    location: 'gradle/wrapper/gradle-wrapper.jar',
    state: 'Verified SHA-256',
    note: 'Gradle 8.11.1 wrapper added; Android/APK build runs in GitHub Actions',
  },
];

const REPO_URL = 'https://github.com/Wanderlust-explore/Ai-Emi-Management';

function AdminIconMark() {
  return (
    <svg viewBox="0 0 108 108" className="h-14 w-14 shrink-0 rounded-2xl" aria-label="EMIGuard Admin icon">
      <rect width="108" height="108" rx="22" fill="#171B21" />
      <path d="M0,0H108V58L0,92Z" fill="#21262E" />
      <path d="M0,84L108,66V108H0Z" fill="#E65100" fillOpacity="0.18" />
      <path
        d="M54,26C61,29.5 69,31.5 76,33L76,49C76,65 66,75.5 54,82C42,75.5 32,65 32,49L32,33C39,31.5 47,29.5 54,26Z"
        fill="#E65100"
      />
      <path
        d="M54,30C60,33 66.5,34.7 72,36L72,49C72,62.5 63.8,71.5 54,77C44.2,71.5 36,62.5 36,49L36,36C41.5,34.7 48,33 54,30Z"
        fill="#FF7A1A"
      />
      <rect x="44.5" y="38.5" width="19" height="29" rx="3" fill="#FFFFFF" />
      <rect x="46.8" y="41.5" width="14.4" height="21" rx="1.5" fill="#171B21" />
      <rect x="49.2" y="53.5" width="2.6" height="6.4" rx="0.9" fill="#FFE5D0" />
      <rect x="52.7" y="49.5" width="2.6" height="10.4" rx="0.9" fill="#FF7A1A" />
      <rect x="56.2" y="45.5" width="2.6" height="14.4" rx="0.9" fill="#FFFFFF" />
      <rect x="50.1" y="64.2" width="7.8" height="1.8" rx="0.9" fill="#434C5B" />
    </svg>
  );
}

function CustomerIconMark() {
  return (
    <svg viewBox="0 0 108 108" className="h-14 w-14 shrink-0 rounded-2xl" aria-label="EMIGuard Customer icon">
      <rect width="108" height="108" rx="22" fill="#E65100" />
      <path d="M0,0H108V48L0,84Z" fill="#FF7A1A" />
      <path d="M0,84L108,64V108H0Z" fill="#4A1800" fillOpacity="0.22" />
      <path
        d="M54,28.5C61,32 69,34 76,35.5L76,51.5C76,67.5 66,78 54,84.5C42,78 32,67.5 32,51.5L32,35.5C39,34 47,32 54,28.5Z"
        fill="#4A1800"
        fillOpacity="0.24"
      />
      <path
        d="M54,26C61,29.5 69,31.5 76,33L76,49C76,65 66,75.5 54,82C42,75.5 32,65 32,49L32,33C39,31.5 47,29.5 54,26Z"
        fill="#FFFFFF"
      />
      <path
        d="M54,30C60,33 66.5,34.7 72,36L72,49C72,62.5 63.8,71.5 54,77C44.2,71.5 36,62.5 36,49L36,36C41.5,34.7 48,33 54,30Z"
        fill="#FFF4EC"
      />
      <rect x="44.5" y="38.5" width="19" height="29" rx="3" fill="#171B21" />
      <rect x="46.8" y="41.5" width="14.4" height="21" rx="1.5" fill="#21262E" />
      <path
        d="M49.4,52.2L52.6,55.4L58.8,49.0"
        fill="none"
        stroke="#FF7A1A"
        strokeWidth="3"
        strokeLinecap="round"
        strokeLinejoin="round"
      />
      <rect x="50.1" y="64.2" width="7.8" height="1.8" rx="0.9" fill="#94A3B8" />
    </svg>
  );
}

export default function App() {
  const [activeFlow, setActiveFlow] = useState<OnboardingFlowKey>('owner');
  const [copiedKey, setCopiedKey] = useState<string | null>(null);
  const [showAdmin, setShowAdmin] = useState(false);

  const flow = ONBOARDING_FLOWS[activeFlow];

  if (showAdmin) {
    return <AdminPortal onExit={() => setShowAdmin(false)} />;
  }

  const handleCopy = async (key: string, text: string) => {
    try {
      await navigator.clipboard.writeText(text);
      setCopiedKey(key);
      window.setTimeout(() => setCopiedKey(null), 1800);
    } catch {
      setCopiedKey(null);
    }
  };

  return (
    <div className="min-h-screen bg-[#F7F8FA] text-[#111827] font-sans">
      {/* Top Bar Contract: 3 zones separated by gap-8 */}
      <header className="sticky top-0 z-20 bg-[#F7F8FA]/95 backdrop-blur border-b border-[#E5E7EB]">
        <div className="mx-auto flex max-w-6xl items-center justify-between gap-8 px-6 py-4">
          <a
            href="#top"
            className="text-lg font-bold tracking-tight text-[#111827] whitespace-nowrap shrink-0"
          >
            EMIGuard
          </a>

          <nav className="hidden md:flex items-center gap-6 text-sm font-medium text-[#4B5563]">
            <a href="#apps" className="hover:text-[#111827] transition-colors whitespace-nowrap shrink-0">
              Applications
            </a>
            <a href="#onboarding" className="hover:text-[#111827] transition-colors whitespace-nowrap shrink-0">
              Onboarding
            </a>
            <a href="#status" className="hover:text-[#111827] transition-colors whitespace-nowrap shrink-0">
              Status
            </a>
            <a href="#install" className="hover:text-[#111827] transition-colors whitespace-nowrap shrink-0">
              Install
            </a>
          </nav>

          <button
            type="button"
            onClick={() => setShowAdmin(true)}
            className="rounded-lg bg-[#E65100] px-4 py-2 text-sm font-medium text-white hover:bg-[#CC4700] transition-colors whitespace-nowrap shrink-0 cursor-pointer focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[#E65100]"
          >
            Admin Console
          </button>
        </div>
      </header>

      <main id="top" className="mx-auto max-w-6xl px-6">
        {/* Hero Split */}
        <section className="grid grid-cols-1 lg:grid-cols-12 gap-10 py-14 lg:py-20 items-stretch border-b border-[#E5E7EB]">
          <div className="lg:col-span-7 flex flex-col justify-center">
            <p className="text-sm font-medium text-[#4B5563]">
              Native Android · Kotlin &amp; Jetpack Compose · Firebase Backend
            </p>
            <h1 className="mt-4 max-w-2xl text-[clamp(2.25rem,4vw,3.5rem)] font-bold leading-[1.08] tracking-tight text-[#111827] [text-wrap:balance]">
              Multi-tenant retail EMI management built for two native apps.
            </h1>
            <p className="mt-5 max-w-xl text-base leading-relaxed text-[#4B5563]">
              This preview serves as the project hub for the <span className="font-mono text-sm text-[#111827]">EMIGuard-Firebase/</span> codebase—no private customer data, credentials, or duplicate admin console is exposed here.
            </p>
            <div className="mt-8 flex flex-wrap items-center gap-4">
              <a
                href={REPO_URL}
                target="_blank"
                rel="noreferrer"
                className="inline-flex items-center gap-2 rounded-lg bg-[#111827] px-5 py-2.5 text-sm font-medium text-white hover:bg-[#1F2937] transition-colors whitespace-nowrap shrink-0"
              >
                Open GitHub Repository
                <ArrowUpRight className="h-4 w-4" aria-hidden="true" />
              </a>
              <a
                href="#status"
                className="inline-flex items-center gap-2 rounded-lg border border-[#D1D5DB] bg-white px-5 py-2.5 text-sm font-medium text-[#111827] hover:bg-[#F3F4F6] transition-colors whitespace-nowrap shrink-0"
              >
                View Staging Checklist
              </a>
            </div>
          </div>

          <div className="lg:col-span-5 flex flex-col justify-between rounded-2xl border border-[#E5E7EB] bg-white p-6">
            <div className="flex items-center gap-4 pb-6 border-b border-[#F3F4F6]">
              <AdminIconMark />
              <div className="min-w-0">
                <h2 className="text-base font-semibold text-[#111827]">EMIGuard Admin</h2>
                <p className="mt-0.5 text-sm text-[#4B5563] font-mono truncate">in.emiguard.admin</p>
                <p className="mt-1 text-xs text-[#6B7280]">Owner setup · Staff invites · Sales · Reversals</p>
              </div>
            </div>

            <div className="flex items-center gap-4 py-6 border-b border-[#F3F4F6]">
              <CustomerIconMark />
              <div className="min-w-0">
                <h2 className="text-base font-semibold text-[#111827]">EMIGuard Customer</h2>
                <p className="mt-0.5 text-sm text-[#4B5563] font-mono truncate">in.emiguard.customer</p>
                <p className="mt-1 text-xs text-[#6B7280]">Email/OTP auth · QR linking · Dues · Disputes</p>
              </div>
            </div>

            <div className="pt-5 text-xs text-[#4B5563] leading-relaxed">
              Commercial OS-level device restrictions remain <span className="font-mono font-medium text-[#111827]">false</span> in both Kotlin and TypeScript until official partner authorization is completed.
            </div>
          </div>
        </section>

        {/* Applications Section */}
        <section id="apps" className="py-16 border-b border-[#E5E7EB]">
          <div className="max-w-2xl">
            <h2 className="text-2xl font-semibold tracking-tight text-[#111827]">
              Two focused Android applications, one Firebase backend
            </h2>
            <p className="mt-2 text-sm leading-relaxed text-[#4B5563]">
              Demo, development (emulator), staging, and production flavors remain cleanly separated by package suffix and Firebase configuration files.
            </p>
          </div>

          <div className="mt-8 grid grid-cols-1 lg:grid-cols-12 gap-6">
            <article className="lg:col-span-7 rounded-2xl border border-[#E5E7EB] bg-white p-6">
              <div className="flex items-center justify-between gap-4">
                <h3 className="text-lg font-semibold text-[#111827]">01. EMIGuard Admin</h3>
                <Smartphone className="h-5 w-5 text-[#6B7280]" aria-hidden="true" />
              </div>
              <p className="mt-2 text-sm text-[#4B5563] leading-relaxed">
                Built for shop owners, branch managers, sales staff, accountants, and auditors. Includes first-time shop onboarding wizard, expiring staff invitations, customer registration, IMEI inventory, EMI sale wizard, payment ledger, cross-day reversals, PDF receipts, and audit logs.
              </p>
              <div className="mt-5 grid grid-cols-1 sm:grid-cols-2 gap-3 text-xs font-mono text-[#374151]">
                <div className="rounded-lg bg-[#F7F8FA] px-3 py-2">demo · in.emiguard.admin.demo</div>
                <div className="rounded-lg bg-[#F7F8FA] px-3 py-2">dev · in.emiguard.admin.dev</div>
                <div className="rounded-lg bg-[#F7F8FA] px-3 py-2">staging · in.emiguard.admin.staging</div>
                <div className="rounded-lg bg-[#F7F8FA] px-3 py-2">prod · in.emiguard.admin</div>
              </div>
            </article>

            <article className="lg:col-span-5 rounded-2xl border border-[#E5E7EB] bg-white p-6">
              <div className="flex items-center justify-between gap-4">
                <h3 className="text-lg font-semibold text-[#111827]">02. EMIGuard Customer</h3>
                <ShieldCheck className="h-5 w-5 text-[#6B7280]" aria-hidden="true" />
              </div>
              <p className="mt-2 text-sm text-[#4B5563] leading-relaxed">
                Customers sign in with verified email or Phone OTP, scan a single-use QR invitation, review terms, and track upcoming installments, receipts, language preferences (English, Hindi, Gujarati), and support disputes.
              </p>
              <div className="mt-5 grid grid-cols-1 gap-3 text-xs font-mono text-[#374151]">
                <div className="rounded-lg bg-[#F7F8FA] px-3 py-2">staging · in.emiguard.customer.staging</div>
                <div className="rounded-lg bg-[#F7F8FA] px-3 py-2">prod · in.emiguard.customer</div>
              </div>
            </article>
          </div>
        </section>

        {/* Interactive Onboarding Flow Explorer */}
        <section id="onboarding" className="py-16 border-b border-[#E5E7EB]">
          <div className="flex flex-col md:flex-row md:items-end md:justify-between gap-6">
            <div className="max-w-2xl">
              <h2 className="text-2xl font-semibold tracking-tight text-[#111827]">
                Authentication and onboarding workflows
              </h2>
              <p className="mt-2 text-sm text-[#4B5563]">
                Switch flows to review how registration, verification, and server-side membership creation work across both apps.
              </p>
            </div>

            <div className="inline-flex items-center gap-1 rounded-lg bg-[#EBEEF2] p-1 self-start">
              {(Object.keys(ONBOARDING_FLOWS) as OnboardingFlowKey[]).map((key) => (
                <button
                  key={key}
                  type="button"
                  onClick={() => setActiveFlow(key)}
                  className={`rounded-md px-3 py-1.5 text-sm font-medium transition-colors whitespace-nowrap shrink-0 cursor-pointer ${
                    activeFlow === key
                      ? 'bg-white text-[#111827] shadow-xs'
                      : 'text-[#4B5563] hover:text-[#111827]'
                  }`}
                >
                  {ONBOARDING_FLOWS[key].label}
                </button>
              ))}
            </div>
          </div>

          <div className="mt-8 rounded-2xl border border-[#E5E7EB] bg-white p-6 lg:p-8">
            <h3 className="text-lg font-semibold text-[#111827]">{flow.title}</h3>
            <p className="mt-2 max-w-3xl text-sm leading-relaxed text-[#4B5563]">{flow.summary}</p>

            <div className="mt-8 grid grid-cols-1 md:grid-cols-2 lg:grid-cols-4 gap-6">
              {flow.steps.map((step) => (
                <div key={step.index} className="pt-4 border-t border-[#E5E7EB]">
                  <div className="text-xs font-mono text-[#E65100] tabular-nums">{step.index}</div>
                  <h4 className="mt-2 text-sm font-semibold text-[#111827]">{step.heading}</h4>
                  <p className="mt-1.5 text-sm leading-relaxed text-[#4B5563]">{step.detail}</p>
                </div>
              ))}
            </div>
          </div>
        </section>

        {/* Configuration & Artifact Status */}
        <section id="status" className="py-16 border-b border-[#E5E7EB]">
          <div className="max-w-2xl">
            <h2 className="text-2xl font-semibold tracking-tight text-[#111827]">
              Firebase configuration &amp; APK status
            </h2>
            <p className="mt-2 text-sm text-[#4B5563]">
              Live staging credentials are never hardcoded or committed here. Downloadable APKs are published exclusively by GitHub Actions after pushing commits to the repository.
            </p>
          </div>

          <div className="mt-8 overflow-x-auto rounded-2xl border border-[#E5E7EB] bg-white">
            <table className="w-full min-w-[640px] text-left border-collapse">
              <thead>
                <tr className="border-b border-[#E5E7EB] text-xs font-medium text-[#6B7280]">
                  <th className="px-6 py-3.5">Component</th>
                  <th className="px-6 py-3.5">Path / Setting</th>
                  <th className="px-6 py-3.5">Current State</th>
                  <th className="px-6 py-3.5">Notes</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-[#F3F4F6] text-sm">
                {CONFIG_STATUS.map((row) => (
                  <tr key={row.item}>
                    <td className="px-6 py-4 font-medium text-[#111827] whitespace-nowrap">{row.item}</td>
                    <td className="px-6 py-4 font-mono text-xs text-[#374151]">{row.location}</td>
                    <td className="px-6 py-4 font-medium text-[#111827] whitespace-nowrap">{row.state}</td>
                    <td className="px-6 py-4 text-[#4B5563]">{row.note}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>

          <div className="mt-5 flex flex-wrap items-center gap-6 text-sm">
            <a
              href={`${REPO_URL}/actions`}
              target="_blank"
              rel="noreferrer"
              className="inline-flex items-center gap-1.5 font-medium text-[#E65100] hover:underline"
            >
              Open GitHub Actions for APK Artifacts
              <ArrowUpRight className="h-4 w-4" aria-hidden="true" />
            </a>
            <span className="text-[#6B7280]">
              Artifacts: EMIGuard-Admin-demo.apk · EMIGuard-Customer-demo.apk · Admin/Customer staging (when secrets are set)
            </span>
          </div>
        </section>

        {/* Installation & Verification Commands */}
        <section id="install" className="py-16">
          <div className="max-w-2xl">
            <h2 className="text-2xl font-semibold tracking-tight text-[#111827]">
              Staging setup &amp; verification commands
            </h2>
            <p className="mt-2 text-sm text-[#4B5563]">
              Follow the full guide in <span className="font-mono text-xs text-[#111827]">EMIGuard-Firebase/docs/FIREBASE_STAGING_SETUP_GUIDE.md</span> to connect your own Firebase project, register SHA-1/SHA-256 keys, and run emulator tests.
            </p>
          </div>

          <div className="mt-8 grid grid-cols-1 md:grid-cols-2 gap-6">
            {[
              {
                key: 'backend',
                title: 'Run backend lint & tests',
                cmd: 'npm --prefix EMIGuard-Firebase/functions run lint && npm --prefix EMIGuard-Firebase/functions test',
              },
              {
                key: 'apk',
                title: 'Build Demo & Staging APKs locally',
                cmd: './gradlew :app-admin:assembleDemoDebug :app-customer:assembleDemoDebug :app-admin:assembleStagingDebug :app-customer:assembleStagingDebug',
              },
            ].map((block) => (
              <div key={block.key} className="rounded-2xl border border-[#E5E7EB] bg-white p-5">
                <div className="flex items-center justify-between gap-4">
                  <div className="flex items-center gap-2 text-sm font-semibold text-[#111827]">
                    <Terminal className="h-4 w-4 text-[#6B7280]" aria-hidden="true" />
                    <span>{block.title}</span>
                  </div>
                  <button
                    type="button"
                    onClick={() => handleCopy(block.key, block.cmd)}
                    className="inline-flex items-center gap-1.5 rounded-md border border-[#E5E7EB] px-2.5 py-1 text-xs font-medium text-[#374151] hover:bg-[#F3F4F6] transition-colors cursor-pointer whitespace-nowrap shrink-0"
                  >
                    {copiedKey === block.key ? (
                      <>
                        <Check className="h-3.5 w-3.5 text-[#15803D]" aria-hidden="true" />
                        Copied
                      </>
                    ) : (
                      <>
                        <Copy className="h-3.5 w-3.5" aria-hidden="true" />
                        Copy
                      </>
                    )}
                  </button>
                </div>
                <pre className="mt-3 overflow-x-auto rounded-lg bg-[#111827] px-4 py-3 text-xs font-mono leading-relaxed text-[#F3F4F6]">
                  <code>{block.cmd}</code>
                </pre>
              </div>
            ))}
          </div>
        </section>
      </main>

      <footer className="border-t border-[#E5E7EB] bg-white">
        <div className="mx-auto flex max-w-6xl flex-col sm:flex-row items-start sm:items-center justify-between gap-4 px-6 py-8 text-xs text-[#6B7280]">
          <p>EMIGuard-Firebase · Native Android project portal (no private data or Firebase secrets served here)</p>
          <a
            href={REPO_URL}
            target="_blank"
            rel="noreferrer"
            className="font-medium text-[#374151] hover:text-[#111827]"
          >
            Wanderlust-explore/Ai-Emi-Management
          </a>
        </div>
      </footer>
    </div>
  );
}
