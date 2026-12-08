# random-data-generator-kotlin

[![tests + coverage](https://github.com/frikit/random-data-generator-kotlin/actions/workflows/continuous-integration-workflow.yml/badge.svg)](https://github.com/frikit/random-data-generator-kotlin/actions/workflows/continuous-integration-workflow.yml)
[![License: MIT](https://img.shields.io/badge/license-MIT-green.svg)](LICENSE)
[![docs](https://img.shields.io/badge/docs-frikit.github.io-blue.svg)](https://frikit.github.io/random-data-generator-core/kotlin/)

Documentation: the [Kotlin page](https://frikit.github.io/random-data-generator-core/kotlin/) of the family's site,
with the Kotlin DSL, Kotest and Android guides.

random-data-generator is a seeded, locale-aware random and fake-data generation toolkit for Java 17 and later. This
repository holds its Kotlin integrations: a Kotlin DSL, which also lets object generation build immutable Kotlin
classes, and Kotest extensions. The engine and its API live in
[random-data-generator-core](https://github.com/frikit/random-data-generator-core):

| Repository | What it adds |
|:---|:---|
| `random-data-generator-core` | Generators, object generation, schemas, provider hub, locale data |
| `random-data-generator-java` | JUnit, Jackson 3 and Spring Boot integrations |
| `random-data-generator-kotlin` (this one) | Kotlin DSL and Kotest extensions |
| `random-data-generator-scala` | Scala 3 API with ScalaTest and MUnit integrations |

random-data-generator continues kRandom (`io.github.frikit:krandom-*`), which is frozen at 4.1.0. These modules
start from the kRandom 4.1.0 `krandom-kotlin-dsl` and `krandom-kotest-extensions` code under new coordinates, new
packages under `io.github.frikit.rdg`, and new names; [CHANGELOG.md](CHANGELOG.md) lists each rename.

## Modules

| Module | Purpose |
|:---|:---|
| `kotlin-dsl` | `random-data-generator-kotlin-dsl`: `rdg<T>()`, `rdgList` and `rdgGenerator` with typed rules, and `rdgConfig`; its construction adapter builds data classes, value classes, sealed types and objects through their Kotlin form |
| `kotest-extensions` | `random-data-generator-kotest-extensions`: `rdgArb`, `rdgReplayObjectArb` and range `Arb`s that replay from the Kotest seed, and `checkAllWithRecipe`, which adds the configuration's recipe to a failure |
| `examples/` | Standalone Gradle, Maven and Android consumers of the published modules |
| `docs/` | Release and development documentation |

## Current status

- No version is released yet; the first release will be `0.1.0`. Until then the API and seeded output may change;
  current repository development line: `0.1.0-SNAPSHOT`.
- Every published module runs on Java 17 or later and is compiled for Kotlin 2.2; building the repository needs JDK
  21 or later.
- Until random-data-generator-core is on Maven Central, the modules build against the core commit that
  `coreRevision` in [gradle.properties](gradle.properties) names: `scripts/install_core.sh` builds that commit and
  installs it to Maven local as `coreVersion`. Two examples also use the java modules at `javaRevision`, which
  `scripts/install_java.sh` installs the same way.
- CI runs the tests on Java 17, Java 21 and Java 25.
- Local quality checks are standardized through `./scripts/pre_commit_check.sh`.
- Will be published to Maven Central under `io.github.frikit`. See [`docs/release-runbook.md`](docs/release-runbook.md)
  for the release process.

## Install

Module coordinates (group `io.github.frikit`):

| Artifact | Java module name |
|:---|:---|
| `io.github.frikit:random-data-generator-kotlin-dsl` | `io.github.frikit.rdg.kotlin.dsl` (automatic module) |
| `io.github.frikit:random-data-generator-kotest-extensions` | `io.github.frikit.rdg.kotest` (automatic module) |

Each module brings `random-data-generator-core` through its API dependency; from 1.0.0 the 1.x line of these modules
depends on core 1.x. The Kotest module also brings `kotest-property` at the Kotest version it is built and tested
with; keep your other Kotest modules on that version. The coordinates below are those of the coming first release.

```kotlin
dependencies {
    testImplementation("io.github.frikit:random-data-generator-kotlin-dsl:0.1.0")
    testImplementation("io.github.frikit:random-data-generator-kotest-extensions:0.1.0")
}
```

```xml
<dependency>
  <groupId>io.github.frikit</groupId>
  <artifactId>random-data-generator-kotlin-dsl</artifactId>
  <version>0.1.0</version>
  <scope>test</scope>
</dependency>
```

No bill of materials covers these modules, so declare each module's version.

## Kotlin DSL

```kotlin
import io.github.frikit.rdg.dsl.rdg
import io.github.frikit.rdg.dsl.rdgList

data class User(val name: String, val email: String, val age: Int)

val user = rdg<User> {
    config { seed(42L) }
    rule(User::name) { "Ada" }
}
val users = rdgList<User>(10) { config { seed(42L) } }
```

Without `seed(...)` every run gives other values. A rule for a property reference is typed by the property, so
`rule(User::age) { "text" }` does not compile, and a rule's lambda can draw from `random`, its own source that
follows the seed: `rule(User::age) { random.nextInt(18, 65) }`. `ruleForType<T> { }` gives every value of a type,
`exclude` leaves a property out, and `rdgGenerator<T> { }` returns a reusable generator. `rdgConfig { }` builds a
`GeneratorConfig` with the same settings, and `config(base)` starts from a `GeneratorConfig` built elsewhere.

A value that is relative to the present, such as a `birthDate` or a `createdAt`, follows the clock as well as the
seed. Fix the clock to get the same values on any day and in any time zone:

```kotlin
val user = rdg<User> {
    config {
        seed(42L)
        clock(Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC))
    }
}
```

With the module on the classpath, core's object generation builds a Kotlin class through its primary constructor,
keeps parameter defaults, boxes `@JvmInline` value classes through their constructor, so their `init` block runs, and
generates a sealed type as one of its subclasses.

## Kotest

```kotlin
import io.github.frikit.rdg.generator.GeneratorConfig
import io.github.frikit.rdg.generator.user.EmailGenerator
import io.github.frikit.rdg.kotest.checkAllWithRecipe
import io.github.frikit.rdg.kotest.rdgArb
import io.kotest.matchers.string.shouldContain

// In a Kotest test, which runs suspending code:
val config = GeneratorConfig.builder().seed(42L).build()

checkAllWithRecipe(config, { session -> rdgArb(session) { sample -> EmailGenerator(sample) } }) { email ->
    email shouldContain "@"
}
```

Each sample gets its own configuration, seeded from the configuration's seed and Kotest's random source, so the
Kotest seed that a failure prints replays it. That holds for what the library draws: the generator of an override
is the same object in every sample, so one that keeps state, such as a counter, replays only when the test builds
it again in the state it started from. `checkAllWithRecipe` adds the configuration's recipe to the failure
message, also when a generator throws while a sample is drawn, which Kotest alone reports without its seed. It
takes Kotest's `PropTestConfig` and runs the property in Kotest's `PropertyContext`, as `checkAll` does, so
`collect` and `classify` work in it and `PropTestConfig(seed = …)` replays a failure. `rdgReplayObjectArb<T>()` samples objects, and `rdgIntArb`, `rdgLongArb`, `rdgDoubleArb` and `rdgPickArb`
shrink within their range.

`rdgReplayObjectArb<T>()` gives what core's object generation gives, which differs from `rdg<T>()` in two ways:

- A data class or another immutable Kotlin class is built by the construction adapter in
  `random-data-generator-kotlin-dsl`. The Kotest module does not bring that module, so add both to sample such a
  class.
- With the default configuration a property keeps the value that its class initializes it with, so
  `var name: String = ""` stays `""`. Pass a configuration built with `objectOverrideDefaultInitialization(true)` to
  generate such properties, as the DSL does.

## Build and verify locally

Ensure `java -version` reports Java 21+ before running the local checks.

```bash
./scripts/install_core.sh          # core at coreRevision, into Maven local
./scripts/pre_commit_check.sh      # the full gate; it runs install_core.sh too
./scripts/verify_examples_local.sh # the consumer examples against the locally published modules
```

`install_core.sh` builds core from the sibling checkout `../random-data-generator-core` when it has the commit, and
from GitHub otherwise; it never changes that checkout. `pre_commit_check.sh` runs formatting, Markdown, link and
documentation-fact checks, compilation, module boundaries, the public API check and its self-test, release SBOM
validation, tests and the coverage floor of each module. `verify_examples_local.sh` needs Maven, installs the java modules with
`install_java.sh`, and runs the Android example when `ANDROID_HOME` names an Android SDK. See
[CONTRIBUTING.md](CONTRIBUTING.md) and [AGENTS.md](AGENTS.md).

## Versioning

These modules version on their own. The first release is 0.1.0: before 1.0.0 a minor release, such as 0.2.0, may
break public API and change seeded output, and the changelog lists each such change; a patch release, such as 0.1.1,
only fixes bugs. From 1.0.0 they follow Semantic Versioning: only a major release removes or breaks public API, and
minor and patch releases keep seeded output the same unless a fix restores a documented contract.
[VERSIONING.md](VERSIONING.md) defines the public API and the platform requirements; check the
[changelog](CHANGELOG.md) before upgrading.

## Getting help

- [GitHub Issues](https://github.com/frikit/random-data-generator-kotlin/issues) for bug reports and feature
  requests in these modules; [core's issues](https://github.com/frikit/random-data-generator-core/issues) for
  generators and object generation

## License

[MIT](LICENSE)
