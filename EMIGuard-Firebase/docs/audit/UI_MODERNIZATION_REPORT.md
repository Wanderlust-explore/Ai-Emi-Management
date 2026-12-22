# UI Modernization & Accessibility Report — EMIGuard-Firebase

**Date**: 2026-12-22

## 1. Admin App (`app-admin`)
- **Compact Phone Navigation (`ISS-004`)**: Added a `More` bottom-bar item opening a Material 3 `ModalBottomSheet` exposing **Stock (`INVENTORY`)**, **Reports (`REPORTS`)**, **Devices (`COMPATIBILITY`)**, and **Settings (`SETTINGS`)** on compact phones, plus a quick `Manage Stock & IMEI Inventory` button on the Dashboard.
- **Dashboard KPIs & Real Trend Chart (`ISS-005`)**: Added **Today** and **This Month** net verified collection cards (excluding `REVERSED`/`FAILED`/`PENDING_VERIFICATION`), real date-keyed `CollectionTrendChart` backed by `daily_collection_summaries`, and an **Open Disputes** card with one-tap `Resolve` dialog.
- **Customer Detail (`ISS-014`)**: Implemented `CustomerDetailScreen` wired from `CustomersListScreen`, displaying linked agreements, guarantor list + consent-gated add dialog, and KYC document metadata registration.
- **Sale Wizard (`ISS-006`)**: Added step-level validation (`canAdvance`), empty-state guidance, catalog price locking hook, and authoritative server-price disclosure.
- **Payments (`ISS-015`)**: Replaced raw `agreementId` text entry with searchable agreement selection chips, added per-confirmation reversal idempotency keys, and added `Receipt PDF` action.
- **Multi-Tenant Settings (`ISS-009`)**: Added Organization switching/creation, Branch creation, and Staff Access (add/revoke) cards inside `AdminSettingsScreen`.
- **Session Guard Banner (`ISS-002`)**: Displays clear non-intrusive notice pausing privileged actions while offline or awaiting warm-start verification.

## 2. Customer App (`app-customer`)
- **Deep-Link & Phone OTP Onboarding (`ISS-007`)**: Automatically opens the consent/invite confirmation screen on valid `emiguard://invite` links (`singleTop`), enforces sign-in first, and offers SMS Phone OTP sign-in.
- **Offline Read-Through (`ISS-012`)**: Shows cached Room agreements and installments seamlessly when offline with `OfflineStatusBanner`.
- **Runtime Multilingual Switching (`ISS-013`)**: Switches between **English (`en`)**, **Hindi (`hi`)**, and **Gujarati (`gu`)** at runtime via `LocaleManager` (API 33+) and `Configuration.setLocales` (API 26–32).
- **Privacy-Safe Notifications (`ISS-008`)**: Connects both `Hide amounts on lock screen` and `Upcoming installment reminders` toggles to local DataStore and backend `saveNotificationPreferences`.
- **Multi-Shop Discovery (`ISS-009`)**: Discovers linked shops dynamically via `user_links/{uid}/tenants` and shows shop-switcher chips when linked to multiple retailers.
- **Receipts (`ISS-016`)**: Wired `Receipt PDF` button on verified payments.
- **Safety Disclosure**: Preserves clear `SIMULATED_ONLY` and `REAL_RESTRICTIONS_ENABLED = false` transparency notices.

## 3. Verification Note
Compose UI updates are implemented cleanly in Kotlin/Material 3; visual rendering, accessibility TalkBack checks, and screenshot tests require Android Studio / Emulator (`ISS-011`).
