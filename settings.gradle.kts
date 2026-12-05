pluginManagement {
    includeBuild("build-logic")
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "yabai"

include(
    ":app",
    ":core:common",
    ":core:ui-theme",
    ":core:ui-components",
    ":core:model",
    ":core:network",
    ":core:database",
    ":core:ebook-convert",
    ":core:djvu",
    ":data:kavita",
    ":data:stump",
    ":data:grimmory",
    ":data:repository",
    ":feature:library",
    ":feature:library-covers",
    ":feature:reader-preferences",
    ":feature:reader-core",
    ":feature:reader-comics",
    ":feature:reader-pdf",
    ":feature:reader-epub",
    ":feature:downloads",
    ":feature:journal",
    ":feature:home",
    ":feature:lists",
    ":feature:library-shelves",
    ":feature:navigation",
    ":feature:settings",
    ":feature:updates",
    ":feature:translation",
    ":feature:annotations",
    ":feature:dictionary",
)
