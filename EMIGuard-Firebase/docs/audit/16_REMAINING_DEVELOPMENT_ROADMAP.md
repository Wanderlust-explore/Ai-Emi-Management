# 16 — Remaining Development Roadmap

## Phase 1 — Critical Integrity, Auth & Build Unblock (Week 1)
- Open `/EMIGuard-Firebase` in Android Studio (JDK 17 + Android SDK 35), generate `gradle/wrapper/gradle-wrapper.jar` (`ISS-011`).
- Execute `./gradlew testDebugUnitTest lint` and Firebase Firestore Emulator rules tests (`firebase/firestore.rules.test.ts`, 11 tests); fix any compiler/KSP/Lint issues.
- **Fix P0 `ISS-001`**: Replace `tx.list` scan in `reversePayment` with indexed `.where("paymentId", "==", id)` query and add missing Firestore indexes (`ISS-017`).
- **Fix P0 `ISS-002`**: Re-fetch `StaffMembership` on warm start in `AuthViewModel` and enforce active-staff revocation gate.
- **Fix P0 `ISS-003`**: Enable `enforceAppCheck: true` on all production Cloud Functions and secure `previewEmiSchedule`.
- **Fix P1 `ISS-010` & P2 `ISS-018`**: Upgrade invite token entropy to ≥128 bits with rate limiting; validate dispute doc ownership & consent policy.

## Phase 2 — Admin & Customer Functional Completion (Weeks 2–3)
- **Admin fixes (`ISS-004`, `ISS-005`, `ISS-006`, `ISS-015`)**: Expose `INVENTORY` & `REPORTS` on compact phones; exclude `REVERSED` payments from KPI totals and plot `daily_collection_summaries`; lock preview price in `NewSaleWizardScreen` and enforce step validation; replace raw `agreementId` entry with picker.
- **Customer fixes (`ISS-007`, `ISS-008`, `ISS-012`, `ISS-013`)**: Implement `PhoneAuthProvider` OTP, CameraX + ML Kit QR scanner, `emiguard://invite` intent consumption, runtime EN/HI/GU locale switching, Room offline read-through + `exportSchema = true`, FCM messaging service + token registration, and notification preference persistence.
- **PDF & Receipt fixes (`ISS-016`)**: Add multi-page schedule pagination and unify Storage path naming; add in-app PDF receipt viewer in Customer app.

## Phase 3 — Live Firebase, KYC, Multi-Tenancy & Payments (Weeks 4–6)
- Provision real `dev` / `staging` / `prod` Firebase projects (`.firebaserc`, real `google-services.json`, secrets) (`ISS-020`).
- Implement Customer Detail screen with KYC doc uploads, photo capture, guarantor, and consent signature (`ISS-014`).
- Build Admin Org/Branch/Staff management screens and replace hardcoded `"shivam-electronics"` with dynamic tenant discovery (`ISS-009`).
- Integrate verified UPI payment gateway + webhook reconciliation (`ISS-015`).
- Expand automated test suite (`ISS-019`) including leap-year EMI, >200-allocation reversals, Room migrations, and cross-org isolation.

## Phase 4 — Hardware QA, Security Review & Commercial DLC Onboarding (Weeks 7–10+)
- Execute physical-device QA matrix across all **14 target OEMs** on Android 14/15/16 (`ISS-022`).
- Complete legal review (India DPDP Act 2023, RBI/consumer lending disclosures) and external penetration test.
- Pursue official **Globetek** or **Trustonic** DLC partner onboarding if commercial device lock restrictions are required (`ISS-021`). Keep `REAL_RESTRICTIONS_ENABLED = false` until fully approved and verified.
- Configure release signing, Play App Signing, Crashlytics/monitoring, and gated GitHub Actions release pipelines.
