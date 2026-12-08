# Determinism and compatibility

These modules make two promises that a change can break without a single test failing in the place you edited:
**the same seed and configuration give the same values**, and **public API stays compatible**. The values
themselves come from random-data-generator-core; what these modules own is the configuration they hand to core, the
seed of each Kotest sample, and how a Kotlin class is constructed. This guide says what each promise covers here,
how changes break it by accident, and what to do when a change is meant to alter it. The user-facing policy is
[VERSIONING.md](../../VERSIONING.md); this guide is how to keep it.

## What is promised

- **Seeded output.** With the same core, the same seed, `ConfigScope` settings and rules give `rdg<T>()`,
  `rdgList` and `rdgGenerator` the same values, and the same Kotest seed and configuration give every `Arb` of
  kotest-extensions the same samples. The clock is one of those settings: a value that is relative to the present
  repeats on another day or in another time zone only with a fixed clock, which `ConfigScope.clock` sets;
  `ClockAndBaseConfigTest` pins such values. A minor or patch release of these modules keeps that, so a seeded test changes
  values only when it moves to a core release that changes them. Before 1.0.0 only a patch release keeps them; a
  minor release such as 0.2.0 may change them. Core's own promise is in its
  [determinism guide](https://github.com/frikit/random-data-generator-core/blob/main/docs/development/determinism-and-compatibility.md).
- **Replay.** The recipe that `rdgKotestRecipe` returns and `checkAllWithRecipe` prints is core's recipe format; with
  the Kotest seed of the failure it replays the failing samples. The format and its compatibility belong to core.
- **Public API.** The public declarations of `io.github.frikit.rdg.dsl` and `io.github.frikit.rdg.kotest`, including
  the facade classes `RdgDslKt` and `RdgArbKt` that Java callers name and the `@PublishedApi` members that inline
  functions call, and the automatic module names of the two jars. A minor or patch release only adds; removals and
  incompatible changes wait for a major release, after a deprecation in a minor release that names the replacement.
  Before 1.0.0 a patch release keeps the API, and a minor release such as 0.2.0 may remove or change it, each change
  listed in the changelog.

## How the DSL builds its configuration

`RdgBuilder` starts from `GeneratorConfig.builder().objectOverrideDefaultInitialization(true)`. The calls in the
caller's `config { }` blocks go to that builder in the order they are made. `config(base)` replaces the builder
with `base.toBuilder().objectOverrideDefaultInitialization(true)`, so the settings made before it are gone and
those of its block and of later `config { }` blocks follow the base's. `build()` then adds each field rule with
`objectOverride(owner, name, generator)`, each exclusion with `objectExclude`, and each type rule with
`objectOverride(type, generator)`, once more for the primitive or wrapper counterpart, and creates
`ObjectGenerator(type, config)`. Without `seed(...)` the configuration is unseeded, and each run gives other values.

A rule's lambda can draw from `RuleScope.random`. Each rule has one such source for each built generator, created
on first use as `config.forChildStream(name).createRandom()`, where `name` is `kotlin-dsl.rule.field.<field name>`
for a field rule and `kotlin-dsl.rule.type.<class name>` for a type rule. So a seed repeats the sequence of values
that a rule draws, and a rule's draws change no other value. A rule that does not touch `random` creates no source.

`KotlinPrimaryConstructorAdapter` decides, in `supports`, whether core builds a Kotlin class through its primary
constructor or fills it field by field, in `construct`, which parameters are generated and which keep their
defaults, and, in `requiresValue`, which members `objectNullProbability` may not leave `null`. Core asks it only
after the probability has drawn `null`, so its answer changes no other member's value under a seed. For a seeded configuration core derives each member's stream from the seed and the member's name, so a
rule for one member leaves the others' values alone.

## How the Kotest adapters seed a sample

Every sample of `rdgArb` and `rdgReplayObjectArb` draws one `Long` from Kotest's `RandomSource` and derives a child
seed with core's `GenerationRecipe.deriveChildSeed(parent, "kotest|source=<Kotest seed>|draw=<draw>")`. The parent
is the configuration's numeric seed, the derived one for a text seed, or `0` when the configuration is unseeded. The
sample's configuration is the caller's with that child seed, and no other setting takes part: a configuration with
an override takes the sample seeds of the same configuration without it, which `SampleConfigurationTest` checks. `rdgIntArb`, `rdgLongArb`, `rdgDoubleArb` and
`rdgPickArb` do the same with parent `0`, build a configuration that sets only that seed, and call core's
`IntGenerator`, `LongGenerator`, `DoubleGenerator` or `PickGenerator` with it.

## How seeded output changes by accident

Everything above decides values. The usual causes:

- **One more setting.** A builder call that `RdgBuilder` adds for everyone, or a `ConfigScope` function that sets
  more than its core counterpart, changes the values of every user who did not ask for it.
- **A different seed call.** Deriving a text seed by hand instead of passing it to `seed(String)`, or turning a
  numeric seed into a string, changes every value.
- **A different rule stream.** Another child stream name for `RuleScope.random`, or a source that is created anew
  for each object, changes the values of every rule that draws from it.
- **A different sample seed.** Another label for `deriveChildSeed`, another parent for an unseeded configuration, or
  one more or one fewer draw from Kotest's `RandomSource` per sample changes every sample.
- **A different construction.** A class that `supports` now claims or no longer claims, an optional parameter that
  is now generated or no longer generated, or another annotation source for a parameter changes that class's values.
  So does a member that `requiresValue` now marks or no longer marks, under an `objectNullProbability` above zero.
- **Another core.** Moving `coreRevision`, and later `coreVersion`, brings core's own changes. A value that moves
  then is core's change: check core's changelog, and treat a change it does not list as a finding for core.

## How to check that you changed nothing

1. **Before you edit,** find the tests that compare with core or replay. `RdgDslTest` checks that `rdg<T>()` and
   `ObjectGenerator` with the same seed and `objectOverrideDefaultInitialization(true)` give the same object.
   `IndependentStreamsDslTest` checks that a rule for one property leaves the other seeded properties as they were,
   and `RuleRandomSourceTest` pins the values that a seed gives a rule's own random source.
   `KotlinSealedTypeTest` and `KotlinValueClassTest` check that a seed repeats the same objects, and
   `KotlinGenerationReportTest` that a report listener changes no value. `RdgArbReplayTest` checks the configured
   seed, the seed-`0` stream of an unseeded configuration, replay from the recipe and from a pinned Kotest seed;
   `RdgShrinkingArbTest` replays each range `Arb` from the same Kotest seed, serially and in parallel.
2. **Those tests compare runs. Two pin literal values:** `SeededValuesPinTest` pins one object of each construction
   path of `rdg<T>()` (a data class, a value class, a sealed type and a class filled field by field), and
   `SeededSamplesPinTest` pins samples of every `Arb` for a fixed Kotest seed. If you touch how a seed or a
   construction is decided for a case they do not cover, add a pin first, on the unchanged code: record a few values
   for two or three seeds and assert them exactly. See it pass before you make the change; it then shows that the
   values held.
3. A pinned value that changes is a finding, not a test to update. Never edit an expected value to make a test pass
   unless the change is approved, as below. After a move of the pinned core, a pinned value that moved is core's
   change; update it when core's changelog lists the change.

## How to make an intended change

- **A new option** that users turn on explicitly, such as a new `ConfigScope` function for a core setting, leaves
  everyone else's configuration alone. Pin that the default output is unchanged and test the new one.
- **A new core setting** reaches DSL users only through `ConfigScope`. Give it a function that calls the core
  builder method of the same meaning and nothing else, so that existing configurations stay the same.
- **A change to existing output,** such as a new default in `RdgBuilder` or another sample seed, is a change for
  every user. Only a major release makes it, or before 1.0.0 a minor release such as 0.2.0, and the changelog lists
  the values it affects.

## Public API

`./gradlew checkApiCompatibility` (part of `check` and of the gate) compares each module's Kotlin ABI with the
release that `apiBaselineVersion` in `gradle.properties` names. Until the first release that property is empty and
the check only says so; `scripts/verify_api_compatibility_check.sh`, which the full gate runs, then shows that it
works, against a baseline dump it records for the run. The Kotlin Gradle plugin dumps the ABI of the current code, leaving out `internal`
declarations, and every class and member of the committed baseline `<module>/api/<module>-<apiBaselineVersion>.api`
must still be there with compatible modifiers. Additions pass; a removed or incompatibly changed declaration fails,
one line per declaration. A member may move to a supertype, become more visible, or lose `final` or `abstract`, and a
class may gain supertypes; a type that users can implement or extend must not gain an abstract member. The check does
not see everything:

- **Reified inline functions:** `rdg<T>()`, `rdgList`, `rdgGenerator`, the reified `RdgBuilder.ruleForType` and
  `rdgReplayObjectArb`. They compile to synthetic methods that the dump leaves out. The `@PublishedApi` members they
  call are checked, so compiled callers keep working, but a change to their own signatures shows only in the tests
  and examples that call them; review such changes by hand.
- **Kotlin source details** that a JVM signature does not carry: parameter names, nullability, default values,
  `vararg` versus an array, and type arguments. A change to one of these passes; review it by hand.
- **Names that are not declarations:** the text of `checkAllWithRecipe`'s failure message, the service file and the
  automatic module names, which `scripts/verify_module_boundaries.sh` checks only for presence and uniqueness.
- **Behaviour.** A function that keeps its signature but changes what it returns or throws is a change for users
  even though the check passes.

A compatible change that the check rejects, such as an abstract member added to a sealed type, which no user can
implement, is recorded with `./gradlew updateKotlinApiBaseline` in the same pull request and explained there, so
that review sees the baseline diff. Never record a break this way: the baseline dump is the released API.

### Removing or changing API

1. In a minor release, deprecate it with `@Deprecated("…", ReplaceWith("…"))` at the default `WARNING` level and
   KDoc that names the replacement, and list the deprecation in the changelog. `DeprecationLevel.ERROR` and `HIDDEN`
   stop existing callers from compiling, so they wait for a major release, or before 1.0.0 a minor release; the
   check reports `HIDDEN`, but not `ERROR`. Before 1.0.0 the deprecation is optional.
2. Remove it only in a major release, or before 1.0.0 in a minor release. While `developmentVersion` is a major
   `N.0.0-SNAPSHOT`, or a `0.N.0-SNAPSHOT` before 1.0.0, every break that the release plan names goes into
   `<module>/api/accepted-breaks-N.0.txt` or `<module>/api/accepted-breaks-0.N.txt`, exactly as the check prints it,
   in the same pull request. An unlisted break fails, and so does a listed break that no longer occurs. The
   [release runbook](../release-runbook.md#accepted-breaks) describes the files and how they are deleted after the
   release.
3. List the removal under `### Removed` in the changelog, with what users move to.

## Changelog

Every change a user can notice gets an entry under `## [Unreleased]` in `CHANGELOG.md`, in the section that fits
(`Added`, `Changed`, `Deprecated`, `Removed`, `Fixed`, `Security`). Write it for a user, not for a reviewer: what they
can now do or what changed for them, with the API names and, for output changes, the values. Read a few existing
entries first and match their style. A move of the pinned core that users can notice gets an entry too. Changes with
no effect on users (tests, build internals) need no entry, except dependency updates that reach users through the
published POMs, such as Kotest or `kotlin-stdlib`.
