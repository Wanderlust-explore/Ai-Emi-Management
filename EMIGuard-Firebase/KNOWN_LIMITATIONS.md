# EMIGuard-Firebase — Known Limitations

1. **No Java JDK / Gradle / Android SDK / Emulator in this Workspace**: Native Android APK/AAB compilation (`EMIGuard-Admin-debug.apk`, `EMIGuard-Customer-debug.apk`), Android Lint, Kotlin JUnit tests, Compose UI tests, Android Emulator E2E tests, and Java-backed Firebase Emulator rules tests could **not** execute here. Use GitHub Actions (`.github/workflows/ci.yml`) or Android Studio.
2. **Gradle Wrapper JAR Not Committed**: `gradle/wrapper/gradle-wrapper.jar` binary cannot be generated without Gradle/JDK here; `.github/workflows/ci.yml` bootstraps it automatically when missing.
3. **Commercial Device Financing Restrictions Hard-Disabled**: `REAL_RESTRICTIONS_ENABLED = false` in Kotlin and TypeScript. Official Google Device Lock Controller access requires contracting with Google's authorized partners **Globetek** or **Trustonic**, plus legal review, consent capture, and physical-device QA.
4. **Placeholder Firebase Credentials**: `google-services.example.json` files and `.firebaserc` contain non-secret placeholders. Real `dev`/`staging`/`prod` credentials must be placed locally (never committed).
5. **External Integrations Not Connected Here**:
   - User's external **Supabase** repository was not modified (`docs/SUPABASE_COMPATIBILITY_BRIDGE.sql` provided as optional bridge).
   - **Notion** (*EmiLock QA & Product Tracker*) was not updated live (`docs/NOTION_TRACKER_SYNC.md` provided for copy/import).
6. **Phone OTP Callback Wiring**: Email + password verification and QR invite linking are wired; live `PhoneAuthProvider` SMS OTP callbacks require registered SHA-1/SHA-256 fingerprints and real Firebase project config.
7. **FCM Token Registration**: `EmiGuardMessagingService` preserves lock-screen privacy; backend push token persistence and reminder Cloud Scheduler dispatch require live Firebase project setup.
8. **No Physical OEM Testing Completed**: All 14 target manufacturers remain `UNTESTED` until physical hardware QA passes on exact target firmware builds.

For detailed API 34+ `DeviceLockManager` and OEM firmware constraints, see `docs/COMPATIBILITY_LIMITATIONS.md`.
