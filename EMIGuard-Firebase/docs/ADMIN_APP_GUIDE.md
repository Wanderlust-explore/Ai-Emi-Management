# EMIGuard Admin App Guide (`in.emiguard.admin`)

## Supported Roles
- `PLATFORM_ADMIN` / `OWNER`: Full org management, staff grants/revocations, reversals, audit logs.
- `BRANCH_MANAGER`: Branch operations, sales, collections, disputes, audit logs.
- `SALES_EXECUTIVE`: Customer registration, inventory inspection, EMI sale wizard, invite QR generation.
- `COLLECTION_EXECUTIVE`: Payment recording and collection tracking (cannot reverse payments).
- `ACCOUNTANT`: Collections, reversals with mandatory reason, reports.
- `AUDITOR`: Read-only access to agreements, reports, and immutable audit logs.

## End-to-End Retailer Workflow
1. Sign in with verified staff email (`staff_memberships` status must be `ACTIVE`).
2. **Customers** → Register customer with explicit consent.
3. **Stock** → Add serialized device with unique 15-digit IMEI or serial number.
4. **Dashboard → New EMI Sale** → 4-step wizard (`Customer` → `Product` → `Financing` → `KFS & Consent`) creates sale atomically via Cloud Functions.
5. **Agreements → Invite QR** → Display single-use QR containing only `emiguard://invite?org=...&code=...` (no PII).
6. **Payments** → Record cash, bank transfer, or verified UPI payments; reverse with mandatory reason (audit-preserved).
7. **Reports** → Monitor KPI rollups, collection trends, and append-only audit logs.

## Adaptive Navigation
- Compact phones: Material 3 bottom `NavigationBar`.
- Tablets / foldables / landscape wide: Material 3 `NavigationRail`.
