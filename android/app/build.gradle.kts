import java.security.MessageDigest
import java.util.zip.ZipFile
import org.gradle.api.artifacts.type.ArtifactTypeDefinition

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

android {
    namespace = "com.arashsajjadi.vocabsprig"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    buildToolsVersion = "36.0.0"

    defaultConfig {
        applicationId = "com.arashsajjadi.vocabsprig"
        minSdk = 26
        targetSdk = 36
        // Build numbers increase for every distributed build; see docs/RELEASE.md.
        versionCode = 1
        versionName = "0.1.0-alpha.1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        // The release build measured by :benchmark. Signed with the debug key and installed beside the
        // release; never distributed.
        create("benchmark") {
            initWith(getByName("release"))
            applicationIdSuffix = ".benchmark"
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
            // A baseline profile has to name classes as written, so recording one builds without R8.
            if (providers.gradleProperty("recordProfile").isPresent) {
                isMinifyEnabled = false
                isShrinkResources = false
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        // The tutor runtime has no 32-bit build, so its support libraries would be dead weight there.
        jniLibs.excludes += setOf("**/armeabi-v7a/libLiteRt*.so", "**/armeabi-v7a/liblitert_jni.so")
        // Speech ships for 32- and 64-bit ARM and x86-64; 32-bit x86 devices are practically extinct.
        jniLibs.excludes += setOf("**/x86/libsherpa-onnx-jni.so", "**/x86/libonnxruntime.so")
    }

    // The measured build compiles the same code as the release.
    sourceSets.getByName("benchmark").kotlin.directories.add("src/release/java")

    testOptions {
        // Robolectric tests open the real packaged content through Room.
        unitTests.isIncludeAndroidResources = true
        // Robolectric unpacks the whole content database into memory, and keeps each test's copy of it on
        // disk until the test process ends.
        unitTests.all {
            it.maxHeapSize = "2g"
            it.setForkEvery(25L)
        }
        // The emulator CI runs the smoke test on.
        managedDevices {
            localDevices {
                create("smokeApi36") {
                    device = "Pixel 6"
                    apiLevel = 36
                    systemImageSource = "aosp-atd"
                }
            }
        }
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
    arg("room.generateKotlin", "true")
}

/**
 * Ships the notices shown inside the app: the repository's own list, plus the notice files that libraries carry,
 * which Android packaging would otherwise drop.
 */
abstract class CopyNoticesTask : DefaultTask() {
    @get:InputFile
    abstract val notices: RegularFileProperty

    /** Notice files for code whose library archive carries none. */
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val extra: DirectoryProperty

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val libraries: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val assets: DirectoryProperty

    @TaskAction
    fun copy() {
        val out = assets.get().asFile.resolve("notices")
        out.deleteRecursively()
        val texts = out.resolve("libraries").apply { mkdirs() }
        notices.get().asFile.copyTo(out.resolve("THIRD_PARTY_NOTICES.md"))
        extra.get().asFile.listFiles().orEmpty().filter { it.isFile }.forEach { it.copyTo(texts.resolve(it.name)) }
        val seen = mutableSetOf<String>()
        val pattern = Regex("(META-INF/)?(THIRD_PARTY_NOTICE|NOTICE)(\\.txt|\\.md)?", RegexOption.IGNORE_CASE)
        libraries.files.sortedBy { it.name }.forEach { archive ->
            ZipFile(archive).use { zip ->
                zip.entries().asSequence().filter { !it.isDirectory && pattern.matches(it.name) }.forEach { entry ->
                    val bytes = zip.getInputStream(entry).use { it.readBytes() }
                    val digest = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
                    if (seen.add(digest)) {
                        val kind = entry.name.substringAfterLast('/').substringBeforeLast('.')
                        texts.resolve("${archive.nameWithoutExtension} $kind.txt").writeBytes(bytes)
                    }
                }
            }
        }
    }
}

/**
 * Builds the packaged content database from dataset-builder/ (Python standard library only, no
 * network). The database is generated against Room's exported schema, so the two cannot drift.
 */
abstract class BuildContentTask @Inject constructor(private val exec: ExecOperations) : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val schema: RegularFileProperty

    @get:Internal
    abstract val script: RegularFileProperty

    @get:OutputDirectory
    abstract val assets: DirectoryProperty

    @get:OutputFile
    abstract val report: RegularFileProperty

    @TaskAction
    fun build() {
        // Gradle keeps what earlier runs wrote; a renamed asset would otherwise ship with the new one.
        assets.get().asFile.deleteRecursively()
        exec.exec {
            environment("PYTHONDONTWRITEBYTECODE", "1")
            commandLine(
                "python3", script.get().asFile.path,
                "--schema", schema.get().asFile.path,
                "--assets", assets.get().asFile.path,
                "--report", report.get().asFile.path,
            )
        }
    }
}

/** The documents the About screen shows offline. */
abstract class CopyDocsTask : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val documents: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val assets: DirectoryProperty

    @TaskAction
    fun copy() {
        val out = assets.get().asFile.resolve("docs")
        out.deleteRecursively()
        out.mkdirs()
        documents.files.forEach { it.copyTo(out.resolve(it.name)) }
    }
}

androidComponents {
    onVariants { variant ->
        val suffix = variant.name.replaceFirstChar { it.uppercase() }
        val content = tasks.register<BuildContentTask>("build${suffix}Content") {
            val builder = rootProject.layout.projectDirectory.dir("../dataset-builder")
            sources.from(
                fileTree(builder) { exclude("**/__pycache__/**", "tests/**") },
            )
            script.set(builder.file("build.py"))
            schema.set(layout.projectDirectory.file("schemas/com.arashsajjadi.vocabsprig.data.content.ContentDatabase/1.json"))
            report.set(layout.buildDirectory.file("reports/content/quality-${variant.name}.json"))
            // The schema is exported while KSP runs for this variant.
            dependsOn("ksp${suffix}Kotlin")
        }
        variant.sources.assets?.addGeneratedSourceDirectory(content, BuildContentTask::assets)
        val copyNotices = tasks.register<CopyNoticesTask>("copy${suffix}Notices") {
            notices.set(rootProject.layout.projectDirectory.file("../THIRD_PARTY_NOTICES.md"))
            extra.set(rootProject.layout.projectDirectory.dir("../third_party/notices"))
            listOf("aar", "jar").forEach { type ->
                libraries.from(
                    variant.runtimeConfiguration.incoming.artifactView {
                        attributes.attribute(ArtifactTypeDefinition.ARTIFACT_TYPE_ATTRIBUTE, type)
                    }.files,
                )
            }
        }
        variant.sources.assets?.addGeneratedSourceDirectory(copyNotices, CopyNoticesTask::assets)
        val copyDocs = tasks.register<CopyDocsTask>("copy${suffix}Docs") {
            val root = rootProject.layout.projectDirectory
            documents.from(root.file("../CHANGELOG.md"))
            listOf("accessibility", "learning", "privacy").forEach { documents.from(root.file("../docs/$it.md")) }
        }
        variant.sources.assets?.addGeneratedSourceDirectory(copyDocs, CopyDocsTask::assets)
    }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.material3.adaptive) // Window posture, so hinges stay clear.
    implementation(libs.compose.material.icons)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.work.runtime)
    testImplementation(libs.androidx.work.testing)
    implementation(libs.tink.android)
    implementation(libs.litertlm)
    implementation(variantOf(libs.sherpa.onnx) { artifactType("aar") })
    implementation(libs.commons.compress)
    implementation(libs.androidx.profileinstaller) // Installs the baseline profile outside Play.
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.window.testing)
    // The smoke flow and on-device measurements; not part of the release app.
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.kotlinx.coroutines.android)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.kotlinx.coroutines.test)
    // Screens are tested on the JVM; the manifest entry exists only in debug builds.
    testImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)
    testImplementation(libs.bouncycastle.pkix) // Certificates for the pairing tests.
}
