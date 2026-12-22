# EMIGuard-Firebase — Android APK Build Report

> **Build Status Summary:** **APKs have NOT been compiled in this workspace yet.** This container has `node`, `npm`, `firebase`, `git`, and `python3`, but lacks `java`, `javac`, `gradle`, `sdkmanager`, `adb`, and `emulator`. No APKs, wrapper JARs, or SHA-256 checksums were fabricated. Everything needed to build both APKs cleanly in GitHub Actions (`.github/workflows/android-build.yml`) is now prepared and statically verified.

## 1. Environment Check (Actual Workspace Output)

| Tool | Status |
|---|---|
| `node` / `npm` | Available (`v22.24.0` / `10.9.9`) |
| `firebase` CLI | Available (`15.39.0`) |
| `git` / `python3` | Available (`2.34.1` / `3.11.2`) |
| `java` / `javac` | **MISSING** — blocks local Gradle/Kotlin compilation |
| `gradle` / `gradle-wrapper.jar` | **MISSING** — bootstrapped automatically in GitHub Actions (`8.11.1`) |
| `sdkmanager` / Android SDK 35 | **MISSING** — installed automatically in GitHub Actions |
| `adb` / Android Emulator | **MISSING** — requires physical phone or local Android Studio |
| `gh` CLI | **MISSING** — cannot trigger remote GitHub Actions runs from this container |

## 2. Build Variant & Application ID Matrix

Demo and Staging APKs use separate application IDs so both can coexist on a single Android smartphone.

| App | Flavor | Application ID | Display Name | `IS_DEMO_MODE` | `USE_FIREBASE_EMULATORS` | Firebase Config Needed? |
|---|---|---|---|---|---|---|
| Admin | `demo` | `in.emiguard.admin.demo` | `EMIGuard Admin (Demo)` | `true` | `false` | **No** (Google Services & Crashlytics tasks disabled for `Demo`) |
| Admin | `dev` | `in.emiguard.admin.dev` | `EMIGuard Admin (Dev)` | `false` | `true` | Yes (emulator / `dev`) |
| Admin | `staging` | `in.emiguard.admin.staging` | `EMIGuard Admin (Staging)` | `false` | `false` | Yes (`ADMIN_STAGING_GOOGLE_SERVICES_JSON`) |
| Admin | `prod` | `in.emiguard.admin` | `EMIGuard Admin` | `false` | `false` | Yes (production) |
| Customer | `demo` | `in.emiguard.customer.demo` | `EMIGuard (Demo)` | `true` | `false` | **No** (Google Services & Crashlytics tasks disabled for `Demo`) |
| Customer | `dev` | `in.emiguard.customer.dev` | `EMIGuard (Dev)` | `false` | `true` | Yes (emulator / `dev`) |
| Customer | `staging` | `in.emiguard.customer.staging` | `EMIGuard (Staging)` | `false` | `false` | Yes (`CUSTOMER_STAGING_GOOGLE_SERVICES_JSON`) |
| Customer | `prod` | `in.emiguard.customer` | `EMIGuard` | `false` | `false` | Yes (production) |

### Demo Isolation Guarantee
- `app-admin/src/demo/kotlin/in/emiguard/admin/DemoEntry.kt` and `app-customer/src/demo/kotlin/in/emiguard/customer/DemoEntry.kt` are compiled **only** into the `demo` flavor.
- `dev`, `staging`, and `prod` map to `src/firebaseEnv/kotlin/.../DemoEntry.kt`, which contains empty no-op composables. Fictional demo records never enter staging or production DEX files.
- `EmiGuardAdminApp` and `EmiGuardCustomerApp` skip `FirebaseApp.initializeApp`, `FirebaseAppCheck`, and `EmulatorConfig` when `BuildConfig.IS_DEMO_MODE == true`.
- `AdminMainActivity` and `CustomerMainActivity` branch to `AdminDemoEntry()` / `CustomerDemoEntry()` at the top of `setContent` before instantiating Hilt Firebase ViewModels.

## 3. Real Android Compilation & Runtime Blockers Fixed Before First CI Build

Audit across all 20 Gradle modules and 39 Kotlin files caught and resolved **6 concrete compile/runtime defects**:

1. **`QrInviteScanner.kt` unresolved import**: Removed nonexistent `in.emiguard.core.security.ParsedQrInvite`, switched parameter to `QrInviteParser.ParsedInvite`, and added `@OptIn(ExperimentalGetImage::class)`.
2. **`CustomerMainActivity.kt` Room entity/DAO signature mismatches**: Added missing `ownerUid = uid` on `CachedInstallmentEntity(...)` and missing `uid` argument on `offlineCacheDao.getInstallmentsOnce(primaryCached.agreementId, uid)`.
3. **Duplicate `app_name` resource conflict**: Removed conflicting `<string name="app_name">` from `app-admin/src/main/res/values/strings.xml` and `app-customer/src/main/res/values{,-hi,-gu}/strings.xml` because flavor `resValue("string", "app_name", ...)` already supplies it.
4. **API 33+ `POST_NOTIFICATIONS` permission check**: Guarded `manager.notify(id, notification)` in `NotificationsFeature.kt` with a runtime permission check on Android 13+ (prevents Android Lint `MissingPermission` error / crash).
5. **Missing `EmiGuardTheme` imports in both `src/demo` entry points**: Added `import in.emiguard.core.designsystem.theme.EmiGuardTheme` to both `app-admin/src/demo/kotlin/in/emiguard/admin/DemoEntry.kt` and `app-customer/src/demo/kotlin/in/emiguard/customer/DemoEntry.kt`.
6. **Demo build Firebase plugin dependency**: Disabled `*Demo*GoogleServices` and `*Demo*Crashlytics*` Gradle tasks in both app `build.gradle.kts` files so demo APKs compile with zero `google-services.json`.

## 4. Static Verification Completed Locally

- **39 `.kt` files scanned**: `0` unresolved internal `in.emiguard.*` imports, `0` brace/paren/bracket mismatches.
- **6 XML files parsed**: `0` XML syntax errors, `0` duplicate `app_name` declarations.
- **Demo/stub/activity parity**: Verified `AdminDemoEntry` and `CustomerDemoEntry` exist in `demo`, `firebaseEnv`, and matching `MainActivity` files.
- **Safety kill switches**: Confirmed `REAL_RESTRICTIONS_ENABLED: Boolean = false` (Android) and `REAL_DEVICE_RESTRICTIONS_ENABLED = false` (backend).

## 5. GitHub Actions APK Build Pipeline

Root workflow added: **`.github/workflows/android-build.yml`**

- **Triggers**: `push` (`main`, `develop`, tags `v*`), `pull_request` (`main`, `develop`), and `workflow_dispatch`.
- **Toolchain**: Temurin JDK 17, Android SDK API 35, build-tools `35.0.0`, Gradle `8.11.1` (bootstraps `gradlew` / `gradle-wrapper.jar` automatically if absent).
- **Always builds & uploads Demo APKs unconditionally**:
  - `EMIGuard-Admin-demo.apk` (`artifacts/demo/EMIGuard-Admin-demo.apk` + `SHA256SUMS.txt`)
  - `EMIGuard-Customer-demo.apk` (`artifacts/demo/EMIGuard-Customer-demo.apk` + `SHA256SUMS.txt`)
  - `android-demo-test-and-lint-reports` (JUnit + Android Lint HTML/XML)
- **Conditionally builds & uploads Staging APKs** (only when non-placeholder `google-services.json` is supplied via GitHub Secrets `ADMIN_STAGING_GOOGLE_SERVICES_JSON` and `CUSTOMER_STAGING_GOOGLE_SERVICES_JSON`, or committed non-placeholder staging files):
  - `EMIGuard-Admin-staging.apk` (`artifacts/staging/EMIGuard-Admin-staging.apk` + `SHA256SUMS-staging.txt`)
  - `EMIGuard-Customer-staging.apk` (`artifacts/staging/EMIGuard-Customer-staging.apk` + `SHA256SUMS-staging.txt`)
  - If staging config is absent, the workflow emits a clear warning in `$GITHUB_STEP_SUMMARY` and still succeeds with the Demo APKs.
