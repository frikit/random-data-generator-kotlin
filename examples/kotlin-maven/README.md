# Kotlin + Maven Example (Test-based)

Uses `io.github.frikit:random-data-generator-core` at the repository's `coreVersion` by default for repo-local
verification.

Use the embedded default only for repo-local Maven-local checks. For published versions, pass the target version
explicitly.

## What it shows

This example uses `random-data-generator-core` alone, without either module of this repository, so it shows what a
Kotlin build gets from core and where it needs the Kotlin DSL.

- `KotlinMavenUsageTest`: the `Generators` factories from Kotlin, and the failure that names
  `random-data-generator-kotlin-dsl` when core alone is asked to build an immutable data class.
- `FixtureDiagnosticsExampleTest`: `ObjectFaker.strict()`, on a mutable Kotlin class, rejects a rule as unused
  because the `GeneratorConfig` excludes its field, with a `FixtureRuleException` whose report names the rule and its
  path, never a value.

The Kotlin DSL builds data classes, sealed classes and `@JvmInline` value classes: see `kotlin-gradle` and
`kotlin-maven-integrations`.

## Run

From the repository root, `./scripts/verify_examples_local.sh` runs this example with the right version, after it
installs core to Maven local if `coreVersion` names a development build. To run it on its own after that:

```bash
cd examples/kotlin-maven
mvn -q test
```

To use another core version:

```bash
mvn -q -Drdg.core.version=<core version> test
```
