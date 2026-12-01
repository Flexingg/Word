import org.gradle.api.DefaultTask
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
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

/**
 * Copies tools/audio/manifest.json (committed copy of audio-opus/manifest.json) into a generated assets directory as
 * audio_manifest.json, and tools/audio/timings.json as audio_timings.json. A missing file is not an error: an empty
 * manifest `[]` (or timings `{}`) is written instead and the app falls back to "unknown" durations and sizes, and
 * to approximate verse offsets.
 */
abstract class CopyAudioManifestTask : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val source: ConfigurableFileCollection

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val timingsSource: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun copy() {
        val out = outputDir.get().asFile
        out.deleteRecursively()
        out.mkdirs()
        val src = source.files.firstOrNull()
        val dest = out.resolve("audio_manifest.json")
        if (src != null && src.isFile) {
            src.copyTo(dest, overwrite = true)
        } else {
            logger.warn("tools/audio/manifest.json not found; bundling an empty audio manifest.")
            dest.writeText("[]")
        }
        val tSrc = timingsSource.files.firstOrNull()
        val tDest = out.resolve("audio_timings.json")
        if (tSrc != null && tSrc.isFile) {
            tSrc.copyTo(tDest, overwrite = true)
        } else {
            logger.warn("tools/audio/timings.json not found; bundling empty verse timings.")
            tDest.writeText("{}")
        }
    }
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

androidComponents {
    onVariants { variant ->
        val copyTask = tasks.register<CopyAudioManifestTask>("copyAudioManifest${variant.name.replaceFirstChar { it.uppercase() }}") {
            source.from(rootProject.layout.projectDirectory.file("tools/audio/manifest.json"))
            timingsSource.from(rootProject.layout.projectDirectory.file("tools/audio/timings.json"))
        }
        variant.sources.assets?.addGeneratedSourceDirectory(copyTask, CopyAudioManifestTask::outputDir)
    }
}

dependencies {
    api(libs.kotlinx.coroutines.android)
    api(project(":core:model"))
    api(project(":core:markdown"))
    api(project(":core:database"))
    api(libs.androidx.datastore.preferences)
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
}
