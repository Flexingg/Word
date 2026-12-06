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
    }
}

rootProject.name = "Word"

include(":app")
include(":core:designsystem", ":core:model", ":core:markdown", ":core:database", ":core:data", ":core:media", ":core:habit", ":core:sync", ":core:modules")
include(":donkey:core", ":donkey:cloud", ":donkey:bridge", ":donkey:ui")
include(
    ":feature:today", ":feature:reader", ":feature:audio", ":feature:notes",
    ":feature:prayer", ":feature:memory", ":feature:plans", ":feature:search", ":feature:settings", ":feature:progress",
    ":feature:library", ":feature:donkey",
)
include(":widget")
