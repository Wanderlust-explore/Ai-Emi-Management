# 06 — Financial Logic Audit

## 1. Engine Architecture & Precision Guarantees

Both the Android client preview engine (`core-model/src/main/kotlin/in/emiguard/core/model/EmiCalculator.kt`, 192 lines) and the authoritative backend engine (`functions/src/emiEngine.ts`, 273 lines) enforce:
- **Zero floating-point currency storage**: All monetary values are stored and transmitted as **integer paise** (`Long` / `BigInteger` in Kotlin; `number` safe-integer / `BigInt` in TypeScript).
- **Two supported calculation models**:
  1. `FLAT_RATE`: Principal × annual rate × tenure / 12, rounded to nearest rupee (`100` paise), remainder absorbed in final installment.
  2. `REDUCING_BALANCE`: Standard monthly compounding amortization rounded to nearest rupee, final installment absorbs rounding residual so `sum(principal) == financedPrincipal` and `sum(total) == totalRepayment`.
- **Shared parity fixture**: `shared/financial-test-fixtures.json` validates cross-platform consistency.

## 2. Verified Backend Test Results (Re-Executed 2026-12-22)

Command: `npm --prefix EMIGuard-Firebase/functions test` (exit code `0`, `495.99 ms`)
- Suite: `Shared Financial Test Fixtures (EMI Engine)` — **6/6 PASS**:
  - All 5 shared financial fixture cases verified exact paise output (flat-rate & reducing-balance, down payment, processing fee, rupee rounding, final-installment residual).
  - Overpayment rejection test passed (rejects payments exceeding remaining agreement balance).
- Suite: `Mandatory 12-Step End-to-End Acceptance Scenario & Security Safeguards` — **1/1 PASS**:
  - Verified full lifecycle: org creation → customer → device registration → atomic sale → invitation → payment → duplicate idempotency rejection → partial/full balance updates → reversal → audit log.

## 3. Financial Bugs & Integrity Risks Discovered

| Issue ID | Severity | Location | Financial Impact |
| :--- | :---: | :--- | :--- |
| `ISS-001` | **P0** | `services.ts:1114-1115`, `index.ts:32` | `reversePayment` scans `payment_allocations` with a **200-doc cap**. Beyond 200 org-wide allocations, reversals can miss allocations and leave installment paid totals and agreement outstanding balance **permanently out of sync**. |
| `ISS-005` | **P1** | `AdminMainActivity.kt:138-139, 537-540` | Admin dashboard sums **REVERSED** payments into `todayCollectionsPaise` and `monthlyCollectionsPaise`, inflating displayed revenue. Chart uses fabricated fractions (`today/4, today/2, today/3, today`) rather than `daily_collection_summaries`. |
| `ISS-006` | **P1** | `NewSaleWizardScreen.kt:66, 158` | Preview wizard allows staff to edit `priceRupees`, but server `createSaleAtomic` ignores client price and uses `product.sellingPricePaise`. Creates a discrepancy between quoted preview and executed contract. |
| `ISS-015` | **P2** | `AdminMainActivity.kt:258`, `PaymentsScreen.kt` | `providerVerified` hardcoded `true` for `CASH` and `BANK_TRANSFER`; no UPI gateway webhook/reconciliation prevents manual mistyped references. |
| `ISS-016` | **P2** | `pdfGenerator.ts:67` | Schedules longer than ~30 months clip silently beyond line 44 on single-page PDF receipts/agreements. |

## 4. Missing Financial Servicing Features & Tests
- **Not Implemented (`F-49`)**: Late fee calculation, grace period rules, penalty waivers, foreclosure/prepayment rebate calculation, EMI restructuring/rescheduling, GST invoice line-item breakdown.
- **Missing Edge-Case Tests (`ISS-019`)**:
  - `addMonthsIso` leap-year (Feb 29) and month-end clamping (Jan 31 → Feb 28 → Mar 31).
  - Zero/negative interest rate and 1-month / 60-month tenure boundaries.
  - Reversal of a payment applied across multiple partially paid/overdue installments.
  - Kotlin `EmiCalculatorTest.kt` has only **1 `@Test`** and was **not executed** (no JDK).
