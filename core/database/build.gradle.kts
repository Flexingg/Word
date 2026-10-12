import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import com.android.build.api.variant.AndroidComponentsExtension

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.ksp)
}

/**
 * Copies the prebuilt tools/pipeline/out/bible.db into a generated assets directory (never committed)
 * so that Room.createFromAsset("bible.db") finds it. Fails with a clear message if the file is missing.
 */
abstract class CopyBibleDbTask : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val source: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun copy() {
        val src = source.singleFile
        if (!src.isFile) {
            throw GradleException(
                "bible.db not found at ${src.absolutePath}.\n" +
                    "Build it first: cd tools/pipeline && python3 build_bible_db.py (see tools/pipeline/README.md).",
            )
        }
        val out = outputDir.get().asFile
        out.deleteRecursively()
        out.mkdirs()
        src.copyTo(out.resolve("bible.db"), overwrite = true)
    }
}

android {
    namespace = "app.word.core.database"
    compileSdk = 37
    defaultConfig { minSdk = 26 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    // Keep .db compressible inside the APK (no androidResources.noCompress entry for it).
    testOptions { unitTests { isIncludeAndroidResources = true } }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

androidComponents {
    onVariants { variant ->
        val copyTask = tasks.register<CopyBibleDbTask>("copyBibleDb${variant.name.replaceFirstChar { it.uppercase() }}") {
            source.from(rootProject.layout.projectDirectory.file("tools/pipeline/out/bible.db"))
        }
        variant.sources.assets?.addGeneratedSourceDirectory(copyTask, CopyBibleDbTask::outputDir)
        // Exported Room schemas (schemas/<db>/<version>.json) are test assets for MigrationTestHelper.
        (variant as? com.android.build.api.variant.HasUnitTest)?.unitTest?.sources?.assets
            ?.addStaticSourceDirectory("$projectDir/schemas")
    }
}

dependencies {
    implementation(project(":core:model"))
    api(libs.androidx.room.runtime)
    api(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.room.testing)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.androidx.test.core)
}
