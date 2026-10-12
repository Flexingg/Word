plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "app.word.core.data"
    compileSdk = 37
    defaultConfig { minSdk = 26 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

}

dependencies {
    implementation(libs.kotlinx.coroutines.android)
    api(project(":core:model"))
    api(project(":core:database"))
}
