# 03 — EMIGuard Admin App Audit (`in.emiguard.admin`)

## 1. Module & Build Profile
- **Application ID**: `in.emiguard.admin`
- **Build Flavors**: `dev`, `staging`, `prod` (all paired with `google-services.example.json` placeholders)
- **Entry Points**: `EmiGuardAdminApp.kt` (46 lines, Hilt + `dagger.Lazy` Firebase/App Check init), `AdminMainActivity.kt` (622 lines)
- **Unit & UI Tests**: `AdminDashboardStateTest.kt` (20 lines, 1 `@Test`), `AdminSignInComposeTest.kt` (34 lines, 1 `@Test`) — **0 executed** (no JDK/SDK).

## 2. Screen-by-Screen & Feature Audit

| Feature / Screen | Source File | Status | Findings |
| :--- | :--- | :---: | :--- |
| Sign-In & Auth Hydration | `AuthFeature.kt` | **PARTIAL** | Email/password works; **P0 Bug (`ISS-002`)**: `init` sets `isSignedIn = true` when `currentUser != null` WITHOUT re-fetching `StaffMembership`. On app restart, `authState.membership` is `null`, forcing `canReverse = false` and skipping revocation checks. |
| Dashboard & KPIs | `AdminMainActivity.kt` | **PARTIAL** | **P1 Bug (`ISS-005`)**: `todayCollectionsPaise` & `monthlyCollectionsPaise` sum **all** `payments` including `REVERSED` ones (`lines 138-139`). Chart plots fabricated values `listOf(today/4, today/2, today/3, today)` (`lines 537-540`) instead of reading `daily_collection_summaries`. |
| Navigation Shell | `AdminMainActivity.kt` | **PARTIAL** | Tablet `NavigationRail` exposes all `AdminTab.entries`. **P1 Bug (`ISS-004`)**: Compact phone bottom bar (`line 447`) includes only `DASHBOARD`, `CUSTOMERS`, `AGREEMENTS`, `PAYMENTS`, `SETTINGS`. `INVENTORY` and `REPORTS` are **completely unreachable on phones** (`COMPATIBILITY` is reachable via Settings). |
| Customers Directory | `CustomersScreen.kt` | **IMPLEMENTED** | Displays customers and triggers `createCustomer`. |
| Customer Detail / KYC / Guarantor | `AdminMainActivity.kt:401` | **MISSING** | `onSelectCustomer = {}` is a no-op stub (`ISS-014`). No Customer Detail screen, KYC doc upload, photo capture, guarantor UI, or signature pad exists. |
| Inventory & Device Registration | `InventoryScreen.kt` | **PARTIAL** | Wired to `registerProductAndDevice`; unreachable on phone bottom nav (`ISS-004`). |
| New Sale Wizard | `NewSaleWizardScreen.kt` | **PARTIAL** | 4-step wizard wired to `createSaleAtomic`. **P1 Bug (`ISS-006`)**: User can edit `priceRupees` in local preview (`lines 66, 158`), but `NewSaleSubmission` omits price so server uses authoritative `product.sellingPricePaise` — preview can diverge from actual agreement. Steps 1–2 allow advancing with `null` selections. |
| Agreements Directory | `AgreementsScreen.kt` | **IMPLEMENTED** | Displays agreements and installment schedule details. |
| Record Payment | `PaymentsScreen.kt` | **PARTIAL** | Wired to `recordPayment`, but requires typing raw `agreementId` (`line 126`) rather than picking an agreement (`ISS-015`). `providerVerified` hardcoded `true` for CASH/BANK_TRANSFER (`AdminMainActivity.kt:258`). No UPI initiation/reconciliation. |
| Payment Reversal | `PaymentsScreen.kt` / `AdminMainActivity.kt:335` | **PARTIAL** | Wired to `reversePayment`, but blocked on warm restarts by `ISS-002` (`membership == null`) and backend `tx.list` 200-doc cap (`ISS-001`). |
| Reports | `ReportsScreen.kt` | **PARTIAL** | Displays summary cards; unreachable on phone (`ISS-004`); no CSV/PDF export from UI. |
| Compatibility Dashboard | `CompatibilityDashboardScreen.kt` | **IMPLEMENTED** | Uses `DeviceCompatibilityEngine`, displays OEM status, safety kill-switch banner, and registry actions. |
| Staff / Branch / SaaS Org Management | None | **MISSING** | `orgId`/`branchId` hardcoded to `"shivam-electronics"` / `"shivam-electronics-main"` (`AdminMainActivity.kt:119-120`, `AuthFeature.kt:61,194`). Backend `createOrganization` & `inviteOrUpdateStaff` have zero UI screens (`ISS-009`). |
| FCM Push Notifications | `NotificationsFeature.kt` | **MISSING** | `onMessageReceived` & `onNewToken` are empty stubs (`ISS-008`). |

## 3. Admin App Strengths
- Clear role gating concept (`canReverse` checks `OWNER`, `ACCOUNTANT`, `PLATFORM_ADMIN`).
- Clean separation between Compose UI, `EmiGuardFirebaseGateway`, and server-authoritative Cloud Functions.
- Uses `NetworkMonitor` validated connectivity checks and `dagger.Lazy` Firebase init.
- ProGuard rules preserve Kotlin/Firebase/Hilt metadata correctly.

## 4. Required Fixes Before Pilot
1. Re-fetch `StaffMembership` on warm start (`ISS-002`) and enforce revocation.
2. Add overflow menu / drawer / `Inventory` & `Reports` access on compact phones (`ISS-004`).
3. Filter out `REVERSED` payments in KPI totals and bind dashboard chart to `daily_collection_summaries` (`ISS-005`).
4. Lock `priceRupees` preview in `NewSaleWizardScreen` to authoritative product price and validate step selections (`ISS-006`).
5. Replace raw `agreementId` input in `PaymentsScreen` with an agreement selector (`ISS-015`).
6. Build Customer Detail, KYC upload, Staff management, and Branch/Org switcher screens (`ISS-009`, `ISS-014`).
