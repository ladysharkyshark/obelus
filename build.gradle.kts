buildscript {
    dependencies {
        // AGP compiles Kotlin itself. This makes it use our Kotlin version, not its bundled one.
        classpath(libs.kotlin.gradle.plugin)
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
}
