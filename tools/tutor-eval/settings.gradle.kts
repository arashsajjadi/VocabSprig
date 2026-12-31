// The desktop tutor evaluation. Run with the app's wrapper: android/gradlew -p tools/tutor-eval <task>.
pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
    // The same versions as the app, so the runtime measured is the runtime shipped.
    versionCatalogs {
        create("libs") { from(files("../../android/gradle/libs.versions.toml")) }
    }
}

rootProject.name = "tutor-eval"
