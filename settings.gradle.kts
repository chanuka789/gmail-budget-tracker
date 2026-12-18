pluginManagement {
    repositories {
        google()
        // Google's copy of Maven Central, tried first: Maven Central itself often answers "too many requests" to GitHub's build machines.
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        // Google's copy of Maven Central, tried first: Maven Central itself often answers "too many requests" to GitHub's build machines.
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
        mavenCentral()
    }
}

rootProject.name = "Tally"
include(":app")
