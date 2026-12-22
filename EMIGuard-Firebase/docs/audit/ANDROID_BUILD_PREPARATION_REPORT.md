# Android Build Preparation Report — EMIGuard-Firebase

**Date**: 2026-12-22

## 1. Environment Check
| Tool | Status | Notes |
| :--- | :--- | :--- |
| `node` | Installed (`v22.24.0`) | Used for Cloud Functions TS build & tests |
| `npm` | Installed (`10.9.9`) | Installed backend deps & ran tests |
| `firebase` CLI | Installed (`15.39.0`) | Emulator execution blocked by missing JDK |
| `git` | Installed (`2.34.1`) | Local repo initialized cleanly (no remote) |
| `java` / `javac` / `gradle` / Android SDK / `adb` | **Missing** | External blocker `ISS-011` |

## 2. Project Readiness Checklist (20 Modules)
- **Apps (`2`)**: `app-admin` (`in.emiguard.admin`), `app-customer` (`in.emiguard.customer`)
- **Core (`8`)**: `core-common`, `core-model`, `core-designsystem`, `core-network`, `core-firebase`, `core-database`, `core-security`, `core-testing`
- **Features (`10`)**: `feature-auth`, `feature-customers`, `feature-inventory`, `feature-sales`, `feature-agreements`, `feature-payments`, `feature-reports`, `feature-notifications`, `feature-support`, `feature-compatibility`
- **Room Schema Export**: `exportSchema = true` aligned in `EmiGuardDatabase.kt` (`ISS-012`).
- **Manifest Deep Link**: `android:launchMode="singleTop"` added to `CustomerMainActivity` alongside `emiguard://invite` intent filter.
- **Runtime Locale API**: Uses Android 13+ `LocaleManager` with API 26–32 `Configuration.setLocales` fallback (no extra `androidx.appcompat` dependency required).
- **Contract Alignment**: Fixed 4 Android-to-Cloud-Function payload mismatches caught by TypeScript lint (`validateStaffSession.authorized`, `registerCustomerDocument.documentType`, `saveNotificationPreferences` 6-flag payload, `createOrResolveDispute.resolutionNote`).

## 3. Exact First-Run Commands (Android Studio / Local Machine)
```bash
cd EMIGuard-Firebase
gradle wrapper --gradle-version 8.11.1
./gradlew assembleDevDebug testDevDebugUnitTest lintDevDebug
./gradlew connectedDevDebugAndroidTest
```

## 4. Honest Build Status
- **Build Readiness**: `43.8%` (`3.5 / 8` gates) — **NOT compiled**, **0 APKs/AABs** produced in this workspace due to `ISS-011`.
