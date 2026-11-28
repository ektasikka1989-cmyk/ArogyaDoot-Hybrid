// BuildHybridAI 2026: AGP 9 compiles with its built-in Kotlin; firebase-ai 18.2.0 needs Kotlin 2.4, so the
// Kotlin Gradle plugin on the build classpath is raised to 2.4.0 (the version AGP's built-in Kotlin then uses).
buildscript {
    repositories { google(); mavenCentral() }
    dependencies { classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.4.0") }
}

// Top-level build file where you can add configuration options common to all sub-projects/modules.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
}
