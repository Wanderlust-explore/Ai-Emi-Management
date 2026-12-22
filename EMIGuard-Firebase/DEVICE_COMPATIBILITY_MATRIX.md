# EMIGuard-Firebase — Device Compatibility Matrix

> **Mandatory Rule**: Never mark any model compatible based solely on manufacturer or Android version. Every device defaults to `UNTESTED` until physical-device QA passes all 5 checks on the exact firmware version.

## Official Device Lock Controller (DLC) Partner Boundary

Google's DLC team confirmed that official Device Lock Controller access is available **exclusively through authorized partners**:

- **Globetek** (`OfficialDlcPartner.GLOBETEK`)
- **Trustonic** (`OfficialDlcPartner.TRUSTONIC`)

EMIGuard models these partners inside `core-model` (`OfficialDlcPartner`), `core-security` (`AuthorizedDeviceLockManagerProvider`), and `functions/src/compatibilityEngine.ts` (`OFFICIAL_DLC_PARTNERS`). **No partner contract is active yet, and commercial device restrictions remain hard-disabled (`REAL_RESTRICTIONS_ENABLED = false`).**

## Five Strictly Isolated Provider Modules

1. `COMPANY_OWNED_MANAGED_TEST` — Ordinary enterprise testing on company-owned devices ONLY. Never substituted for consumer financing.
2. `AUTHORIZED_DEVICE_LOCK_MANAGER` — API 34+ (`Context.DEVICE_LOCK_SERVICE` / `"device_lock"`) behind Globetek / Trustonic authorization.
3. `AUTHORIZED_OEM_FINANCING` — Future contracted OEM financing SDK adapter.
4. `SIMULATED_DEV` — Active dev/staging simulator (`SIMULATED_ONLY`, zero OS control).
5. `UNSUPPORTED_DEVICE` — Fail-closed handler for untested, regressed, unsupported, or unauthorized devices.

## 14 Target Manufacturers (Android 14 / 15 / 16+)

| Manufacturer | Normalization Verified (Node) | Target Android Versions | Emulator Tested | Physical QA Status | Notes |
|---|---|---|---|---|---|
| Samsung | PASS | 14, 15, 16+ | NOT RUN | `UNTESTED` | Verify One UI + DeviceLock coexistence |
| Google Pixel | PASS | 14, 15, 16+ | NOT RUN | `UNTESTED` | Baseline AOSP/Play reference |
| Motorola | PASS | 14, 15, 16+ | NOT RUN | `UNTESTED` | Verify near-stock Hello UI |
| OnePlus | PASS | 14, 15, 16+ | NOT RUN | `UNTESTED` | Verify OxygenOS background limits |
| Oppo | PASS | 14, 15, 16+ | NOT RUN | `UNTESTED` | Verify ColorOS battery/auto-start |
| Realme | PASS | 14, 15, 16+ | NOT RUN | `UNTESTED` | Verify Realme UI background recovery |
| Vivo | PASS | 14, 15, 16+ | NOT RUN | `UNTESTED` | Verify Funtouch OS release timing |
| iQOO | PASS | 14, 15, 16+ | NOT RUN | `UNTESTED` | Verify Funtouch/OriginOS parity |
| Nothing | PASS | 14, 15, 16+ | NOT RUN | `UNTESTED` | Verify Nothing OS DeviceLock availability |
| Xiaomi | PASS | 14, 15, 16+ | NOT RUN | `UNTESTED` | Verify HyperOS background optimization |
| Redmi | PASS | 14, 15, 16+ | NOT RUN | `UNTESTED` | High-volume India retail segment |
| POCO | PASS | 14, 15, 16+ | NOT RUN | `UNTESTED` | Verify POCO Launcher + HyperOS reboot |
| Infinix | PASS | 14, 15, 16+ | NOT RUN | `UNTESTED` | Verify XOS memory cleaner & alarms |
| Tecno | PASS | 14, 15, 16+ | NOT RUN | `UNTESTED` | Verify HiOS background wakeups |

Detailed lab evidence checklist: see `docs/PHYSICAL_DEVICE_QA_MATRIX.md`.
