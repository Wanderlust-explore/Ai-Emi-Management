# Security Stabilization Report — EMIGuard-Firebase

**Date**: 2026-12-22

## 1. Security Hardening Applied
1. **Server-Side App Check Enforcement (`ISS-003`)**:
   - Implemented `shouldEnforceAppCheck(env)` in `functions/src/index.ts`.
   - Returns **`true`** unless both `FUNCTIONS_EMULATOR === 'true'` and `FIRESTORE_EMULATOR_HOST` are set (no hardcoded debug tokens, no production bypass flags).
   - Verified `shouldEnforceAppCheck({ DISABLE_APP_CHECK: 'true', NODE_ENV: 'production' }) === true` (`APP_CHECK_POLICY_OK`).
   - Applied `CALLABLE_SECURITY_OPTIONS` to all **20** Gen 2 `onCall` exports.
   - Added `assertVerifiedAuth` and `assertObjectPayload` to `previewEmiSchedule` and all callables.
2. **Revoked Staff Session Protection (`ISS-002`)**:
   - Added `validateStaffSession` Cloud Function verifying both active organization and active staff membership.
   - Wired `AuthViewModel.verifyCurrentSession` on warm start to sign out and wipe `OfflineCacheDao` on revocation/denial, pausing privileged UI actions when offline (`OFFLINE_LIMITED`).
   - Verified in Node test: revoked `SALES_EXECUTIVE` and `ACCOUNTANT` immediately rejected across session check, customer creation, payments, and reversals.
3. **128-Bit Invitation Security & Rate Limiting (`ISS-010`)**:
   - Upgraded `createCustomerInvitation` entropy from 32-bit (`randomBytes(4)`) to **128-bit** (`randomBytes(16)`), default TTL 24h (capped 1–72h).
   - Raw codes are never persisted in Firestore or audit logs (SHA-256 hash prefix logged only).
   - Added persisted per-UID rate-limiting bucket (`organizations/{orgId}/invitation_rate_limits/{bucketId}`): max 5 failed attempts per 15-minute window → commits increment before throwing `resource-exhausted`, locking out attempt #6.
   - Added deny-all Firestore security rule (`allow read, write: if false;`) on `invitation_rate_limits`.
4. **Dispute, Consent & Storage Boundary Checks (`ISS-018`)**:
   - `createCustomer` and `addGuarantor` strictly reject missing explicit consent.
   - `createOrResolveDispute` validates exhaustive `CREATE | RESOLVE`, min 5-char reason/note, existence, `organizationId`/`agreementId` binding, and single-resolve guard.
   - `registerCustomerDocument` rejects path traversal escaping `organizations/{orgId}/customers/{customerId}/`.
   - `saveNotificationPreferences` verifies active staff or linked tenant membership and stores only a truncated SHA-256 hash of `fcmToken`.
5. **Client Rules & Secret Hygiene**:
   - Hardened `.gitignore` to exclude `.env`, `.env.*`, `*.pem`, `*.p12`, `emulator-data/`, `*.log`, real `google-services.json`, and generated zip archives.
   - Zero hardcoded secrets, API keys, or debug tokens added anywhere.

## 2. Verification Status
- **Verified (Node.js)**: `assertVerifiedAuth`, App Check policy check, revoked staff blocks, 128-bit invite entropy, raw-token omission, cross-tenant/revoked rejection, persisted rate limiting, dispute/consent checks, path traversal rejection, FCM token hashing.
- **Pending Emulator / JDK (`ISS-011`)**: 15 Firestore rules emulator tests in `firebase/firestore.rules.test.ts` (expanded from 11) await JDK 17+.
