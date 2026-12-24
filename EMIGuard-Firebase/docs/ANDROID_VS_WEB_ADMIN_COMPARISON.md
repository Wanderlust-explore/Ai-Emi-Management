# EMIGuard Admin — Android vs Web Feature Comparison

All 7 restriction flags in `EMIGuard-Firebase/shared/device-restriction-config.json` remain strictly **`false`** (`SIMULATION MODE`). Zero deployment was performed.

| Feature / Page | Android Admin App (`app-admin`) | Web Admin Console (`src/components/AdminPortal.tsx`) | Status |
|---|---|---|---|
| Staff login + email verification | Existing (`SignInScreen`, `EmailVerificationScreen`) | Existing + upgraded | Tested (Firebase Emulator) |
| TOTP Multi-Factor Authentication (MFA) | Missing | Added (challenge + Settings enrollment) | Needs Physical Phone / Partner Approval (live TOTP app) |
| App Check enforcement | Configured in Gradle / backend | Added (`ReCaptchaEnterpriseProvider` via `VITE_FIREBASE_APP_CHECK_SITE_KEY`) | Needs Physical Phone / Partner Approval (live site key) |
| 15-minute idle session timeout | Missing | Added (auto sign-out) | Tested (compiled; manual timer) |
| 4-tier RBAC (`viewer`, `operator`, `approver`, `super_admin`) | Mapped via `StaffRole` | Enforced in Cloud Functions (`deviceControlService.ts`), Firestore rules, and UI | Tested (`52/52` + Emulator) |
| 1. Dashboard (overdue, DPD 0/1–29/30–59/60+, approvals, failed cmds, timers, alerts) | Partial (basic summary) | Added (`DashboardPage`) | Tested (`getControlDashboard` Emulator) |
| 2. Customers & Agreements (search, filters, pagination, DPD, consent, state) | Existing (`CustomersListScreen`, `AgreementsListScreen`) | Added (`CustomersAgreementsPage`) | Tested (`listControlAgreements` Emulator) |
| 3. Device Health (last seen, app version, permissions, connectivity, queue/retries) | Missing | Added (`DeviceHealthPage`) | Simulated / Needs Physical Phone (heartbeat reporting) |
| 4. Controls (timeline, notices, outgoing calls <60 DPD, Send Notice, Req Full, Unlock, Stop Ring, Release) | Missing | Added (`ControlsPage`, mandatory-reason modal, `Pending device confirmation`) | Tested (backend/fake clock) / Needs Physical Phone (real OS lock) |
| 5. Approvals (2-person requester ≠ approver, 24h expiry, approve/reject) | Missing | Added (`ApprovalsPage`) | Tested (`52/52` fake clock + Emulator) |
| 6. Disputes (review, pause escalation, resolve) | Partial (`AgreementDetailScreen`) | Added (`DisputesPage`) | Tested (`52/52` + Emulator) |
| 7. Location & Relocation Alerts (consent-gated, expiry, audited view, never auto-lock) | Missing | Added (`LocationAlertsPage`) | Tested (`LOCATION_VIEWED` Emulator) / Needs Physical Phone (GPS) |
| 8. Restoration Monitor (1-hr countdown, breach warning, ₹250/hr capped at principal) | Missing | Added (`RestorationMonitorPage`) | Tested (`52/52` fake clock) |
| 9. Offline Release (single-use, device-bound, expiring ECDSA P-256 code) | Missing | Added (`OfflineReleasePage`) | Tested (backend ECDSA) / Needs Physical Phone (offline redeem) |
| 10. Audit Log (searchable, read-only, CSV export logged) | Existing (`ReportsAndAuditScreen`) | Added (`AuditLogPage`) | Tested (`listAuditLogs` Emulator) |
| 11. Settings (read-only feature flags + `SIMULATION MODE` banner) | Existing (`AdminSettingsScreen`) | Added (`SettingsPage` + branches & staff invites) | Tested (`getControlSettings` Emulator) |
| Payments & Reversals + EMI Preview | Existing (`PaymentsHistoryScreen`, `NewSaleWizardScreen`) | Preserved (`Payments & Reversals`, `EMI Preview`) | Tested (`52/52` + Emulator) |
| Shop onboarding wizard & staff invitations | Existing (`ShopOnboardingScreen`) | Preserved | Tested (Emulator) |
