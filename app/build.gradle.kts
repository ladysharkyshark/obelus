import javax.inject.Inject
import org.gradle.process.ExecOperations

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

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
        versionCode = 1
        versionName = "0.1.0"
        // JNA ships libraries for many ABIs. We only build Rust for this one.
        ndk { abiFilters += "arm64-v8a" }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        debug {
            // Lets development builds sit beside a future release build.
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
    }

    // The phone tests play the same sounds as the Rust tests.
    sourceSets["androidTest"].assets.directories += "../crates/obelus-core/tests/audio"

    buildFeatures { compose = true }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.media3.ui.compose.material3)
    implementation(libs.androidx.work.runtime)
    implementation(libs.kotlinx.coroutines.guava)

    // Both are needed by the Kotlin code that UniFFI generates.
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.jna) { artifact { type = "aar" } }

    testImplementation(libs.junit)

    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
}

/** Builds the Rust core with cargo-ndk, laid out as Android expects: `<abi>/lib*.so`. */
@UntrackedTask(because = "Cargo decides what is out of date")
abstract class CargoNdkBuild : DefaultTask() {
    @get:Internal abstract val workspace: DirectoryProperty
    @get:Input abstract val release: Property<Boolean>
    @get:Input abstract val minSdk: Property<Int>
    @get:OutputDirectory abstract val outputDir: DirectoryProperty
    @get:Inject abstract val execOps: ExecOperations

    @TaskAction
    fun build() {
        execOps.exec {
            workingDir(workspace)
            commandLine(
                "cargo", "ndk", "--target", "arm64-v8a", "--platform", minSdk.get(),
                "--output-dir", outputDir.get().asFile,
                "build", "--locked", "--package", "obelus-core",
            )
            if (release.get()) args("--release")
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
                "generate", libraries.file("arm64-v8a/libobelus_core.so").get().asFile,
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
            release = variant.buildType == "release"
            minSdk = variant.minSdk.apiLevel
        }
        val bindings = tasks.register<GenerateUniffiBindings>("generate${name}UniffiBindings") {
            workspace = root
            libraries = cargoBuild.flatMap { it.outputDir }
            configuration.from(root.file("Cargo.lock"), root.file("crates/obelus-core/uniffi.toml"))
        }

        requireNotNull(variant.sources.jniLibs)
            .addGeneratedSourceDirectory(cargoBuild, CargoNdkBuild::outputDir)
        requireNotNull(variant.sources.kotlin)
            .addGeneratedSourceDirectory(bindings, GenerateUniffiBindings::outputDir)
    }
}
