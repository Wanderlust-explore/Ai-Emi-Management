# GitHub CI Build Report — ISS-024 (P1) & ISS-025 (P2)

**Date**: 2026-12-22  
**Canonical Workflow**: `/.github/workflows/ci.yml` (362 lines)  
**Removed Duplicate**: `EMIGuard-Firebase/.github/workflows/ci.yml` (deleted)  
**Execution Status**: **`NOT_RUN_ON_GITHUB`** (No remote push or GitHub runner access in this environment)

---

## 1. Key Fixes Applied

1. **Workflow Discovery Fix (`ISS-024`)**: GitHub Actions only discovers workflows placed at `<repo-root>/.github/workflows/`. Moved the workflow from `EMIGuard-Firebase/.github/workflows/ci.yml` to `/.github/workflows/ci.yml` and deleted the stale duplicate.
2. **Working Directories & Caching**: Configured `working-directory` explicitly for `EMIGuard-Firebase`, `EMIGuard-Firebase/functions`, and `EMIGuard-Firebase/firebase`, with `cache-dependency-path: EMIGuard-Firebase/functions/package-lock.json`.
3. **Android SDK 35 Provisioning**: Added explicit `sdkmanager` installation of `platform-tools`, `platforms;android-35`, and `build-tools;35.0.0` in all Android jobs.
4. **Gradle 8.11.1 Wrapper Bootstrap**: If `gradle/wrapper/gradle-wrapper.jar` is absent, CI generates it on the runner (`gradle wrapper --gradle-version 8.11.1 --distribution-type bin`) before running `./gradlew`.
5. **Security & Hygiene Gates**:
   - Emits a warning if generated files under `EMIGuard-Firebase/functions/lib` are tracked in Git (`ISS-025`).
   - Verifies `shouldEnforceAppCheck` rejects `DISABLE_APP_CHECK=true` in production and checks both kill switches (`REAL_DEVICE_RESTRICTIONS_ENABLED = false` and `REAL_RESTRICTIONS_ENABLED: Boolean = false`).
6. **Zero Auto-Deploy**: Contains no Firebase deployment steps or Play Store publishing steps. Permissions are scoped to `contents: read`.

---

## 2. Pipeline Jobs Overview

| Job ID | Runner | Purpose | Uploaded Artifacts |
| :--- | :--- | :--- | :--- |
| `backend-and-emulator-tests` | `ubuntu-latest` | Node 22 + Java 17; checks `functions/lib` tracking; runs `npm run lint && npm run build`, `npm test`, App Check/kill-switch invariant check, and isolated Firebase Emulator (`--config ../firebase.json --project demo-emiguard-test --only firestore,storage "npm test"`) | `backend-test-logs` |
| `android-shared-and-unit-tests` | `ubuntu-latest` | Java 17 + Android SDK 35 + Gradle 8.11.1; compiles all 8 core & 10 feature modules and executes unit tests (`:core-common:test`, `:core-model:test`, `:core-network:testDebugUnitTest`, `:core-security:testDebugUnitTest`, `:feature-auth:testDebugUnitTest`, `:feature-sales:testDebugUnitTest`, `:feature-payments:testDebugUnitTest`) | `shared-unit-test-reports` |
| `android-admin-build` | `ubuntu-latest` (needs shared) | Compiles, unit-tests, lints, and assembles `:app-admin:assemble<Env>Debug` | `EMIGuard-Admin-debug.apk`, `admin-lint-and-test-reports` |
| `android-customer-build` | `ubuntu-latest` (needs shared) | Compiles, unit-tests, lints, and assembles `:app-customer:assemble<Env>Debug` | `EMIGuard-Customer-debug.apk`, `customer-lint-and-test-reports` |

**Triggers**: `push` (`main`, `develop`), `pull_request` (`main`, `develop`), and `workflow_dispatch` (environment selector: `dev` | `staging` | `prod`).

---

## 3. Verification Done Locally vs. Pending on GitHub

- **Verified locally**: Structural YAML check passed (`CI_YAML_STRUCTURAL_OK`); `git -C EMIGuard-Firebase ls-files functions/lib` confirmed 0 tracked generated files locally; root `/.gitignore` updated to exclude `**/node_modules/`, `EMIGuard-Firebase/functions/lib/`, `functions/lib/`, `EMIGuard-Firebase/emulator-data/`, `EMIGuard-Firebase/artifacts/`, `EMIGuard-Firebase/docs/*.zip`, secrets (`*.pem`, `*.p12`, `*.jks`, `*.keystore`), and real `google-services.json` (preserving `*.example.json`).
- **Pending externally**: PyYAML validation was unavailable in this container, and the workflow has **never yet run on GitHub Actions**. On the remote GitHub repository clone, also verify no previously committed `EMIGuard-Firebase/functions/lib/` files exist (`git rm -r --cached EMIGuard-Firebase/functions/lib` if present), then push and inspect the first Actions run.
