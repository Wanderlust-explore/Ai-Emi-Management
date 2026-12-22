# 17 — Android Studio Handover Guide (Phase 3 Updated)

## 1. Prerequisites
- **Android Studio**: Ladybug (2024.2+) or newer
- **Java JDK**: **17** (matching Gradle toolchain)
- **Android SDK**: API **35** (`compileSdk`/`targetSdk = 35`, `minSdk = 26`)
- **Node.js**: **22.x** + **npm 10+** + **Firebase CLI** (for Cloud Functions & Emulator)
- **Local Gradle**: 8.11.1 (to generate missing `gradle-wrapper.jar`)

## 2. First-Time Setup Steps
1. Open the **`EMIGuard-Firebase/`** directory (NOT the outer workspace root) in Android Studio.
2. Generate the missing Gradle wrapper JAR (one-time):
   ```bash
   cd EMIGuard-Firebase
   gradle wrapper --gradle-version 8.11.1
   ```
3. Copy `google-services.example.json` to `google-services.json` for each flavor you intend to build (`dev`, `staging`, `prod`) in both `app-admin/src/<flavor>/` and `app-customer/src/<flavor>/`, populated with real Firebase dev project credentials.
4. Sync Gradle in Android Studio and verify all 20 modules resolve cleanly (including CameraX + ML Kit dependencies in `feature-auth` and Compose Canvas signature / document picker in `feature-customers`).
5. Run backend TypeScript check & regression tests (already verified passing here — **23/23 tests**):
   ```bash
   npm --prefix functions run lint
   npm --prefix functions test
   ```
6. Run Firestore & Storage Emulator security rules tests (requires JDK 17+):
   ```bash
   cd firebase && npm install && cd ..
   firebase emulators:exec --config firebase.json --project demo-emiguard-test --only firestore,storage "npm --prefix firebase test"
   ```
7. Run Android compilation, unit tests, and Lint:
   ```bash
   ./gradlew assembleDevDebug testDevDebugUnitTest lintDevDebug
   ```
8. Run Compose instrumented tests on an API 34/35 emulator or device:
   ```bash
   ./gradlew connectedDevDebugAndroidTest
   ```
9. Push to GitHub to trigger the canonical root CI workflow **`/.github/workflows/ci.yml`** (the stale nested `EMIGuard-Firebase/.github/workflows/ci.yml` duplicate has been removed).

## 3. Phase 3 Stabilization Already Completed
- **P0 `ISS-023` (Firestore transaction ordering)**: `InMemoryTransactionalStore` now throws immediately on any `get`/`list`/`queryByField` after a write. All 5 violating transactions (9 read-after-write sites) in `functions/src/services.ts` were refactored to strict read → validate → compute → write order, and `storageBucket` initialization in `functions/src/index.ts` is now lazy. Backend suite is **23/23 passing** (`575 ms`).
- **P1 `ISS-024` (Root CI workflow)**: Canonical workflow moved to `/.github/workflows/ci.yml` with explicit Android SDK 35 / build-tools 35.0.0 installation, Gradle 8.11.1 wrapper bootstrap, isolated emulator rules test, `functions/lib` tracking warning, and App Check / kill-switch invariant checks.
- **P2 `ISS-025` / `ISS-026` (Repo hygiene)**: Verified 0 tracked `functions/lib` files locally, strengthened root `/.gitignore`, and added root `/README.md` explaining the minimal AI Studio runtime scaffold files vs. `EMIGuard-Firebase/`.
- **QR Scanner & KYC Uploads (`F-11`, `F-17`, `ISS-007`, `ISS-014`)**: Implemented CameraX + ML Kit `QrInviteScannerCard`, `SignaturePadDialog` PNG signature canvas, `OpenDocument` binary uploads with progress/cancel/retry, expanded `storage.rules` (`<5 MB`, strict MIME allowlist), and fixed `listGuarantors` / `listCustomerDocuments` org-level Firestore collection paths.
- **Financial & Localization Polish (`F-19`, `F-21`, `F-31`)**: Locked `NewSaleWizardScreen` to authoritative `listProducts()` catalog prices, added `PaymentsScreen` pagination + manual-vs-UPI disclosure, and expanded EN/HI/GU strings to 24 matching keys wired into `CustomerMainActivity`.
- All Android Kotlin updates compile only once JDK 17 + Android SDK 35 + Gradle wrapper are installed (`ISS-011`).

## 4. Safety & Source-Control Reminders
- Keep **`REAL_RESTRICTIONS_ENABLED = false`** and **`REAL_DEVICE_RESTRICTIONS_ENABLED = false`** until authorized Google DLC partner onboarding (`ISS-021`) and 14-OEM physical QA (`ISS-022`) are complete.
- Never commit real `google-services.json`, `.env`, service account JSON keys, release signing keystores, or generated `functions/lib/` outputs.
- If your remote GitHub clone still tracks `EMIGuard-Firebase/functions/lib/`, run `git rm -r --cached EMIGuard-Firebase/functions/lib` before pushing.
- A local Git repository exists inside `EMIGuard-Firebase/` with no remote configured.

