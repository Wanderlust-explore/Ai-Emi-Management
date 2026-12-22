# Firebase Emulator Test Guide — EMIGuard-Firebase

**Date**: 2026-12-22

## 1. Prerequisites
- **Java JDK 17+** (required by Firestore Emulator JAR)
- **Node.js 22.x** & **Firebase CLI** (`15.x`)

## 2. Backend Unit & Integration Tests (No JDK Required)
Already verified passing inside this workspace:
```bash
npm --prefix EMIGuard-Firebase/functions run lint
npm --prefix EMIGuard-Firebase/functions test
```
Expected result: `21 passed, 0 failed, 0 skipped`.

## 3. Firestore Rules Emulator Tests (15 Tests — Requires JDK 17+)
`EMIGuard-Firebase/firebase/firestore.rules.test.ts` contains **15** emulator security tests covering:
- Multi-tenant read isolation across organizations
- Staff role enforcement & unverified email blocking
- Server-write-only financial collections (`payments`, `payment_reversals`, `receipts`, `installments`, `agreements`)
- Deny-all access on `customer_invitations` and `invitation_rate_limits`
- Customer-scoped read access on agreements, payments, reversals, and receipts
- Dispute/consent write denials from untrusted clients

Run command:
```bash
cd EMIGuard-Firebase
npm --prefix firebase install
firebase emulators:exec --only firestore "npm --prefix firebase test"
```

## 4. Composite Indexes Verification (`ISS-017`)
`firebase/firestore.indexes.json` now defines **29** composite indexes. After provisioning a live Firebase dev project (`ISS-020`), deploy rules and indexes together:
```bash
firebase deploy --only firestore:rules,firestore:indexes,storage
```

## 5. App Check Emulator Behavior (`ISS-003`)
`shouldEnforceAppCheck` disables strict App Check token checks **only** when both `FUNCTIONS_EMULATOR === 'true'` and `FIRESTORE_EMULATOR_HOST` are set by the official Firebase Emulator runtime. Staging and production always enforce App Check.
