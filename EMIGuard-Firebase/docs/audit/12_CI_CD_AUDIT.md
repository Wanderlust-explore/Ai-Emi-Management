# 12 — CI/CD Pipeline Audit

## 1. Workflow Inspected
- **File**: `.github/workflows/ci.yml` (304 lines)
- **Execution Status**: **NEVER EXECUTED** (no GitHub remote / `.git` history exists in this workspace).

## 2. Pipeline Capabilities Observed
- Builds and tests Firebase Cloud Functions (`functions/`).
- Includes conditional `firebase/` `npm install` handling for Firestore rules testing under Java/Emulator.
- Includes Android Gradle build / unit test / Lint jobs targeting JDK 17.
- Uploads XML test reports as workflow artifacts.
- `lint { abortOnError = true }` configured in Android app modules to fail CI on Lint errors.

## 3. CI/CD Gaps & Risks
1. **Missing `gradle/wrapper/gradle-wrapper.jar`**: Any CI runner executing `./gradlew` will fail unless a wrapper-bootstrap step runs first or `gradle-wrapper.jar` is committed.
2. **Missing real `google-services.json` secrets**: CI must inject `google-services.json` (or mock dev config) from GitHub Actions Secrets before `assembleDevDebug` / `assembleProdRelease` can succeed.
3. **No release signing / Fastlane / Play Internal Testing track**: No keystore secret handling, version-code incrementing, AAB upload, or Firebase App Distribution step exists.
4. **No automated security/dependency scanning**: No `npm audit`, OWASP dependency check, CodeQL, or secret-scanning step is configured.
5. **No Firestore/Functions deploy workflow**: No gated staging/prod deployment job (`firebase deploy`) with manual approval environment protection.
6. **Zero verified green runs**: Treat `ci.yml` as **untested draft configuration** until run on GitHub Actions.
