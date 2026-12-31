// AGP 9 ships Kotlin support; this selects the Kotlin Gradle plugin version it uses.
buildscript {
    // Resolved versions are locked (gradle.lockfile) and checksums verified (gradle/verification-metadata.xml).
    configurations.classpath {
        resolutionStrategy.activateDependencyLocking()
    }
    dependencies {
        classpath(libs.kotlin.gradle.plugin)
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.test) apply false
    alias(libs.plugins.compose.compiler) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
}

allprojects {
    dependencyLocking {
        lockAllConfigurations()
    }
}
