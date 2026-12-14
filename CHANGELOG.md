# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/).

## [Unreleased]

## [0.2.0] - 2026-12-14

### Changed

- Nothing a user can notice: the public API, the seeded output and the published jars' code are the same as in
  0.1.0. Only the build checks and the documentation changed.
- The modules build against random-data-generator-core 0.2.0 (`io.github.frikit:random-data-generator-core:0.2.0`)
  from Maven Central, whose public API and seeded output are the same as in 0.1.0, and the examples use
  random-data-generator-java 0.2.0, which builds on the same core.

## [0.1.0] - 2026-12-11

### Added

- `scripts/verify_api_compatibility_check.sh` tests the public API check, as core's does: it records the Kotlin ABI
  dumps as a throwaway baseline and checks that an unchanged API passes, that a removed class and a removed member
  fail, and that only the listed breaks of a `0.N.0` or major development line are accepted. The full pre-commit gate
  runs it.
- `ConfigScope.clock(clock)` sets the configuration's clock. A seeded `rdg<T>()` gave a property named `birthDate`,
  `createdAt` or `updatedAt`, or one under `@Past` or `@Future`, other values on another day and in another default
  time zone, and the DSL had no way to prevent it. With a seed and a fixed clock the values no longer depend on the
  day or the zone. The default is unchanged: the system clock in the default time zone.
- `RdgBuilder.config(base) { … }` starts from a `GeneratorConfig` built elsewhere, for example by `rdgConfig`, by
  the Spring Boot starter or by `rdgArb` for a sample, and keeps every setting of it, those without a `ConfigScope`
  function included; the DSL still turns `objectOverrideDefaultInitialization` on. `rdgConfig(base) { … }` builds a
  configuration that starts from `base`.
- `RuleScope`, the receiver of every rule's lambda in the Kotlin DSL. Its `random` is the rule's own random source:
  with a seeded configuration the same seed gives a rule the same sequence of values, and a rule's draws change no
  other value, as in `rule(Person::age) { random.nextInt(18, 65) }`. Each rule draws from the configuration's child
  stream `kotlin-dsl.rule.field.<field name>` or `kotlin-dsl.rule.type.<class name>`.

### Changed

- The first release is 0.1.0, not 1.0.0: [VERSIONING.md](VERSIONING.md) describes what a 0.x release promises. Before
  1.0.0 a minor release, such as 0.2.0, may break public API and change seeded output, and a patch release only
  fixes bugs.
- **Breaking, before 1.0.0:** the lambda of `RdgBuilder.rule` and `ruleForType` has a `RuleScope` receiver:
  `rule(property: KProperty1<T, V>, generator: RuleScope<V>.() -> V)`,
  `rule(fieldName: String, generator: RuleScope<*>.() -> V)` and
  `ruleForType(clazz: Class<V>, generator: RuleScope<V>.() -> V)`, with its reified form. A rule written as a lambda,
  such as `rule(Person::name) { "Ada" }`, compiles as before; a function reference or a stored `() -> V` must become
  a lambda, and code compiled against the earlier signatures must be compiled again. A rule's lambda can no longer
  call the functions of the enclosing builder without naming it.
- **Breaking for compiled callers, before 1.0.0:** `rdg<T>()`, `rdgList` and `rdgGenerator` are inlined into their
  callers, whose compiled code named the constructor of `RdgBuilder`, its `build()` with core's `ObjectGenerator` as
  the return type, and `ObjectGenerator.generate()`. It now names two functions of this module, which take the
  caller's type with its type arguments and return core's `Generator`, so a later change behind them needs no new
  build of the caller. Code compiled against the earlier form must be compiled again; source code is unchanged.
- **Breaking, before 1.0.0:** both overloads of `checkAllWithRecipe` take Kotest's property,
  `suspend PropertyContext.(A) -> Unit`, in place of `suspend (A) -> Unit`, and return the `PropertyContext`, as
  Kotest's `checkAll` does; the overload that takes an `Arb` gains `propTestConfig: PropTestConfig =
  PropTestConfig()`, which the other had. So `collect` and `classify` resolve in the property, and the seed that a
  failure printed replays through either overload. A call with a lambda, such as
  `checkAllWithRecipe(config, arb) { value -> … }`, compiles as before; a function reference or a stored
  `suspend (A) -> Unit` must become a lambda, a function that returned the call's `Unit` as an expression body
  needs a block body, and code compiled against the earlier signatures must be compiled again.
- A failure that is not a failed assertion, which `checkAllWithRecipe` let pass as it was, is now an
  `AssertionError` with that exception as its cause; see "Fixed".
- **Breaking for compiled callers, before 1.0.0:** `rdgReplayObjectArb` is inlined into its callers, whose compiled
  code named core's `ObjectGenerator` constructor, the internal `forKotestSample` and Kotest's `arbitrary` builder.
  It now names one function of this module, which takes the caller's type with its type arguments. Code compiled
  against the earlier form must be compiled again; source code is unchanged.
- A rule for a property reference is typed by the property. `rule(Person::age) { "text" }`, `rule(Person::name) {
  null }` for a property that is not nullable, and a list of the wrong element type compiled before and failed when
  an object was generated, or put the wrong element into the collection; they no longer compile.

- The modules build against random-data-generator-core 0.1.0 (`io.github.frikit:random-data-generator-core:0.1.0`)
  from Maven Central, and the examples use random-data-generator-java 0.1.0, which builds on the same core. The new
  core changes generated objects before 1.0.0, and the
  [core changelog](https://github.com/frikit/random-data-generator-core/blob/main/CHANGELOG.md) lists each change.
  What a user of these modules notices:
  - Every value that a seed gives changes, in `rdg<T>()`, `rdgList` and every Kotest `Arb`, because core finalizes
    each derived seed. A seed still gives the same values on every run.
  - A recipe that `rdgKotestRecipe` and `checkAllWithRecipe` print is in core's format `rdg-recipe/v4`.
  - A `List`, `Map` or `Set` member that core generates is an `ArrayList`, a `LinkedHashMap` or a `LinkedHashSet`
    that can change, where a `List` and a `Map` were unmodifiable.
  - A class that holds itself, such as `data class Node(val children: List<Node>)`, gets an empty collection where
    the type repeats, where core gave a `null` element. A reference to a type that is already being built is
    `null`: where the Kotlin parameter is not nullable, as in `data class Next(val next: Next)`, generation fails
    with "Kotlin non-null constructor parameter 'next' of … resolved to null".
  - With `objectNullProbability` above zero, a member with a semantic name, such as `street`, `city` or `email`,
    can be `null` too, as one of any other name already could, where Kotlin declares it nullable. A member that
    Kotlin declares non-null gets a value; see "Fixed".
  - A `LocalDate`, `Year` or `YearMonth` under `@Past`, `@Future` and their `OrPresent` forms spreads over ten
    years, a bounded `BigDecimal` keeps the scale of its bounds, and emails and company domains derived from names
    are romanized.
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

### Fixed

- `objectNullProbability` no longer leaves `null` in a member that Kotlin declares non-null. With the probability
  above zero, such a constructor parameter failed: with "Kotlin non-null constructor parameter '…' of … resolved
  to null" where the construction adapter builds the class, and with "Could not construct type", caused by
  Kotlin's "Parameter specified as non-null is null", where core calls the constructor of a class with only `var`
  parameters, such as `class Address(var street: String)`. Such a `var` that core fills as a
  field, also one that a superclass declares, held `null` without a failure. The construction adapter now tells
  core which members Kotlin declares non-null, through core's `ObjectConstructionAdapter.requiresValue`, and each
  of them gets a value. A member declared `T?`, the value inside a value class over a nullable type, such as
  `value class Note(val text: String?)`, a property whose type comes from Java, and a member of a Java class can
  still be `null`. So can a type parameter without a bound that rules `null` out: as a constructor parameter it
  still fails when the probability draws `null`. A rule that gives `null`, a cycle and the depth limit still give
  `null`, which a non-null constructor parameter rejects as before. **Changes seeded output, before 1.0.0, only with `objectNullProbability` above zero:** the probability
  is still drawn for such a member, and only a member that the draw left `null` now gets a value. With a seed,
  every other member keeps its value, since each member draws from a stream of its own; with a caller's own
  `Random` and no seed, the members generated after it take other values too. At probability zero, the default,
  nothing changes.
- A rule by name whose value is of another type than its field, such as `rule("age") { "text" }`, fails with "The
  rule for 'age' of … gave a java.lang.String, but the property holds a java.lang.Integer" instead of an
  `argument type mismatch` three causes deep. The value is compared with the class that the JVM constructor or
  field takes, so an `Array<Any?>` passes for a parameter declared `Array<in String>`.
- A rule by name that gives `null` for a Kotlin property that is not nullable and that core fills as a field, such
  as `rule("text") { null }` for `var text: String = ""`, put the `null` into the object, where reading `text`
  failed later. It now fails when the object is generated, with "The rule for 'text' of … gave null, but the
  property is not nullable". A property of a type parameter is not nullable where a bound of the parameter is
  not, as with `T : Any`, or where it is declared `T & Any`. A nullable property, a Java field, and a property whose type comes from Java or is a
  type parameter without such a bound still take `null`.
- A rule that gives a value class to a property that is filled after construction, such as
  `rule(Account::id) { UserId("a-1") }` for `var id: UserId`, failed with "Could not set field"; the DSL now passes
  the value that the value class wraps. It unwraps the value class that the property declares, also one that
  wraps `Any` or `null`, and no other: a value class of another type fails as a value of another type does.
- A rule for a `val` that a Kotlin class initializes in its body, such as `val total = qty * price`, was accepted
  and never applied. It now fails when the generator is built, as a rule for a computed or delegated property does.
- `exclude` of a constructor parameter that is required and not nullable is not rejected when the generator is
  built. It fails, as before, when an object is generated through that constructor, with "Excluded Kotlin
  constructor parameter 'name' of … is required and not nullable". Only there is it known that the constructor
  runs: an `object` of a sealed class, a `@JvmRecord` class, whose excluded primitive component gets its default,
  and a type that a rule supplies are not built through it.
- `ruleForType<Int> { … }` followed by `ruleForType(Int::class.javaPrimitiveType!!) { … }` is a duplicate type rule,
  as two rules for one form are; before, the second replaced the first.
- A class with only `var` properties and a default on some of its constructor parameters, such as
  `data class Draft(var id: Int, var label: String = "new")`, failed with "Could not construct type". It is built
  through its primary constructor, and `label` keeps its default unless a rule names it, as in a class with a `val`.
  With `constructionPolicy(UNSAFE_CONSTRUCTOR_BYPASS)` core built such a class without calling a constructor and
  generated every property. The construction adapter cannot see the policy, so the class is built through its
  primary constructor there too: `label` keeps its default, the other values change for the same seed, and
  `exclude` of a required parameter that is not nullable fails when an object is generated.
- A value class whose parameter has a default, such as `value class Code(val text: String = "none")`, failed with
  "This callable does not support a default call" when it was generated itself, as in `rdg<Code>()`, or as an
  element of a collection. It keeps its default there, and its `init` block runs, also where a secondary
  constructor has a default too and where the value class is private.
- A rule that gives a private value class for a property that core fills as a field failed with
  `IllegalAccessException`; the DSL now takes the wrapped value out of it as it does for a public one.
- A value class as a constructor parameter lost constraints of the property it wraps: with `@param:NotBlank
  @field:Size(min = 3, max = 3) val text: String` only the parameter's constraint counted, and a constraint on the
  getter (`@get:Size`) never did, while the same value class generated itself met them all. The constraints of the
  parameter, the field and the getter now count together. The values of such a property change for the same seed.
- A constructor parameter declared `MutableList` or `MutableMap`, also inside another collection or an array,
  behind a type alias or as the property of a value class, also a generic one, received a list
  or a map that cannot change, so the first `add` or `put` threw `UnsupportedOperationException`. A class that the
  construction adapter builds, which is one with a `val`, a default parameter or a value-class parameter, now gets
  an `ArrayList`, a `LinkedHashSet` or a `LinkedHashMap` with the same elements in the same order; the values of a
  seed do not change. A collection that a rule gives, for the parameter or as an element, is passed as the rule
  gave it. A `SortedMap` whose values are mutable collections stays a sorted map with its comparator. A parameter
  declared as a collection class that the copy is not, such as `LinkedList<MutableList<String>>`, keeps what core
  gave, with the lists inside it as they were. A property that core fills as a field, such as
  `var tags = mutableListOf<String>()` in a class body or any property of a class with only `var` properties and no
  default, holds what core gives, which the pinned core makes an `ArrayList`, a `LinkedHashMap` or a
  `LinkedHashSet` for every `List`, `Map` and `Set`. With that core the copy adds no mutability, and one difference
  remains: where a read-only collection holds mutable ones, such as `List<MutableList<Int>>`, the outer copy is
  read-only, while a `List<String>` that core gives can change.
- A root type that object generation cannot fill by itself fails with the reason. `rdg<Box<String>>()` failed with
  "Unsupported type at 'Box.value' (declared type T, depth 0)", and `rdg<String>()` with the advice to open
  `java.lang`; the failure now adds that the root is read as the class `Box` without its type arguments, or that a
  `String`, a number, a collection, an array or an enum is not a class with properties to fill, and what to do. The
  type arguments of a generic root still do not reach object generation, which core's `ObjectGenerator` takes no
  type arguments for: register a rule for each member whose type is a type parameter, or generate a class that
  holds the generic type as a property. A root that a rule makes work, such as
  `rdg<String> { ruleForType<String> { "x" } }`, works as before.
- `rdgArb` and `rdgReplayObjectArb` sample a configuration with an `objectOverride`, an `objectExclude…` or an
  `objectSubtype`. Every sample asked core for the configuration's portable recipe only to read its seed, and core
  has no recipe for such a configuration, so the first sample failed with "Kotest integration requires a portable
  seed-owned GeneratorConfig". The sample's seed is now derived from the configuration's seed itself, which is the
  same number, so no sample changes, and a sample no longer builds a recipe or reads the clock for it.
  `rdgKotestRecipe` still needs the recipe and says what it cannot carry.
- `rdgArb` and `rdgReplayObjectArb` reject a configuration with a caller-owned, secure or factory-backed random
  source when the `Arb` is created, as their KDoc said, instead of on the first sample. They read the
  configuration's source themselves, so the rejection does not depend on core refusing a seed on top of another
  source; the message no longer names a custom registry, which was never rejected. `rdgDoubleArb` rejects a
  range whose width is not finite, such as `rdgDoubleArb(0.0, Double.POSITIVE_INFINITY)`, when the `Arb` is
  created; it failed on the first sample with "bound must be greater than origin".
- `checkAllWithRecipe` reports a generator that throws while a sample is drawn. Kotest lets such an exception pass
  without its seed, and the helper added the recipe only to an `AssertionError`, so the failure had neither. It is
  now rethrown as an `AssertionError` whose message names the exception, "Repeat this test by using seed …" with
  the seed of Kotest's random source, and the recipe. An `AssertionError` that a generator throws is reported the
  same way, since it has no seed report of Kotest's either. A cancellation that a generator throws while a sample
  is drawn is rethrown as it is; one inside the property is reported by Kotest as a failed property, as in
  `checkAll`, and gets the recipe like any other.
- `checkAllWithRecipe` no longer needs a recipe to run. With a configuration that has none, such as one with an
  override, the overload that takes a factory failed before sampling, and the overload that takes an `Arb` replaced
  the property's failure with an `IllegalArgumentException` about the recipe. Both now run the property and report
  its failure with "none:" and the reason in the recipe's place. The overload that takes a factory still rejects a
  random source that a seed cannot replace before sampling.
- `rdgIntArb` and `rdgLongArb` shrink in a range that lies below zero. Kotest's shrinkers propose values toward
  zero, which are outside such a range, so `rdgIntArb(-100, -90)` reported whatever value failed first, such as
  `-97`, although `-91` failed too. The shrinker now also proposes the endpoint nearest zero and the five values
  next to the failing one on that side, so the same property reports `-91`. Samples do not change, and ranges that
  reach zero or lie above it shrink as before.
- `rdgReplayObjectArb` says why a root type fails that object generation cannot fill by itself, as `rdg<T>()` does:
  a generic root is read without its type arguments, and a `String`, a number, a collection, an array or an enum is
  not a class with properties.
- The KDoc of `rdgArb` and `rdgReplayObjectArb` and the README say that the Kotest seed replays what the library
  draws: the generator of an override is the same object in every sample and is not reset, so one that keeps
  state replays only when the test builds it again in the state it started from.
- The KDoc of `rdgReplayObjectArb` and the README say what the `Arb` needs and does, which they did not: an
  immutable Kotlin class is sampled only with `random-data-generator-kotlin-dsl` on the classpath too, which the
  Kotest module does not bring, and the default configuration keeps a property's initializer, so
  `var name: String = ""` stays `""` unless the configuration sets `objectOverrideDefaultInitialization(true)`.
  Neither behaviour changes.
- A `null` in a collection, an array or a map whose Kotlin element type is not nullable no longer reaches the
  constructor; generation fails with "Kotlin non-null element 'Node.children[0]' of … resolved to null", as it
  already did for a parameter that is not nullable. An earlier core gave `null` where a type refers to itself, so
  `data class Node(val children: List<Node>)` was generated with `children = [null]`, which failed later, far from
  its cause; the pinned core gives an empty collection there instead. The check is for what generation produced. What a rule gives, for the parameter or as a type rule for
  a collection inside it, or what the generator of a `@Randomizer` gives, is the caller's own object: it reaches the constructor as the rule gave it, and is not
  read, copied or checked. In what generation produced, the check reads a collection, a map or an array whose
  declared type is an array or a type of `java.util`, which Kotlin's `List`, `Set` and `Map` are, and skips a
  type argument that is projected `in`, whose elements may be `null`.
- An `object` or a companion object that a private class declares, such as a private `data object` of a sealed
  class, failed with "Could not construct type"; generation returns its instance.
- A class with a `val` and only secondary constructors failed with the advice to add
  `random-data-generator-kotlin-dsl`, the module that gave the message. It now fails with "has a val and no primary
  constructor to build it through; register a type rule for it".

[Unreleased]: https://github.com/frikit/random-data-generator-kotlin/compare/v0.2.0...HEAD
[0.2.0]: https://github.com/frikit/random-data-generator-kotlin/compare/v0.1.0...v0.2.0
[0.1.0]: https://github.com/frikit/random-data-generator-kotlin/releases/tag/v0.1.0
