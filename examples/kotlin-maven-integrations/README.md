# Kotlin Maven Integration Modules Example

Uses `io.github.frikit:random-data-generator-kotlin-dsl` and `random-data-generator-kotest-extensions` at
`0.2.0-SNAPSHOT`, `random-data-generator-core` at the repository's `coreVersion`, and the java modules at its
`javaVersion`, by default for repo-local verification.

This example verifies that the published modules are consumable together from a clean Kotlin Maven build:

- `io.github.frikit:random-data-generator-kotest-extensions` — a `rdgArb` Kotest arbitrary
- `io.github.frikit:random-data-generator-kotlin-dsl` — `rdg` and `rdgList` with rules; a rule for one property
  that leaves the other seeded properties as they were; a clock snapshot whose recipe gives the same clock back; and,
  in `SealedAndValueClassExampleTest`, a sealed class generated as one of its subclasses and a `@JvmInline` value
  class, whose `init` block checks the email address generated for it
- `io.github.frikit:random-data-generator-spring-boot-starter`, from random-data-generator-java — Spring Boot
  auto-configuration from Kotlin, and `rdg.*` properties (seed, locale, clock and its zone, object depth, collection
  sizes, and a safety policy) bound into the `GeneratorConfig`
- `io.github.frikit:random-data-generator-jackson`, from random-data-generator-java — on Jackson 3
  (`tools.jackson`), a mapper built with `RdgJackson.configure(JsonMapper.builder())` writes a `Schema` as JSON
  Schema and a generated row, whose `java.time` order date is ISO-8601 text

## Run

From the repository root, `./scripts/verify_examples_local.sh` installs core and the java modules when
`coreVersion` or `javaVersion` names a development build, publishes the modules of this repository to Maven local, and runs this example with the right versions. To run it on its own after
that:

```bash
cd examples/kotlin-maven-integrations
mvn -q test
```

To use other versions:

```bash
mvn -q -Drdg.version=<version> -Drdg.core.version=<core version> -Drdg.java.version=<java version> test
```
