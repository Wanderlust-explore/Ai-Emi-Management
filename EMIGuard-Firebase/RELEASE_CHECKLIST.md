# EMIGuard-Firebase — Release Checklist

## Status Key
- `[x]` Verified / completed in this workspace
- `[ ]` Pending execution in GitHub Actions CI, Android Studio, Firebase project, or physical QA lab

## 1. Build & CI
- [x] All 20 Gradle modules present and cross-referenced in `settings.gradle.kts`
- [x] All 14 JSON configuration files parse cleanly
- [x] Static Kotlin audit passed (0 missing imports across 33 `.kt` files)
- [x] ProGuard/R8 rules fixed (no invalid Kotlin backticks)
- [x] `lint { abortOnError = true }` enabled for both app modules
- [x] GitHub Actions CI fixed for `firebase/` dependencies and report uploads
- [ ] Run `.github/workflows/ci.yml` on GitHub and download `EMIGuard-Admin-debug.apk` and `EMIGuard-Customer-debug.apk`
- [ ] Verify both debug APKs install and launch cleanly on Android 14, 15, and 16 emulators (phone + tablet)
- [ ] Configure release signing keystore via CI secrets / local `keystore.properties` (never commit secrets)

## 2. Backend & Security
- [x] Cloud Functions TypeScript compiled cleanly (`tsc`)
- [x] All 14/14 Node.js backend & compatibility/safety tests pass
- [x] Multi-tenant Firestore & private Storage security rules authored (zero client financial writes)
- [x] `EmiGuardAdminApp` & `EmiGuardCustomerApp` initialize `FirebaseApp` + `AppCheck` before Firebase singletons via `dagger.Lazy`
- [x] `EmulatorConfig.attachIfEnabled` guarded against double attachment
- [ ] Run `firebase emulators:exec` security-rules test suite (`firebase/firestore.rules.test.ts`, 11 tests)
- [ ] Replace `google-services.example.json` and `.firebaserc` placeholders with real `dev`/`staging`/`prod` configs
- [ ] Register SHA-1/SHA-256 fingerprints for Play Integrity App Check and Phone OTP
- [ ] Approve production deployment & billing explicitly before running `firebase deploy`

## 3. Compatibility, Partner Authorization & Safety
- [x] Documented `Context.DEVICE_LOCK_SERVICE` (`"device_lock"`) used on API 34+ (no hidden APIs, root, or exploits)
- [x] 5 provider modules strictly isolated (no silent enterprise-to-consumer substitution)
- [x] Globetek & Trustonic official Google DLC partner slots modeled (`OfficialDlcPartner`)
- [x] Commercial financing restrictions hard-disabled (`REAL_RESTRICTIONS_ENABLED = false`)
- [ ] Execute physical-device QA across all 14 target manufacturers on exact target firmware (`docs/PHYSICAL_DEVICE_QA_MATRIX.md`)
- [ ] Sign formal agreement with Globetek or Trustonic (or authorized OEM partner) before commercial rollout
- [ ] Complete legal/regulatory review of KFS, consent records, privacy notice, and dispute pause policy
