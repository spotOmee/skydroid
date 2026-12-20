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

rootProject.name = "skydroid"

include(":skydroid-protocol")
include(":skydroid-action-models")
include(":skydroid-speech")
include(":skydroid-agent-loop")
include(":skydroid-offline")
include(":skydroid-app")
