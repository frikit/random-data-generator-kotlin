# random-data-generator-kotlin examples

This folder contains test-based consumer builds of the two modules that this repository publishes,
`io.github.frikit:random-data-generator-kotlin-dsl` and `random-data-generator-kotest-extensions`, and of core from
Kotlin. Two of them also use the java modules (`random-data-generator-junit`, `-jackson` and
`-spring-boot-starter`).

Default example version: `0.2.0-SNAPSHOT`

Each example names up to three versions, since core, the java modules and these modules version on their own. No
bill of materials covers them, so the scripts pass the versions under test instead of editing the example build
files:

| Version of | Default | Gradle | Maven | Environment |
| --- | --- | --- | --- | --- |
| These modules | `developmentVersion` | `-PrdgVersion=<version>` | `-Drdg.version=<version>` | `RDG_VERSION` |
| Core | `coreVersion` | `-PrdgCoreVersion=<version>` | `-Drdg.core.version=<version>` | `RDG_CORE_VERSION` |
| The java modules | `javaVersion` | `-PrdgJavaVersion=<version>` | `-Drdg.java.version=<version>` | `RDG_JAVA_VERSION` |

The defaults are those of `gradle.properties`, and `scripts/verify_documentation_facts.sh` checks them. The Gradle
builds read the environment variables; the Maven builds take only the `-D` properties.

`./scripts/verify_examples_local.sh` needs Maven (`mvn`) on the path, and:

- verifies Java 21+
- installs core at `coreRevision` and the java modules at `javaRevision` to Maven local, with
  `scripts/install_core.sh` and `scripts/install_java.sh`, when `coreVersion` or `javaVersion` names a development
  build; a release comes from Maven Central
- publishes the `random-data-generator-*` artifacts of this repository to Maven local
- runs the Kotlin Gradle, Kotlin Maven and Kotlin Maven integration examples against them, with `coreVersion` and
  `javaVersion`
- runs the Android example when `ANDROID_HOME` or `ANDROID_SDK_ROOT` names an Android SDK, then again with Gradle on
  Java 17 when Gradle detects a JDK 17

Without an SDK or a JDK 17 it skips those runs; `RDG_REQUIRE_ANDROID_SDK=true` and `RDG_REQUIRE_JAVA17=true`, which
CI sets, make either an error instead.

## Matrix

Each example's README lists what its tests show.

- Kotlin + Gradle: `examples/kotlin-gradle` — the Kotlin DSL on mutable classes, data classes, sealed classes and
  value classes, its generation report, and a `rdgArb` Kotest arbitrary
- Kotlin + Maven: `examples/kotlin-maven` — core alone from Kotlin, without either module
- Kotlin + Maven integration modules: `examples/kotlin-maven-integrations` — the Kotlin DSL and the Kotest
  extensions with the Jackson module and the Spring Boot starter of random-data-generator-java
- Kotlin + Android: `examples/kotlin-android` — local unit tests of two Android library modules, one with JUnit 4
  and one with the JUnit extension of random-data-generator-java

`scripts/verify_examples_central.sh` runs the Kotlin Maven, Kotlin Maven integration and Kotlin Gradle examples,
and the Android example when an Android SDK is set, against a published release on Maven Central, without Maven
local; see the
[release runbook](../docs/release-runbook.md#post-release).
