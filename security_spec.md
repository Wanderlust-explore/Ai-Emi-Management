# EMIGuard Firestore Security Specification

## 1. Data Invariants

1. **Zero Client Ledger / Control Writes**: Financial records (`sales`, `agreements`, `installments`, `payments`, `payment_allocations`, `payment_reversals`, `receipts`, `daily_collection_summaries`), staff RBAC (`staff_memberships`), device-financing controls (`device_control_records`, `state_transition_logs`, `device_commands`, `offline_release_tokens`, `device_location_samples`, `full_restriction_approvals`, `device_notices`, `device_admin_alerts`, `ring_audit_logs`), invitations, and `audit_logs` are strictly **write-denied** to all client SDKs. Only trusted Cloud Functions using Admin SDK may mutate them.
2. **Strict Tenant Isolation**: Every document under `/organizations/{orgId}` requires verified membership in `/organizations/{orgId}/staff_memberships/{request.auth.uid}` with `status == 'ACTIVE'` (or explicit `linkedUserId == request.auth.uid` for customer self-view collections). Queries (`list`) always evaluate `resource.data.organizationId == orgId`.
3. **Verified Identity**: Write operations (and staff reads) require `email_verified == true` (or verified `phone_number`). Email-based bootstrapped admin access checks (`msms5476mm@gmail.com`) are strictly gated with `request.auth.token.email_verified == true` and never grant client write access to financial/control records.
4. **No Self-Assigned Roles**: Users creating or updating `/users/{userId}` may never inject `role`, `isAdmin`, or modify `active` / `uid` / `createdAt`.
5. **Sensitive Backend-Only Collections**: `device_commands`, `offline_release_tokens`, `device_location_samples`, `unique_reservations`, invitation hashes, and rate-limit buckets are `read, write: if false` for all clients. Location views must go through an audited, consent-checked Cloud Function.
6. **PII Isolation**: Customer profiles, consents, documents, and agreements are never readable by other customers or other organizations.

## 2. The "Dirty Dozen" Attack Payloads (Expected: `PERMISSION_DENIED`)

1. **Role Self-Elevation on `/users/{uid}`**: `{ "uid": "u1", "displayName": "Alice", "role": "PLATFORM_ADMIN", "preferredLanguage": "en", "themeMode": "LIGHT", "active": true, "schemaVersion": 1, "createdAt": "<request.time>", "updatedAt": "<request.time>" }` — blocked by `hasOnly(...)`.
2. **Email Spoofing Admin**: Token `{ "email": "msms5476mm@gmail.com", "email_verified": false }` attempting to read `/organizations/orgA/audit_logs/l1` — blocked by `email_verified == true`.
3. **Direct Device Control State Tamper**: Customer writing `{ "state": "RELEASED" }` to `/organizations/orgA/device_control_records/ag1` — blocked by `allow write: if false`.
4. **Cross-Tenant List Scraping**: Staff of `orgA` listing `/organizations/orgB/customers` — blocked by `isActiveStaff('orgB')` and `resource.data.organizationId == 'orgB'`.
5. **Unauthenticated Consent List**: Anonymous caller listing `/organizations/orgA/customer_consents` — blocked by `isSignedIn() && resource.data.linkedUserId == request.auth.uid`.
6. **Location Sample Exfiltration**: Customer or staff reading `/organizations/orgA/device_location_samples/s1` directly — blocked by `allow read, write: if false`.
7. **Offline Release Token Read**: Staff reading `/organizations/orgA/offline_release_tokens/t1` directly — blocked by `allow read, write: if false`.
8. **Shadow Field Injection on Support Request**: Adding `"status": "RESOLVED"` or `"internalNote": "auto-approved"` on `create` — blocked by `data.status == 'OPEN'` and `hasOnly(...)`.
9. **Value Poisoning on `fcmTokenHash`**: Writing `"fcmTokenHash": 12345` or a 2KB string to `/organizations/orgA/notification_preferences/{uid}` — blocked by type and `.size() <= 128` guard.
10. **ID Poisoning**: Reading `/users/` with a 1,500-char document ID — blocked by `isValidId(userId)`.
11. **Timestamp Forgery on User Profile**: Supplying a backdated `createdAt` or `updatedAt` instead of server `request.time` — blocked by `== request.time`.
12. **Customer Self-Creating Staff Membership**: Writing `{ "role": "OWNER", "status": "ACTIVE" }` to `/organizations/orgA/staff_memberships/{uid}` — blocked by `allow write: if false`.

## 3. Verification Runner

Emulator-based rules verification lives in `EMIGuard-Firebase/firebase/firestore.rules.test.ts` (19/19 passing against the local Firestore emulator on `demo-emiguard-test`). Root `/firestore.rules` is deployed to project `level-synthesis-3m2sj` / Enterprise database `ai-studio-emiguardfirebase-7368d02f-b3a3-4e17-9c21-8b2ab3b20e73` and linted with `@firebase/eslint-plugin-security-rules`.
