import java.net.URI
import java.util.zip.GZIPInputStream

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// MediaPipe pose models are downloaded at build time (not committed) into a generated assets folder.
// Pinned to model version 1 so builds are reproducible.
val poseModels = mapOf(
    "pose_landmarker_lite.task" to
        "https://storage.googleapis.com/mediapipe-models/pose_landmarker/pose_landmarker_lite/float16/1/pose_landmarker_lite.task",
    "pose_landmarker_full.task" to
        "https://storage.googleapis.com/mediapipe-models/pose_landmarker/pose_landmarker_full/float16/1/pose_landmarker_full.task",
    "pose_landmarker_heavy.task" to
        "https://storage.googleapis.com/mediapipe-models/pose_landmarker/pose_landmarker_heavy/float16/1/pose_landmarker_heavy.task",
)
val unsignedRelease = providers.gradleProperty("unsignedRelease").map(String::toBoolean).orElse(false)
val emulatorBuild = providers.gradleProperty("emulatorBuild").map(String::toBoolean).orElse(false)
val measureBuild = providers.gradleProperty("measureBuild").map(String::toBoolean).orElse(false)
val gitCommitCount = providers.exec {
    commandLine("git", "rev-list", "--count", "HEAD")
    isIgnoreExitValue = true
}.standardOutput.asText.map { (it.trim().toIntOrNull() ?: 2).coerceAtLeast(2) }.orElse(2)
val appVersionCode = providers.gradleProperty("appVersionCode").map(String::toInt).orElse(gitCommitCount)
val appVersionName = providers.gradleProperty("appVersionName").orElse(gitCommitCount.map { "0.1.$it" })

abstract class DownloadPoseModelsTask : DefaultTask() {
    @get:Input
    abstract val modelUrls: MapProperty<String, String>

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun download() {
        val dir = outputDir.get().asFile.apply { mkdirs() }
        modelUrls.get().forEach { (name, url) ->
            val target = File(dir, name)
            if (target.exists() && target.length() > 0) return@forEach
            val partial = File(dir, "$name.part")
            try {
                URI(url).toURL().openStream().use { input -> partial.outputStream().use { input.copyTo(it) } }
            } catch (e: Exception) {
                partial.delete()
                throw GradleException("Could not download pose model $name from $url: ${e.message}", e)
            }
            if (!partial.renameTo(target)) throw GradleException("Could not move downloaded model into $target")
            logger.lifecycle("Downloaded $name (${target.length() / 1024} KB)")
        }
    }
}

val downloadPoseModels = tasks.register("downloadPoseModels", DownloadPoseModelsTask::class.java) {
    description = "Downloads the MediaPipe pose landmarker models into generated assets."
    modelUrls.set(poseModels)
}

val genPlusCommit = "51348f65738b0c75f4b8b4488fbc67645e3769af"
val genPlusDir = layout.buildDirectory.dir("generated/genesis-plus-gx")

abstract class DownloadGenesisPlusGxTask : DefaultTask() {
    @get:Input
    abstract val commitSha: Property<String>

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun download() {
        val dir = outputDir.get().asFile
        val marker = File(dir, ".commit")
        val sha = commitSha.get()
        if (marker.exists() && marker.readText().trim() == sha && File(dir, "libretro/libretro.c").exists()) {
            return
        }
        val url = "https://github.com/libretro/Genesis-Plus-GX/archive/$sha.tar.gz"
        val tarball = File(dir.parentFile.apply { mkdirs() }, "genesis-plus-gx-$sha.tar.gz")
        if (!tarball.exists() || tarball.length() == 0L) {
            val partial = File(tarball.parentFile, "${tarball.name}.part")
            try {
                URI(url).toURL().openStream().use { input -> partial.outputStream().use { input.copyTo(it) } }
            } catch (e: Exception) {
                partial.delete()
                throw GradleException("Could not download Genesis-Plus-GX from $url: ${e.message}", e)
            }
            if (!partial.renameTo(tarball)) throw GradleException("Could not move archive into $tarball")
        }
        dir.deleteRecursively()
        dir.mkdirs()
        val proc = ProcessBuilder("tar", "-xzf", tarball.absolutePath, "--strip-components=1", "-C", dir.absolutePath)
            .redirectErrorStream(true)
            .start()
        val out = proc.inputStream.bufferedReader().readText()
        if (proc.waitFor() != 0) {
            throw GradleException("Failed to extract Genesis-Plus-GX tarball: $out")
        }
        marker.writeText(sha)
        logger.lifecycle("Prepared Genesis-Plus-GX ($sha) in $dir")
    }
}

val downloadGenesisPlusGx = tasks.register("downloadGenesisPlusGx", DownloadGenesisPlusGxTask::class.java) {
    description = "Downloads and extracts Genesis Plus GX C sources for native Sega Genesis emulation."
    commitSha.set(genPlusCommit)
    outputDir.set(genPlusDir)
}

android {
    namespace = "com.activekids"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "com.activekids"
        minSdk = 31
        targetSdk = 37
        versionCode = appVersionCode.get()
        versionName = appVersionName.get()
        testInstrumentationRunner = "com.activekids.game.motion.TrailPictureTime"
        // Pixel devices (and modern phones) are arm64; emulatorBuild switches to x86_64 for local AVD testing.
        ndk {
            abiFilters += if (emulatorBuild.get()) "x86_64" else "arm64-v8a"
        }
        externalNativeBuild {
            cmake {
                arguments += "-DGENPLUS_DIR=${genPlusDir.get().asFile.absolutePath}"
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
        }
    }

    // The picture times of a debug build say nothing.
    if (measureBuild.get()) testBuildType = "release"
    buildTypes {
        release {
            isMinifyEnabled = false
            // -PmeasureBuild=true: full speed, but with the simulated players of a debug build. Never published.
            if (measureBuild.get()) buildConfigField("boolean", "DEBUG", "true")
            // Local builds use the existing Android signing key. CI signs the unsigned APK separately.
            if (!unsignedRelease.get()) signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    androidResources { noCompress += listOf("task", "tflite", "mp4", "mp3", "ogg") }
    testOptions { unitTests.isReturnDefaultValues = true }
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(downloadPoseModels, DownloadPoseModelsTask::outputDir)
    }
}

tasks.configureEach {
    if (name.startsWith("configureCMake") || name.startsWith("buildCMake")) {
        dependsOn(downloadGenesisPlusGx)
    }
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2026.11.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.fragment:fragment-ktx:1.9.1")
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.11.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")

    val camerax = "1.7.0"
    implementation("androidx.camera:camera-core:$camerax")
    implementation("androidx.camera:camera-camera2:$camerax")
    implementation("androidx.camera:camera-lifecycle:$camerax")

    implementation("com.google.mediapipe:tasks-vision:1.2.3")

    val litert = "2.4.0"
    implementation("com.google.ai.edge.litert:litert:$litert")
    implementation("com.google.ai.edge.litert:litert-gpu:$litert")
    implementation("com.google.ai.edge.litert:litert-npu-runtime-google-tensor:$litert")

    implementation("com.github.TeamNewPipe:NewPipeExtractor:v0.27.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.1.5")

    testImplementation("junit:junit:4.13.2")
}
