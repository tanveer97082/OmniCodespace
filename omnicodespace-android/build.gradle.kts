// Top-level Gradle build script for OmniCodespace Android Native IDE (Phase 2: Pure XML Views + Kotlin + Java)
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.hilt) apply false
}
