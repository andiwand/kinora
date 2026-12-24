pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "kinora"

// Plain Kotlin: the data model and the calculations.
include(":core")

// The apps.
include(":phone")

include(":wear")

include(":watchface")
