import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.library")
}

val rdgVersion = rootProject.extra["rdgVersion"] as String
val rdgJavaVersion = rootProject.extra["rdgJavaVersion"] as String

android {
    namespace = "io.github.frikit.rdg.examples.android.junitplatform"
    compileSdk = 36

    defaultConfig {
        minSdk = 24
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.all { test ->
            // random-data-generator-junit is a JUnit Jupiter extension, so these unit tests run on the JUnit Platform.
            test.useJUnitPlatform()
            test.testLogging { events("passed", "skipped", "failed") }
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_17
    }
}

dependencies {
    testImplementation("io.github.frikit:random-data-generator-junit:$rdgJavaVersion")
    testImplementation("io.github.frikit:random-data-generator-kotlin-dsl:$rdgVersion")
    testRuntimeOnly("org.junit.jupiter:junit-jupiter-engine:6.1.3")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:6.1.3")
}
