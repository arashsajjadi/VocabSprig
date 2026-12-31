buildscript {
    configurations.classpath {
        resolutionStrategy.activateDependencyLocking()
    }
}

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    application
}

dependencyLocking {
    lockAllConfigurations()
}

kotlin {
    jvmToolchain(17)
}

// The app's own tutor code, so the evaluation measures what ships. Only its plain Kotlin files.
val app = "com/arashsajjadi/vocabsprig"
val tutor = listOf(
    "ContextBuilder", "Evaluation", "Guards", "LiteRtModel", "ModelRuntime", "ModelStore", "Optimiser",
    "PromptRegistry", "ResourceCoordinator", "TargetWords", "Tuning", "TutorRouting", "TutorService", "Variants",
    "Verdict",
)

sourceSets.main {
    kotlin {
        srcDir("../../android/app/src/main/java")
        include("eval/**")
        include(tutor.map { "$app/tutor/$it.kt" })
        include("$app/exercises/Exercise.kt", "$app/exercises/Grader.kt", "$app/learning/*.kt")
        include("$app/ui/tutor/Feedback.kt")
    }
}

dependencies {
    // Built for Java 25: compiling reads it from Java 17; running a model needs a Java 25 runtime.
    implementation("com.google.ai.edge.litertlm:litertlm-jvm:${libs.versions.litertlm.get()}")
    implementation(libs.kotlinx.serialization.json)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:${libs.versions.coroutines.get()}")
    testImplementation(libs.junit)
}

application {
    mainClass.set("eval.MainKt")
}

tasks.test {
    systemProperty("evalDir", projectDir.absolutePath)
    inputs.dir("cases")
}
