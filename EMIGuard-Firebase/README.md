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
- TypeScript Cloud Functions compilation and Node backend/EMI tests **were executed and passed** (`7/7`).
- Android Gradle APK/AAB builds, Compose UI tests, Android Lint, and Java-backed Firebase Emulator tests are fully configured in `.github/workflows/ci.yml` and Android Studio — **not** claimed as executed here.

## Quick Commands

```bash
# 1. Backend build & tests (works with Node 22)
cd functions
npm install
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

- [Architecture](docs/ARCHITECTURE.md)
- [Firebase Setup](docs/FIREBASE_SETUP.md)
- [Firestore Schema](docs/FIRESTORE_SCHEMA.md)
- [Security Rules](docs/SECURITY_RULES.md)
- [Admin App Guide](docs/ADMIN_APP_GUIDE.md)
- [Customer App Guide](docs/CUSTOMER_APP_GUIDE.md)
- [EMI Calculation](docs/EMI_CALCULATION.md)
- [Testing Guide](docs/TESTING_GUIDE.md)
- [Deployment Guide](docs/DEPLOYMENT_GUIDE.md)
- [Cost Estimation](docs/COST_ESTIMATION.md)
- [Privacy & Consent](docs/PRIVACY_AND_CONSENT.md)
- [Financing Provider Requirements](docs/FINANCING_PROVIDER_REQUIREMENTS.md)
- [Production Readiness](docs/PRODUCTION_READINESS.md)
- [Development Progress](DEVELOPMENT_PROGRESS.md)
