# EMIGuard-Firebase — Actual Android App Testing Guide

This guide walks you through installing and testing both native Android apps (**EMIGuard Admin** and **EMIGuard Customer**) on real Android smartphones.

> **Important:** Demo APKs and Staging APKs use different application IDs so you can install both sets side by side on the same phone without overwriting data. Both apps keep real consumer device-locking kill switches disabled (`REAL_RESTRICTIONS_ENABLED = false` and `REAL_DEVICE_RESTRICTIONS_ENABLED = false`).

## 1. Choose Your Test Mode

| Mode | Admin Artifact & App ID | Customer Artifact & App ID | Firebase Required? | Data Scope |
|---|---|---|---|---|
| **Demo (Offline)** | `EMIGuard-Admin-demo.apk` (`in.emiguard.admin.demo`) | `EMIGuard-Customer-demo.apk` (`in.emiguard.customer.demo`) | **No** — zero credentials | Local in-memory demo only; reset anytime with **Reset** |
| **Staging (Live Cloud)** | `EMIGuard-Admin-staging.apk` (`in.emiguard.admin.staging`) | `EMIGuard-Customer-staging.apk` (`in.emiguard.customer.staging`) | **Yes** — real staging `google-services.json` | Isolated staging Firebase project |

Demo source code lives exclusively in `app-admin/src/demo/` and `app-customer/src/demo/`. Staging and production builds compile empty no-op stubs from `src/firebaseEnv/`, so fictional demo data can never enter staging or production APKs.

## 2. How to Download & Install the APKs

1. Push this repository (including root `.github/workflows/android-build.yml`) to GitHub.
2. Open the **Actions** tab → select **Android APK Build (Demo & Staging)** → wait for the workflow run to finish.
3. Under **Artifacts**, download:
   - `EMIGuard-Admin-demo.apk` (includes `SHA256SUMS.txt`)
   - `EMIGuard-Customer-demo.apk` (includes `SHA256SUMS.txt`)
   - *(Optional, if staging GitHub Secrets are configured)* `EMIGuard-Admin-staging.apk` and `EMIGuard-Customer-staging.apk`
4. Verify integrity on your computer (optional):
   ```bash
   sha256sum -c SHA256SUMS.txt
   ```
5. Transfer the `.apk` files to your Android phone(s) (or install via `adb install EMIGuard-Admin-demo.apk` and `adb install EMIGuard-Customer-demo.apk`).
6. On Android 8+, allow **Install unknown apps** for your file manager or browser when prompted.

## 3. Recommended Two-Phone Setup

- **Phone A (Shop Staff)**: Install `EMIGuard Admin (Demo)` (and later `Staging`).
- **Phone B (Customer)**: Install `EMIGuard (Demo)` (and later `Staging`).
- Minimum OS: Android 8.0 (API 26). Target test OS: Android 14 / 15 / 16.

## 4. Fictional Demo Scenario Reference

Both Demo APKs pre-load the exact same isolated scenario:

- **Shop**: Shivam Electronics — Test Environment (`shivam-electronics-demo`)
- **Customer**: Rahul Demo
- **Product**: Samsung Demo Smartphone
- **Product Price**: ₹20,000
- **Down Payment**: ₹5,000
- **Principal Financed**: ₹15,000
- **Interest Rate**: 12% flat p.a.
- **Tenure**: 6 months
- **Monthly EMI**: ₹2,650 (₹2,500 principal + ₹150 interest)
- **Total Interest**: ₹900
- **Total Repayment**: ₹15,900
- **Invite Code**: `EG-DEMO2027ABCD`
- **QR Payload**: `emiguard://invite?org=shivam-electronics-demo&code=EG-DEMO2027ABCD`

## 5. Step-by-Step Demo Mode Test Checklist (Offline)

### A. EMIGuard Admin (`in.emiguard.admin.demo`)
1. Launch **EMIGuard Admin (Demo)** — confirm the visible **DEMO MODE** banner appears at the top and **no Firebase login** is required.
2. Check **Dashboard** KPIs match ₹20,000 sale / ₹5,000 down / ₹15,000 principal / ₹15,900 payable / ₹2,650 monthly EMI.
3. Open **Customers / KYC** — inspect Rahul Demo's fictional profile.
4. Open **More → Stock** — inspect Samsung Demo Smartphone inventory entry.
5. Open **New Sale** — preview flat-rate and reducing-balance calculations (verify ₹20,000 − ₹5,000 at 12% flat / 6 months produces ₹2,650/mo and ₹15,900 total).
6. Open **Agreements** → tap Rahul Demo's agreement → verify 6 monthly installments of ₹2,650 each.
7. Open **QR Invite** — verify a sharp ZXing QR code renders on screen for `EG-DEMO2027ABCD`.
8. Record a **partial payment** (e.g., ₹100) and a **full installment payment** (₹2,650) — confirm paid/outstanding balances update immediately.
9. Test **payment reversal** — confirm balances revert accurately and the reversed entry stays excluded from net collection totals.
10. Open **Simulated Device Status Testing Panel** — cycle through all 7 simulated states (Account active, Payment reminder, Grace period, Restricted preview, Released/restored, etc.) and confirm the banner explicitly states no real device lock is applied.
11. Open **Reports**, **Branches/Staff**, and **Theme** toggle (light/dark).
12. Tap **Reset** — confirm all payments, reversals, and edits return cleanly to the initial ₹15,900 outstanding state.

### B. EMIGuard Customer (`in.emiguard.customer.demo`)
1. Launch **EMIGuard (Demo)** — tap quick sign-in as **Rahul Demo**.
2. On the linking screen, test **both** methods:
   - Tap **Scan QR** and point Phone B's camera at the QR displayed on Phone A (tests live CameraX + ML Kit `QrInviteScannerCard` and runtime `CAMERA` permission).
   - Also test typing `EG-DEMO2027ABCD` manually (and try an invalid code to confirm `QrInviteParser` rejection).
3. On **Home**, verify shop name (**Shivam Electronics — Test Environment**), total repayment (₹15,900), and next EMI (₹2,650).
4. Open **EMI Schedule** — verify 6 installments of ₹2,650.
5. Open **Payments** — simulate paying ₹2,650 installments through full completion and verify remaining balance hits ₹0.
6. Open **Support / Disputes** — submit a sample dispute note.
7. Open **Profile** — switch languages (English / Hindi / Gujarati), toggle theme, and toggle notification preferences.
8. Tap **Reset** — confirm state resets cleanly back to unlinked/initial demo state.

## 6. Step-by-Step Staging Mode Test Checklist (Real Firebase)

Use this **only after** provisioning a staging Firebase project and supplying `ADMIN_STAGING_GOOGLE_SERVICES_JSON` and `CUSTOMER_STAGING_GOOGLE_SERVICES_JSON` as GitHub Secrets:

1. Verify an Admin staff account (verified email or phone OTP) and confirm `validateStaffSession` passes.
2. Create a product (₹20,000), customer, and sale agreement (₹5,000 down, 12% flat, 6 months).
3. Generate a 128-bit single-use QR invite on Phone A and scan it on Phone B.
4. Confirm the exact same agreement and ₹15,900 balance appear on Phone B from Firestore.
5. Record a ₹100 partial payment on Phone A → verify real-time sync on Phone B.
6. Reverse the ₹100 payment on Phone A → verify ₹15,900 balance restores on both phones.
7. Pay remaining balance across installments until status transitions to `COMPLETED`.
8. Check receipt PDF download opens as a valid multi-page PDF.
9. Toggle a customer notification preference and confirm it persists after force-closing and reopening the app.

## 7. Reporting Issues

When reporting a bug from device testing, include:
- App name, variant (`demo` or `staging`), and Android version / phone manufacturer & model
- Exact screen name and steps to reproduce
- Screenshot or screen recording
- If available via USB: `adb logcat -d -s EmiGuardAdmin EmiGuardCustomer AndroidRuntime`
