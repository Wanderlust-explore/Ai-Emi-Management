# 04 — EMIGuard Customer App Audit (`in.emiguard.customer`)

## 1. Module & Build Profile
- **Application ID**: `in.emiguard.customer`
- **Build Flavors**: `dev`, `staging`, `prod` (`google-services.example.json` placeholders)
- **Entry Points**: `EmiGuardCustomerApp.kt` (46 lines), `CustomerMainActivity.kt` (452 lines)
- **Deep Link Declared**: `emiguard://invite` in `app-customer/src/main/AndroidManifest.xml:27-32`
- **Localized Resources**: `values/strings.xml` (English), `values-hi/strings.xml` (Hindi), `values-gu/strings.xml` (Gujarati)
- **Tests**: `CustomerBalanceFormattingTest.kt` (18 lines, 1 `@Test`), `CustomerOnboardingComposeTest.kt` (34 lines, 1 `@Test`) — **0 executed** (no JDK/SDK).

## 2. Screen-by-Screen & Feature Audit

| Feature / Screen | Source File | Status | Findings |
| :--- | :--- | :---: | :--- |
| Email/Password Sign-In | `AuthFeature.kt` | **IMPLEMENTED** | Basic Firebase Auth email/password flow works. |
| Phone OTP Sign-In | `AuthFeature.kt` | **MISSING** | Comment references `mode = 1` Phone OTP, but no `PhoneAuthProvider` UI or OTP verification flow exists (`ISS-007`). |
| QR Invite Scanner & Deep Link | `AuthFeature.kt:279`, `CustomerMainActivity.kt` | **MISSING** | CameraX + ML Kit dependencies are declared in `feature-auth/build.gradle.kts`, but the QR button only wraps a typed `inviteCode` string. `CustomerMainActivity.onCreate()` **never reads `intent?.data`** (`ISS-007`). Also allows switching to invite redeem UI **before** signing in, even though `redeemCustomerInvitation` requires verified auth (`assertVerifiedAuth`). |
| Dashboard & Balance Summary | `CustomerMainActivity.kt` | **IMPLEMENTED** | Shows total outstanding balance, active agreement count, and upcoming due date. Tablet `NavigationRail` implemented. |
| Agreements & Installment Schedule | `AgreementsScreen.kt` | **IMPLEMENTED** | Displays schedule rows, paid/pending/partial/overdue states. |
| Payment History & Receipts | `CustomerMainActivity.kt` | **PARTIAL** | Displays payment history records; no in-app PDF receipt viewer or signed Storage download action. |
| Offline Room Cache | `CustomerMainActivity.kt:121`, `EmiGuardDatabase.kt:92` | **PARTIAL** | **P2 Bug (`ISS-012`)**: `loadForUser` calls `offlineCacheDao.upsertAgreements(...)` (**write-only**), never calls `observeAgreementsForUser(uid)` or `observeInstallments(...)` to read cached agreements offline. `exportSchema = false` contradicts Gradle `schemaDirectory` config. |
| Disputes & Support Tickets | `SupportScreen.kt` | **IMPLEMENTED** | Wired to `createOrResolveDispute` (CREATE path) and support requests collection. |
| Language Switcher (EN/HI/GU) | `CustomerMainActivity.kt:158` | **PARTIAL** | **P2 Bug (`ISS-013`)**: Calls `prefs.setLanguage(lang)` without invoking `AppCompatDelegate.setApplicationLocales` or updating Android `Configuration` locale. UI strings remain in device default language at runtime. |
| Theme Switcher | `CustomerMainActivity.kt` / `EmiGuardTheme.kt` | **IMPLEMENTED** | Supports `SYSTEM`, `LIGHT`, `DARK` preferences. |
| Notification Preferences | `CustomerMainActivity.kt:408` | **MISSING** | `NotificationPreferencesCard.onToggleUpcoming = {}` is a no-op stub (`ISS-008`). |
| Push Notifications (FCM) | `NotificationsFeature.kt:24-33` | **MISSING** | `EmiGuardMessagingService.onMessageReceived` & `onNewToken` are empty stubs; no notification channel or token upload (`ISS-008`). |
| Multi-Tenant Discovery | `CustomerMainActivity.kt:93,253-255` | **PARTIAL** | Hardcodes `"shivam-electronics"` instead of dynamically querying `/user_links/{uid}/tenants` (`ISS-009`). |

## 3. Customer App Strengths
- Clean, calm Material 3 consumer UX with tablet `NavigationRail` support.
- Includes complete EN/HI/GU string resource files ready for runtime locale wiring.
- Strictly read-only on financial state; customers cannot write payments, installments, or agreement terms directly.
- Never attempts device-lock enforcement or invasive permissions.

## 4. Required Fixes Before Pilot
1. Implement real `PhoneAuthProvider` OTP flow and CameraX + ML Kit QR barcode scanner + `intent?.data` deep-link handler (`ISS-007`).
2. Gate invite redemption behind verified sign-in state.
3. Read back Room cache in `loadForUser` offline fallback and set `exportSchema = true` (`ISS-012`).
4. Wire `AppCompatDelegate.setApplicationLocales` for runtime EN/HI/GU switching (`ISS-013`).
5. Implement `NotificationPreferencesCard` persistence, FCM notification channel, and token registration (`ISS-008`).
6. Query `/user_links/{uid}/tenants` dynamically instead of hardcoding `"shivam-electronics"` (`ISS-009`).
7. Add receipt/agreement PDF viewing via authorized Firebase Storage download URLs.
