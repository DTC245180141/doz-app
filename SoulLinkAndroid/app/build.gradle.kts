import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.baselineprofile)
}

val localProps = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use(::load)
}

val keystorePropsFile = rootProject.file("keystore.properties").takeIf { it.exists() }
    ?: project.file("keystore.properties")
val keystoreProps = Properties().apply {
    if (keystorePropsFile.exists()) keystorePropsFile.inputStream().use(::load)
}

val sdkDirPath: String = localProps.getProperty("sdk.dir")
    ?: System.getenv("ANDROID_HOME")
    ?: System.getenv("ANDROID_SDK_ROOT")
    ?: ""

val ndkVersionStrict = "28.2.13676358"
val ndkDirPath: String = if (sdkDirPath.isNotBlank()) {
    file("$sdkDirPath/ndk/$ndkVersionStrict").absolutePath
} else {
    System.getenv("ANDROID_NDK_HOME") ?: ""
}

val rustCoreDir = rootProject.file("rust-core")
val uniffiOutDir = layout.buildDirectory.dir("generated/source/uniffi/main/kotlin")
val debugJniLibsDir = layout.buildDirectory.dir("rustJniLibs/debug")
val releaseJniLibsDir = layout.buildDirectory.dir("rustJniLibs/release")
val rustReleaseAbis: List<String> = (project.findProperty("rustAbis") as? String ?: "arm64-v8a")
    .split(",")
    .map { it.trim() }
    .filter { it.isNotEmpty() }
val rustDebugAbis: List<String> = (project.findProperty("rustDebugAbis") as? String ?: "arm64-v8a,x86_64")
    .split(",")
    .map { it.trim() }
    .filter { it.isNotEmpty() }

android {
    namespace = "com.soullink.android"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }
    ndkVersion = ndkVersionStrict

    defaultConfig {
        applicationId = "com.soullink.android"
        minSdk = 33
        targetSdk = 36
        versionCode = 86
        versionName = "1.0.86"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        create("shared") {
            if (!keystorePropsFile.exists()) {
                throw GradleException(
                    "Missing keystore.properties at ${keystorePropsFile.absolutePath}. " +
                        "Shared signing is required for Debug and Release builds."
                )
            }
            val rawStoreFile = keystoreProps.getProperty("storeFile")?.trim().orEmpty()
            val resolvedStoreFile = listOf(
                rootProject.file(rawStoreFile),
                project.file(rawStoreFile),
            ).firstOrNull { rawStoreFile.isNotEmpty() && it.exists() }
                ?: throw GradleException(
                    "Shared keystore file '$rawStoreFile' not found (checked rootProject and app/)."
                )
            storeFile = resolvedStoreFile
            storePassword = keystoreProps.getProperty("storePassword")?.trim()
                ?: throw GradleException("Missing storePassword in keystore.properties")
            keyAlias = keystoreProps.getProperty("keyAlias")?.trim()
                ?: throw GradleException("Missing keyAlias in keystore.properties")
            keyPassword = keystoreProps.getProperty("keyPassword")?.trim()
                ?: throw GradleException("Missing keyPassword in keystore.properties")
            enableV1Signing = true
            enableV2Signing = true
            enableV3Signing = true
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("shared")
            buildConfigField("Boolean", "ENABLE_VERBOSE_LOGS", "false")
            buildConfigField("boolean", "SHOW_INLINE_DEBUG_ERRORS", "false")
            ndk {
                abiFilters.clear()
                abiFilters.addAll(rustReleaseAbis)
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("shared")
            buildConfigField("Boolean", "ENABLE_VERBOSE_LOGS", "true")
            buildConfigField("boolean", "SHOW_INLINE_DEBUG_ERRORS", "true")
            ndk {
                abiFilters.clear()
                abiFilters.addAll(rustDebugAbis)
            }
        }
        create("staging") {
            initWith(getByName("release"))
            isDebuggable = false
            isMinifyEnabled = false
            isShrinkResources = false
            signingConfig = signingConfigs.getByName("shared")
            matchingFallbacks += listOf("release", "debug")
            buildConfigField("Boolean", "ENABLE_VERBOSE_LOGS", "false")
            buildConfigField("boolean", "SHOW_INLINE_DEBUG_ERRORS", "true")
            ndk {
                abiFilters.clear()
                abiFilters.addAll(rustReleaseAbis)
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

    bundle {
        abi {
            enableSplit = true
        }
        density {
            enableSplit = true
        }
        language {
            enableSplit = true
        }
    }

    packaging {
        jniLibs {
            // Required for 16 KB page-size compatibility on Android 15+/16+ devices
            useLegacyPackaging = false
        }
    }

    sourceSets {
        getByName("main") {
            kotlin.directories.add("build/generated/source/uniffi/main/kotlin")
        }
        getByName("debug") {
            jniLibs.directories.add("build/rustJniLibs/debug")
        }
        getByName("staging") {
            jniLibs.directories.add("build/rustJniLibs/release")
        }
        getByName("release") {
            jniLibs.directories.add("build/rustJniLibs/release")
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

composeCompiler {
    stabilityConfigurationFiles.add(
        project.layout.projectDirectory.file("compose_compiler_config.conf")
    )
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.activity.compose)

    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.compose.material.icons.extended)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.collections.immutable)
    implementation(libs.coil.compose)
    implementation(libs.coil.video)
    implementation(libs.androidx.media3.common)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.transformer)
    implementation(libs.androidx.media3.effect)
    implementation(libs.androidx.media3.ui)
    implementation(libs.androidx.media3.ui.compose)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.androidx.camera.video)
    implementation(libs.androidx.camera.extensions)
    implementation(libs.mlkit.barcode.scanning)
    implementation(libs.androidx.profileinstaller)
    implementation(libs.androidx.glance.appwidget)
    implementation(libs.androidx.glance.material3)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.datastore.preferences.core)
    // Thư viện sinh trắc học hợp nhất Class 3 (Face 3D Pixel 4 / Vân tay) & Class 2 (androidx.biometric:biometric:1.1.0)
    implementation(libs.androidx.biometric)
    // WebRTC ổn định cho Voice/Video Call (io.getstream:stream-webrtc-android)
    implementation(libs.stream.webrtc.android)
    implementation("net.java.dev.jna:jna:${libs.versions.jna.get()}@aar")

    baselineProfile(project(":baselineprofile"))

    testImplementation("junit:junit:4.13.2")
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation("androidx.test:runner:1.7.0")
}

baselineProfile {
    automaticGenerationDuringBuild = false
    dexLayoutOptimization = true
}

// =========================================================================
// Automated Rust Core Build (cargo-ndk + NDK r28 16KB Page Size + UniFFI)
// =========================================================================

fun registerCargoNdkTask(
    name: String,
    isRelease: Boolean,
    abis: List<String>,
    outputDir: org.gradle.api.provider.Provider<Directory>
) = tasks.register<Exec>(name) {
    group = "rust"
    description = "Compile rust-core to Android .so (${if (isRelease) "release" else "debug"}) via cargo-ndk (NDK r28 16KB page-size)"
    workingDir = rustCoreDir

    if (ndkDirPath.isNotBlank()) {
        environment("ANDROID_NDK_HOME", ndkDirPath)
        environment("NDK_HOME", ndkDirPath)
    }

    val outPath = outputDir.get().asFile.absolutePath
    doFirst {
        outputDir.get().asFile.mkdirs()
    }

    val args = mutableListOf("cargo", "ndk")
    abis.forEach { abi ->
        args.addAll(listOf("-t", abi))
    }
    args.addAll(
        listOf(
            "--platform", "33",
            "-o", outPath,
            "build",
            "--lib"
        )
    )
    if (isRelease) {
        args.add("--release")
    }
    commandLine(args)
}

val buildRustDebug = registerCargoNdkTask(
    "buildRustDebug",
    isRelease = false,
    abis = rustDebugAbis,
    outputDir = debugJniLibsDir
)
val buildRustRelease = registerCargoNdkTask(
    "buildRustRelease",
    isRelease = true,
    abis = rustReleaseAbis,
    outputDir = releaseJniLibsDir
)

val generateUniffiKotlinBindings = tasks.register<Exec>("generateUniffiKotlinBindings") {
    group = "rust"
    description = "Generate Kotlin bindings from rust-core via UniFFI"
    workingDir = rustCoreDir
    dependsOn(buildRustDebug)

    val primaryAbi = rustDebugAbis.firstOrNull() ?: "arm64-v8a"
    val libraryPath = debugJniLibsDir.get().file("$primaryAbi/libsoullink_core.so").asFile.absolutePath
    val outDirPath = uniffiOutDir.get().asFile.absolutePath

    doFirst {
        uniffiOutDir.get().asFile.mkdirs()
    }

    commandLine(
        "cargo", "run",
        "--features", "cli",
        "--bin", "uniffi-bindgen",
        "--",
        "generate",
        "--no-format",
        "--library", libraryPath,
        "--language", "kotlin",
        "--out-dir", outDirPath
    )
}

tasks.named("preBuild") {
    dependsOn(generateUniffiKotlinBindings)
}

tasks.configureEach {
    when (name) {
        "mergeDebugJniLibFolders" -> dependsOn(buildRustDebug)
        "mergeStagingJniLibFolders" -> dependsOn(buildRustRelease)
        "mergeReleaseJniLibFolders" -> dependsOn(buildRustRelease)
    }
}
