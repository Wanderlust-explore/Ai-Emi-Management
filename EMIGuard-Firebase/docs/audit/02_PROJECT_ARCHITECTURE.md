# 02 — Complete Project Architecture

## 1. High-Level Topology

```
EMIGuard-Firebase/
├── app-admin/                 # Independent Android App: in.emiguard.admin
├── app-customer/              # Independent Android App: in.emiguard.customer
├── core-common/               # Shared utilities & formatting
├── core-model/                # Domain models, Compatibility models, EMI Calculator (BigInteger)
├── core-designsystem/         # Material 3 theme & reusable Compose components
├── core-network/              # ConnectivityManager NetworkMonitor
├── core-firebase/             # EmiGuardFirebaseGateway (Auth, Firestore, Functions, Storage, App Check)
├── core-database/             # Room offline cache database (EmiGuardDatabase)
├── core-security/             # DeviceCompatibilityEngine, 5 financing providers, safety kill switch
├── core-testing/              # Shared Kotlin TestFixtures
├── feature-auth/              # Sign-in, AuthViewModel, invite redemption placeholder
├── feature-customers/         # Customer directory & create dialog
├── feature-inventory/         # Product catalog & serialized IMEI/serial inventory
├── feature-sales/             # 4-step atomic New Sale wizard
├── feature-agreements/        # Agreement list & installment detail view
├── feature-payments/          # Payment recording & reversal actions
├── feature-reports/           # Collection summaries & KPI reports
├── feature-notifications/     # EmiGuardMessagingService (FCM stub)
├── feature-support/           # Dispute & support ticket UI
├── feature-compatibility/     # Device compatibility dashboard
├── functions/                 # Firebase Gen 2 Cloud Functions (Node 22, TypeScript, asia-south1)
├── firebase/                  # Blueprint JSON, Firestore/Storage rules, indexes, rules tests
├── shared/                    # financial-test-fixtures.json (shared Kotlin/TS parity)
├── gradle/                    # libs.versions.toml, wrapper properties (NO wrapper JAR)
├── .github/workflows/ci.yml   # GitHub Actions CI definition
└── docs/                      # Architecture, setup, QA docs & docs/audit/
```

## 2. Technology Stack (`gradle/libs.versions.toml` & `functions/package.json`)

| Layer | Technology | Version |
| :--- | :--- | :--- |
| Android Gradle Plugin | AGP | `8.7.3` |
| Kotlin / KSP | Kotlin / KSP | `2.0.21` / `2.0.21-1.0.28` |
| Gradle Wrapper | Gradle | `8.11.1` (JAR missing) |
| Android SDK | `minSdk` / `targetSdk` / `compileSdk` | `26` / `35` / `35` |
| JDK Target | Java | `17` |
| UI Framework | Jetpack Compose BOM | `2024.12.01` (Material 3) |
| DI | Dagger Hilt | `2.52` |
| Local Persistence | Room | `2.6.1` |
| Android Firebase SDK | Firebase BOM | `33.7.0` |
| Cloud Functions | Node.js / `firebase-functions` / `firebase-admin` | `22` / `^6.1.1` / `^13.0.1` |
| Backend TypeScript | `typescript` | `^5.7.2` (strict mode) |
| Primary Region | Firebase Cloud Functions | `asia-south1` |

## 3. Complete 20-Module Inventory & Line Counts

| # | Module | Type | Kotlin Source & Test Files | Total `.kt` Lines |
| :-: | :--- | :--- | :--- | :---: |
| 1 | `app-admin` | App | `AdminMainActivity.kt` (622), `EmiGuardAdminApp.kt` (46), `AdminDashboardStateTest.kt` (20), `AdminSignInComposeTest.kt` (34) | 722 |
| 2 | `app-customer` | App | `CustomerMainActivity.kt` (452), `EmiGuardCustomerApp.kt` (46), `CustomerBalanceFormattingTest.kt` (18), `CustomerOnboardingComposeTest.kt` (34) | 550 |
| 3 | `core-common` | Core | `Common.kt` (53) | 53 |
| 4 | `core-model` | Core | `Models.kt` (337), `CompatibilityModels.kt` (170), `EmiCalculator.kt` (192), `EmiCalculatorTest.kt` (75) | 774 |
| 5 | `core-designsystem` | Core | `EmiGuardTheme.kt` (163), `Components.kt` (362) | 525 |
| 6 | `core-network` | Core | `NetworkMonitor.kt` (53) | 53 |
| 7 | `core-firebase` | Core | `EmiGuardFirebaseGateway.kt` (493) | 493 |
| 8 | `core-database` | Core | `EmiGuardDatabase.kt` (158) | 158 |
| 9 | `core-security` | Core | `DeviceCompatibilityEngine.kt` (395), `FinancingProviderAndSecurity.kt` (106), `CompatibilityAndSafetyTest.kt` (141), `SecurityAndProviderTest.kt` (43) | 685 |
| 10 | `core-testing` | Core | `TestFixtures.kt` (51) | 51 |
| 11 | `feature-auth` | Feature | `AuthFeature.kt` (313) | 313 |
| 12 | `feature-customers` | Feature | `CustomersScreen.kt` (175) | 175 |
| 13 | `feature-inventory` | Feature | `InventoryScreen.kt` (134) | 134 |
| 14 | `feature-sales` | Feature | `NewSaleWizardScreen.kt` (243) | 243 |
| 15 | `feature-agreements` | Feature | `AgreementsScreen.kt` (165) | 165 |
| 16 | `feature-payments` | Feature | `PaymentsScreen.kt` (180) | 180 |
| 17 | `feature-reports` | Feature | `ReportsScreen.kt` (77) | 77 |
| 18 | `feature-notifications` | Feature | `NotificationsFeature.kt` (61) | 61 |
| 19 | `feature-support` | Feature | `SupportScreen.kt` (88) | 88 |
| 20 | `feature-compatibility` | Feature | `CompatibilityDashboardScreen.kt` (278) | 278 |
| | **Total** | **20 Modules** | **33 `.kt` files** | **5,778** |

## 4. Shared Firebase Data Architecture

- **Tenant Root**: `/organizations/{orgId}` (currently hardcoded to `"shivam-electronics"` in both Android apps; multi-tenant schema supports future SaaS expansion).
- **Cross-Tenant Link Index**: `/user_links/{uid}/tenants/{orgId}` for customer tenant discovery.
- **Financial Collections (Server-Write Only)**: `sales`, `agreements`, `agreements/{id}/installments`, `payments`, `payment_allocations`, `payment_reversals`, `receipts`, `daily_collection_summaries`, `unique_reservations`, `audit_logs`, `financing_provider_records`, `customer_invitations`, `device_compatibility_registry`.
- **Blueprint Coverage**: 30 documented Firestore collection paths in `firebase/firebase-blueprint.json`.

## 5. Key Architectural Gaps Observed

1. **Multi-tenant hardcoding**: Although Firestore and Cloud Functions support arbitrary `organizationId`/`branchId`, Android clients hardcode `"shivam-electronics"` and `"shivam-electronics-main"`.
2. **Offline-first disconnect**: Room (`core-database`) is wired as write-only in `app-customer` and unused in `app-admin`; `exportSchema = false` overrides Gradle's `schemaDirectory` config.
3. **Device compatibility isolation**: Cleanly separated from financing execution and ordinary managed-device testing; no hidden APIs or root usage detected.
4. **External Supabase bridge**: `docs/SUPABASE_COMPATIBILITY_BRIDGE.sql` (92 lines) sits as a reference migration artifact only; EMIGuard-Firebase does not connect to Supabase.
