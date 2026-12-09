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
        applicationId = "com.cor925.word"
        minSdk = 26
        targetSdk = 36
        // CI sets versionCode to the workflow run number (always increasing, which Google Play requires) and the name
        // from the tag. The defaults here are what F-Droid builds from source: bump both with every release tag.
        versionCode = providers.environmentVariable("WORD_VERSION_CODE").orNull?.toInt() ?: 2
        versionName = providers.environmentVariable("WORD_VERSION_NAME").orNull ?: "0.1.1"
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
    buildFeatures {
        compose = true
        buildConfig = true
    }
    // `play`: Firebase Auth + Firestore sync and Sign in with Google (Google Play build).
    // `foss`: local-only, no Google Play Services / Firebase / ML Kit classes at all (F-Droid, sideload).
    flavorDimensions += "distribution"
    productFlavors {
        // LABS: switch for future experiments (core/model Labs.kt); it currently gates nothing.
        create("play") { dimension = "distribution"; buildConfigField("boolean", "LABS", "false") }
        create("foss") { dimension = "distribution"; buildConfigField("boolean", "LABS", "true") }
    }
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
    implementation(project(":core:habit"))
    implementation(project(":core:sync"))
    implementation(project(":core:circles"))
    implementation(project(":core:tts"))
    implementation(project(":widget"))
    implementation(project(":feature:today"))
    implementation(project(":feature:reader"))
    implementation(project(":feature:audio"))
    implementation(project(":feature:notes"))
    implementation(project(":feature:prayer"))
    implementation(project(":feature:memory"))
    implementation(project(":feature:plans"))
    implementation(project(":feature:search"))
    implementation(project(":feature:settings"))
    implementation(project(":feature:progress"))
    implementation(project(":feature:library"))
    implementation(project(":feature:donkey"))
    implementation(project(":feature:circles"))
    implementation("com.cor925.donkey:core")
    implementation("com.cor925.donkey:cloud")
    implementation("com.cor925.donkey:bridge")
    implementation("com.cor925.donkey:ui")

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
    // Everything Google (Firebase, Credential Manager, ML Kit, MediaPipe, AICore) is play-only; the foss APK must stay free of it.
    "playImplementation"(platform(libs.firebase.bom))
    "playImplementation"(libs.firebase.auth)
    "playImplementation"(libs.firebase.firestore)
    "playImplementation"(libs.androidx.credentials)
    "playImplementation"(libs.androidx.credentials.play)
    "playImplementation"(libs.googleid)
    "playImplementation"(libs.kotlinx.coroutines.play.services)
    "playImplementation"(libs.google.mlkit.text.recognition)
    "playImplementation"("com.cor925.donkey:engine-play")
    // Pure MIT llama.cpp JNI runtime for on-device Gemma in the foss build (zero Google dependencies).
    "fossImplementation"("com.cor925.donkey:engine-foss")
    implementation(libs.androidx.work.runtime)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
}
