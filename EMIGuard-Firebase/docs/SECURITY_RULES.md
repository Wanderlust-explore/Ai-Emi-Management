# Security Rules & Threat Model

## Core Controls (`firebase/firestore.rules` & `firebase/storage.rules`)
1. **Default-deny catch-all** at root of both Firestore and Storage rules.
2. **Zero direct client writes to financial data**: `sales`, `agreements`, `installments`, `payments`, `payment_allocations`, `payment_reversals`, `receipts`, `unique_reservations`, `customer_invitations`, `audit_logs`, and `staff_memberships` are strictly write-denied for all client SDKs.
3. **Instant Staff Revocation**: Every staff check reads `staff_memberships/{uid}.status == 'ACTIVE'`.
4. **Customer Self-Isolation**: Customers read only records where `linkedUserId == request.auth.uid`.
5. **Private Storage**: KYC images, signatures, and authoritative PDFs require verified tenant staff or owning customer UID.
6. **ID Poisoning & Shadow Field Guards**: `isValidId()`, `hasAll()`, `hasOnly()`, `affectedKeys().hasOnly()`, and `request.time` server timestamp checks.

## Verification Status
- Full `@firebase/rules-unit-testing` suite is authored in `firebase/firestore.rules.test.ts`.
- Execution requires Java 17+ for the Firebase Emulator Suite (configured in `.github/workflows/ci.yml`).
- **Reminder**: Review and penetration-test rules before broad production rollout.
