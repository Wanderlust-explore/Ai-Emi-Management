# EMIGuard Compatibility Limitations & Safety Boundaries

## 1. Hard Safety Guardrails

- **Commercial restrictions remain disabled**: Both Kotlin (`DeviceRestrictionPolicy.REAL_RESTRICTIONS_ENABLED = false`) and Cloud Functions (`REAL_DEVICE_RESTRICTIONS_ENABLED = false`) hard-block real consumer device restrictions.
- **No silent enterprise substitution**: Ordinary company-owned managed-device mode (`DevicePolicyManager` / Device Owner) is strictly isolated inside `CompanyOwnedManagedTestProvider` for lab testing on company-owned devices. The compatibility engine and backend gate **never** silently fall back to enterprise management for a consumer financing agreement.
- **Documented APIs only**: `DeviceCompatibilityEngine` uses only standard Android SDK properties and system service checks (`Build.MANUFACTURER`, `Build.BRAND`, `Build.MODEL`, `Build.VERSION.SDK_INT`, `Build.DISPLAY`, `PackageManager`, `DevicePolicyManager`, `ConnectivityManager`). No root access, hidden APIs, reflection bypasses, security exploits, or undocumented OEM workarounds are used.
- **Never mark untested models compatible**: Every model/firmware pair defaults to `UNTESTED` and is blocked by both `CompatibilityEvaluator` (Android) and `evaluateCompatibilityGate` (Cloud Functions).

## 2. Platform & API Limitations

| Area | Limitation |
|---|---|
| Android `DeviceLockManager` (API 34+) | Available only on Android 14+ (API 34+) and requires official Google/Android Device Lock eligibility, signed financing kiosk/controller role approval, and OEM support. Presence of the OS class or SDK level alone does **not** grant financing authorization. |
| Manufacturer-specific financing APIs | Samsung, Xiaomi/Redmi/POCO, Oppo/Realme/OnePlus, Vivo/iQOO, Transsion (Infinix/Tecno), Motorola, and Nothing each have separate commercial partner programs and SDK contracts. No proprietary OEM SDKs are bundled or bypassed in this repo. |
| OEM battery & background restrictions | Heavily customized Android skins (HyperOS, ColorOS, Funtouch OS, XOS, HiOS, OxygenOS) may kill background workers or delay push notifications, affecting offline recovery and restoration timing. Each model must be physically tested. |
| Firmware drift | A security patch or major OS upgrade (e.g., Android 14 → 15 → 16) can change `DeviceLockManager` behavior or break restoration. Any mismatch between detected firmware and tested registry firmware triggers a hard block until re-verified. |
| Consumer restoration verification | EMIGuard never reports a device as "restored" solely because a command was sent. The provider must return actual device state confirming release (`restoredConfirmedByDeviceState = true`). |
| Multi-retailer SaaS readiness | Registry records are scoped by `organizationId` so future retailers can track fleet approvals cleanly, while global hardware regressions remain auditable. |

## 3. Environment & Integration Limitations (Honest Disclosure)

- **Native Android builds not executed here**: This build environment lacks Java JDK, Gradle, and the Android SDK (`java: not found`). Consequently, APK/AAB compilation, Android Lint, Kotlin JUnit tests (`CompatibilityAndSafetyTest.kt`), Compose UI tests, and Java-backed Firebase Emulator rules tests could **not** be executed in this workspace. Run `.github/workflows/ci.yml` on GitHub Actions or open `/EMIGuard-Firebase` in Android Studio to execute them.
- **External Supabase repository not connected**: The user's existing Supabase-based EMI repository is outside this workspace and was **not** modified. Use `docs/SUPABASE_COMPATIBILITY_BRIDGE.sql` if you choose to mirror the compatibility registry into Supabase manually.
- **Notion tracker not connected**: No Notion API integration is present in this workspace, so *EmiLock QA & Product Tracker* was **not** updated live. Use `docs/NOTION_TRACKER_SYNC.md` to import or copy the validated status update.
- **Backend tests executed**: Firebase Cloud Functions TypeScript compilation and Node.js unit/integration tests **were** executed here (`npm --prefix EMIGuard-Firebase/functions test` — **14/14 passing**).

## 4. Required Before Enabling Commercial Financing Restrictions

1. Formal written platform authorization (`DeviceLockManager` or contracted OEM financing SDK).
2. Legal/regulatory review of consumer financing disclosures, Key Facts Statement (KFS), consent capture, and dispute handling under applicable Indian law.
3. Passing physical-device QA (`PASS` on all 5 checks) on the exact target model + firmware version, with archived evidence URIs.
4. Explicit sign-off in the compatibility registry (`AUTHORIZED_FINANCING_COMPATIBLE`) plus manual release toggle review.
