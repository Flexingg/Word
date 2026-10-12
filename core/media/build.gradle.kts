plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.ksp)
}

android {
    namespace = "app.word.core.media"
    compileSdk = 37
    defaultConfig {
        minSdk = 26
        // Single config point for the audio source. Both can be overridden at runtime in Settings > Advanced.
        buildConfigField("String", "AUDIO_BASE_URL", "\"https://pub-7ee87394d6934e9cad8cab2a142c6586.r2.dev/\"")
        buildConfigField("String", "AUDIO_PREFERRED_EXT", "\"opus\"")
        buildConfigField("String", "AUDIO_FALLBACK_EXT", "\"mp3\"")
    }
    buildFeatures { buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    api(project(":core:data"))
    api(libs.androidx.media3.exoplayer)
    api(libs.androidx.media3.session)
    api(libs.androidx.media3.datasource)
    implementation(libs.kotlinx.coroutines.guava)
    implementation(libs.androidx.core.ktx)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)

    testImplementation(libs.junit)
}
