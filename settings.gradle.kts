@file:Suppress("UnstableApiUsage")

pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // JitPack builds artifacts from any GitHub repo on demand, so it is asked
        // only for the one group that needs it (LazyColumnScrollbar is not on
        // Maven Central), and that group is taken from nowhere else.
        exclusiveContent {
            forRepository { maven { url = uri("https://jitpack.io") } }
            filter { includeGroup("com.github.nanihadesuka") }
        }
    }
}

rootProject.name = "Book's Story"
include(":app")
 