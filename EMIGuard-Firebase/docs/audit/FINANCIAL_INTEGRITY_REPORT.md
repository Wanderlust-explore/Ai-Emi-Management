# Financial Integrity Report — EMIGuard-Firebase

**Date**: 2026-12-22

## 1. Scale-Safe Payment Reversal (`ISS-001`)
- **Defect Resolved**: Previously `reversePayment` scanned `organizations/{orgId}/payment_allocations` via `tx.list(...)`, which hits a 200-document cap and could silently leave installments/balances corrupted on active retailers.
- **Fix**:
  - `recordPayment` now persists immutable `allocationIds: string[]` directly on each `payments/{paymentId}` record.
  - `reversePayment` reads exact allocation documents via `tx.get(...)` (`O(allocations_per_payment)`), falling back to bounded `tx.queryByField(..., 'paymentId', paymentId, 120)` for legacy payments lacking `allocationIds`.
  - Validates `organizationId`, `paymentId`, and `agreementId` ownership on every allocation and enforces `sum(allocatedPaise) === payment.amountPaise`.
  - Supports optional `idempotencyKey` for safe retry (`alreadyProcessed: true`).
  - Recomputes overdue status against `asOfDate`, preserves `DISPUTED` status if open disputes exist, and reconciles simulated provider records from `RELEASED` back to `SIMULATED_ENROLLED` when reverting from `COMPLETED` to `ACTIVE`.
- **Verification**: Passed Node test seeding **250 unrelated allocations** (`> maxListLimit = 200`), reversing a full ₹15,900 multi-installment payoff, verifying idempotent retry, and verifying legacy fallback reversal.

## 2. Dashboard Revenue & Trend Accuracy (`ISS-005`)
- `AdminDashboardState.metrics` now excludes `REVERSED`, `FAILED`, and `PENDING_VERIFICATION` payments from `todayCollectionsPaise` and `monthlyCollectionsPaise`.
- Prefers server-maintained `daily_collection_summaries` rollups when available and binds `CollectionTrendChart` to real date-keyed daily totals (fabricated `today/4` values removed).

## 3. Sale Wizard Pricing Guardrails (`ISS-006`)
- `NewSaleWizardScreen` disables `Next` on incomplete selections or invalid estimates (`price <= 0`, `down >= price`, negative rate, tenure outside 1–60).
- Supports catalog price locking via `productPricesById` and displays clear disclosure that final payable totals are calculated authoritatively on the server.

## 4. Multi-Page PDF & Unified Storage Paths (`ISS-016`)
- Upgraded `functions/src/pdfGenerator.ts` to paginate arbitrarily long schedules (`38` lines page 1, `46` continuation lines per page, valid `/Pages /Kids`, `/Count`, per-page `/Contents`, accurate `xref`).
- Verified **60-month reducing-balance schedule** generates multi-page PDF 1.4 containing installment `#60` without clipping.
- Unified Storage naming via `buildDocumentStoragePath(...)`: `organizations/{orgId}/customers/{customerId}/documents/{agreementNumber}_{kind}[_{paymentId}].pdf`.

## 5. EMI Calculation Edge Cases (`ISS-019`)
- Verified leap-year (`2024-01-31` + 1m = `2024-02-29`) and non-leap-year (`2025-01-31` + 1m = `2025-02-28`) date stepping.
- Verified negative annual interest rate rejected (`0%` to `60%`).
- Verified all 6 shared financial fixtures and integer-paise invariants (`sumDue === totalRepaymentPaise`, `sumPrincipal === principalPaise`, final remaining principal `0`).
