pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        ivy {
            url = uri("https://github.com/k2-fsa/sherpa-onnx/releases/download")
            patternLayout {
                artifact("v[revision]/[artifact]-[revision].[ext]")
            }
            metadataSources { artifact() }
            content { includeGroup("com.k2fsa.sherpa.onnx") }
        }
    }
}

rootProject.name = "Word"

include(":app")
include(":core:designsystem", ":core:model", ":core:markdown", ":core:database", ":core:data", ":core:media", ":core:habit", ":core:sync", ":core:modules", ":core:circles", ":core:tts")
includeBuild("donkey")
include(
    ":feature:today", ":feature:reader", ":feature:audio", ":feature:notes",
    ":feature:prayer", ":feature:memory", ":feature:plans", ":feature:search", ":feature:settings", ":feature:progress",
    ":feature:library", ":feature:donkey", ":feature:circles",
)
include(":widget")
