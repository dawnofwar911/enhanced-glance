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

rootProject.name = "enhanced-glance"
include(":app")
// Shared protocol (origami-core, git submodule at core/, pinned to a tag).
include(":core-protocol")
project(":core-protocol").projectDir = file("core/core-protocol")
