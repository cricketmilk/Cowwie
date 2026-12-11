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
        // Checked before Maven Central: a fallback for artifacts Central rate-limits
        // from CI/cloud egress (e.g. robolectric's large nativeruntime jar),
        // installed by hand into ~/.m2.
        mavenLocal()
        mavenCentral()
    }
}

rootProject.name = "Cowwie"
include(":app")
