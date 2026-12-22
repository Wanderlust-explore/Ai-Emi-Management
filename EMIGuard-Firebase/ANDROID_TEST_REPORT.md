# EMIGuard-Firebase — Android Test Report

**Date**: 2026-12-21  
**Status Distinction**: Clearly separates executed tests from tests blocked by missing JDK/Android SDK/Emulator in this environment.

## Executed Here (Static Audit + Shared Backend Parity)

- **Kotlin Static Import & Structure Audit (33 `.kt` files)**: **PASS** (0 missing Compose/dp/layout imports after fixing 4 files; 0 ProGuard backtick errors; 0 legacy `"devicelock"` strings).
- **Shared Financial Fixture Parity**: Executed via Node backend (`functions/test/emi-and-backend.test.ts` against `shared/financial-test-fixtures.json`) — **6/6 PASS** (mirrors `EmiCalculator.kt`).

## NOT Executed Here (Requires Java 17 + Android SDK + Gradle + Emulator)

| Suite / Module | File(s) | Status |
|---|---|---|
| EMI Calculator JUnit (`core-model`) | `EmiCalculatorTest.kt` | **NOT RUN** (no JDK/Gradle) |
| Security & Simulated Provider JUnit (`core-security`) | `SecurityAndProviderTest.kt` | **NOT RUN** (no JDK/Gradle) |
| Compatibility & Safe Restoration JUnit (`core-security`) | `CompatibilityAndSafetyTest.kt` | **NOT RUN** (no JDK/Gradle) |
| Admin Dashboard Unit Test (`app-admin`) | `AdminDashboardStateTest.kt` | **NOT RUN** (no JDK/Gradle) |
| Customer Balance Formatting Unit Test (`app-customer`) | `CustomerBalanceFormattingTest.kt` | **NOT RUN** (no JDK/Gradle) |
| Admin Compose UI Test (`app-admin`) | `AdminSignInComposeTest.kt` | **NOT RUN** (no Emulator) |
| Customer Compose UI Test (`app-customer`) | `CustomerOnboardingComposeTest.kt` | **NOT RUN** (no Emulator) |
| Android Lint (`app-admin`, `app-customer`) | `lintDevDebug` (`abortOnError = true`) | **NOT RUN** (no SDK) |
| Android Emulator E2E (Android 14 / 15 / 16) | Phone & tablet manual/UI flows | **NOT RUN** (no `emulator`/`adb`) |

> **Important**: Even once executed on Android Emulators, emulator results **do not** prove physical manufacturer compatibility across Samsung, Xiaomi, Oppo, Vivo, etc. Physical-device QA must be recorded separately in `docs/PHYSICAL_DEVICE_QA_MATRIX.md`.

## How to Run Full Android Suites

1. Push `EMIGuard-Firebase/` to GitHub to trigger `.github/workflows/ci.yml` (`android-shared-and-unit-tests`, `android-admin-build`, `android-customer-build`), **or**
2. Open `EMIGuard-Firebase/` in Android Studio (JDK 17, Android SDK 35) and run:
   - `./gradlew :core-common:test :core-model:test :core-security:testDebugUnitTest :app-admin:testDevDebugUnitTest :app-customer:testDevDebugUnitTest :app-admin:lintDevDebug :app-customer:lintDevDebug`
   - Connect an Android 14/15/16 emulator and run `./gradlew :app-admin:connectedDevDebugAndroidTest :app-customer:connectedDevDebugAndroidTest`.
