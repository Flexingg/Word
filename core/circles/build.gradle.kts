plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.ksp)
}

android {
    namespace = "app.word.core.circles"
    compileSdk = 37
    defaultConfig { minSdk = 26 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions { unitTests { isIncludeAndroidResources = true } }
}

// Flavor-neutral: the Circles models, the data-contract mapping (docs/circles-schema.md), the backend interface and the
// logic on top of it. No Firebase or Google classes here (the foss build must stay free of them); the Firestore
// implementation lives in app/src/play and the foss build binds NoopCirclesBackend.
dependencies {
    api(libs.kotlinx.coroutines.android)
    api(project(":core:model"))
    api(project(":core:data"))
    api(project(":core:sync"))
    // Google's diff-match-patch (Apache 2.0), the same algorithm the web uses for the contract's 3-way merge.
    api(libs.diff.match.patch)
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.core.ktx)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
}
