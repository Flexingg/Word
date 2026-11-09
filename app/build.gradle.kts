plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

android {
    namespace = "app.word"
    compileSdk = 37

    defaultConfig {
        applicationId = "app.word.bible"
        minSdk = 26
        targetSdk = 36
        // CI passes WORD_VERSION_CODE / WORD_VERSION_NAME; local builds use the defaults.
        versionCode = providers.environmentVariable("WORD_VERSION_CODE").orNull?.toInt() ?: 1
        versionName = providers.environmentVariable("WORD_VERSION_NAME").orNull ?: "0.1.0"
    }
    // Release signing comes from the environment (CI secrets, or ~/.config/word-release/ locally).
    val keystoreFile = providers.environmentVariable("WORD_KEYSTORE_FILE").orNull
    signingConfigs {
        // Committed, non-secret debug key so debug/nightly APKs from any machine or CI run upgrade in place.
        getByName("debug") {
            storeFile = file("nightly-debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        if (keystoreFile != null) {
            create("release") {
                storeFile = file(keystoreFile)
                storePassword = providers.environmentVariable("WORD_KEYSTORE_PASSWORD").get()
                keyAlias = providers.environmentVariable("WORD_KEY_ALIAS").get()
                keyPassword = providers.environmentVariable("WORD_KEY_PASSWORD").get()
            }
        }
    }
    buildTypes {
        release {
            if (keystoreFile != null) signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all { it.maxHeapSize = "2g" } // the launch test boots the whole app
        }
    }
}

dependencies {
    implementation(project(":core:designsystem"))
    implementation(project(":core:model"))
    implementation(project(":core:database"))
    implementation(project(":core:data"))
    implementation(project(":core:media"))
    implementation(project(":core:cloud"))
    implementation(project(":core:habit"))
    implementation(project(":widget"))
    implementation(project(":feature:today"))
    implementation(project(":feature:reader"))
    implementation(project(":feature:audio"))
    implementation(project(":feature:notes"))
    implementation(project(":feature:plans"))
    implementation(project(":feature:search"))
    implementation(project(":feature:settings"))
    implementation(project(":feature:progress"))

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.compose.ui.tooling.preview)
    debugImplementation(libs.androidx.compose.ui.tooling)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.kotlinx.serialization.json)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.hilt.navigation.compose)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
}

// Firebase config. The google-services plugin needs the project's google-services.json (see docs/CLOUD_SETUP.md);
// without it the app still builds and runs, with account sync shown as "not set up".
if (file("google-services.json").exists()) {
    apply(plugin = "com.google.gms.google-services")
}
