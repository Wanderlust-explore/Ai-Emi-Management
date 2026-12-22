# EMIGuard-Firebase — Financial Validation Report

**Test Suite:** `functions/test/emi-and-backend.test.ts` (and compatibility tests)  
**Latest Run Result:** **PASS — 30/30 tests across 6 suites (0 failed, 0 skipped)**  
**Environment:** Node `v22.24.0`, `npm 10.9.9`

## Defect Found & Fixed During Phase 7 Testing

- **Issue:** `reversePayment` in `functions/src/services.ts` incremented `reversalPaise` on `daily_collection_summaries/{asOfDate}` without decrementing `totalCollectedPaise` or `paymentCount`. Because Admin Dashboard and Reports display `totalCollectedPaise` as "Net verified", reversed payments stayed counted in net totals.
- **Fix:** Updated `reversePayment` to read the original payment date's summary strictly before any write (preserving `ISS-023` Firestore read-before-write transaction ordering), decrement `totalCollectedPaise` and `paymentCount` (floored at `0`) on the original payment date summary, and increment `reversalPaise` on the reversal date summary.
- **Test Harness Fix:** Serialized `InMemoryTransactionalStore.runTransaction` with a promise mutex so concurrent `Promise.all` tests accurately match Firestore serializable transaction execution.

## Verified Financial Cases

| Case | Expected | Result |
| --- | --- | --- |
| Canonical sale: ₹20,000 price, ₹5,000 down, ₹15,000 principal, 12% flat, 6m | Interest ₹900, Repayment ₹15,900, EMI ₹2,650, Total Cost ₹20,900 | PASS |
| Zero-interest explicit & 0 bps collapse | ₹0 interest, exact principal schedule sum | PASS |
| Rounding & final installment adjustment (7m, flat & reducing, rupee & paise rounding) | Exact integer sums match totals; final remaining principal = 0 | PASS |
| Invalid inputs (`annualRateBps < 0` or `> 6000` or `NaN`, `tenureMonths <= 0` or `> 60`, `downPayment >= price` or `< 0`, `productPrice <= 0`, negative fee) | All rejected with domain errors | PASS |
| Month-end clamping (`2027-01-31` → `2027-02-28` → `2027-03-31` → `2027-04-30`) & leap year (`2028-01-31` → `2028-02-29`, `2027-12-31` → `2028-02-29`) | Exact ISO dates | PASS |
| Payment allocation validation (`0`, negative, `NaN`, overpayment) | Rejected | PASS |
| Partial payment on overdue installment | Status stays `OVERDUE` | PASS |
| Advance payment across 2.5 installments | First 2 `PAID`, 3rd `PARTIAL`, 0 unallocated | PASS |
| 3 concurrent duplicate payment replays (`Promise.all`, identical `idempotencyKey`) | 1 payment created, 2 replays marked `alreadyProcessed`, summary equals single payment | PASS |
| Reversal after payment | Agreement balance restored, `totalCollectedPaise` = `0`, `reversalPaise` = `265000` | PASS |
| Multi-installment reversal with >200 noise allocations (`ISS-001`) | Exact reversal & status restoration | PASS |
| Strict Firestore read-before-write enforcement (`ISS-023`) | All transactional paths pass without post-write reads | PASS |
