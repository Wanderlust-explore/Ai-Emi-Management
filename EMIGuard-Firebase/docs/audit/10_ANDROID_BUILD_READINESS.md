# 10 — Android Build Readiness Report

## 1. Environment Toolchain Verification

| Tool / Env Var | Status in Audit Environment |
| :--- | :--- |
| `node` | `v22.24.0` (available) |
| `npm` | `10.9.9` (available) |
| `firebase` CLI | `15.39.0` (available) |
| `python3` | Available |
| `java` / `javac` / `JAVA_HOME` | **MISSING / UNSET** |
| `gradle` | **MISSING** |
| `sdkmanager` / `ANDROID_HOME` / `ANDROID_SDK_ROOT` | **MISSING / UNSET** |
| `adb` / `emulator` | **MISSING** |
| `gradle/wrapper/gradle-wrapper.jar` | **MISSING from repository** |

## 2. Build Readiness Scorecard: **43.8%** (`3.5 / 8` Gates)

| # | Build Gate | Score | Evidence |
| :-: | :--- | :---: | :--- |
| 1 | Multi-module Gradle files (`settings.gradle.kts`, root & 20 module scripts) | `1.0` | All 22 `.kts` files (777 lines) present and structurally coherent |
| 2 | Version catalog & compatible dependencies (`libs.versions.toml`) | `1.0` | AGP 8.7.3, Kotlin 2.0.21, KSP 2.0.21-1.0.28, Compose BOM 2024.12.01, Hilt 2.52, Room 2.6.1, Firebase BOM 33.7.0, Java 17, compileSdk/targetSdk 35, minSdk 26 |
| 3 | Gradle wrapper configuration | `0.5` | `gradlew`, `gradlew.bat`, `gradle-wrapper.properties` (8.11.1) exist; **`gradle-wrapper.jar` is NOT committed** |
| 4 | Manifests, resources & ProGuard rules | `1.0` | Both `AndroidManifest.xml`, `strings.xml` (+ `hi`/`gu`), and `proguard-rules.pro` present with backticked `` `in` `` rules |
| 5 | Kotlin/Compose/Hilt/KSP compilation verified | `0.0` | **NOT RUN** (no JDK / Android SDK) |
| 6 | Android Lint verified (`abortOnError = true`) | `0.0` | **NOT RUN** (no JDK / Android SDK) |
| 7 | Debug APK built (`app-admin` & `app-customer`) | `0.0` | **NOT BUILT** |
| 8 | Signed Release AAB built & R8 shrink verified | `0.0` | **NOT BUILT** (no keystore, no real `google-services.json`, no JDK/SDK) |
| | **Total** | **`3.5 / 8 = 43.8%`** | **Build NOT verified** |

## 3. Known Static Risks to Watch on First Android Studio Sync
1. **Missing `gradle-wrapper.jar`**: First developer must run `gradle wrapper --gradle-version 8.11.1` (or let Android Studio bootstrap the wrapper) before `./gradlew` works locally.
2. **Placeholder `google-services.example.json`**: Google Services plugin requires real `google-services.json` files per flavor (`dev`/`staging`/`prod`) or dev-flavor mock substitution before APK builds succeed.
3. **Room schema export mismatch (`ISS-012`)**: `core-database/build.gradle.kts` sets `room { schemaDirectory(...) }`, while `EmiGuardDatabase.kt:92` sets `exportSchema = false`. Align both before release.
4. **Unused/unwired dependencies**: `feature-auth/build.gradle.kts` includes CameraX + ML Kit barcode dependencies that are not yet called in `AuthFeature.kt` (`ISS-007`). Keep or remove depending on timeline to avoid unnecessary APK bloat and R8 issues.
5. **Kotlin package segment `` `in` ``**: Always verify Hilt/KSP/R8 codegen handles the escaped reserved keyword package `in.emiguard.*` cleanly on first build!

## 4. Exact Artifacts Status
- `app-admin` Debug/Release APK or AAB: **NONE**
- `app-customer` Debug/Release APK or AAB: **NONE**
- Release signing keystore / Play App Signing setup: **NONE**
