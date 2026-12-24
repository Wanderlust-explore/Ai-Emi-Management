# EMIGuard-Firebase — Staging Setup, Onboarding & Verification Guide

This document describes the exact Firebase Console steps required to connect both native Android applications (`app-admin` and `app-customer`) to a real **staging** Firebase project, plus what has been implemented and verified in this repository.

## 1. Current Firebase Configuration Status

| Component | Path / Value | Status |
| --- | --- | --- |
| Admin Staging package ID | `in.emiguard.admin.staging` | Ready in `app-admin/build.gradle.kts` |
| Customer Staging package ID | `in.emiguard.customer.staging` | Ready in `app-customer/build.gradle.kts` |
| Google Services Gradle plugin | `alias(libs.plugins.google.services)` | Configured in both apps (disabled for `demo` flavor) |
| Staging `google-services.json` | `app-admin/src/staging/google-services.json` & `app-customer/src/staging/google-services.json` | **Missing real files** (only `*.example.json` templates exist) |
| Cloud Functions region | `asia-south1` | Configured in `functions/src/index.ts` |
| App Check enforcement | `shouldEnforceAppCheck()` | Enforced outside the official Firebase Emulator |
| Commercial device restrictions | `shared/device-restriction-config.json` (all 7 flags `false`) | **Hard-disabled** pending official DLC partner authorization |
| Command & release-token signing | ECDSA P-256 (`prime256v1` / `SHA256withECDSA`) | Server holds PKCS#8 private key (`DEVICE_COMMAND_PRIVATE_KEY`); apps verify-only with SPKI public key |

No demo credentials or invented Firebase keys are committed. Demo, dev (emulator), staging, and production flavors remain strictly isolated.

## 2. Exact Firebase Console Setup (Staging Project)

Use **one** dedicated Firebase staging project (for example, `emiguard-staging`) for both Android apps. Do not activate paid plans without owner approval.

All CLI commands below must be run from the **`EMIGuard-Firebase/`** directory (where `firebase.json` and `.firebaserc` live):

```bash
cd EMIGuard-Firebase
```

1. **Create / select staging project** in the Firebase Console (`emiguard-staging`), and update the `"staging"` alias in `EMIGuard-Firebase/.firebaserc`.
2. **Register both Android apps**:
   - Admin app: package name **`in.emiguard.admin.staging`**
   - Customer app: package name **`in.emiguard.customer.staging`**
   - Add SHA-1 and SHA-256 signing fingerprints for your debug/staging keystore (required for **Phone OTP** and **App Check / Play Integrity**).
3. **Register Web app (for web portal / landing integration)**:
   - In Firebase Console → Project settings → Your apps → **Add app → Web (`</>`)**, register **`EMIGuard Web Staging`**.
   - Copy the public web SDK config values (`apiKey`, `authDomain`, `projectId`, `storageBucket`, `messagingSenderId`, `appId`) into your web environment as `VITE_FIREBASE_*` variables (never commit private secrets).
   - *Current repo note:* the root landing app (`src/App.tsx`) does not currently initialize the Firebase JS SDK.
4. **Download both `google-services.json` files** (never commit secrets to public repos):
   - Local builds: place at `EMIGuard-Firebase/app-admin/src/staging/google-services.json` and `EMIGuard-Firebase/app-customer/src/staging/google-services.json`.
   - GitHub Actions CI: store contents in repository secrets **`ADMIN_STAGING_GOOGLE_SERVICES_JSON`** and **`CUSTOMER_STAGING_GOOGLE_SERVICES_JSON`**.
5. **Enable Authentication providers**:
   - **Email/Password** (enabled)
   - **Phone** (enabled; add test phone numbers for staging QA to avoid SMS quota charges)
6. **Provision Firestore Database**:
   - Region: **`asia-south1`** (matches Cloud Functions region)
   - Deploy rules and indexes (from `EMIGuard-Firebase/`):
     ```bash
     firebase deploy --only firestore:rules,firestore:indexes --project emiguard-staging
     ```
7. **Enable and Provision Cloud Storage**:
   - In Firebase Console → **Storage → Get started**, enable the default bucket in **`asia-south1`** (wait for bucket creation to finish before deploying rules).
   - Deploy rules (from `EMIGuard-Firebase/`):
     ```bash
     firebase deploy --only storage --project emiguard-staging
     ```
8. **Store Server-Only ECDSA P-256 Signing Secret BEFORE Deploying Functions**:
   - Generate a P-256 keypair offline (never commit the private key):
     ```bash
     openssl ecparam -name prime256v1 -genkey -noout | openssl pkcs8 -topk8 -nocrypt -out ecdsa-private.pem
     openssl ec -in ecdsa-private.pem -pubout -out ecdsa-public.pem
     ```
   - Upload **only the private key** to Firebase Secret Manager:
     ```bash
     firebase functions:secrets:set DEVICE_COMMAND_PRIVATE_KEY --project emiguard-staging < ecdsa-private.pem
     ```
   - Pin only `ecdsa-public.pem` (SPKI public key) in the Android clients (`EcdsaCommandVerifier` is verify-only), and delete local `ecdsa-private.pem`.
9. **Deploy Cloud Functions** (`asia-south1`, requires Blaze plan — obtain approval first, from `EMIGuard-Firebase/`):
   ```bash
   npm --prefix functions run build
   firebase deploy --only functions --project emiguard-staging
   ```
10. **Enable App Check**:
    - Register **Play Integrity** for staging/production Android apps and **reCAPTCHA Enterprise** for Web.
    - Use **Debug Provider** tokens ONLY inside authorized developer devices (never commit debug tokens).
11. **Verify Firebase Cloud Messaging (FCM)**:
    - Enabled automatically with Firebase project registration; ensure `POST_NOTIFICATIONS` permission is accepted on Android 13+.

## 3. Complete Onboarding & Authorization Flows Implemented

### A. First-Time Shop Owner Onboarding (Fixed Deadlock)
- **Previous defect**: `app-admin` checked `requireStaffRole = true` on login and immediately signed out any user without an existing `staff_memberships/{uid}` document. In addition, `EmiGuardFirebaseGateway.callCreateOrganization` omitted required backend fields (`mainBranchName`, `mainBranchCode`, `address`).
- **Fix implemented**:
  - `AuthFeature.kt`: Added Email Registration (`createUserWithEmailAndPassword`), Confirm Password, Password Visibility toggle, Email Verification gate (`EMAIL_VERIFICATION_REQUIRED`), Resend Verification, dedicated Forgot Password view, friendly Firebase error mapping, and a restricted **`ONBOARDING_REQUIRED`** state for verified users with zero active shop memberships (zero access to protected admin data).
  - `ShopOnboardingWizard.kt`: 5-step Material 3 setup wizard (Account Verified → Shop Details → Primary Branch → Support & UPI → Review & Confirm) persisted in `UserPreferencesRepository` DataStore across restarts.
  - `functions/src/services.ts`: Hardened `createOrganization` with full input validation, idempotency keys (`alreadyCreated`), duplicate-org hijack protection, strict `ISS-023` read-before-write transaction ordering, atomic `organizations`, `branches`, `staff_memberships` (`OWNER`), `user_staff_links`, and `audit_logs`.
  - Added `getOnboardingStatus` callable function to discover active/revoked memberships cleanly across restarts.

### B. Staff Invitations & Access Control
- Owners and `PLATFORM_ADMIN` users can generate single-use, expiring (`48h` default, `1..168h` bounded) `ST-...` staff invitations via `createStaffInvitation` (only non-owner/non-platform-admin roles allowed, SHA-256 hashed at rest, optional email/phone binding).
- Staff accept invitations inside `ShopOnboardingScreen` → **Join With Invite** (`acceptStaffInvitation`, rate-limited to 5 attempts / 15 min, strict read-before-write).
- Owners can revoke invites (`revokeStaffInvitation`) or active memberships (`inviteOrUpdateStaff`, synced to `user_staff_links`). Non-`PLATFORM_ADMIN` users cannot escalate anyone to `PLATFORM_ADMIN`.

### C. Customer Registration & QR Linking
- Customers can scan a shop's `EG-...` invitation QR or deep link **before or after** creating an account; pending invitations are preserved through email registration and verification.
- After accepting agreement terms and privacy notice, `redeemCustomerInvitation` links customer, agreement, installments, and `user_links` atomically.
- Account linking is explicitly distinguished from OS-level device financing enrollment (`REAL_RESTRICTIONS_ENABLED = false`).

## 4. Verification Summary & Honest Environment Gaps

- **Verified locally in this container**:
  - Backend TypeScript lint, build & unit tests (`functions/`), including ECDSA P-256 signing/forgery & `device-controls.test.js` suites.
  - Firestore & Storage security rules tests in the Firebase Emulator (`19/19` passed with JDK 25).
  - Root TypeScript check (`tsc --noEmit`).
- **Not executed in this container (missing tools / credentials)**:
  - Live Firebase Staging deployment/tests (no real `google-services.json`, `.firebaserc` project IDs, or Blaze approval).
  - Android Gradle compilation, Kotlin JUnit tests, Android Lint, and APK generation (JDK 17, Android SDK 35, Gradle, and `gradle-wrapper.jar` are not present in this container; queued in `.github/workflows/android-build.yml` and `.github/workflows/ci.yml`).
  - Registration screenshots from physical devices/emulators and GitHub Actions artifact URLs (require pushing to GitHub).
