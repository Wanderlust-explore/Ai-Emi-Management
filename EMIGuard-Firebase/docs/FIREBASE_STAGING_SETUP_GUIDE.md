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
| Commercial device restrictions | `REAL_RESTRICTIONS_ENABLED = false` / `REAL_DEVICE_RESTRICTIONS_ENABLED = false` | **Hard-disabled** pending official DLC partner authorization |

No demo credentials or invented Firebase keys are committed. Demo, dev (emulator), staging, and production flavors remain strictly isolated.

## 2. Exact Firebase Console Setup (Staging Project)

Use **one** dedicated Firebase staging project (for example, `emiguard-staging`) for both Android apps. Do not activate paid plans without owner approval.

1. **Create / select staging project** in the Firebase Console (`emiguard-staging`).
2. **Register both Android apps**:
   - Admin app: package name **`in.emiguard.admin.staging`**
   - Customer app: package name **`in.emiguard.customer.staging`**
   - Add SHA-1 and SHA-256 signing fingerprints for your debug/staging keystore (required for **Phone OTP** and **App Check / Play Integrity**).
3. **Download both `google-services.json` files** (never commit secrets to public repos):
   - Local builds: place at `app-admin/src/staging/google-services.json` and `app-customer/src/staging/google-services.json`.
   - GitHub Actions CI: store contents in repository secrets **`ADMIN_STAGING_GOOGLE_SERVICES_JSON`** and **`CUSTOMER_STAGING_GOOGLE_SERVICES_JSON`**.
4. **Enable Authentication providers**:
   - **Email/Password** (enabled)
   - **Phone** (enabled; add test phone numbers for staging QA to avoid SMS quota charges)
5. **Provision Firestore Database**:
   - Region: **`asia-south1`** (matches Cloud Functions region)
   - Deploy rules and indexes:
     ```bash
     firebase deploy --only firestore:rules,firestore:indexes --project emiguard-staging
     ```
6. **Provision Cloud Storage**:
   - Deploy rules:
     ```bash
     firebase deploy --only storage --project emiguard-staging
     ```
7. **Deploy Cloud Functions** (`asia-south1`, requires Blaze plan — obtain approval first):
   ```bash
   npm --prefix functions run build
   firebase deploy --only functions --project emiguard-staging
   ```
8. **Enable App Check**:
   - Register **Play Integrity** for production/staging builds.
   - Use **Debug Provider** tokens ONLY inside authorized developer devices (never commit debug tokens).
9. **Verify Firebase Cloud Messaging (FCM)**:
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
  - Backend TypeScript lint + unit tests (`functions/`), including the new **P0 Onboarding Bootstrap & Staff Invitation Security Suite** (read-before-write enforced via `InMemoryTransactionalStore`).
  - Kotlin syntax / brace balance & XML checks across modified Android files.
  - Root web project landing page (`npm run build` & `npm run lint`).
- **Not executed in this container (missing tools / credentials)**:
  - Live Firebase Staging tests (no real `google-services.json` or Firebase Console credentials).
  - Firestore Emulator security-rules test run (requires Java runtime).
  - Android Gradle compilation, unit tests, Android Lint, and APK generation (requires Java/Gradle/Android SDK or GitHub Actions).
  - Registration screenshots from physical devices/emulators and GitHub Actions artifact URLs (require pushing to GitHub).
