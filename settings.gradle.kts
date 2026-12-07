pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
    plugins {
        // Dichiarato qui e non nel build.gradle.kts radice: viene scaricato solo se :app è incluso.
        id("com.android.application") version "9.2.1"
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "Moneysplit"
include(":core")
// Senza Android SDK (es. ambienti CI/cloud ridotti) si può compilare e testare solo :core con -PcoreOnly
if (!providers.gradleProperty("coreOnly").isPresent) {
    include(":app")
}
