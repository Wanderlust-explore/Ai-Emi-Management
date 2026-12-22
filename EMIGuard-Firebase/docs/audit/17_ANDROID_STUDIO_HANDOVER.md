# 17 — Android Studio Handover Guide (Phase 2 Updated)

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
4. Sync Gradle in Android Studio and verify all 20 modules resolve cleanly.
5. Run backend TypeScript check & regression tests (already verified passing here):
   ```bash
   npm --prefix functions run lint
   npm --prefix functions test
   ```
6. Run Firestore Emulator security rules tests (15 tests written; requires JDK 17+):
   ```bash
   cd firebase && npm install && cd ..
   firebase emulators:exec --only firestore "npm --prefix firebase test"
   ```
7. Run Android compilation, unit tests, and Lint:
   ```bash
   ./gradlew assembleDevDebug testDevDebugUnitTest lintDevDebug
   ```
8. Run Compose instrumented tests on an API 34/35 emulator or device:
   ```bash
   ./gradlew connectedDevDebugAndroidTest
   ```

## 3. Phase 2 Stabilization Already Completed
All P0–P2 internally actionable backend fixes (`ISS-001`, `ISS-003`, `ISS-010`, `ISS-016`, `ISS-017`, `ISS-018`) are implemented and verified in Node.js (**21/21 tests passing**). Android source updates for `ISS-002`, `ISS-004`, `ISS-005`, `ISS-006`, `ISS-007` (partial), `ISS-008`, `ISS-009`, `ISS-012`, `ISS-013`, `ISS-014` (partial), and `ISS-015` (partial) are complete and ready for first Gradle compilation inside Android Studio.

## 4. Safety & Source-Control Reminders
- Keep **`REAL_RESTRICTIONS_ENABLED = false`** and **`REAL_DEVICE_RESTRICTIONS_ENABLED = false`** until authorized Google DLC partner onboarding (`ISS-021`) and 14-OEM physical QA (`ISS-022`) are complete.
- Never commit real `google-services.json`, `.env`, service account JSON keys, or release signing keystores.
- A local Git repository has been initialized inside `EMIGuard-Firebase/` with no remote configured.
