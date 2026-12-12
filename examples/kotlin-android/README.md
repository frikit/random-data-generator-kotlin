# Kotlin + Android Example (Local Unit Tests)

Uses `io.github.frikit:random-data-generator-kotlin-dsl` at `0.2.0-SNAPSHOT`, `random-data-generator-core` at the
repository's `coreVersion`, and `random-data-generator-junit` from random-data-generator-java at its `javaVersion`,
by default for repo-local verification.

Use the embedded defaults only for repo-local Maven-local checks. For published versions, pass the target versions
explicitly.

Two Android library modules use random-data-generator in their local unit tests (`src/test`), which Gradle runs on a
JVM on the build machine, not on a device. They are built with the Android Gradle plugin 9.5.3 and its built-in
Kotlin, with the Kotlin Gradle plugin 2.2.10 that it brings, against `compileSdk` 36, and compile Java and Kotlin for
JVM target 17. The Kotlin DSL is compiled for Kotlin 2.2 and JVM target 17 so that this Kotlin can read it and inline
its functions. The build sets no Java toolchain, so the tests run on the Java that runs Gradle, which must be Java 17
or later, the oldest Java that random-data-generator runs on. The
[Android unit tests guide](https://frikit.github.io/random-data-generator-core/guides/android-unit-tests/)
explains the setup.

## What it shows

- `contacts`, with JUnit 4, the Android default: `ContactFixturesTest` uses `RandomDataGenerator.seeded(...)` and the
  `Generators` factories, and builds the `Contact` data class with `rdg<Contact>()` from
  `random-data-generator-kotlin-dsl`. `Contact` holds an `android.net.Uri`, an abstract class that
  random-data-generator cannot build, so the test gives `Uri` a rule, `ruleForType<Uri> { photo }`, that returns a
  Mockito mock, and checks that without the rule generation fails with an `ObjectGenerationException` that names
  `android.net.Uri`.
- `junit-platform`, which runs its unit tests on the JUnit Platform
  (`testOptions.unitTests.all { it.useJUnitPlatform() }`): `RdgExtensionTest` uses the `random-data-generator-junit`
  extension, which injects a seeded `RandomDataGenerator` and `GeneratorConfig` into each test and pins a seed with
  `@RdgSeed`, and seeds `rdg<Badge>()` with the pinned seed.

## Run

The build needs an Android SDK with platform 36, found through `ANDROID_HOME`. From the repository root,
`./scripts/verify_examples_local.sh` installs core and the java modules when `coreVersion` or `javaVersion` names a
development build, publishes the modules of this repository to Maven local, and runs this example when `ANDROID_HOME` or `ANDROID_SDK_ROOT` names an SDK: once with Gradle on the
current Java, and again with Gradle on Java 17 when Gradle detects a JDK 17. To run it on its own after that:

```bash
cd examples/kotlin-android
./gradlew test
```

To use other versions:

```bash
./gradlew -PrdgVersion=<version> -PrdgCoreVersion=<core version> -PrdgJavaVersion=<java version> test
```

`-PrdgRepository=central` resolves random-data-generator only from Maven Central.
