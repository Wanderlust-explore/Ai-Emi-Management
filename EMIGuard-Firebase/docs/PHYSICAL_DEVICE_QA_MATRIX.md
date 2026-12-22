# EMIGuard Physical-Device QA Matrix (14 Target Manufacturers)

> **Policy**: Every model starts as `UNTESTED` and is **blocked** from authorized financing workflows until physical-device QA passes all 5 mandatory safety checks on the exact firmware version being deployed. Never infer compatibility from manufacturer name or Android version alone.

## Status Legend

- `UNTESTED` — Default state; no physical QA completed.
- `TESTING_IN_PROGRESS` — Device enrolled in isolated QA lab; tests incomplete.
- `COMPATIBLE_ORDINARY_MANAGEMENT` — Ordinary company-owned enterprise management verified (NOT eligible for consumer financing substitution).
- `AUTHORIZED_FINANCING_COMPATIBLE` — All 5 checks `PASS` + formal platform/OEM financing authorization recorded + evidence attached.
- `PARTIALLY_SUPPORTED` — Some checks passed with documented limitations; blocked from commercial consumer financing.
- `UNSUPPORTED` — Hardware/OS/policy does not support authorized financing APIs.
- `REGRESSION_DETECTED` — Firmware or app update broke a previously passing check; workflow automatically blocked.

## Mandatory Test Checks Per Model & Firmware

1. **Enrollment**: Official enrollment completes cleanly with clear customer/admin disclosure and zero hidden APIs.
2. **Emergency Access**: Emergency calling (112/local), SMS, accessibility services, and critical OS functions remain unobstructed.
3. **Restoration**: Release command restores device **and actual OS state confirms unlocked/released** before UI reports success.
4. **Offline Recovery**: Network loss, expired auth token, or invalid backend response during lock/unlock safely degrades without bricking or permanent lockout.
5. **Permanent Release**: Agreement completion or dispute resolution permanently removes financing restriction and clears provider binding.

## 14-Manufacturer × Android 14 / 15 / 16+ Matrix

| Manufacturer | Target Android Versions | Model / Variant | Firmware Build | Enrollment | Emergency Access | Restoration | Offline Recovery | Permanent Release | Last Tested | App Version | Evidence URI | Known Limitations | Status |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| Samsung | 14 (API 34), 15 (API 35), 16 (API 36+) | TBD (Galaxy A / M / S series) | TBD | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN | — | — | — | Verify One UI Knox / DeviceLockManager coexistence | `UNTESTED` |
| Google Pixel | 14 (API 34), 15 (API 35), 16 (API 36+) | TBD (Pixel 7a / 8 / 9 series) | TBD | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN | — | — | — | Baseline AOSP / Play reference device | `UNTESTED` |
| Motorola | 14 (API 34), 15 (API 35), 16 (API 36+) | TBD (Moto G / Edge series) | TBD | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN | — | — | — | Verify Hello UI / near-stock DeviceLock behavior | `UNTESTED` |
| OnePlus | 14 (API 34), 15 (API 35), 16 (API 36+) | TBD (Nord / Flagship series) | TBD | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN | — | — | — | Check OxygenOS background task killing | `UNTESTED` |
| Oppo | 14 (API 34), 15 (API 35), 16 (API 36+) | TBD (A / Reno / F series) | TBD | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN | — | — | — | Check ColorOS auto-start & battery restrictions | `UNTESTED` |
| Realme | 14 (API 34), 15 (API 35), 16 (API 36+) | TBD (Narzo / Number / GT series) | TBD | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN | — | — | — | Check Realme UI background & OEM financing hook | `UNTESTED` |
| Vivo | 14 (API 34), 15 (API 35), 16 (API 36+) | TBD (Y / T / V series) | TBD | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN | — | — | — | Check Funtouch OS power management & restore | `UNTESTED` |
| iQOO | 14 (API 34), 15 (API 35), 16 (API 36+) | TBD (Z / Neo / Number series) | TBD | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN | — | — | — | Check Funtouch OS / OriginOS parity | `UNTESTED` |
| Nothing | 14 (API 34), 15 (API 35), 16 (API 36+) | TBD (Phone (2) / (2a) / CMF) | TBD | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN | — | — | — | Verify Nothing OS DeviceLockManager availability | `UNTESTED` |
| Xiaomi | 14 (API 34), 15 (API 35), 16 (API 36+) | TBD (Xiaomi 14 / 15 series) | TBD | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN | — | — | — | Check HyperOS battery optimization & OEM locks | `UNTESTED` |
| Redmi | 14 (API 34), 15 (API 35), 16 (API 36+) | TBD (Note / A / C series) | TBD | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN | — | — | — | High-volume India retail segment; test HyperOS | `UNTESTED` |
| POCO | 14 (API 34), 15 (API 35), 16 (API 36+) | TBD (X / M / F series) | TBD | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN | — | — | — | Check POCO Launcher + HyperOS reboot recovery | `UNTESTED` |
| Infinix | 14 (API 34), 15 (API 35), 16 (API 36+) | TBD (Hot / Note / GT series) | TBD | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN | — | — | — | Check XOS memory cleaner & alarm delivery | `UNTESTED` |
| Tecno | 14 (API 34), 15 (API 35), 16 (API 36+) | TBD (Spark / Pova / Camon) | TBD | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN | — | — | — | Check HiOS background wakeups & release flow | `UNTESTED` |

## Additional Safety Scenarios (Run on Every Qualified Model)

- [ ] **Firmware upgrade / patch drift**: Confirm changing `Build.DISPLAY` / firmware version flips compatibility gate to blocked until re-tested.
- [ ] **Network drop mid-command**: Toggle airplane mode during lock/unlock dispatch; confirm safe retry and no stuck restricted state.
- [ ] **Expired auth / revoked token**: Confirm backend rejects unauthenticated command and app guides user/staff to re-authenticate.
- [ ] **Invalid / malformed provider response**: Confirm UI reports `UNKNOWN_FAILURE` and refuses to mark device restored.
- [ ] **Customer dispute pause**: Verify active dispute pauses any simulated/authorized restriction dispatch until resolved.
- [ ] **Android 14 / 15 / 16+ migration**: Re-run full 5-check matrix on each major OS upgrade before clearing `REGRESSION_DETECTED` or `UNTESTED`.

## Recording Evidence

Store screenshots, screen recordings, logcat extracts (scrubbed of PII), and authorization letters in private storage, then record the URI and exact `appVersion` + `firmwareVersion` via the backend `upsertCompatibilityEntry` callable function (staff role required; writes are audit-logged).
