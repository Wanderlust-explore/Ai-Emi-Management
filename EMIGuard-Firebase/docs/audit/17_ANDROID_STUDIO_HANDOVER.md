# 17 — Android Studio Handover Guide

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
5. Run backend verification:
   ```bash
   npm --prefix functions test
   ```
6. Run Firestore Emulator security rules tests (requires JDK 17+):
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

## 3. Critical Files to Fix First
- `functions/src/services.ts` (lines 1114–1115) & `functions/src/index.ts` (line 32, lines 69–75) — `ISS-001`, `ISS-003`
- `feature-auth/src/main/kotlin/in/emiguard/feature/auth/AuthFeature.kt` (lines 75–80) — `ISS-002`
- `app-admin/src/main/kotlin/in/emiguard/admin/AdminMainActivity.kt` (lines 138–139, 447, 537–540) — `ISS-004`, `ISS-005`
- `feature-sales/src/main/kotlin/in/emiguard/feature/sales/NewSaleWizardScreen.kt` (lines 66, 158) — `ISS-006`
- `core-security/src/main/kotlin/in/emiguard/core/security/FinancingProviderAndSecurity.kt` — **KEEP `REAL_RESTRICTIONS_ENABLED = false`**

## 4. Safety Reminder
Never commit real `google-services.json`, service account JSON keys, or release signing keystores to version control.
