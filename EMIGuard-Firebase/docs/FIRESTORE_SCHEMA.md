# Multi-Tenant Firestore Schema

```mermaid
erDiagram
  ORGANIZATION ||--o{ BRANCH : contains
  ORGANIZATION ||--o{ STAFF_MEMBERSHIP : authorizes
  ORGANIZATION ||--o{ CUSTOMER : serves
  ORGANIZATION ||--o{ PRODUCT : lists
  ORGANIZATION ||--o{ DEVICE : tracks
  ORGANIZATION ||--o{ AGREEMENT : owns
  ORGANIZATION ||--o{ UNIQUE_RESERVATION : enforces
  AGREEMENT ||--o{ INSTALLMENT : schedules
  AGREEMENT ||--o{ PAYMENT : receives
  PAYMENT ||--o{ PAYMENT_ALLOCATION : allocates
  PAYMENT ||--o| PAYMENT_REVERSAL : reverses
  AGREEMENT ||--o{ RECEIPT : issues
  AGREEMENT ||--o{ DISPUTE : protects
  ORGANIZATION ||--o{ AUDIT_LOG : records
```

## Key Collections
- `/users/{userId}` — Profile preferences (no self-assigned roles).
- `/user_links/{userId}/tenants/{orgId}` — Backend-maintained customer-to-org lookup.
- `/organizations/{orgId}/staff_memberships/{uid}` — Role (`OWNER`, `BRANCH_MANAGER`, `SALES_EXECUTIVE`, `COLLECTION_EXECUTIVE`, `ACCOUNTANT`, `AUDITOR`, `PLATFORM_ADMIN`) & status (`ACTIVE`, `REVOKED`).
- `/organizations/{orgId}/unique_reservations/{key}` — Deterministic locks for `imei_<imei>`, `serial_<hash>`, `phone_<hash>`, `agrnum_<hash>`, `sale_idemp_<key>`, `pay_idemp_<key>`.
- `/organizations/{orgId}/customers/{customerId}` — PII isolated to authorized staff or linked customer.
- `/organizations/{orgId}/agreements/{agreementId}` & subcollection `/installments/{installmentId}` — All currency stored in integer **paise** (`1 INR = 100 paise`).
- `/organizations/{orgId}/payments/{paymentId}`, `payment_allocations`, `payment_reversals`, `receipts`, `daily_collection_summaries`, `disputes`, `notifications`, `notification_preferences`, `support_requests`, `financing_provider_records`, `customer_invitations` (SHA-256 hashed), `audit_logs` (append-only).

## Retention & Deletion
Financial records, reversals, receipts, and audit logs are **never hard-deleted** (retain minimum 7 years per standard accounting practice; consult legal counsel for regional rules).
