import com.mikepenz.aboutlibraries.plugin.StrictMode
import javax.inject.Inject
import org.gradle.process.ExecOperations

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
    alias(libs.plugins.aboutlibraries)
}

// Phones use arm64-v8a. For an emulator on a PC, build with -Pabi=x86_64.
val targetAbi = providers.gradleProperty("abi").getOrElse("arm64-v8a")

android {
    // The Kotlin package. Independent of applicationId, so either can change alone.
    namespace = "io.github.ladysharkyshark.obelus"

    // compileSdk, buildToolsVersion and ndkVersion must match flake.nix.
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    buildToolsVersion = "37.0.0"
    ndkVersion = "30.0.16248370"

    defaultConfig {
        // Android's identity for the app: changing it makes a new app with empty data.
        applicationId = "io.github.ladysharkyshark.obelus"
        minSdk = 37
        targetSdk = 37
        versionCode = 17
        versionName = "0.10.0"
        // JNA ships libraries for many ABIs. We only build Rust for this one.
        ndk { abiFilters += targetAbi }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // Android only installs an update over an app that was signed with the same key, so every
    // release has to use this one. It is secret, and not in the repository. Without it, releases
    // are left unsigned.
    val signingKey = rootProject.file("signing-key.jks")
    if (signingKey.exists()) {
        signingConfigs.create("release") {
            storeFile = signingKey
            storePassword = "obelus"
            keyAlias = "test"
            keyPassword = "obelus"
        }
    }

    buildTypes {
        // A separate app beside the release, with a library and history of its own.
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release { signingConfig = signingConfigs.findByName("release") }
    }

    // The phone tests play the same sounds as the Rust tests.
    sourceSets["androidTest"].assets.directories += "../crates/obelus-core/tests/audio"
    // And they upgrade databases from older versions of the app.
    sourceSets["androidTest"].assets.directories += "schemas"

    buildFeatures {
        compose = true
        aidl = true // For Discord's app.
    }

    // A list of the dependencies that only Google can read. F-Droid refuses apps that have it.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
}

// Lists the licenses of the libraries above for the app. licenses.sh does the same for Rust.
aboutLibraries {
    // The same result everywhere, also without internet.
    offlineMode = true
    collect {
        includePlatform = false
        // The license texts, which the libraries themselves don't contain.
        configPath = file("../licenses/gradle")
    }
    // Stops the build if a new library has another license. If that's fine, add the library here, and
    // its license text to licenses/gradle.
    license {
        strictMode = StrictMode.FAIL
        allowedLicenses = listOf("Apache-2.0")
        allowedLicensesMap =
            mapOf(
                "BSD-3-Clause" to
                    listOf("androidx.datastore:datastore-preferences-external-protobuf"),
                "MIT" to
                    listOf(
                        "com.github.ajalt.colormath:colormath",
                        "com.materialkolor:material-color-utilities",
                        "com.materialkolor:material-kolor",
                        "org.checkerframework:checker-qual",
                    ),
                // Can be used under this one or the Apache License. We use the Apache License.
                "LGPL-2.1-or-later" to listOf("net.java.dev.jna:jna"),
            )
    }
}

// The history of the database schema, which migrations are written and tested against.
room3 { schemaDirectory("$projectDir/schemas") }

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.room.runtime)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.media3.ui.compose.material3)
    implementation(libs.androidx.work.runtime)
    implementation(libs.kotlinx.coroutines.guava)
    implementation(libs.kotlinx.serialization.core)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.coil.compose)
    implementation(libs.material.kolor)
    implementation(libs.reorderable)
    implementation(libs.aboutlibraries.compose.material3)

    // Both are needed by the Kotlin code that UniFFI generates.
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.jna) { artifact { type = "aar" } }

    testImplementation(libs.junit)

    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.room.testing)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.uiautomator)
}

// Lets code that logs run in the tests without Android, where the log does nothing.
android { testOptions { unitTests.isReturnDefaultValues = true } }

/** Builds the Rust core with cargo-ndk, laid out as Android expects: `<abi>/lib*.so`. */
@UntrackedTask(because = "Cargo decides what is out of date")
abstract class CargoNdkBuild : DefaultTask() {
    @get:Internal abstract val workspace: DirectoryProperty
    @get:Input abstract val release: Property<Boolean>
    @get:Input abstract val minSdk: Property<Int>
    @get:Input abstract val abi: Property<String>
    @get:OutputDirectory abstract val outputDir: DirectoryProperty
    @get:Inject abstract val execOps: ExecOperations

    @TaskAction
    fun build() {
        execOps.exec {
            workingDir(workspace)
            commandLine(
                "cargo", "ndk", "--target", abi.get(), "--platform", minSdk.get(),
                "--output-dir", outputDir.get().asFile,
                "build", "--locked", "--package", "obelus-core",
            )
            if (release.get()) args("--release")
            // Error messages name source files, in Rust and in libopus, which is C. Without the folders
            // of the computer it was built on, the same commit gives the same library everywhere.
            val cargoHome = System.getenv("CARGO_HOME") ?: "${System.getProperty("user.home")}/.cargo"
            val folders = listOf("${workspace.get().asFile}=/obelus", "$cargoHome=/cargo")
            environment("RUSTFLAGS", folders.joinToString(" ") { "--remap-path-prefix=$it" })
            environment("CFLAGS", folders.joinToString(" ") { "-ffile-prefix-map=$it" })
        }
    }
}

/** Generates the Kotlin API from the metadata that UniFFI embeds in the built library. */
abstract class GenerateUniffiBindings : DefaultTask() {
    @get:Internal abstract val workspace: DirectoryProperty
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val libraries: DirectoryProperty
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val configuration: ConfigurableFileCollection
    @get:Input abstract val abi: Property<String>
    @get:OutputDirectory abstract val outputDir: DirectoryProperty
    @get:Inject abstract val execOps: ExecOperations
    @get:Inject abstract val files: FileSystemOperations

    @TaskAction
    fun generate() {
        files.delete { delete(outputDir) }
        execOps.exec {
            workingDir(workspace)
            commandLine(
                "cargo", "run", "--locked", "--quiet", "--package", "uniffi-bindgen", "--",
                "generate", libraries.file("${abi.get()}/libobelus_core.so").get().asFile,
                "--language", "kotlin", "--no-format", "--out-dir", outputDir.get().asFile,
            )
        }
    }
}

androidComponents {
    onVariants { variant ->
        val name = variant.name.replaceFirstChar(Char::uppercaseChar)
        val root = rootProject.layout.projectDirectory

        val cargoBuild = tasks.register<CargoNdkBuild>("cargoBuild$name") {
            workspace = root
            release = variant.buildType != "debug"
            minSdk = variant.minSdk.apiLevel
            abi = targetAbi
        }
        val bindings = tasks.register<GenerateUniffiBindings>("generate${name}UniffiBindings") {
            workspace = root
            libraries = cargoBuild.flatMap { it.outputDir }
            abi = targetAbi
            configuration.from(root.file("Cargo.lock"), root.file("crates/obelus-core/uniffi.toml"))
        }

        requireNotNull(variant.sources.jniLibs)
            .addGeneratedSourceDirectory(cargoBuild, CargoNdkBuild::outputDir)
        requireNotNull(variant.sources.kotlin)
            .addGeneratedSourceDirectory(bindings, GenerateUniffiBindings::outputDir)
    }
}

// One of the tests compares it with the code.
tasks.withType<Test> { inputs.file(rootProject.file("docs/settings.md")) }
