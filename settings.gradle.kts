pluginManagement {
    repositories {
        // Local repo first: lets this VM build offline from prefetched
        // dependencies (its Gradle daemon has no outbound network).
        maven { url = uri("${System.getenv("HOME")}/.m2/repository") }
        google()
        mavenCentral()
        // No gradlePluginPortal(): AGP and Kotlin plugin markers are on
        // Google Maven / Maven Central, and the portal is unreachable
        // from Java through this VM's egress proxy.
    }
    resolutionStrategy {
        eachPlugin {
            // google-services plugin marker lives on the portal; its
            // implementation artifact is on Google Maven.
            if (requested.id.id == "com.google.gms.google-services") {
                useModule("com.google.gms:google-services:${requested.version}")
            }
        }
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        maven { url = uri("${System.getenv("HOME")}/.m2/repository") }
        google()
        mavenCentral()
    }
}
rootProject.name = "StardiveAndroid"
include(":app")
