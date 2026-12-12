# Kotlin + Gradle Example (Test-based)

Uses `io.github.frikit:random-data-generator-kotlin-dsl` and `random-data-generator-kotest-extensions` at
`0.2.0-SNAPSHOT`, and `random-data-generator-core` at the repository's `coreVersion`, by default for repo-local
verification.

Use the embedded defaults only for repo-local Maven-local checks. For published versions, pass the target versions
explicitly.

## What it shows

- `KotlinGradleUsageTest`: the `Generators` factories of core from Kotlin, a `rdgArb` Kotest arbitrary from
  `random-data-generator-kotest-extensions`, and the `random-data-generator-kotlin-dsl` builders `rdg` and `rdgList`
  with rules, for a mutable class and for an immutable data class, whose parameter default is kept.
- `SealedAndValueClassExampleTest`: the Kotlin DSL generates a sealed class as one of its subclasses, a
  `data object` among them, and a `@JvmInline` value class, whose `init` block checks the email address generated
  for it from the parameter's name.
- `GenerationReportExampleTest`: `config { generationReportListener { ... } }` in the DSL receives an entry for each
  generated property, and the test asserts on an entry's path, step, generator and matched rule, never on a value.

## Run

From the repository root, `./scripts/verify_examples_local.sh` publishes the modules to Maven local, after it
installs core if `coreVersion` names a development build, and runs this example with the right versions. To run it on its own after that:

```bash
cd examples/kotlin-gradle
./gradlew test
```

To use other versions:

```bash
./gradlew -PrdgVersion=<version> -PrdgCoreVersion=<core version> test
```

`-PrdgRepository=central` resolves only from Maven Central, as `scripts/verify_examples_central.sh` does.
