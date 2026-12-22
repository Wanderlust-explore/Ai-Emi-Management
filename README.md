# EMIGuard-Firebase

**EMIGuard** is a multi-tenant, **native Android** retail EMI financing ecosystem initially built for **Shivam Electronics** (designed for multi-retailer SaaS expansion). It is completely isolated from any separate Supabase-based repository.

> **Important**: EMIGuard is **NOT** a web application, React app, PWA, or WebView wrapper. Both mobile apps are 100% native Kotlin + Jetpack Compose + Material Design 3 projects located inside [`EMIGuard-Firebase/`](./EMIGuard-Firebase/).

## Applications

| Application | Package ID | Purpose | CI Debug Artifact |
|---|---|---|---|
| **EMIGuard Admin** | `in.emiguard.admin` | Owners, branch managers, sales, collections, accountants, auditors | `EMIGuard-Admin-debug.apk` |
| **EMIGuard Customer** | `in.emiguard.customer` | Financed retail customers (EN / HI / GU) and consent-bound guarantors | `EMIGuard-Customer-debug.apk` |

## Architecture (20 Gradle Modules + Firebase Backend)

```text
EMIGuard-Firebase/
├── app-admin/              # Native Android Admin app (dev / staging / prod flavors)
├── app-customer/           # Native Android Customer app (EN / HI / GU, dev / staging / prod)
├── core-common/            # Shared utilities, money formatting, date helpers
├── core-model/             # Domain models & pure-Kotlin EMI engine
├── core-designsystem/      # Material 3 theme, typography, reusable components
├── core-network/           # Connectivity & network status helpers
├── core-firebase/          # Auth, Firestore, Functions, Storage, App Check gateway
├── core-database/          # Room offline cache & DataStore preferences
├── core-security/          # Session guard, QR validation, safety kill switch
├── feature-auth/           # Verified email/phone OTP auth + CameraX/ML Kit QR scanner
├── feature-customers/      # Customer KYC, guarantor, signature pad, private Storage uploads
├── feature-inventory/      # Product catalog, IMEI/serial inventory management
├── feature-sales/          # EMI sale wizard with authoritative product pricing
├── feature-agreements/     # Agreement lifecycle, installment schedule, PDF references
├── feature-payments/       # Manual cash/bank verification, receipts, reversals, pagination
├── feature-reports/        # Daily/range collection reports & audit summaries
├── feature-notifications/  # Notification preferences & lock-screen-safe messaging
├── feature-support/        # Dispute lifecycle & support contact workflows
├── feature-compatibility/  # Universal Android compatibility registry (14 OEMs)
├── functions/              # 20 Gen 2 TypeScript onCall Cloud Functions (asia-south1)
├── firebase/               # Firestore rules, Storage rules, 29 composite indexes, rules tests
├── shared/                 # Cross-language financial fixtures (Kotlin & TypeScript)
└── docs/                   # Architecture, setup, handover, and audit reports
```

## Safety & Compliance Boundaries

- **Simulated Device-Financing Mode Only**: Both kill switches are locked `false` (`REAL_RESTRICTIONS_ENABLED = false` in `core-security` and `REAL_DEVICE_RESTRICTIONS_ENABLED = false` in `functions/src/financingProvider.ts`). No root access, hidden APIs, exploits, or unauthorized device restrictions exist.
- **Verified Identity & App Check**: All callables enforce verified email/phone auth and App Check (`enforceAppCheck: true` outside the official Firebase Functions Emulator).
- **Strict Read-Before-Write Transactions**: Every Firestore transaction executes all reads/queries strictly before scheduling any write, enforced by `InMemoryTransactionalStore` in automated tests.
- **Isolated CI Only**: [`.github/workflows/ci.yml`](./.github/workflows/ci.yml) runs tests against isolated Firebase Emulators and builds debug APKs. It never deploys to production Firebase automatically.

## Setup & Build Commands

### 1. Backend Type-Check, Build & Tests (Node.js 22)

```bash
cd EMIGuard-Firebase/functions
npm ci
npm run lint
npm run build
npm test
```

### 2. Firebase Security Rules Tests (Requires Java 17+)

```bash
cd EMIGuard-Firebase/firebase
npm install
firebase emulators:exec --config ../firebase.json --project demo-emiguard-test \
  --only firestore,storage "npm test"
```

### 3. Android Build & Debug APKs (Requires JDK 17, Android SDK 35, Gradle 8.11.1 or Android Studio)

```bash
cd EMIGuard-Firebase
# Bootstrap Gradle wrapper if gradle-wrapper.jar is absent
gradle wrapper --gradle-version 8.11.1 --distribution-type bin

# Build both independent debug APKs (using dev example templates for local dry runs)
./gradlew :app-admin:assembleDevDebug :app-customer:assembleDevDebug
```

See [`EMIGuard-Firebase/docs/audit/17_ANDROID_STUDIO_HANDOVER.md`](./EMIGuard-Firebase/docs/audit/17_ANDROID_STUDIO_HANDOVER.md) for full Android Studio setup instructions.

## Root Workspace Scaffolding Note (`ISS-026`)

The minimal root files (`package.json`, `index.html`, `vite.config.ts`, `tsconfig.json`, `metadata.json`, `bun.lock`, `src/`) are empty container scaffolding required by the AI Studio authoring environment and are **not** part of EMIGuard's runtime or Android builds. All application source code lives under `EMIGuard-Firebase/`, and the canonical GitHub Actions workflow lives at `.github/workflows/ci.yml`.

## Current Environment Limitations & External Blockers

- **No JDK / Gradle / Android SDK in authoring workspace**: Android compilation, Compose UI tests, Android Lint, debug APK assembly, and Java-backed Firebase Emulator security-rules tests are **configured in CI** and **not yet executed here**.
- **External integrations pending credentials**: Live Firebase project configs (`google-services.json`), Play Integrity / App Check keys, verified automated UPI gateway (Razorpay/Cashfree/PhonePe), SMS/WhatsApp providers, Play Store signing keys, and authorized Android Enterprise / Zero-Touch device-financing approval with physical 14-OEM QA.
- See [`EMIGuard-Firebase/docs/audit/REMAINING_BLOCKERS.md`](./EMIGuard-Firebase/docs/audit/REMAINING_BLOCKERS.md) for full details.
