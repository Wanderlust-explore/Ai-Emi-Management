# 09 — Security & Privacy Audit

## 1. Security Posture Summary
The codebase demonstrates **strong foundational architecture** (server-authoritative financial state, integer-paise arithmetic, tenant-scoped Firestore/Storage rules, hashed invite codes, zero hardcoded secrets, zero root/hidden APIs), **but is NOT hardened for production deployment** due to **1 P0 auth hydration flaw, 1 P0 missing App Check enforcement issue, 1 P1 low-entropy invite token issue, and 1 P2 dispute/consent validation gap**, plus **unexecuted Firestore rules tests**.

## 2. Verified Security Findings

| Issue ID | Severity | Area | Finding & Impact | Remediation |
| :--- | :---: | :--- | :--- | :--- |
| `ISS-002` | **P0** | Admin Auth / RBAC | `AuthViewModel.init` (`AuthFeature.kt:75-80`) sets `isSignedIn = true` when `currentUser != null` without re-fetching `StaffMembership`. On warm restart, revoked staff could enter the app shell until a callable fails, and legitimate owners/accountants lose `canReverse`. | Re-fetch `StaffMembership` on startup/resume; force sign-out if `status != ACTIVE`. |
| `ISS-003` | **P0** | Cloud Functions / Abuse | None of the 15 Gen 2 `onCall` exports in `functions/src/index.ts` set `enforceAppCheck: true`. `previewEmiSchedule` (`lines 69-75`) also lacks `assertVerifiedAuth`. | Enable `enforceAppCheck: true` on all production callables; require auth or rate-limit `previewEmiSchedule`. |
| `ISS-010` | **P1** | Onboarding / Brute Force | `createCustomerInvitation` generates tokens using `randomBytes(4)` (32 bits of entropy) without rate limiting or lockout controls. | Increase entropy to ≥128 bits (`randomBytes(16)`), enforce TTL and per-UID/IP attempt limits. |
| `ISS-018` | **P2** | Backend Validation | `createOrResolveDispute` `RESOLVE` (`services.ts:1270-1277`) skips existence & `agreementId` ownership check and non-exhaustive `action` validation. `createCustomer` (`services.ts:244`) silently omits consent doc when `consentGiven: false`. | Read and validate dispute doc belongs to `agreementId` inside transaction; switch exhaustively on `action`; enforce explicit consent policy. |
| `ISS-001` | **P0** | Integrity / DoS | `reversePayment` `tx.list` capped at 200 docs (`index.ts:32`) can corrupt ledger consistency at scale. | Replace list scan with indexed `.where("paymentId", "==", id)` query. |

## 3. Verified Positive Security Controls
- **Zero hardcoded API keys / secrets / private keys** found across `.kt`, `.ts`, `.json`, `.xml`, `.kts` files (only `.example.json` and placeholder `.firebaserc` IDs exist).
- **Client-side App Check initialized** (`EmiGuardAdminApp.kt`, `EmiGuardCustomerApp.kt`) via deferred `dagger.Lazy`.
- **Strict server-write-only financial rules** in `firebase/firestore.rules` (418 lines): clients cannot write `agreements`, `installments`, `payments`, `payment_allocations`, `payment_reversals`, `receipts`, `daily_collection_summaries`, `unique_reservations`, `audit_logs`, `customer_invitations`, `financing_provider_records`, or `device_compatibility_registry`.
- **Hashed single-use invite codes**: Stored via `sha256Hex`, never plaintext in Firestore.
- **Storage isolation** (`firebase/storage.rules`, 71 lines): Org-scoped paths; customers blocked from reading raw `kyc/` and `signatures/`.
- **Device safety**: Zero root checks bypassed, zero hidden APIs, `REAL_RESTRICTIONS_ENABLED = false` / `REAL_DEVICE_RESTRICTIONS_ENABLED = false`.

## 4. Verification Gaps & Privacy Notes
- `firebase/firestore.rules.test.ts` (11 `it(...)` tests) has **NOT been executed** due to missing JDK (Firebase Emulator requires Java).
- `customer_consents` ledger exists in schema, but **no UI capture flow** exists yet (`ISS-014`), and **data retention / DPDP Act deletion workflow** (India Digital Personal Data Protection Act 2023) is not implemented.
- **Dependency vulnerability audit** (`npm audit` / Gradle dependency check) was not executed in this offline audit pass.
- No rate-limiting / WAF / Cloud Armor configuration is defined.
