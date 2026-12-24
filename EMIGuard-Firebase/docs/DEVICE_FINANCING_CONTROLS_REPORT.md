# EMIGuard — Device-Financing Controls Report

**Date:** December 2026  
**Project:** `EMIGuard-Firebase/`  
**Default Posture:** **ALL flags OFF (`false`) — `SIMULATED_ONLY`**

---

## 1. Single-Source Feature Flags & Disable-Only Overrides

- **Single Source of Truth:** `EMIGuard-Firebase/shared/device-restriction-config.json`
- **Code Generator:** `EMIGuard-Firebase/functions/scripts/sync-restriction-config.js`
  - Generates TypeScript: `EMIGuard-Firebase/functions/src/generatedRestrictionConfig.ts`
  - Generates Kotlin: `EMIGuard-Firebase/core-security/src/main/kotlin/in/emiguard/core/security/GeneratedRestrictionConfig.kt`
- **Flags (all `false` by default):**
  - Master flag: `realDeviceRestrictionsEnabled = false`
  - Feature flags: `lock = false`, `location = false`, `relocationAlert = false`, `ring = false`, `factoryResetBlock = false`, `reminders = false`
- **Enforcement Rules:**
  - Every gated feature requires **`master && featureFlag`**.
  - Environment variables (Functions) and `-P` Gradle properties (Android) are **disable-only** (`effective = jsonValue && override`). They can never turn an OFF flag ON.
  - Safety invariant: **`UNLOCK`**, **`STOP_RING`**, **`RELEASE`**, **`STOP_LOCATION`**, and **`CLEAR_FACTORY_RESET_BLOCK`** are **never** blocked by flags.
  - Turning a flag off triggers automatic lift actions via `computeRequiredLiftActions` (backend) and `RebootReconciler` (device).

---

## 2. Single 9-State Lifecycle (Backend-Authoritative)

```
CONSENT_PENDING → ENROLLED → OVERDUE → WARNED → PARTLY_RESTRICTED → RESTRICTED → RELEASE_PENDING → RELEASED
                                          ↘ DISPUTE_PAUSED (pauses & unlocks) ↗
```

- Only backend logic transitions states; every change writes an immutable audit log entry (`StateTransitionLog`).
- `RELEASED` is **strictly terminal** — a released device cannot be re-locked under the same agreement.

---

## 3. Android Mode Capability Matrix

| Capability | Normal App | Device Owner (Test / Managed) | Device Lock Controller (API 34+) | Authorized OEM Provider |
| --- | --- | --- | --- | --- |
| Reminders / Advance Notices | Yes (with consent) | Yes | Yes | Yes |
| Account Link QR | Yes | Yes | Yes | Yes |
| Partial / Full App Restriction | **No** | Yes (managed test only) | Yes (Google-approved DLC only) | Yes (OEM contract) |
| Factory Reset Block (Settings) | **No** | Yes (`DISALLOW_FACTORY_RESET`) | **No** (not in public DLC API) | OEM-dependent |
| Recovery-Mode Reset Block | **No** | **No** (FRP only) | **No** | OEM-dependent |
| Live Location (consent + notif) | Yes (foreground svc) | Yes (foreground svc) | Yes (consent + visible notif) | Yes (consent + visible notif) |
| Relocation Alert (notify-only) | Yes (if loc consented) | Yes | Yes | Yes |
| Customer Ring / Stop (timeout) | Yes (while app alive) | Yes | Yes | Yes |
| Permanent Release & Relinquish | Local state clear | `clearDeviceOwnerApp()` | Release via DLC API | OEM release API |

---

## 4. RBI Responsible Business Conduct Amendment (6 Aug 2026, Effective 1 Jan 2027)

| Requirement | Implementation |
| --- | --- |
| Device-financing loans only | `isDeviceFinancingLoan` enforced in `registerAgreementDevice` |
| Explicit customer consent | `CONSENT_PENDING` gate before any enrollment or restriction |
| Nothing before 30 DPD | `partialRestrictionMinDpd = 30`, verified with delivered `WARNING_30_DPD` notice |
| Full permitted set only from 60 DPD | `fullRestrictionMinDpd = 60`, verified with delivered `FINAL_WARNING_60_DPD` notice + **two-person approval** |
| Essential services always allowed | `EMERGENCY_CALLS`, `SOS_ALERTS`, `GOVT_ALERTS`, `INCOMING_CALLS`, `SMS_BASIC`, `PAYMENT_ACCESS`, `SUPPORT_ACCESS` |
| Restore within 1 hour of payment | `restoreSlaMinutes = 60`, deadline tracked + ₹250/hr delay breach alert |
| No personal data access | Zero contacts/SMS/photos/call-log access anywhere |
| No hidden tracking | Location requires explicit consent + visible foreground notification + 72h TTL |
| Relocation alert = notify only | `autoLockTriggered: false` enforced by type and logic |
| Customer-only lost-device ring | `requestCustomerRing` rejects non-customer callers; 120s auto-timeout |
| Permanent release + offline method | Retry until device confirmation + HMAC-SHA256 signed, expiring, single-use offline release token |
| Command security | HMAC-SHA256 (constant-time verify), expiry window (15m), nonce replay protection, device-ID binding, role checks |

---

## 5. New UI & Runtime Artifacts

- **Backend:**
  - `functions/src/featureFlags.ts`
  - `functions/src/generatedRestrictionConfig.ts` (auto-generated)
  - `functions/src/deviceControlEngine.ts`
  - `functions/test/device-controls.test.ts`
- **Android Core (`core-security`):**
  - `GeneratedRestrictionConfig.kt` (auto-generated)
  - `FinancingProviderAndSecurity.kt` (`DeviceRestrictionPolicy` updated)
  - `DeviceControlModels.kt`
  - `DeviceControlRuntime.kt` (`CommandVerifier`, `OfflineReleaseTokenVerifier`, `LocationPrivacyController`, `CustomerRingController`, `RebootReconciler`, `FakeDeviceControlProvider`)
  - `DeviceControlRuntimeTest.kt` (JUnit tests)
- **Android UI:**
  - `app-customer/src/main/kotlin/in/emiguard/customer/CustomerFinancingControlScreen.kt` (wired via **Device & Financing Controls** button on Customer Home)
  - `feature-compatibility/src/main/kotlin/in/emiguard/feature/compatibility/AdminDeviceHealthConsole.kt` (wired inside **Devices → Health & Controls** in Admin app)

---

## 6. Verification Breakdown

### Tested (Automated, Executed in This Container)
- `functions` TypeScript build (`npm run build`), lint (`npm run lint`), and test suite (`npm test`): **44 / 44 tests passed across 10 suites, 0 failed**.
- Includes fake-clock DPD boundary tests (**days 29, 30, 59, 60**), flag disable-only clamps, master-OFF behavior, unblockable safety actions, auto-lift on flag disable, dispute pause/unlock, two-person approval (self-approval blocked), single-person unlock/release, 1-hour restore SLA & ₹250/hr breach metric, customer-only ring & 120s timeout, consent-gated TTL location, notify-only relocation alerts, factory reset authority gating, HMAC signature/expiry/replay/wrong-device protection, release retries, offline release token, and permanent terminal `RELEASED` state.
- Static integrity check of Kotlin syntax delimiters, config defaults (`false`), and generated TS/Kotlin parity.

### Simulated (Fake Providers & Fake Clock — Not Real OS Enforcement)
- `FakeDeviceControlProvider` (TypeScript and Kotlin), `FakeLocationPrivacyController`, `FakeCustomerRingController`.
- All 7 control flags remain `false` so no real OS restrictions, location tracking, ringing, or factory reset blocking executes.
- Signed command & offline token verification exercised against a test HMAC secret; production requires a secret manager key (`DEVICE_COMMAND_SIGNING_SECRET`).

### Needs Physical Phone, Gradle SDK, or Partner Approval (Not Run Here)
- **Android Gradle APK compilation & JUnit execution (`DeviceControlRuntimeTest.kt`)** — Java/Gradle/Android SDK are unavailable in this container.
- **Firestore / Storage rules emulator tests** — `@firebase/rules-unit-testing` packages are not installed in `EMIGuard-Firebase/firebase/`.
- **Real `google-services.json` staging wiring & FCM delivery** — requires authorized Firebase staging project credentials and App Check setup.
- **Real Device Owner / Device Lock Controller (API 34+) / OEM financing locks, factory reset blocking, reboot persistence, and physical emergency-call safety checks** — require physical test phones, legal review, and official Google/OEM partner approval.
