import groovy.json.JsonSlurper

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    alias(libs.plugins.google.services)
    alias(libs.plugins.firebase.crashlytics)
}

android {
    namespace = "in.emiguard.admin"
    compileSdk = 35

    defaultConfig {
        applicationId = "in.emiguard.admin"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        @Suppress("UNCHECKED_CAST")
        val restrictionConfig = JsonSlurper()
            .parse(rootProject.file("shared/device-restriction-config.json")) as Map<String, Any>
        val jsonMaster = restrictionConfig["realDeviceRestrictionsEnabled"] as Boolean
        val propOverride = (findProperty("REAL_DEVICE_RESTRICTIONS_ENABLED") as String?)?.trim()?.lowercase()
        val realRestrictionsEnabled = if (!jsonMaster) {
            "false"
        } else if (propOverride == "false" || propOverride == "0" || propOverride == "off") {
            "false"
        } else {
            "true"
        }
        buildConfigField("boolean", "REAL_DEVICE_RESTRICTIONS_ENABLED", realRestrictionsEnabled)
    }

    flavorDimensions += "env"
    productFlavors {
        create("demo") {
            dimension = "env"
            applicationIdSuffix = ".demo"
            versionNameSuffix = "-demo"
            buildConfigField("boolean", "IS_DEMO_MODE", "true")
            buildConfigField("boolean", "USE_FIREBASE_EMULATORS", "false")
            resValue("string", "app_name", "EMIGuard Admin (Demo)")
        }
        create("dev") {
            dimension = "env"
            applicationIdSuffix = ".dev"
            versionNameSuffix = "-dev"
            buildConfigField("boolean", "IS_DEMO_MODE", "false")
            buildConfigField("boolean", "USE_FIREBASE_EMULATORS", "true")
            resValue("string", "app_name", "EMIGuard Admin (Dev)")
        }
        create("staging") {
            dimension = "env"
            applicationIdSuffix = ".staging"
            versionNameSuffix = "-staging"
            buildConfigField("boolean", "IS_DEMO_MODE", "false")
            buildConfigField("boolean", "USE_FIREBASE_EMULATORS", "false")
            resValue("string", "app_name", "EMIGuard Admin (Staging)")
        }
        create("prod") {
            dimension = "env"
            buildConfigField("boolean", "IS_DEMO_MODE", "false")
            buildConfigField("boolean", "USE_FIREBASE_EMULATORS", "false")
            resValue("string", "app_name", "EMIGuard Admin")
        }
    }

    sourceSets {
        getByName("dev").java.srcDir("src/firebaseEnv/kotlin")
        getByName("staging").java.srcDir("src/firebaseEnv/kotlin")
        getByName("prod").java.srcDir("src/firebaseEnv/kotlin")
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
            isDebuggable = true
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // Release signing credentials are supplied via environment variables / local keystore.properties.
            // Never commit keystores or passwords to source control.
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    lint {
        abortOnError = true
        warningsAsErrors = false
        checkReleaseBuilds = true
    }
}

// Demo APKs must compile and install without any google-services.json credentials.
tasks.configureEach {
    val isDemoTask = name.contains("Demo", ignoreCase = true)
    if (isDemoTask && (name.contains("GoogleServices", ignoreCase = true) || name.contains("Crashlytics", ignoreCase = true))) {
        enabled = false
    }
}

dependencies {
    implementation(project(":core-common"))
    implementation(project(":core-model"))
    implementation(project(":core-designsystem"))
    implementation(project(":core-network"))
    implementation(project(":core-firebase"))
    implementation(project(":core-database"))
    implementation(project(":core-security"))

    implementation(project(":feature-auth"))
    implementation(project(":feature-customers"))
    implementation(project(":feature-inventory"))
    implementation(project(":feature-sales"))
    implementation(project(":feature-agreements"))
    implementation(project(":feature-payments"))
    implementation(project(":feature-reports"))
    implementation(project(":feature-notifications"))
    implementation(project(":feature-support"))
    implementation(project(":feature-compatibility"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.compose.material3.window.size)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.hilt.navigation.compose)
    implementation(libs.timber)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(project(":core-testing"))
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
