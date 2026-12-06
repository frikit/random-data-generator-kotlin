plugins {
    kotlin("jvm") version "2.4.21"
}

val rdgVersion =
    providers
        .gradleProperty("rdgVersion")
        .orElse(providers.environmentVariable("RDG_VERSION"))
        .orElse("1.0.0-SNAPSHOT")

// The random-data-generator-core version that the modules were built against (coreVersion in the repository's
// gradle.properties); core versions on its own.
val rdgCoreVersion =
    providers
        .gradleProperty("rdgCoreVersion")
        .orElse(providers.environmentVariable("RDG_CORE_VERSION"))
        .orElse("1.0.0-dev.d0d38f667db0")

repositories {
    if (providers.gradleProperty("rdgRepository").orNull != "central") {
        mavenLocal()
    }
    mavenCentral()
}

dependencies {
    implementation("io.github.frikit:random-data-generator-core:${rdgCoreVersion.get()}")
    testImplementation("io.github.frikit:random-data-generator-kotest-extensions:${rdgVersion.get()}")
    testImplementation("io.github.frikit:random-data-generator-kotlin-dsl:${rdgVersion.get()}")
    testImplementation("org.junit.jupiter:junit-jupiter-api:6.1.3")
    testRuntimeOnly("org.junit.jupiter:junit-jupiter-engine:6.1.3")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:6.1.3")
}

kotlin {
    jvmToolchain(21)
}

tasks.test {
    useJUnitPlatform()
}
