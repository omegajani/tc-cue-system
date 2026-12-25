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
    }
}

rootProject.name = "QLyst"
include(":app")

// Gemeinsamer Code von Android- und iOS-App
include(":shared")
project(":shared").projectDir = file("../shared")
