# Complete Change Log — Phase 2 Stabilization (`EMIGuard-Firebase`)

**Date**: 2026-12-22  
**Repository**: Local Git repository initialized at `/EMIGuard-Firebase` (no remote configured or pushed).

## Backend (`functions/` & `firebase/`)
- `functions/src/types.ts` — Added `'resource-exhausted'` to `DomainError.code`.
- `functions/src/pdfGenerator.ts` — Upgraded to multi-page PDF 1.4 pagination (`38` first / `46` continuation lines, valid `xref`) and added `buildDocumentStoragePath(...)`.
- `functions/src/inMemoryStore.ts` — Added `queryByField(...)` and configurable `maxListLimit = 200` on `tx.list(...)`.
- `functions/src/services.ts` — Eliminated unbounded `tx.list` scan in `reversePayment` (`ISS-001`), added idempotent reversal retry & provider revert, upgraded invites to 128-bit entropy with persisted per-UID rate limiting (`ISS-010`), hardened QR parser (`try/catch`, MDM/PII filter), enforced mandatory consent (`createCustomer`, `addGuarantor`), hardened `createOrResolveDispute` (`ISS-018`), unified PDF paths (`ISS-016`), and added `createBranch`, `addGuarantor`, `registerCustomerDocument`, `validateStaffSession`, `saveNotificationPreferences`.
- `functions/src/index.ts` — Added `shouldEnforceAppCheck()` (`CALLABLE_SECURITY_OPTIONS`) to all 20 Gen 2 `onCall` exports (`ISS-003`), added `assertVerifiedAuth`/`assertObjectPayload` to `previewEmiSchedule`, added bounded `queryByField` transaction adapter, wired 5 new callables, fixed `upsertCompatibilityEntry` cast.
- `functions/test/emi-and-backend.test.ts` — Expanded from 14 to **21 passing Node tests** covering Phase 2 regressions (`ISS-001`, `ISS-002`, `ISS-003`, `ISS-010`, `ISS-016`, `ISS-018`, `ISS-019`).
- `firebase/firestore.indexes.json` — Expanded from 13 to **29 composite indexes** (`ISS-017`).
- `firebase/firestore.rules` — Added deny-all rule for `invitation_rate_limits`.
- `firebase/firestore.rules.test.ts` — Expanded from 11 to **15 emulator rules tests**.

## Native Android Modules (`core-*`, `feature-*`, `app-*`)
- `core-model/.../Models.kt` — Added `CustomerDocumentRecord` and `UserTenantLink`.
- `core-security/.../FinancingProviderAndSecurity.kt` — Hardened `QrInviteParser`; preserved `REAL_RESTRICTIONS_ENABLED = false`.
- `core-database/.../EmiGuardDatabase.kt` — Set `exportSchema = true`; added `getAgreementsForUserOnce`, `getInstallmentsOnce`, and DataStore tenant/reminder prefs (`ISS-012`, `ISS-008`, `ISS-009`).
- `core-firebase/.../EmiGuardFirebaseGateway.kt` — Added 8 bounded Firestore queries (incl. descending `audit_logs`, `daily_collection_summaries`, `branches`, `staff_memberships`, `guarantors`, `customer_documents`, `user_links/tenants`, `receipts`, `disputes`) and 8 Cloud Function callables aligned with exact TypeScript schemas.
- `feature-notifications/.../NotificationsFeature.kt` — Implemented `NotificationChannels.ensureCreated`, privacy-safe `onMessageReceived`, and pending token rotation storage (`ISS-008`).
- `feature-auth/.../AuthFeature.kt` — Added `SessionVerificationStatus`, warm-start `verifyCurrentSession` with cache wipe on revocation (`ISS-002`), `switchOrganization`, `handleDeepLinkUri`, Phone OTP flow, strict QR checks, and auth gate before invite redemption (`ISS-007`).
- `feature-customers/.../CustomersScreen.kt` — Added `CustomerDetailScreen` with agreements summary, consent-gated guarantor dialog, and KYC document metadata registration (`ISS-014`).
- `feature-sales/.../NewSaleWizardScreen.kt` — Added step gating, catalog price lock map, and authoritative server-price disclosure (`ISS-006`).
- `feature-payments/.../PaymentsScreen.kt` — Added searchable agreement picker, per-confirmation reversal idempotency key, and `Receipt PDF` action (`ISS-015`, `ISS-016`).
- `app-admin/.../AdminMainActivity.kt` — Wired warm-start verification, compact-phone `More` sheet (`ISS-004`), net verified KPIs & real `daily_collection_summaries` chart (`ISS-005`), `CustomerDetailScreen`, Org/Branch/Staff UI (`ISS-009`), open dispute resolution, and Phone OTP.
- `app-customer/.../CustomerMainActivity.kt` — Wired `singleTop` deep links (`ISS-007`), Phone OTP, dynamic tenant discovery (`ISS-009`), Room offline fallback (`ISS-012`), runtime EN/HI/GU locale switching (`ISS-013`), notification toggle persistence (`ISS-008`), and receipt PDF action (`ISS-016`).
- `app-customer/src/main/AndroidManifest.xml` — Added `android:launchMode="singleTop"`.

## Repository Hygiene & Documentation
- `.gitignore` — Excluded `.env`, `.env.*`, `*.pem`, `*.p12`, `emulator-data/`, `*.log`, `coverage/`, real `google-services.json`, and `docs/*.zip`.
- Updated 5 existing audit docs (`14_MASTER_ISSUE_REGISTER.csv`, `15_FEATURE_COMPLETION_MATRIX.csv`, `17_ANDROID_STUDIO_HANDOVER.md`, `18_EXTERNAL_BLOCKERS.md`, `19_COMPLETE_PROJECT_STATUS.md`).
- Added 8 new Phase 2 reports under `docs/audit/` and refreshed `docs/EMIGuard-Audit-Docs.zip`.
