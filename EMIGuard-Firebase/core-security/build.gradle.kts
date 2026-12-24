import groovy.json.JsonSlurper

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

@Suppress("UNCHECKED_CAST")
val restrictionRoot = JsonSlurper()
    .parse(rootProject.file("shared/device-restriction-config.json")) as Map<String, Any>

@Suppress("UNCHECKED_CAST")
val restrictionFeatures = restrictionRoot["features"] as Map<String, Any>

@Suppress("UNCHECKED_CAST")
val restrictionPolicy = restrictionRoot["policy"] as Map<String, Any>

/**
 * DISABLE-ONLY Gradle property override:
 * effective = jsonValue && propValue. A -P property can only turn a flag OFF.
 */
fun disableOnlyBool(propName: String, jsonValue: Boolean): String {
    if (!jsonValue) return "false"
    val override = (findProperty(propName) as String?)?.trim()?.lowercase()
    return if (override == "false" || override == "0" || override == "off") "false" else "true"
}

val providerModeConfig: String = (restrictionPolicy["providerMode"] as String)
    .replace("\\", "\\\\")
    .replace("\"", "\\\"")

android {
    namespace = "in.emiguard.core.security"
    compileSdk = 35
    defaultConfig {
        minSdk = 26
        buildConfigField(
            "boolean",
            "REAL_DEVICE_RESTRICTIONS_ENABLED",
            disableOnlyBool("REAL_DEVICE_RESTRICTIONS_ENABLED", restrictionRoot["realDeviceRestrictionsEnabled"] as Boolean)
        )
        buildConfigField(
            "boolean",
            "FLAG_LOCK",
            disableOnlyBool("FLAG_LOCK", restrictionFeatures["lock"] as Boolean)
        )
        buildConfigField(
            "boolean",
            "FLAG_LOCATION",
            disableOnlyBool("FLAG_LOCATION", restrictionFeatures["location"] as Boolean)
        )
        buildConfigField(
            "boolean",
            "FLAG_RELOCATION_ALERT",
            disableOnlyBool("FLAG_RELOCATION_ALERT", restrictionFeatures["relocationAlert"] as Boolean)
        )
        buildConfigField(
            "boolean",
            "FLAG_RING",
            disableOnlyBool("FLAG_RING", restrictionFeatures["ring"] as Boolean)
        )
        buildConfigField(
            "boolean",
            "FLAG_FACTORY_RESET_BLOCK",
            disableOnlyBool("FLAG_FACTORY_RESET_BLOCK", restrictionFeatures["factoryResetBlock"] as Boolean)
        )
        buildConfigField(
            "boolean",
            "FLAG_REMINDERS",
            disableOnlyBool("FLAG_REMINDERS", restrictionFeatures["reminders"] as Boolean)
        )
        buildConfigField(
            "boolean",
            "REQUIRE_DOCUMENTED_PLATFORM_AUTHORIZATION",
            (restrictionPolicy["requireDocumentedPlatformAuthorization"] as Boolean).toString()
        )
        buildConfigField(
            "boolean",
            "REQUIRE_EXPLICIT_CUSTOMER_CONSENT",
            (restrictionPolicy["requireExplicitCustomerConsent"] as Boolean).toString()
        )
        buildConfigField(
            "boolean",
            "EMERGENCY_ACCESS_ALWAYS_ALLOWED",
            (restrictionPolicy["emergencyAccessAlwaysAllowed"] as Boolean).toString()
        )
        buildConfigField("String", "PROVIDER_MODE", "\"$providerModeConfig\"")
    }
    buildFeatures {
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    api(project(":core-common"))
    api(project(":core-model"))
    implementation(libs.androidx.security.crypto)
    implementation(libs.androidx.biometric)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    testImplementation(libs.junit)
    testImplementation(libs.zxing.core)
}
