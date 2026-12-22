pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "EMIGuard-Firebase"

// Applications
include(":app-admin")
include(":app-customer")

// Core Modules
include(":core-common")
include(":core-model")
include(":core-designsystem")
include(":core-network")
include(":core-firebase")
include(":core-database")
include(":core-security")
include(":core-testing")

// Feature Modules
include(":feature-auth")
include(":feature-customers")
include(":feature-inventory")
include(":feature-sales")
include(":feature-agreements")
include(":feature-payments")
include(":feature-reports")
include(":feature-notifications")
include(":feature-support")
include(":feature-compatibility")
