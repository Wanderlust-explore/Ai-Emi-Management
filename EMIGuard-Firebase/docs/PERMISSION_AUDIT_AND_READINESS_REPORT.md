# EMIGuard Permission Audit & Production Readiness Report

**Audit Date:** 2026-12-23  
**Policy Baseline:** All 7 device-restriction flags in `EMIGuard-Firebase/shared/device-restriction-config.json` remain strictly **`false`**.  
**Deployment Status:** **NOT deployed** (no production or staging deployment performed).

Status legend:
- **Done** — Executed and verified in this environment with passing output.
- **Failed** — Executed and failed.
- **Not tested** — Could not be executed in this container (exact blocker listed).
- **Needs Human Action** — Requires repository access, GitHub Actions run, live Firebase project credentials, partner approval, or physical Android hardware.

---

## 1. Android Permission & Manifest Audit

Inspected directly:
- `EMIGuard-Firebase/app-admin/src/main/AndroidManifest.xml` (lines 1–40)
- `EMIGuard-Firebase/app-customer/src/main/AndroidManifest.xml` (lines 1–47)

| Permission / Attribute | `app-admin` | `app-customer` | Risk / Purpose | Status |
|---|---|---|---|---|
| `android.permission.INTERNET` | Declared (L4) | Declared (L4) | HTTPS calls to Firebase Auth, Firestore, Cloud Functions | Done |
| `android.permission.ACCESS_NETWORK_STATE` | Declared (L5) | Declared (L5) | Offline/connectivity check before sync | Done |
| `android.permission.CAMERA` | Declared (L6), `required="false"` (L9) | Declared (L6), `required="false"` (L9) | Optional QR invitation / KYC scanning | Done |
| `android.permission.POST_NOTIFICATIONS` | Declared (L7) | Declared (L7) | Visible EMI reminders and alerts | Done |
| `android:allowBackup="false"` | Enabled (L13) | Enabled (L13) | Prevents unencrypted ADB/cloud backup extraction | Done |
| `android:usesCleartextTraffic="false"` | Enabled (L19) | Enabled (L19) | Enforces HTTPS only | Done |
| `EmiGuardMessagingService` `exported="false"` | Yes (L33) | Yes (L40) | Blocks external apps from spoofing FCM intents | Done |
| `READ_CONTACTS`, `READ_SMS`, `READ_CALL_LOG`, `READ_PHONE_STATE`, `CALL_PHONE` | Absent | Absent | Zero personal data / call / SMS access | Done |
| `ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION`, `ACCESS_BACKGROUND_LOCATION` | Absent | Absent | No hidden or background location tracking | Done |
| `SYSTEM_ALERT_WINDOW`, `BIND_DEVICE_ADMIN`, `RECEIVE_BOOT_COMPLETED`, `REQUEST_INSTALL_PACKAGES` | Absent | Absent | No overlay lock, Device Admin, boot receiver, or sideload authority | Done |
| Runtime Play Store / OEM / Device Lock Controller review | Not installed | Not installed | Required only if a future phase ever enables real restrictions | Needs Human Action |

---

## 2. Feature Flags, Secrets & Cryptographic Key Audit

| Item | Evidence | Result / Detail | Status |
|---|---|---|---|
| Master + 6 feature flags all `false` | `EMIGuard-Firebase/shared/device-restriction-config.json` (L2–L10) | `realDeviceRestrictionsEnabled: false`; `lock`, `location`, `relocationAlert`, `ring`, `factoryResetBlock`, `reminders` all `false`; `providerMode: "SIMULATED_ONLY"` | Done |
| Asymmetric ECDSA P-256 command & offline release signing | `EMIGuard-Firebase/functions/src/deviceControlEngine.ts` (L273, L293); `DeviceControlRuntime.kt` (L91, L113) | Migrated away from symmetric HMAC; Node → Java `SHA256withECDSA` interop verified (`good=true forged=false`). Private key is server-only (`DEVICE_COMMAND_PRIVATE_KEY`). | Done |
| Public key injection into both Android apps | `EMIGuard-Firebase/core-security/build.gradle.kts` (L100–L103) | Both `app-admin` and `app-customer` inherit verify-only `BuildConfig` fields (`DEVICE_COMMAND_KEY_ID`, `DEVICE_COMMAND_PUBLIC_KEY_PEM`, `DEVICE_COMMAND_PREVIOUS_KEY_ID`, `DEVICE_COMMAND_PREVIOUS_PUBLIC_KEY_PEM`) via `:core-security`; default empty string, zero private keys. | Done |
| Missing / retired / rotated key rejection (incl. `UNLOCK`, `RELEASE`, offline release) | `EMIGuard-Firebase/functions/src/deviceControlEngine.ts` (L1553, L1608); `functions/test/device-controls.test.ts`; `DeviceControlRuntimeTest.kt` | Backend tests passed `48/48` (`device-controls.test.js` `12/12`), verifying `KEY_MISSING_OR_UNKNOWN` never bypasses verification even for `UNLOCK`, `RELEASE`, or offline release tokens. | Done |
| Private keys git-ignored | `.gitignore` (L10–L16, L22–L25); `EMIGuard-Firebase/.gitignore` (L8–L9, L22–L25, L30, L42–L46) | Ignores `*.pem`, `*.key`, `*.der`, `*.p12`, `*.jks`, `*.keystore`, `service-account*.json`, real `google-services.json`. | Done |
| Private key files absent from workspace | Recursive `find` scan across workspace | Zero `.pem`, `.key`, `.der`, `.p12`, `.jks`, `.keystore`, or `service-account*.json` files found. | Done |
| Git commit history secret scan | No `.git` directory or remote exists in this container | Cannot inspect historical commits here; run `gitleaks` or `trufflehog` on the real Git repository before release. | Needs Human Action |
| Secret Manager provisioning (`DEVICE_COMMAND_PRIVATE_KEY`) | `EMIGuard-Firebase/functions/.env.example`; `FIREBASE_STAGING_SETUP_GUIDE.md` | Must be created in Google Cloud Secret Manager before deploying Cloud Functions. | Needs Human Action |

---

## 3. Replay Protection Audit

| Item | Evidence | Result / Detail | Status |
|---|---|---|---|
| Persistent command ID + nonce and offline release token ID + nonce replay rejection | `FileReplayNonceStore` (atomic temp write + `fsync` + rename) in `deviceControlEngine.ts` (L420) and `DeviceControlRuntime.kt` (L208) | Backend suite verified across fresh `FileReplayNonceStore` instances simulating app restart and device reboot (`device-controls.test.js` `12/12`). | Done |
| Kotlin `FileReplayNonceStore` JUnit execution | `EMIGuard-Firebase/core-security/src/test/kotlin/in/emiguard/core/security/DeviceControlRuntimeTest.kt` | Tests written and updated for unique `commandId`, ECDSA forgery, missing/rotated key, and reboot replay, **but JDK 17 / Android SDK / Gradle are unavailable in this container**. | Not tested |
| Physical Android reboot replay verification | N/A | Requires installing built APK on a physical Android device and rebooting after consuming a command ID and offline release code. | Needs Human Action |

---

## 4. Android Build & CI Audit

| Item | Evidence | Result / Detail | Status |
|---|---|---|---|
| Official Gradle wrapper JAR added & checksum-verified | `EMIGuard-Firebase/gradle/wrapper/gradle-wrapper.jar` | Gradle 8.11.1 SHA-256 matched `2db75c40782f5e8ba1fc278a5574bab070adccb2d21ca5a6e5ed840888448046`; 33 zip entries with `GradleWrapperMain.class`. | Done |
| GitHub Actions workflow configured | `.github/workflows/ci.yml` | Includes `JAVA_EMULATOR_VERSION: "21"`, `sync-restriction-config.js` drift check, backend tests, rules tests, Kotlin tests, and APK build jobs. | Done |
| Run GitHub Actions and confirm passing run URL | Container has no `.git` directory, no remote, and no `gh` CLI | Cannot push or trigger GitHub Actions from here. Push to GitHub and inspect the Actions run URL. | Needs Human Action |
| Local staging APK builds (`app-admin`, `app-customer`) | Container has no JDK 17, Android SDK, or Gradle | Cannot build APKs locally in this container. | Not tested |

---

## 5. Backend, Security Rules & Web Admin Console Audit

| Item | Evidence | Result / Detail | Status |
|---|---|---|---|
| Functions backend build, lint & unit tests | `EMIGuard-Firebase/functions` (`build`, `lint`, `test`) | `48/48` tests passed (`device-controls.test.js` `12/12`), including DPD 29/30/59/60, self-approval block, replay, expiry, wrong device, released device, missing/rotated keys. | Done |
| Functions entry point fix (`lib/src/index.js`) | `EMIGuard-Firebase/functions/package.json` (L9) | Fixed `"main"` from `"lib/index.js"` to `"lib/src/index.js"` so Firebase Emulator and Cloud Functions deploys actually locate the compiled bundle. | Done |
| Firestore & Storage security rules emulator tests | `EMIGuard-Firebase/firebase/firestore.rules.test.ts` | Prior run passed `19/19` tests with `demo-emiguard-test` (rules unchanged since that run). Cross-tenant reads/writes and client-side state/command mutations denied. | Done |
| Web Admin Console Firebase SDK integration (zero mock data) | `src/lib/firebase.ts`, `src/components/AdminPortal.tsx`, `src/App.tsx`, `.env.example` | Email/password auth, email verification gate, role-gated actions, live Firestore queries filtered by `organizationId`, `staff_memberships` read gated to `PLATFORM_ADMIN`/`OWNER`/`BRANCH_MANAGER`, `createOrganization`, `validateStaffSession`, `createBranch`, `createStaffInvitation`, `revokeStaffInvitation`, `recordPayment`, `reversePayment`, `previewEmiSchedule`. Zero mock rows in production paths. | Done |
| Web Admin Console build & TypeScript check | `compile_applet` + `lint_applet` | Vite production build and `tsc --noEmit` succeeded cleanly. | Done |
| End-to-end Web SDK ↔ Firebase Emulators (`auth,firestore,functions,storage`) | Temp Node ESM test against `EMIGuard-Firebase/firebase.json` (`demo-emiguard-test`) | `14/14` checks passed: unauth Firestore/Storage denied, signup & unverified rejection, email verify, `previewEmiSchedule`, `getOnboardingStatus` (`activeOrganizations`), `createOrganization`, `validateStaffSession`, `AdminPortal` Firestore list queries, OWNER direct write to `agreements` denied, `createBranch`, `createStaffInvitation`, `revokeStaffInvitation`, outsider read denied, sign-out/sign-in roundtrip. *(Note: `firebase emulators:exec` hung on shutdown after printing `ALL_WEB_EMULATOR_CHECKS_PASSED=14/14`; stray log removed.)* | Done |
| Web App Check (reCAPTCHA Enterprise) for production | `src/lib/firebase.ts` | Not yet wired for live web deployments. Emulators bypass App Check, but production Callables with `enforceAppCheck` require `initializeAppCheck(...)` and a site key before launch. | Needs Human Action |
| Device-control admin UI (approval queue, device health, relocation alerts, ring log) | `src/components/AdminPortal.tsx` | Current web console covers shop onboarding, agreements/payments, branches/staff invites, and EMI preview. Device-control Callable endpoints are not yet exposed in `functions/src/index.ts` or the web UI (kept off while all flags remain `false`). | Needs Human Action |
| Live Firebase staging setup & deployment | `EMIGuard-Firebase/docs/FIREBASE_STAGING_SETUP_GUIDE.md` | Not deployed (explicitly prohibited by user request). Requires live Firebase project, billing/Storage enablement, Secret Manager key, and `google-services.json` files. | Needs Human Action |

---

## 6. Release Gate Summary

1. **Ready now (verified):** Zero dangerous Android permissions, all 7 restriction flags strictly `false`, ECDSA P-256 signing & public key ring, persistent replay store (backend verified), `gradle-wrapper.jar` SHA-256 verified, `functions/package.json` entry-point fix, Firestore/Storage rules (`19/19`), Functions backend tests (`48/48`), Web Admin Console build/lint + Firebase Emulator integration (`14/14`).
2. **Must complete before staging/production launch:**
   - Push to GitHub and verify green GitHub Actions run (both APKs + Kotlin JUnit tests + rules + backend).
   - Scan full Git history for any historical secrets (`gitleaks` / `trufflehog`).
   - Provision `DEVICE_COMMAND_PRIVATE_KEY` in Cloud Secret Manager and wire Web App Check (`reCAPTCHA Enterprise`) before enabling production `enforceAppCheck`.
   - Test physical Android APK install, reboot replay rejection, and any future device-management mode only after documented platform/OEM authorization and customer consent.
