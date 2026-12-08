// The Android Gradle plugin compiles Kotlin itself (built-in Kotlin), with the Kotlin Gradle plugin it brings,
// 2.2.10 for 9.5.3: the build names no Kotlin version of its own.
plugins {
    id("com.android.library") version "9.5.3" apply false
}

// The random-data-generator version that the modules' unit tests use.
extra["rdgVersion"] =
    providers
        .gradleProperty("rdgVersion")
        .orElse(providers.environmentVariable("RDG_VERSION"))
        .orElse("0.1.0-SNAPSHOT")
        .get()

// The random-data-generator-core and random-data-generator-java versions (coreVersion and javaVersion in the
// repository's gradle.properties); each versions on its own.
extra["rdgCoreVersion"] =
    providers
        .gradleProperty("rdgCoreVersion")
        .orElse(providers.environmentVariable("RDG_CORE_VERSION"))
        .orElse("0.1.0-dev.8b5f659f4bf7")
        .get()
extra["rdgJavaVersion"] =
    providers
        .gradleProperty("rdgJavaVersion")
        .orElse(providers.environmentVariable("RDG_JAVA_VERSION"))
        .orElse("0.1.0-dev.97159bbce90b")
        .get()
