dependencyResolutionManagement {
    @Suppress("UnstableApiUsage")
    repositories {
        mavenCentral()
    }
}

plugins {
    // Use the Foojay Toolchains plugin to automatically download JDKs required by subprojects.
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

rootProject.name = "Build"

// Microservice #1: stores artifacts (uploaded files) and submission records.
include(":file-storing-service")
// Microservice #2: analyses artifacts "for building", stores and issues build reports.
include(":file-analysis-service")
