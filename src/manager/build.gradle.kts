// Top-level build file where you can add configuration options common to all sub-projects/modules.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.kmp.library) apply false
    alias(libs.plugins.compose.multiplatform) apply false
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.kotlin.parcelize) apply false
}

extra["netproxyClientVersion"] = providers.gradleProperty("netproxyManagerVersion").orNull
    ?: file("../module/module.prop").takeIf { it.isFile }?.useLines { lines ->
        lines.firstOrNull { it.startsWith("version=") }?.substringAfter('=')?.removePrefix("v")
    }
    ?: "8.2.0"
