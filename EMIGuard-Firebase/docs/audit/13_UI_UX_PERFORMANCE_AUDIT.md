# 13 — UI/UX, Accessibility & Performance Audit

> **Note**: No rendered screenshots, Layout Inspector dumps, Macrobenchmark traces, or physical-device frame timings exist because JDK/Android SDK/Emulator are absent. This audit is based purely on **static inspection of Compose source code and XML resources**.

## 1. Design System & Theme (`core-designsystem`)
- `EmiGuardTheme.kt` (163 lines): Consistent Material Design 3 color tokens supporting `SYSTEM`, `LIGHT`, and `DARK` modes.
- `Components.kt` (362 lines): Reusable cards, KPI tiles, status chips, empty states, and safety banners.
- Tablet responsiveness: Both `AdminMainActivity.kt` and `CustomerMainActivity.kt` implement `NavigationRail` for larger screens.

## 2. Verified UI/UX Defects & Incomplete Flows

| Issue ID | Severity | Screen / File | Defect |
| :--- | :---: | :--- | :--- |
| `ISS-004` | **P1** | `AdminMainActivity.kt:447` | Compact phone bottom bar exposes only 5 tabs (`DASHBOARD`, `CUSTOMERS`, `AGREEMENTS`, `PAYMENTS`, `SETTINGS`). **`INVENTORY` and `REPORTS` are unreachable on phones.** |
| `ISS-005` | **P1** | `AdminMainActivity.kt:138-139, 537-540` | Admin KPI totals include `REVERSED` payments; dashboard chart renders fabricated ratios (`today/4, today/2, today/3, today`). |
| `ISS-006` | **P1** | `NewSaleWizardScreen.kt:66, 158` | Preview price input is editable even though server ignores it; steps 1–2 permit Next with `null` selections. |
| `ISS-013` | **P2** | `CustomerMainActivity.kt:158` | EN/HI/GU language picker saves preference without applying runtime Android locale. |
| `ISS-014` | **P2** | `AdminMainActivity.kt:401` | Clicking a customer row does nothing (`onSelectCustomer = {}`). |
| `ISS-015` | **P2** | `PaymentsScreen.kt:126` | Requires staff to type raw `agreementId` instead of picking from searchable agreement list. |
| `ISS-008` | **P2/P1** | `CustomerMainActivity.kt:408` | Notification preference toggle `onToggleUpcoming = {}` is a no-op. |

## 3. Accessibility & Localization Gaps
- Complete XML translations exist for English, Hindi (`values-hi`), and Gujarati (`values-gu`) in `app-customer`, **but** runtime switching is unwired (`ISS-013`), and many Compose strings in feature modules are hardcoded English rather than `stringResource(...)` — limiting localization coverage.
- Screen-reader `contentDescription` audits, touch-target checks (48dp minimum), dynamic font scaling (200%), and contrast ratio validation **cannot** be finalized until compiled and run under Accessibility Scanner / Espresso on device.

## 4. Performance & Scalability Notes (Static Review)
- **Server-side scaling hazard (`ISS-001`)**: `tx.list` 200-doc cap in `index.ts:32` is both a correctness bug and a scalability bottleneck.
- **Client list loading**: Admin dashboard loads collections directly into memory without pagination (`Paging 3` or cursor limits) — fine for small shops, will slow down at thousands of customers/payments.
- **PDF generation**: Pure-TS `pdfGenerator.ts` runs synchronously in memory and clips at 44 lines (`ISS-016`); no streaming/multi-page pagination.
- **Measured benchmarks**: **NONE** (no APK/profiler/emulator runs available).
