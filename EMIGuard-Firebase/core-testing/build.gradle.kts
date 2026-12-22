plugins {
    alias(libs.plugins.kotlin.jvm)
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    api(project(":core-common"))
    api(project(":core-model"))
    api(libs.junit)
    api(libs.kotlinx.coroutines.test)
}
