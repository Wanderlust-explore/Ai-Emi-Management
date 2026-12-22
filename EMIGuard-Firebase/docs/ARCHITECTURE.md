# EMIGuard-Firebase Architecture

```mermaid
flowchart TB
  subgraph Android["Native Android Clients (Kotlin + Compose + Material 3)"]
    Admin["EMIGuard Admin\nin.emiguard.admin"]
    Customer["EMIGuard Customer\nin.emiguard.customer"]
    Core["Shared Modules\ncore-common · core-model (EMI Engine) · core-designsystem\ncore-network · core-firebase · core-database · core-security"]
    Features["Feature Modules\nauth · customers · inventory · sales · agreements\npayments · reports · notifications · support"]
  end

  subgraph Firebase["Firebase Backend (dev / staging / prod · asia-south1)"]
    Auth["Firebase Auth\n(Verified Email + Phone OTP)"]
    CF["Cloud Functions v2 (TypeScript)\nAtomic Sales · Payments · Reversals · Invites · PDF"]
    FS["Cloud Firestore\nMulti-tenant org-scoped + unique_reservations"]
    ST["Cloud Storage\nPrivate KYC · Signatures · Generated PDFs"]
    FCM["Cloud Messaging\nLock-screen-safe reminders"]
  end

  Admin --> Features
  Customer --> Features
  Features --> Core
  Core --> Auth
  Core --> CF
  Core --> FS
  Core --> ST
  CF --> FS
  CF --> ST
  CF --> FCM
```

## Key Architectural Principles

1. **Zero Client-Trusted Financial Totals**: Clients preview schedules via `EmiCalculator` (`BigInteger` fixed-point math); Cloud Functions recompute and persist authoritative totals inside Firestore transactions.
2. **Deterministic Uniqueness Reservations**: `organizations/{orgId}/unique_reservations/{key}` locks IMEI1, IMEI2, serial numbers, customer phones, agreement numbers, and idempotency keys atomically.
3. **Immutable Financial History**: Payments, reversals, receipts, and audit logs are append-only; reversals record compensating entries rather than deleting prior payments.
4. **Offline Read-Only Safety**: Room caches authorized agreements/installments per UID and wipes completely on logout or account switch. Payments require live server verification.
5. **Simulated Provider Boundary**: `FinancingProviderAdapter` isolates device-financing status; `REAL_RESTRICTIONS_ENABLED = false`.
