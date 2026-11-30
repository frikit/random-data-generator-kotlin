# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/).

## [Unreleased]

### Changed

- The modules build against random-data-generator-core at commit `0b86bdf1b4c6` (`1.0.0-dev.0b86bdf1b4c6`), and the
  examples against random-data-generator-java at `fc95dd11849c`, which pins the same core. The new core changes
  generated objects before 1.0.0: a `LocalDate`, `Year` or `YearMonth` under `@Past`, `@Future` and their
  `OrPresent` forms spreads over ten years, a bounded `BigDecimal` keeps the scale of its bounds, and emails and
  company domains derived from names are romanized. Values that `rdg<T>()` and the Kotest arbitraries generate for
  such fields change for the same seed; the
  [core changelog](https://github.com/frikit/random-data-generator-core/blob/main/CHANGELOG.md) lists them.
- random-data-generator-kotlin starts from the kRandom 4.1.0 Kotlin modules (`io.github.frikit:krandom-kotlin-dsl`
  and `krandom-kotest-extensions`), whose history is in the
  [kRandom changelog](https://github.com/frikit/krandom/blob/main/CHANGELOG.md). They are published as
  `io.github.frikit:random-data-generator-kotlin-dsl` and `random-data-generator-kotest-extensions`, and build on
  `io.github.frikit:random-data-generator-core`, whose changes are in the
  [core changelog](https://github.com/frikit/random-data-generator-core/blob/main/CHANGELOG.md).
- Renamed packages and automatic modules: `io.github.frikit.krandom.dsl` and `.kotest` are
  `io.github.frikit.rdg.dsl` and `.kotest`; the automatic module names are `io.github.frikit.rdg.kotlin.dsl` and
  `io.github.frikit.rdg.kotest`.
- Renamed the DSL: `krandom<T>()`, `krandomList`, `krandomGenerator` and `krandomConfig` are `rdg<T>()`, `rdgList`,
  `rdgGenerator` and `rdgConfig`; `KrandomBuilder` and `KrandomDslMarker` are `RdgBuilder` and `RdgDslMarker`; the
  file facade `KrandomDslKt`, which Java callers name, is `RdgDslKt`. `ConfigScope` keeps its name. Core's facade
  `Krandom` is `RandomDataGenerator`.
- Renamed the Kotest extensions: `krandomArb`, `krandomReplayObjectArb`, `krandomIntArb`, `krandomLongArb`,
  `krandomDoubleArb`, `krandomPickArb` and `krandomKotestRecipe` are `rdgArb`, `rdgReplayObjectArb`, `rdgIntArb`,
  `rdgLongArb`, `rdgDoubleArb`, `rdgPickArb` and `rdgKotestRecipe`, and the file facade `KrandomArbKt` is `RdgArbKt`.
  `checkAllWithRecipe` keeps its name; the header it adds to a failure starts with `random-data-generator recipe`
  instead of `kRandom recipe`.
- The recipe that `rdgKotestRecipe` and `checkAllWithRecipe` give is core's format, `rdg-recipe`. Core rejects a kRandom
  recipe (format `krandom-recipe`) with a message that says it replays only with the kRandom release that wrote it.
- The construction adapter for Kotlin classes registers itself for core's renamed `ObjectConstructionAdapter`
  service, and reads core's generation annotations, such as `@Fake`, from the package
  `io.github.frikit.rdg.generator.object`.
- No bill of materials covers these modules: kRandom's `krandom-bom` listed them, and `random-data-generator-bom`
  lists only core, so declare each module's version.
- Each Kotest sample's seed is derived as in kRandom 4.1.0, and core keeps the values of its generators, so
  `rdgIntArb`, `rdgLongArb`, `rdgDoubleArb`, `rdgPickArb` and an `rdgArb` over a generator take their kRandom 4.1.0
  samples for the same Kotest seed and configuration. Generated objects, from `rdg<T>()`, `rdgList`, `rdgGenerator`
  and `rdgReplayObjectArb`, follow core, whose changelog lists where they differ.

### Removed

- **Breaking, before 1.0.0:** the `ConfigScope` functions `advancingConvenienceStreams`, `strictMathGaussian`,
  `objectReseedBuiltInRandomizers` and `germanStreetLayout`, because core removed the settings they set: their `true`
  default is the only behaviour.
- **Breaking, before 1.0.0:** the `ConfigScope` function `objectFieldStreamPolicy`, because core removed
  `ObjectFieldStreamPolicy`: every seeded object generation now derives each member's stream from the seed and the
  member's name, as `INDEPENDENT` did.

[Unreleased]: https://github.com/frikit/random-data-generator-kotlin/commits/main
