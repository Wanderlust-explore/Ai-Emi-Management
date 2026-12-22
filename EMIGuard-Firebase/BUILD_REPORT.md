# EMIGuard-Firebase — Build Report

**Date**: 2026-12-21  
**Workspace Toolchain**: Node.js `v22.24.0`, npm `10.9.9`, Firebase CLI `15.39.0`  
**Missing Toolchain**: Java JDK (`java`/`javac`), Gradle (`gradle`), Android SDK (`sdkmanager`), `adb`, Android Emulator (`emulator`)

## Honest Build Status Summary

| Target | Status | Details |
|---|---|---|
| Cloud Functions TypeScript (`functions/`) | **COMPILED & TESTED** | `tsc` succeeded; **14/14** Node.js tests passed |
| All 20 Gradle Modules (structural) | **VERIFIED** | 20 declared in `settings.gradle.kts`, 0 missing `build.gradle.kts` |
| All 14 JSON Configuration Files | **VALID** | Parsed cleanly with 0 JSON syntax errors |
| Static Kotlin Audit (33 `.kt` files) | **PASSED AFTER FIXES** | Fixed 4 missing `dp` imports, ProGuard backticks, `DEVICE_LOCK_SERVICE` typo, Hilt/Firebase init ordering |
| `:app-admin:assembleDevDebug` (`EMIGuard-Admin-debug.apk`) | **NOT BUILT HERE (EXTERNALLY BLOCKED)** | Requires Java 17 + Android SDK + Gradle; run `.github/workflows/ci.yml` on GitHub Actions or open in Android Studio |
| `:app-customer:assembleDevDebug` (`EMIGuard-Customer-debug.apk`) | **NOT BUILT HERE (EXTERNALLY BLOCKED)** | Requires Java 17 + Android SDK + Gradle; run `.github/workflows/ci.yml` on GitHub Actions or open in Android Studio |
| Android Lint (`lintDevDebug`) | **NOT RUN HERE** | Enabled with `abortOnError = true` in both app modules for CI/local runs |

## Real Issues Found & Fixed During Stabilization

1. **Missing `import androidx.compose.ui.unit.dp` (4 real Kotlin compile errors)**:
   - `feature-sales/src/main/kotlin/in/emiguard/feature/sales/NewSaleWizardScreen.kt`
   - `feature-agreements/src/main/kotlin/in/emiguard/feature/agreements/AgreementsScreen.kt`
   - `feature-support/src/main/kotlin/in/emiguard/feature/support/SupportScreen.kt`
   - `app-customer/src/main/kotlin/in/emiguard/customer/CustomerMainActivity.kt`
2. **Invalid ProGuard/R8 rule syntax (2 release build blockers)**:
   - Removed Kotlin backticks around `` `in` `` in `app-admin/proguard-rules.pro` and `app-customer/proguard-rules.pro`.
3. **Firebase/Hilt initialization ordering bug (2 startup crash risks)**:
   - Deferred `FirebaseAuth`, `FirebaseFirestore`, `FirebaseFunctions`, and `FirebaseStorage` injection via `dagger.Lazy<...>` in `EmiGuardAdminApp.kt` and `EmiGuardCustomerApp.kt` so `FirebaseApp.initializeApp(this)` and `FirebaseAppCheck.installAppCheckProviderFactory(...)` execute first.
   - Added `AtomicBoolean` idempotency guard to `EmulatorConfig.attachIfEnabled(...)`.
4. **Android 14+ API constant bug**:
   - Replaced incorrect `"devicelock"` string with documented `Context.DEVICE_LOCK_SERVICE` (`"device_lock"`) guarded by `Build.VERSION_CODES.UPSIDE_DOWN_CAKE` in `DeviceCompatibilityEngine.kt`.
5. **CI workflow failure bug**:
   - Replaced `npm ci` in `firebase/` (where no `package-lock.json` exists) with a conditional `npm ci` / `npm install --no-audit --no-fund` in `.github/workflows/ci.yml`.
   - Added `shared-unit-test-reports` upload and XML lint report uploads.
6. **Lint enforcement**:
   - Changed `abortOnError = false` → `abortOnError = true` in both `app-admin/build.gradle.kts` and `app-customer/build.gradle.kts`.
7. **Feature & UX wiring**:
   - Wired `AdminMainActivity` inventory registration to `gateway.callRegisterProductAndDevice(...)`.
   - Wired `CustomerMainActivity` dispute submission to `gateway.callCreateDispute(...)`.
   - Added responsive tablet `NavigationRail` via `WindowWidthSizeClass` to `app-customer`.
   - Fixed `Spacer(Modifier.width(4.dp))` → `Modifier.height(4.dp)` in `CompatibilityDashboardScreen.kt`.
   - Added `@Transaction` to `OfflineCacheDao.clearAllForAccountChange()`.
   - Required `NET_CAPABILITY_VALIDATED` consistently in `NetworkMonitor.onCapabilitiesChanged`.
   - Guarded `QrCodeBitmapView` against blank content / `WriterException`.

## Expected APK Artifact Locations (Once Built via GitHub Actions CI or Android Studio)

- Admin Debug APK (CI artifact `EMIGuard-Admin-debug.apk`): `app-admin/build/outputs/apk/dev/debug/app-admin-dev-debug.apk`
- Customer Debug APK (CI artifact `EMIGuard-Customer-debug.apk`): `app-customer/build/outputs/apk/dev/debug/app-customer-dev-debug.apk`

## Commercial Financing Restrictions

Hard-disabled in both Kotlin (`DeviceRestrictionPolicy.REAL_RESTRICTIONS_ENABLED = false`) and TypeScript (`REAL_DEVICE_RESTRICTIONS_ENABLED = false`).
