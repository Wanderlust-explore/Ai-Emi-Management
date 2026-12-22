# Testing Guide

## 1. Executed Locally in This Workspace (Node 22)
```bash
cd functions && npm test
```
Executes:
- All 5 shared JSON financial test fixtures (`acceptance_flat_12pct_6m`, `zero_interest_4m`, `flat_fractional_rate_12m`, `reducing_balance_12pct_6m`, `large_down_payment_3m`).
- Overpayment rejection invariant.
- Complete 12-step end-to-end acceptance scenario (sale, idempotency, IMEI lock, QR invite single-use, cross-tenant denial, ₹100 partial payment, unverified UPI block, RBAC reversal block, reversal, audit logs, dispute pause, full completion, PDF 1.4 header check).

## 2. Requires Java 17+ / Android SDK (Configured in GitHub Actions CI)
```bash
# Firestore & Storage Emulator security rules
cd firebase
firebase emulators:exec --config ../firebase.json --project demo-emiguard-test --only firestore,storage "npm test"

# Android unit tests & Compose UI tests
./gradlew :core-model:test :core-security:testDebugUnitTest :app-admin:testDevDebugUnitTest :app-customer:testDevDebugUnitTest
./gradlew :app-admin:connectedDevDebugAndroidTest :app-customer:connectedDevDebugAndroidTest
```

## 3. Physical-Device QA Checklist
- [ ] Verify TalkBack navigation across Admin Sale Wizard & Customer Home.
- [ ] Test large system font scaling (130%–200%) with Light & Dark themes.
- [ ] Toggle Airplane Mode: confirm offline banner appears and payments cannot confirm offline.
- [ ] Sign out & switch accounts: confirm Room cache is wiped and prior user's data never flashes.
- [ ] Verify camera QR scanning permission prompt & manual invite code fallback on Customer app.
- [ ] Confirm lock-screen notifications hide ₹ amounts by default.
