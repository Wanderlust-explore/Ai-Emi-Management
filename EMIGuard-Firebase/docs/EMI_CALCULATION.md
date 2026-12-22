# EMI Calculation Specification

Both Kotlin (`core-model/src/main/kotlin/in/emiguard/core/model/EmiCalculator.kt`) and TypeScript (`functions/src/emiEngine.ts`) use **exact `BigInteger` / `BigInt` fixed-point math (`1e18` scale)** and store all currency in **integer paise** (`1 INR = 100 paise`). Rates use basis points (`12% = 1200 bps`).

## Rounding Rule
- Regular installments are rounded **half-up to the nearest whole rupee (`100` paise)** when `roundToRupee = true`.
- The **final installment** absorbs exact rounding drift so:
  - `sum(installment.amountDuePaise) === totalRepaymentPaise`
  - `sum(installment.principalComponentPaise) === principalPaise`
  - `lastInstallment.remainingPrincipalAfterPaise === 0`

## Mandatory Acceptance Example
| Field | Value |
|---|---|
| Product Price | ₹20,000 (`2000000` paise) |
| Down Payment | ₹5,000 (`500000` paise) |
| Financed Principal | ₹15,000 (`1500000` paise) |
| Annual Flat Rate | 12% (`1200` bps) |
| Tenure | 6 months |
| Total Interest | ₹900 (`90000` paise) |
| Total Repayment | ₹15,900 (`1590000` paise) |
| Monthly Installment | ₹2,650 (`265000` paise) |
| After ₹100 partial payment | ₹15,800 (`1580000` paise) |
| After reversal with reason | ₹15,900 (`1590000` paise) |
| After full repayment | ₹0 (`COMPLETED`, simulated provider `RELEASED`) |

Shared test fixtures live at `shared/financial-test-fixtures.json`.
