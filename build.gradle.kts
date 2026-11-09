plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.hilt) apply false
    alias(libs.plugins.google.services) apply false
}

val composeReports = providers.gradleProperty("composeReports").orNull == "true" || findProperty("composeReports") == "true"
if (composeReports) {
    subprojects {
        plugins.withId("org.jetbrains.kotlin.plugin.compose") {
            extensions.configure<org.jetbrains.kotlin.compose.compiler.gradle.ComposeCompilerGradlePluginExtension> {
                reportsDestination = layout.buildDirectory.dir("compose_reports")
                metricsDestination = layout.buildDirectory.dir("compose_metrics")
            }
        }
    }
}

