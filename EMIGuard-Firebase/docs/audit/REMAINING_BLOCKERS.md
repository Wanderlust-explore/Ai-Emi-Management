# Remaining Blockers & External Dependencies — Phase 3

**Date**: 2026-12-22

Everything internally implementable in source code for the Phase 3 stabilization scope is complete. The items below require external tools, commercial credentials, live cloud infrastructure, or physical hardware outside this workspace.

---

## 1. Environment & Build Tooling Blockers

| Blocker ID | Related Features | Description | Required Action |
| :--- | :--- | :--- | :--- |
| **`ISS-011`** | `F-03`, `F-04`, `F-05`, `F-60` | No Java JDK 17, Gradle, Android SDK 35, `adb`, or Android Emulator in this workspace; `gradle-wrapper.jar` is not committed. Blocks Android compilation, Lint, Kotlin JUnit (12 tests), Compose UI tests, APK/AAB builds, and Firestore/Storage Emulator rules execution. | Open `EMIGuard-Firebase/` in Android Studio (JDK 17, SDK 35), run `gradle wrapper --gradle-version 8.11.1`, run `./gradlew assembleDevDebug testDevDebugUnitTest lintDevDebug`, and run the emulator rules test suite. |
| **`ISS-024`** | `F-04` | Root workflow `/.github/workflows/ci.yml` is in place (with SDK 35 + wrapper bootstrap + isolated emulator tests) but has never yet executed on GitHub Actions. | Push repository to GitHub (confirming no tracked `EMIGuard-Firebase/functions/lib/` files remain on the remote clone — `ISS-025`) and inspect the first CI run. |
| **Bitmap QR QA** | `F-11`, `ISS-007` | No `qrcode`, `PIL`, `cv2`, `pyzbar`, `segno`, or ZXing library exists in this workspace, so real PNG bitmap QR encode/decode round-trips and live CameraX scanning were not executed here. | Test printed/screen invitation QR codes with `QrInviteScannerCard` on physical devices after compilation. |

---

## 2. Cloud Infrastructure, Secrets & External Providers

| Blocker ID | Related Features | Description | Required Action |
| :--- | :--- | :--- | :--- |
| **`ISS-020`** | `F-44`, `F-09`, `F-34` | `.firebaserc` and `google-services.example.json` hold placeholder values only. Blocks live Cloud Functions deployment, Firestore/Storage rules & 29-index deployment, live Phone OTP SMS, live FCM push delivery, and real App Check Play Integrity verification. | Provision dev/staging/prod Firebase projects (`asia-south1`), enable Auth/Firestore/Storage/Functions/App Check/FCM, supply real `google-services.json` per flavor (never committed), and deploy backend rules/indexes/functions. |
| **`ISS-015` / `F-23`** | `F-21`, `F-23` | Automated UPI payment initiation, signed webhooks, and automated bank reconciliation are not implemented because no payment gateway merchant credentials exist. Manual CASH/BANK staff verification is explicitly labeled in `PaymentsScreen`. | Onboard an authorized UPI payment gateway (e.g., Razorpay/Cashfree/PayU), implement server-side webhook signature verification, and add automated reconciliation tests. |
| **SMS / WhatsApp Provider** | `F-09`, `F-34` | Live SMS OTP outside Firebase test numbers and WhatsApp/SMS payment reminders require commercial provider credentials (e.g., DLT-registered Indian SMS templates / WhatsApp Business API). | Register DLT templates and configure server-side credentials via Firebase Secret Manager. |
| **Release Signing (`F-05`)** | `F-05` | No release keystore, Play App Signing configuration, or Play Store console account is present. | Create offline release keystore or enroll in Google Play App Signing and store CI secrets securely (never in Git). |

---

## 3. Product Scope, Regulatory & Hardware Blockers

| Blocker ID | Related Features | Description | Required Action |
| :--- | :--- | :--- | :--- |
| **`F-49`** | `F-49` | Advanced loan servicing (automated late fees, configurable grace periods, early foreclosure/settlement quotes, and loan restructuring) is intentionally deferred outside Phase 3 scope. | Specify Shivam Electronics business & legal rounding rules before implementing server-side servicing schedules. |
| **`ISS-021`** | `F-56` | Real consumer device lock restrictions require official commercial onboarding, SDK access, and legal/compliance approval from an authorized Google Device Lock Controller (DLC) partner (e.g., Globetek / Trustonic). **`REAL_RESTRICTIONS_ENABLED` and `REAL_DEVICE_RESTRICTIONS_ENABLED` MUST remain `false`.** | Complete commercial DLC partnership, legal review, and official API integration before enabling any real consumer lock capability. |
| **`ISS-022`** | `F-58` | 0 of 14 target smartphone manufacturers (Samsung, Google Pixel, Motorola, OnePlus, Oppo, Realme, Vivo, iQOO, Nothing, Xiaomi, Redmi, POCO, Infinix, Tecno) have been tested on physical hardware across Android 14/15/16. | Execute `docs/PHYSICAL_DEVICE_QA_MATRIX.md` on physical devices across all target OEMs and record verified entries. |
