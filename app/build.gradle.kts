import org.gradle.api.tasks.PathSensitivity
import org.gradle.process.ExecOperations
import javax.inject.Inject

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Adds the experimental V8 runtime and its fixtures to the debug probe build, as a development reference.
val v8DeviceProbe = providers.gradleProperty("downwindV8DeviceProbe").orNull == "true"
val allocationDiagnostics = providers.gradleProperty("downwindEvaluatorDiagnostics").map(String::toBoolean)
if (v8DeviceProbe) {
    // Keep AGP's incremental APK writer from retaining experimental ZIP space in the ordinary APK.
    layout.buildDirectory.set(layout.projectDirectory.dir("build/v8-device"))
} else if (allocationDiagnostics.getOrElse(false)) {
    layout.buildDirectory.set(layout.projectDirectory.dir("build/ejs-diagnostics"))
}

android {
    namespace = "me.ditom.downwind"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "me.ditom.downwind"
        minSdk = 29
        targetSdk = 37
        // One source for both values: gradle.properties (rules in docs/RELEASE_ENGINE.md#versioning).
        versionCode = providers.gradleProperty("downwindVersionCode").get().toInt()
        versionName = providers.gradleProperty("downwindVersionName").get()

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        debug {
            ndk.abiFilters += "arm64-v8a"
        }
        release {
            ndk.abiFilters += "arm64-v8a"
            // R8 shrinks and optimizes the whole app. See src/main/keepRules for what JNI needs.
            optimization {
                enable = true
            }
        }
        // The release build signed with the local debug key, for installation on test devices. Not a release.
        create("internal") {
            initWith(getByName("release"))
            versionNameSuffix = "-internal"
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
    }
    // src/engine is the download engine, shared by every build type. src/release holds the downloader's
    // launcher UI and manifest. Debug keeps the placeholder UI of src/standard next to its probe launcher.
    sourceSets.getByName("debug").kotlin.srcDirs("src/engine/kotlin", "src/standard/kotlin")
    sourceSets.getByName("debug").assets.srcDir("src/engine/assets")
    sourceSets.getByName("release").kotlin.srcDir("src/engine/kotlin")
    sourceSets.getByName("release").assets.srcDir("src/engine/assets")
    sourceSets.getByName("internal").kotlin.srcDirs("src/engine/kotlin", "src/release/kotlin")
    sourceSets.getByName("internal").assets.srcDir("src/engine/assets")
    sourceSets.getByName("internal").manifest.srcFile("src/release/AndroidManifest.xml")
    sourceSets.getByName("internal").res.srcDir("src/release/res")
    if (v8DeviceProbe && providers.gradleProperty("downwindActualPlayerReplay").orNull == "true") {
        sourceSets.getByName("androidTest").assets.srcDir("../.native-work/actual-player-e16/private/replay-assets")
    }
    if (v8DeviceProbe) {
        providers.gradleProperty("downwindReviewedPlayerReplay").orNull?.let { location ->
            val assets = rootProject.file(location).canonicalFile
            check(assets.toPath().startsWith(rootProject.file(".native-work").canonicalFile.toPath()))
            sourceSets.getByName("androidTest").assets.srcDir(assets)
        }
    }
    if (v8DeviceProbe && allocationDiagnostics.getOrElse(false)) {
        sourceSets.getByName("androidTest").assets.srcDir(rootProject.file(".native-work/v8-listing-e12/fixtures"))
    } else if (allocationDiagnostics.getOrElse(false)) {
        sourceSets.getByName("androidTest").assets.srcDir(rootProject.file(".native-work/ejs-preprocessing-e13/fixtures"))
    }
}

// A JVM test reads the release screens' text and calls, so a change there has to run the tests again.
tasks.withType<Test>().configureEach {
    inputs.dir("src/release").withPathSensitivity(PathSensitivity.RELATIVE)
}

abstract class PreparePythonProbe @Inject constructor(
    private val execOperations: ExecOperations,
) : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val archive: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val mediaArchive: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val quickJsArchive: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val evaluatorArchive: RegularFileProperty

    @get:InputFile
    @get:Optional
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val evaluatorSource: RegularFileProperty

    @get:InputFile
    @get:Optional
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val evaluatorExports: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val opensslArchive: RegularFileProperty

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val pythonWheels: ConfigurableFileCollection

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val mediaFixtures: DirectoryProperty

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val scripts: DirectoryProperty

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val toolchain: DirectoryProperty

    @get:OutputDirectory
    abstract val jniLibs: DirectoryProperty

    @get:OutputDirectory
    abstract val assets: DirectoryProperty

    @get:LocalState
    abstract val scratch: DirectoryProperty

    @get:Input
    abstract val production: Property<Boolean>

    @TaskAction
    fun prepare() {
        execOperations.exec {
            commandLine(
                "pwsh.exe", "-NoProfile", "-NonInteractive", "-File",
                scripts.file("Prepare-Probe.ps1").get().asFile,
                "-Archive", archive.get().asFile,
                "-MediaArchive", mediaArchive.get().asFile,
                "-QuickJsArchive", quickJsArchive.get().asFile,
                "-EvaluatorArchive", evaluatorArchive.get().asFile,
                "-OpenSslArchive", opensslArchive.get().asFile,
                "-PythonWheels", pythonWheels.files.first().parentFile,
                "-MediaFixtures", mediaFixtures.get().asFile,
                "-Toolchain", toolchain.get().asFile,
                "-JniLibs", jniLibs.get().asFile,
                "-Assets", assets.get().asFile,
                "-Scratch", scratch.get().asFile,
            )
            if (evaluatorSource.isPresent) {
                args("-EvaluatorSource", evaluatorSource.get().asFile, "-EvaluatorExports", evaluatorExports.get().asFile)
            }
            if (production.get()) args("-Production")
        }
    }
}

abstract class PrepareV8DeviceProbe @Inject constructor(
    private val execOperations: ExecOperations,
) : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val candidate: DirectoryProperty

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val ndk: DirectoryProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val driver: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val source: RegularFileProperty

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val fixtures: DirectoryProperty

    @get:OutputDirectory
    abstract val jniLibs: DirectoryProperty

    @get:OutputDirectory
    abstract val assets: DirectoryProperty

    @get:Input
    abstract val production: Property<Boolean>

    @TaskAction
    fun prepare() {
        execOperations.exec {
            commandLine(
                "pwsh.exe", "-NoProfile", "-NonInteractive", "-File", driver.get().asFile,
                "-Candidate", candidate.get().asFile, "-Ndk", ndk.get().asFile,
                "-CandidateBuild", "XtVm10",
                "-DeviceSource", source.get().asFile,
                "-DeviceJniLibs", jniLibs.get().asFile, "-DeviceAssets", assets.get().asFile,
                "-DeviceFixtures", fixtures.get().asFile,
            )
            if (production.get()) args("-NoFixtures")
        }
    }
}

fun configureEngine(variant: com.android.build.api.variant.ApplicationVariant, production: Boolean, v8: Boolean) {
    // Production variants run JavaScript in the WebView sandbox and package no engine of their own.
    // Debug keeps its historical task and output names, so its verified inputs stay cached.
    val name = variant.name.replaceFirstChar(Char::uppercase)
    val output = if (production) "pythonEngine/${variant.name}" else "pythonProbe"
    val prepareProbe = tasks.register<PreparePythonProbe>("prepare${name}PythonProbe") {
        archive.set(rootProject.layout.projectDirectory.file(
            ".native-work/inputs/python-3.14.10-aarch64-linux-android.tar.gz",
        ))
        mediaArchive.set(rootProject.layout.projectDirectory.file(
            ".native-work/downloads/ffmpeg-8.1.4-android-arm64-api29.zip",
        ))
        quickJsArchive.set(rootProject.layout.projectDirectory.file(
            ".native-work/downloads/quickjs-ng-0.18.0-android-arm64-api29.zip",
        ))
        evaluatorArchive.set(rootProject.layout.projectDirectory.file(
            ".native-work/downloads/quickjs-evaluator-ba8db47-android-arm64-api29.zip",
        ))
        if (!production && allocationDiagnostics.getOrElse(false)) {
            evaluatorSource.set(rootProject.layout.projectDirectory.file(".native-work/inputs/quickjs-ng-ba8db47.tar.gz"))
            evaluatorExports.set(rootProject.layout.projectDirectory.file("tools/native-build/quickjs-evaluator.map"))
        }
        opensslArchive.set(rootProject.layout.projectDirectory.file(
            ".native-work/downloads/openssl-3.5.10-android-arm64-api29.zip",
        ))
        pythonWheels.from(listOf(
            "yt_dlp-2026.11.23-py3-none-any.whl",
            "yt_dlp_ejs-0.8.0-py3-none-any.whl",
            "certifi-2026.11.20-py3-none-any.whl",
        ).map { rootProject.layout.projectDirectory.file(".native-work/python-wheels/$it") })
        mediaFixtures.set(rootProject.layout.projectDirectory.dir(".native-work/media-fixtures"))
        scripts.set(rootProject.layout.projectDirectory.dir("tools/native-probe"))
        toolchain.set(androidComponents.sdkComponents.sdkDirectory.map {
            it.dir("ndk/28.2.13676358/toolchains/llvm/prebuilt/windows-x86_64")
        })
        jniLibs.set(layout.buildDirectory.dir("generated/$output/jniLibs"))
        assets.set(layout.buildDirectory.dir("generated/$output/assets"))
        scratch.set(layout.buildDirectory.dir("tmp/$output"))
        this.production.set(production)
    }
    variant.packaging.jniLibs.useLegacyPackaging.set(true)
    variant.packaging.jniLibs.keepDebugSymbols.addAll(
        "**/libffmpeg.so", "**/libffprobe.so", "**/libav*.so", "**/libsw*.so", "**/libqjs.so",
    )
    // The OpenSSL libraries come unstripped from the verified archive. Debug keeps them byte for byte; the production
    // variants let Android Gradle Plugin strip the symbol table, which the loader does not use (docs/RELEASE_ENGINE.md#size).
    if (!production) variant.packaging.jniLibs.keepDebugSymbols.addAll("**/libcrypto_python.so", "**/libssl_python.so")
    if (!production) variant.packaging.jniLibs.keepDebugSymbols.add("**/libdownwind_quickjs.so")
    variant.sources.jniLibs?.addGeneratedSourceDirectory(prepareProbe, PreparePythonProbe::jniLibs)
    variant.sources.assets?.addGeneratedSourceDirectory(prepareProbe, PreparePythonProbe::assets)

    if (v8) {
        val prepareV8 = tasks.register<PrepareV8DeviceProbe>("prepare${name}V8DeviceProbe") {
            candidate.set(rootProject.layout.projectDirectory.dir(".native-work/v8-device-e11/xt"))
            ndk.set(androidComponents.sdkComponents.sdkDirectory.map { it.dir("ndk/28.2.13676358") })
            driver.set(rootProject.layout.projectDirectory.file("tools/native-build/Test-V8JniLink.ps1"))
            source.set(rootProject.layout.projectDirectory.file("tools/native-build/v8_device_probe.cpp"))
            fixtures.set(rootProject.layout.projectDirectory.dir(".native-work/v8-device-e7/fixtures"))
            jniLibs.set(layout.buildDirectory.dir("generated/v8DeviceProbe/jniLibs"))
            assets.set(layout.buildDirectory.dir("generated/v8DeviceProbe/assets"))
            this.production.set(production)
        }
        variant.packaging.jniLibs.keepDebugSymbols.addAll("**/libnode.so", "**/libdownwind_v8_device_probe.so")
        variant.sources.jniLibs?.addGeneratedSourceDirectory(prepareV8, PrepareV8DeviceProbe::jniLibs)
        variant.sources.assets?.addGeneratedSourceDirectory(prepareV8, PrepareV8DeviceProbe::assets)
    }
}

androidComponents.onVariants(androidComponents.selector().withBuildType("debug")) { variant ->
    configureEngine(variant, production = false, v8 = v8DeviceProbe)
}
for (buildType in listOf("release", "internal")) {
    androidComponents.onVariants(androidComponents.selector().withBuildType(buildType)) { variant ->
        configureEngine(variant, production = true, v8 = false)
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    // Runs EJS challenges in the installed WebView's sandbox.
    implementation(libs.androidx.javascriptengine)
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
