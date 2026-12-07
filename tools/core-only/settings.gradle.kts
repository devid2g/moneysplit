// Build ridotta con il solo modulo :core, per compilarlo e testarlo senza Android SDK
// (es. sessioni cloud). Uso dalla radice del repo:
//   ./gradlew -p tools/core-only :core:test
pluginManagement {
    repositories {
        mavenCentral()
        gradlePluginPortal()
    }
    plugins {
        id("org.jetbrains.kotlin.jvm") version "2.2.10"
        id("org.jetbrains.kotlin.plugin.serialization") version "2.2.10"
    }
}

dependencyResolutionManagement {
    repositories {
        mavenCentral()
    }
}

rootProject.name = "moneysplit-core-only"
include(":core")
project(":core").projectDir = file("../../core")
