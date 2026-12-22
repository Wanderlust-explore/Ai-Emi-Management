# QR Scanner Validation Report — `F-11` / `ISS-007`

**Date**: 2026-12-22  
**Primary Component**: `EMIGuard-Firebase/feature-auth/src/main/kotlin/in/emiguard/feature/auth/QrInviteScanner.kt`  
**Host Screen**: `EMIGuard-Firebase/feature-auth/src/main/kotlin/in/emiguard/feature/auth/AuthFeature.kt` (`SignInScreen` mode 2 — `QR / Invite`)

---

## 1. Architecture & Safety Controls Implemented

- **CameraX + ML Kit Pipeline**: `QrInviteScannerCard` uses `PreviewView`, `ProcessCameraProvider`, `CameraSelector.DEFAULT_BACK_CAMERA`, `ImageAnalysis` with `STRATEGY_KEEP_ONLY_LATEST` on a dedicated single-thread executor, and ML Kit `BarcodeScanning` restricted strictly to `Barcode.FORMAT_QR_CODE`.
- **Runtime Permission Handling**: Explicitly requests `Manifest.permission.CAMERA` via `ActivityResultContracts.RequestPermission()`. If denied, displays clear explanation plus `Allow Camera` retry and `Enter Manually` fallback.
- **Duplicate-Scan Debounce**: Ignores identical raw QR payloads inside a **2,500 ms** window (`SystemClock.elapsedRealtime()`) to avoid repeated callback bursts.
- **Strict Payload Validation**: Every decoded string passes through `QrInviteParser.parse(raw)` before calling `onInviteScanned`. Accepts only `emiguard://invite?org=...&code=EG-...` deep links and rejects:
  - Android Enterprise / MDM provisioning JSON payloads (`android.app.extra.PROVISIONING_*`).
  - Embedded PII fields (phone numbers, email, Aadhaar, PAN, etc.).
  - Non-`emiguard://invite` schemes, malformed hosts, or missing/weak parameters.
- **Auth & Consent Gate**: Scanning an invitation never auto-redeems without authenticated sign-in and explicit agreement/privacy consent.
- **Resource Cleanup**: `DisposableEffect` unbinds CameraX, closes the ML Kit `BarcodeScanner`, and shuts down the analysis executor on disposal.
- **Manual Fallback**: Prominent `"Close Scanner & Enter Code Manually"` button always keeps manual code entry available.
- **UI Polish**: Live viewfinder box with white border (switching to error color on invalid QR rejection) and inline status feedback text.

---

## 2. Verification Completed vs. Honest Limitations

### Executed & Passed in This Workspace
- **Payload Security Check (Node.js)**: Verified **`QR_PAYLOAD_SECURITY_OK: 10 unsafe payloads rejected`** against the shared parsing/security rules.
- **Kotlin Static Checks**: String- and comment-aware brace balance verified exact on both `QrInviteScanner.kt` (42/42) and `AuthFeature.kt` (167/167).
- **Backend Invitation Security (`ISS-010`)**: Covered by Node regression tests (128-bit entropy, 24h TTL, hashed-only storage, cross-org check, and persisted per-UID rate limiting of 5 failed attempts / 15m).

### NOT Executed in This Workspace (Environment Limitation)
- **Real PNG Bitmap QR Encode/Decode Round-Trip**: Python QR/imaging libraries (`qrcode`, `PIL`, `cv2`, `pyzbar`, `segno`) are **not installed** in this container (`PY_MOD_MISSING`), and no JVM/ZXing toolchain is present.
- **Android Compilation & CameraX Runtime Test**: JDK 17, Android SDK 35, Gradle, and a physical/emulated camera device are unavailable (`ISS-011`).

### Recommended Validation in Android Studio / Device QA
1. Compile `:feature-auth:testDebugUnitTest` and `:app-customer:assembleDevDebug`.
2. Generate test invitation QR PNGs from `createCustomerInvitation` using ZXing or a mobile QR generator (both valid `emiguard://invite?...` and unsafe MDM/PII strings).
3. Test permission allow/deny flows, viewfinder framing in low/bright light, 2.5s debounce, invalid-QR rejection banner, manual fallback, and successful redemption after Sign-In on at least 2 physical Android smartphones.
