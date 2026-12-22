# 05 — Firebase Backend Audit

## 1. Backend Module Inventory (`functions/` & `firebase/`)

| File | Lines | Purpose |
| :--- | :---: | :--- |
| `functions/src/services.ts` | 1,440 | Core transactional business logic for all operations |
| `functions/src/compatibilityEngine.ts` | 307 | Server-side mirror of 14-OEM device capability & safety evaluator |
| `functions/src/emiEngine.ts` | 273 | BigInt integer-paise flat/reducing EMI engine |
| `functions/src/index.ts` | 205 | 15 Gen 2 `onCall` Cloud Functions (`asia-south1`, `256MiB`, `maxInstances: 10`, `timeoutSeconds: 30`) |
| `functions/src/types.ts` | 127 | Shared backend domain types |
| `functions/src/pdfGenerator.ts` | 118 | Minimal pure-TS PDF generator |
| `functions/src/inMemoryStore.ts` | 101 | Transactional in-memory store for deterministic unit tests |
| `functions/src/financingProvider.ts` | 87 | Server provider registry & kill-switch (`REAL_DEVICE_RESTRICTIONS_ENABLED = false`) |
| `functions/test/emi-and-backend.test.ts` | 391 | 6 financial tests + 1 12-step E2E acceptance test |
| `functions/test/compatibility-and-safety.test.ts` | 231 | 7 compatibility/safety tests |
| `firebase/firestore.rules` | 418 | Multi-tenant RBAC & financial immutability rules |
| `firebase/storage.rules` | 71 | Org-scoped private file access rules |
| `firebase/firestore.rules.test.ts` | 241 | 11 `it(...)` emulator security rules tests (NOT EXECUTED) |
| `firebase/firestore.indexes.json` | — | Composite index definitions |
| `firebase/firebase-blueprint.json` | 200 | 30 documented Firestore collection schemas |

## 2. All 15 Cloud Functions (`functions/src/index.ts`)

| # | Function Name | Auth Check | App Check Enforced? | Notes |
| :-: | :--- | :---: | :---: | :--- |
| 1 | `previewEmiSchedule` | **NONE** (`ISS-003`) | No | Stateless preview, unauthenticated callable |
| 2 | `createOrganization` | `assertVerifiedAuth` | No | Multi-tenant org bootstrap |
| 3 | `inviteOrUpdateStaff` | `assertVerifiedAuth` | No | Staff role/branch assignment |
| 4 | `createCustomer` | `assertVerifiedAuth` | No | Silently skips consent doc if `consentGiven: false` (`ISS-018`) |
| 5 | `registerProductAndDevice` | `assertVerifiedAuth` | No | Serialized IMEI/serial uniqueness reservation |
| 6 | `createSaleAtomic` | `assertVerifiedAuth` | No | Transactional sale, device lock, agreement & schedule creation |
| 7 | `createCustomerInvitation` | `assertVerifiedAuth` | No | Uses `randomBytes(4)` (32-bit entropy, `ISS-010`) |
| 8 | `revokeCustomerInvitation` | `assertVerifiedAuth` | No | Marks invite revoked |
| 9 | `redeemCustomerInvitation` | `assertVerifiedAuth` | No | Links customer UID via hashed code + `user_links` |
| 10 | `recordPayment` | `assertVerifiedAuth` | No | Idempotent allocation + summary update + receipt path |
| 11 | `reversePayment` | `assertVerifiedAuth` | No | **P0 (`ISS-001`)**: `tx.list` capped at 200 docs! |
| 12 | `createOrResolveDispute` | `assertVerifiedAuth` | No | `RESOLVE` omits existence/agreement check (`ISS-018`) |
| 13 | `generateFinancialDocument` | `assertVerifiedAuth` | No | Single-page 44-line cap; filename mismatch (`ISS-016`) |
| 14 | `upsertCompatibilityEntry` | `assertVerifiedAuth` | No | Registry updates for device testing |
| 15 | `evaluateDeviceCompatibility` | `assertVerifiedAuth` | No | Server-side provider gating evaluation |

## 3. Critical Backend Bugs & Gaps

1. **P0 — `reversePayment` 200-Document Truncation (`ISS-001`)**:
   - `functions/src/services.ts:1114-1115` calls `tx.list("organizations/${orgId}/payment_allocations")`.
   - The Firestore adapter in `functions/src/index.ts:32` hard-limits `tx.list()` to **200 documents**.
   - Once an org exceeds 200 allocation rows across all agreements, `reversePayment` silently misses matching allocations and corrupts installment/agreement balances.
   - **Fix**: Query `payment_allocations` filtered with `.where("paymentId", "==", input.paymentId)`.
2. **P0 — Missing `enforceAppCheck: true` & Unauthenticated Callable (`ISS-003`)**:
   - None of the 15 Gen 2 `onCall` exports enable `enforceAppCheck: true`.
   - `previewEmiSchedule` (`index.ts:69-75`) performs zero authentication check.
3. **P1 — Weak Invite Code Entropy (`ISS-010`)**:
   - `createCustomerInvitation` generates invite tokens using `randomBytes(4)` (only 32 bits of entropy) without rate limiting or lockout.
4. **P2 — PDF Truncation & Receipt Path Inconsistency (`ISS-016`)**:
   - `pdfGenerator.ts:67` caps output at 44 lines on a single page; schedules longer than ~30 months clip silently.
   - `recordPayment` (`services.ts:1027`) saves to `${receiptId}.pdf`, whereas `generateFinancialDocument` (`index.ts:173` / `services.ts:1368`) writes `${agreementNumber}_${kind}.pdf`.
5. **P2 — Missing Composite Indexes (`ISS-017`)**:
   - `firebase/firestore.indexes.json` lacks indexes for `payment_allocations` (`paymentId`), unfiltered `audit_logs` (`timestamp DESC`), `payment_reversals`, `receipts`, and `support_requests`.
6. **P2 — Dispute & Consent Validation Gaps (`ISS-018`)**:
   - `createOrResolveDispute` `RESOLVE` branch (`services.ts:1270-1277`) does not verify the dispute exists or belongs to `agreementId` before updating, and does not validate `input.action` exhaustively.
   - `createCustomer` (`services.ts:244`) silently omits the consent record when `consentGiven: false`, whereas `createSaleAtomic` enforces consent.

## 4. Storage Rules & Configuration Findings
- `firebase/storage.rules:45` prevents customers from reading their own `kyc` and `signatures` paths (only `profile` and `documents` allowed) — appropriate for KYC privacy, though should be explicitly confirmed if customers need to view signed agreements.
- `.firebaserc` contains placeholder project IDs (`emiguard-dev-placeholder`, `emiguard-staging-placeholder`, `emiguard-prod-placeholder`).
- `firebase/firestore.rules.test.ts` (11 tests) has **not** been executed because Java JDK is absent in this environment.
