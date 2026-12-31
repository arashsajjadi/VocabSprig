// Startup, navigation and lesson measurements on a connected device, and the journeys behind the app's
// baseline profile. Run with :benchmark:connectedBenchmarkAndroidTest; see docs/performance.md.
plugins {
    alias(libs.plugins.android.test)
}

android {
    // Not the measured app's ID: the test APK installs beside it.
    namespace = "com.arashsajjadi.vocabsprig.macrobenchmark"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    buildToolsVersion = "36.0.0"

    defaultConfig {
        minSdk = 28
        targetSdk = 36
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        create("benchmark") {
            isDebuggable = true
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
    }

    targetProjectPath = ":app"
    experimentalProperties["android.experimental.self-instrumenting"] = true
}

dependencies {
    implementation(libs.androidx.benchmark.macro)
    implementation(libs.androidx.test.runner)
    implementation(libs.androidx.test.ext.junit)
    implementation(libs.androidx.test.uiautomator)
}

androidComponents {
    beforeVariants { it.enable = it.buildType == "benchmark" }
}
