# Versioning policy

random-data-generator-kotlin publishes `io.github.frikit:random-data-generator-kotlin-dsl` and
`io.github.frikit:random-data-generator-kotest-extensions` with `MAJOR.MINOR.PATCH` version numbers and follows
[Semantic Versioning](https://semver.org/spec/v2.0.0.html) from its first release, 1.0.0:

- A **major** release, such as 2.0.0, is the only kind that removes public API, changes it incompatibly, or
  raises the minimum Java version or the Kotlin language and API version that the modules need, or moves
  `random-data-generator-kotest-extensions` to another Kotest major version, whose types are part of its API.
- A **minor** release, such as 1.1.0, adds features and keeps existing public API and behavior compatible.
- A **patch** release, such as 1.0.1, only fixes bugs.

Until 1.0.0 nothing is promised: the API and seeded output may change in any commit. These modules version on their
own, apart from [random-data-generator-core](https://github.com/frikit/random-data-generator-core): the 1.x line
depends on core 1.x, and each GitHub Release names the core version that it was built and tested with.

The public API is:

- the public declarations in `io.github.frikit.rdg.dsl` and `io.github.frikit.rdg.kotest`, including the file
  facades `RdgDslKt` and `RdgArbKt` that Java code calls, and the `@PublishedApi` members that their inline functions
  call, so code compiled against a release keeps working with every later release of its major line;
- the automatic module names of the two jars, `io.github.frikit.rdg.kotlin.dsl` and `io.github.frikit.rdg.kotest`.

An incompatible change includes one that keeps every JVM signature but stops Kotlin source from compiling.

Public API is deprecated in a minor release before a major release removes it: the deprecation names its
replacement, and the [changelog](CHANGELOG.md) lists it. Only the latest release is maintained, and fixes are not
backported to earlier ones.

No stable release exists yet; the first will be `1.0.0`.
The repository development line is `1.0.0-SNAPSHOT`.

## Determinism

The values come from core, so its
[determinism contract](https://github.com/frikit/random-data-generator-core/blob/main/VERSIONING.md#determinism)
applies: within a release, the same seed and configuration always produce the same output. These modules draw no
values of their own. The DSL hands core a configuration built from its `config { }` settings and rules; the Kotest
adapters derive each sample's seed from the configuration's seed and one draw from Kotest's random source, so the
Kotest seed and the configuration replay a run. A minor or patch release of these modules keeps the configuration
that a DSL block gives and the seed of every Kotest sample, so a seeded test changes values only when it moves to a
core release that changes them.

## Platform requirements

| Module | Requirement |
|:---|:---|
| All modules | Java 17 or later |
| All modules | Kotlin: compiled with language and API version 2.2, against `kotlin-stdlib` 2.2.21 |
| `random-data-generator-kotest-extensions` | Kotest 6, at the `kotest-property` version that the module depends on |

Every module runs on Java 17, and every release of a major line keeps it there: the build compiles each module for
JVM target 17 against the Java 17 API, and CI runs its tests on Java 17 and runs the Android example with Gradle on
Java 17. Likewise, a minor or patch release keeps the Kotlin language and API version 2.2, which the Kotlin compiler of
the Android Gradle plugin 9.5.3 reads. Building random-data-generator-kotlin itself needs JDK 21 or later.

## Where to look

- [CHANGELOG.md](CHANGELOG.md) — per-release notes (Keep a Changelog format).
- [GitHub Releases](https://github.com/frikit/random-data-generator-kotlin/releases) and
  [Maven Central](https://central.sonatype.com/namespace/io.github.frikit) — published versions.
