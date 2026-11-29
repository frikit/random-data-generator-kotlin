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
        // The random-data-generator snapshot that ./scripts/verify_examples_local.sh publishes; -PrdgRepository=central
        // resolves the published release from Maven Central instead.
        if (providers.gradleProperty("rdgRepository").orNull != "central") {
            mavenLocal {
                content {
                    includeGroup("io.github.frikit")
                }
            }
        }
        google()
        mavenCentral()
    }
}

rootProject.name = "random-data-generator-kotlin-android-example"

include(":contacts", ":junit-platform")
