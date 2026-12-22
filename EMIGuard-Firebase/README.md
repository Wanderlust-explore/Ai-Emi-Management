# EMIGuard-Firebase

A production-oriented, multi-tenant **native Android** retail EMI financing ecosystem built for **Shivam Electronics** (and designed for future multi-retailer SaaS expansion), isolated cleanly from any separate Supabase repository.

## Two Independent Native Android Applications

| Application | Package ID | Audience | Artifact |
|---|---|---|---|
| **EMIGuard Admin** | `in.emiguard.admin` | Owners, Branch Managers, Sales, Collections, Accountants, Auditors | `EMIGuard-Admin-debug.apk` |
| **EMIGuard Customer** | `in.emiguard.customer` | Financed retail customers (EN / HI / GU) & consent-bound guarantors | `EMIGuard-Customer-debug.apk` |

Both apps use **Kotlin 2.0**, **Jetpack Compose**, **Material Design 3**, **Hilt**, **Room**, **DataStore**, **WorkManager**, and a shared **Firebase** backend (`asia-south1`).

## Build Environment Notice

This source tree was authored in a Node.js + Firebase CLI workspace **without** a Java JDK, Gradle, or Android SDK. Therefore:
- TypeScript Cloud Functions compilation and Node backend/EMI/transaction-integrity tests **were executed and passed** (see [`docs/audit/PHASE_3_IMPLEMENTATION_REPORT.md`](docs/audit/PHASE_3_IMPLEMENTATION_REPORT.md)).
- Android Gradle APK/AAB builds, Compose UI tests, Android Lint, and Java-backed Firebase Emulator tests are configured in the **repository-root** workflow [`../.github/workflows/ci.yml`](../.github/workflows/ci.yml) and Android Studio — **not** claimed as executed here.

## Quick Commands

```bash
# 1. Backend build & tests (works with Node 22)
cd functions
npm ci
npm run lint
npm run build
npm test

# 2. Firebase Emulator security-rule tests (requires Java 17+)
cd firebase
npm install
firebase emulators:exec --config ../firebase.json --project demo-emiguard-test --only firestore,storage "npm test"

# 3. Bootstrap Gradle wrapper (requires Gradle 8.11.1 or Android Studio)
gradle wrapper --gradle-version 8.11.1 --distribution-type bin

# 4. Build independent Debug APKs
./gradlew :app-admin:assembleDevDebug :app-customer:assembleDevDebug
```

## Documentation Index

- [Phase 3 Implementation Report](docs/audit/PHASE_3_IMPLEMENTATION_REPORT.md)
- [Firestore Transaction Integrity Report](docs/audit/FIRESTORE_TRANSACTION_INTEGRITY_REPORT.md)
- [GitHub CI Build Report](docs/audit/GITHUB_CI_BUILD_REPORT.md)
- [QR Scanner Validation Report](docs/audit/QR_SCANNER_VALIDATION_REPORT.md)
- [Remaining Blockers](docs/audit/REMAINING_BLOCKERS.md)
- [Android Studio Handover](docs/audit/17_ANDROID_STUDIO_HANDOVER.md)
- [Architecture](docs/ARCHITECTURE.md)
- [Firebase Setup](docs/FIREBASE_SETUP.md)
- [Firestore Schema](docs/FIRESTORE_SCHEMA.md)
- [Security Rules](docs/SECURITY_RULES.md)
- [Testing Guide](docs/TESTING_GUIDE.md)
- [Deployment Guide](docs/DEPLOYMENT_GUIDE.md)
