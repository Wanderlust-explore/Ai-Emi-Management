# Firestore Transaction Integrity Report — ISS-023 (P0)

**Date**: 2026-12-22  
**Status**: `RESOLVED` (Verified via 23/23 passing Node.js tests under strict throwing `InMemoryTransactionalStore`)

---

## 1. Root Cause Identified

Real Cloud Firestore enforces a strict transaction contract: **all reads (`get`, `list`, `query`) inside `runTransaction` must execute before the first write (`set`, `update`, `delete`)**. Calling any read after a write causes Firestore to throw an immediate runtime error in production.

Previously, `InMemoryTransactionalStore` masked this bug by merging pending writes into read paths instead of throwing when a read occurred after a write. Five Cloud Function transactions in `functions/src/services.ts` contained read-after-write sequences (9 total violating sites).

---

## 2. Hardening Applied

### A. Strict `InMemoryTransactionalStore` (`functions/src/inMemoryStore.ts`)
- Added `let hasWritten = false;` scoped to each `runTransaction` execution.
- `set`, `update`, and `delete` immediately flip `hasWritten = true`.
- `get`, `list`, and `queryByField` call `assertReadBeforeWrite(op, targetPath)` and **throw immediately** if `hasWritten === true`.
- Removed the legacy write-merged-into-read logic (`mergeCollection`), ensuring the test store behaves strictly like real Cloud Firestore and rolls back on failure.

### B. Lazy Storage Bucket Initialization (`functions/src/index.ts`)
- Replaced module-scope `storageBucket` resolution with `function getStorageBucket()` (invoked inside `generateFinancialDocument`), preventing cold-import crashes in environments without a configured default bucket.

---

## 3. Complete Audit of All 20 Backend Methods / Cloud Functions

Every method uses a strict **Phase 1: Read → Phase 2: Validate → Phase 3: Compute → Phase 4: Write** structure.

| # | Method / Callable | Uses `runTransaction`? | Phase 3 Change | Ordering Status |
| :---: | :--- | :---: | :--- | :---: |
| 1 | `previewEmiSchedule` | No (pure calculation) | None | N/A — Read/write free |
| 2 | `createOrganization` | Yes (`L171`) | Audited — reads `org` (`L172`) before writes (`L178–L211`) | Strict Read → Write |
| 3 | `createBranch` | Yes (`L1870`) | Audited — reads `requireStaff`, `branches/{id}` (`L1872`) before `tx.set` (`L1876`) | Strict Read → Write |
| 4 | `inviteOrUpdateStaff` | Yes (`L255`) | Audited — reads `requireStaff` before `tx.set` (`L257`) & audit log | Strict Read → Write |
| 5 | `validateStaffSession` | Yes (`L2051`) | Audited — read-only (`org`, `member`) | Strict Read-Only |
| 6 | `createCustomer` | Yes (`L312`) | Audited — reads `requireStaff`, `phoneKey` (`L321`) before writes (`L326–L351`) | Strict Read → Write |
| 7 | `addGuarantor` | Yes (`L1924`) | Audited — reads `requireStaff`, `customer` (`L1931`) before `tx.set` (`L1935`) | Strict Read → Write |
| 8 | `registerCustomerDocument` | Yes (`L2002`) | Audited + extended `documentType` allowlist (`GUARANTOR_KYC`, `CONSENT_EVIDENCE`) & strict MIME allowlist | Strict Read → Write |
| 9 | **`registerProductAndDevice`** | Yes (`L412`) | **REFACTORED** — moved `tx.get(products/${productId})` (`L442`) before `unique_reservations` `tx.set` loop (`L445`) | Strict Read → Write |
| 10 | `createSaleAtomic` | Yes (`L549`) | Audited — reads `idempPath`, `prevAgreement`, `agrNumKey`, `customer`, `device`, `product` (`L559–L592`) before writes (`L611–L717`) | Strict Read → Write |
| 11 | `createCustomerInvitation` | Yes (`L765`) | Audited — reads `customer`, `agreement` (`L773–L774`) before `tx.set` (`L785`) | Strict Read → Write |
| 12 | `revokeCustomerInvitation` | Yes (`L822`) | Audited — reads `invite` (`L824`) before `tx.update` (`L826`) | Strict Read → Write |
| 13 | **`redeemCustomerInvitation`** | Yes (`L889`) | **REFACTORED** — moved `tx.list(.../installments)` (`L951`) and `tx.get(.../financing_provider_records/prov_${agreementId})` (`L955`) before `tx.delete(rateLimitPath)` (`L958`) and all updates (failure branches `L909`/`L927` return immediately with zero subsequent reads) | Strict Read → Write |
| 14 | **`recordPayment`** | Yes (`L1063`) | **REFACTORED** — moved `tx.get(customerPath)` (`L1098`) and `tx.get(summaryPath)` (`L1100`) before `tx.set(idempPath)` (`L1122`) | Strict Read → Write |
| 15 | **`reversePayment`** | Yes (`L1289`) | **REFACTORED** — consolidated all installment reads (`L1375`), `disputes` query (`L1397`), `customer` (`L1404`), and `daily_collection_summaries` (`L1406`) strictly before any writes (`L1422–L1486`) | Strict Read → Write |
| 16 | **`createOrResolveDispute`** | Yes (`L1535`) | **REFACTORED** — in `RESOLVE` branch, moved `tx.queryByField(.../disputes)` (`L1630`) before `tx.update(disputes/${disputeId})` (`L1640`) | Strict Read → Write |
| 17 | `generateDocumentPdf` | Yes (`L1704`) | Audited — read-only (`agreement`, `shop`, `installments`) | Strict Read-Only |
| 18 | `saveNotificationPreferences` | Yes (`L2087`) | Audited — reads `isStaff`, `isLinked` (`L2088–L2089`) before `tx.set` (`L2093`) | Strict Read → Write |
| 19 | `upsertCompatibilityEntry` | Yes (`L1793`) | Audited — reads `requireStaff` before `tx.set` (`L1801`) | Strict Read → Write |
| 20 | `evaluateDeviceCompatibility` | Yes (`L1828`) | Audited — read-only (`entryId` optional read `L1837`) | Strict Read-Only |

*Total refactored transactions*: **5** (9 read-after-write sites eliminated).

---

## 4. Regression Test Verification

Added `Phase 3 Regression Suite — ISS-023 Strict Firestore Read-Before-Write Transactions` in `functions/test/emi-and-backend.test.ts` (2 new tests):
1. Proves `InMemoryTransactionalStore` throws immediately and rolls back writes when `get`, `list`, or `queryByField` is called after `set`, `update`, or `delete`.
2. Exercises every transactional Cloud Function path end-to-end under the strict store, plus verifies `GUARANTOR_KYC`, `CONSENT_EVIDENCE`, and invalid MIME rejection in `registerCustomerDocument`.

**Test Command**: `npm --prefix EMIGuard-Firebase/functions run lint && npm --prefix EMIGuard-Firebase/functions test`  
**Result**: Exit `0` — **`tests 23, suites 5, pass 23, fail 0, cancelled 0, skipped 0, duration_ms 575.430229`**.
