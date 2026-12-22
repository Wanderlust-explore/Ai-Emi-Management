# EMIGuard-Firebase — Remaining Build & Production Blockers

## Local Environment Limitations (Not Code Defects)

The following tools are not installed in the current execution container, so they could not be run locally:
- JDK 17 (`java` / `javac`)
- Gradle runtime
- Android SDK (`sdkmanager`, `platforms;android-35`, `build-tools;35.0.0`, `platform-tools`)
- `adb` and Android Emulator
- `gh` CLI (and no Git remote is configured inside `EMIGuard-Firebase/`)

Because of these missing tools:
- `EMIGuard-Admin-debug.apk` and `EMIGuard-Customer-debug.apk` were **not** generated here.
- Firestore security-rule emulator execution requires Java and was **not** run here (dependency installation and `tsc --noEmit` on `firestore.rules.test.ts` were previously verified cleanly).
- Real device/emulator UI testing and screenshots must be performed in Android Studio or via GitHub Actions runners.

## External Production Blockers

1. **Firebase Project Config & Secrets:** Real `google-services.json` files for `dev`, `staging`, and `prod`, Firebase App Check (Play Integrity) configuration, and authorized SHA-1/SHA-256 certificates.
2. **Release Signing:** Production Android keystore stored securely in CI secrets (never committed to Git).
3. **Git Remote Push:** Push `feat/production-stabilization-v2` to GitHub (`Wanderlust-explore/Ai-Emi-Management`) to execute the updated `.github/workflows/ci.yml` and `.github/workflows/android-build.yml` workflows (which live in the repository root `.github/`).
4. **Device Financing Partner & Legal Authorization:** Keep `REAL_RESTRICTIONS_ENABLED = false` and `REAL_DEVICE_RESTRICTIONS_ENABLED = false` until formal Google Device Lock Controller partner onboarding (e.g., Globetek / Trustonic), legal review, customer consent sign-off, and physical-device safety tests are completed.
5. **Payment Gateway Verification:** Live UPI/bank webhook verification requires merchant credentials and server-side webhook signing secrets before enabling non-cash automated verification.
