# Architecture

A map of the code for contributors who are about to change it. It names the types that matter and where they live,
so you can find the closest existing example before you write anything. Paths are relative to the repository root.

## Modules

| Module | Artifact | Package | JPMS name |
| --- | --- | --- | --- |
| `kotlin-dsl` | `random-data-generator-kotlin-dsl` | `io.github.frikit.rdg.dsl` | `io.github.frikit.rdg.kotlin.dsl` |
| `kotest-extensions` | `random-data-generator-kotest-extensions` | `io.github.frikit.rdg.kotest` | `io.github.frikit.rdg.kotest` |

The published modules are listed in `publishedModules` in `gradle.properties`. That list drives publishing, SBOMs,
the API check, the coverage floors, the module-boundary check and `scripts/verify_examples_local.sh`, and the root
`build.gradle.kts` fails when `kotlinApiModules` or `coverageFloors` does not list exactly those modules. Adding a
published module needs the owner's approval.

No module has a `module-info.java`. Each jar is an automatic module whose `Automatic-Module-Name` is set in
`buildSrc/src/main/kotlin/rdg-publishing-conventions.gradle.kts`, which also holds the POM of each module. The DSL's
JPMS name differs from its package, so keep both as they are.

## How the modules are compiled

Both build files, `kotlin-dsl/build.gradle.kts` and `kotest-extensions/build.gradle.kts`, set the same options:

- **Java 17.** The compiler runs on the JDK 21 toolchain and writes bytecode for JVM target 17 against the Java 17
  API (`-Xjdk-release=17`). Android modules usually compile for JVM target 17, and they can inline this code only
  if it targets 17 too.
- **Kotlin 2.2.** The language and API version are 2.2, and `coreLibrariesVersion` makes the published
  `kotlin-stdlib` dependency, and the DSL's `kotlin-reflect`, 2.2.21, so the Kotlin 2.2 compiler that the Android
  Gradle plugin 9.5.3 brings can read the modules. The Kotlin Gradle plugin itself is newer; its version is `kotlin` in
  `gradle/libs.versions.toml`.
- **Explicit API.** `explicitApi()` makes every public declaration state its visibility and return type, so nothing
  becomes public API by default.

The tests run on the toolchain's Java 21 unless `-PtestJavaVersion` names another Java; the root
`build.gradle.kts` wires it to both modules' test tasks, and each test task logs the Java it runs on.

## How the modules use core

Both modules depend on `random-data-generator-core` through their `api` configuration, at `coreVersion` from
`gradle.properties`, so users receive core with them. They call only the packages that core's module descriptor
exports, never `io.github.frikit.rdg.internal`. What a module needs from core that core does not offer is a change
to core first.

Core has no Kotlin dependency. What object generation needs to know about Kotlin classes, it gets through its
`ObjectConstructionAdapter` service interface, which the DSL module implements.

The core jar comes from Maven Central. Only while `coreVersion` names a development build does it come from Maven
local: `scripts/install_core.sh` builds the commit that `coreRevision` names, and `settings.gradle.kts` refuses any
other jar. [Dependency reproducibility](dependency-reproducibility.md#moving-the-pinned-core) describes both.

## kotlin-dsl

`kotlin-dsl/src/main/kotlin/io/github/frikit/rdg/dsl/` holds three files.

`RdgDsl.kt` compiles to the facade class `RdgDslKt`, which Java callers name. It holds:

- **`rdg<T>()`, `rdgList<T>(count)` and `rdgGenerator<T>()`**, `inline` functions with a `reified` type parameter.
  Each asks `rdgBuilder(T::class.java, typeOf<T>())` for an `RdgBuilder`, applies the caller's block, and calls
  `generate()`, `generateList(count)`, or nothing, on the `Generator` that the builder's `generator()` returns.
  Because they are inlined into the caller, `rdgBuilder` and `generator()` are `@PublishedApi internal`: Kotlin
  callers cannot call them, but compiled callers do, and they are all of this module that compiled callers name
  beside the public API, so what happens between them can change without compiling a caller again.
- **The root type.** Core's `ObjectGenerator` takes a `Class`, so the type arguments of a generic root, which
  `typeOf<T>()` carries, do not reach it: `rdg<Box<String>>()` generates `Box`, and a member of type `T` fails
  unless a rule gives it. For such a root, and for one that is not a class with properties (an enum, an array, a
  type of the JDK such as `String` or `List`), `generator()` returns a wrapper that adds the reason to an
  `ObjectGenerationException`; for any other class it returns core's `ObjectGenerator` itself. No root is rejected
  when the generator is built, because a rule can supply what generation cannot.
- **`RdgBuilder`**, marked `@RdgDslMarker`. It starts from `GeneratorConfig.builder()` with
  `objectOverrideDefaultInitialization(true)`, so rules and generated values also replace property initializers;
  core's `ObjectGenerator` leaves that setting off. `rule(Person::name)` and `rule("name")` register a field rule,
  `ruleForType` a type rule that also covers the primitive or wrapper form of its type, `exclude` an exclusion, and
  `maxDepth` sets `objectMaxDepth`. A second rule for the same property or type fails at once. `build()` resolves
  each name against the generated type's fields, its superclasses' fields and its primary-constructor parameters,
  and fails for an unknown name, a computed or delegated property, a rule for a `val` that a Kotlin class
  initializes in its body, or the exclusion of a constructor parameter that has no backing field. The exclusion
  of a parameter that is required and not nullable is not checked there: the adapter fails for it when it calls
  the constructor, which it does not for an `object`, a JVM record, which core builds, or a type that a rule
  supplies. An exclusion applies to the root type's field only, not to a nested field of the same name.
- **`RuleScope<V>`**, marked `@RdgDslMarker`, the receiver of every rule's lambda. Its `random` is the rule's own
  random source, which `build()` creates on first use from the built configuration's child stream
  `kotlin-dsl.rule.field.<name>` or `kotlin-dsl.rule.type.<class name>`. The type parameter has no member: a rule
  for a property reference takes `RuleScope<V>.() -> V`, and because the lambda's receiver names `V`, the compiler
  takes `V` from the property before it reads the lambda, so a lambda that gives another type does not compile. A
  rule by name takes `RuleScope<*>.() -> V`; `build()` wraps it in a check that its value is an instance of the
  field's or parameter's class.
- **`ConfigScope`**, the receiver of `config { }` and of `rdgConfig { }`. Each of its functions calls the
  `GeneratorConfig.Builder` method of the same meaning: `seed(Long)`, `seed(String)`, `clock`, `locale`,
  `stringLength`, `collectionSize`, `objectMaxDepth`, `objectUniqueFields`, `constructionPolicy`,
  `generationReportListener` and `generationReportParentsFirst`. A core setting without a function reaches the DSL
  through a base configuration: `RdgBuilder.config(base)` replaces the builder with `base.toBuilder()`, turns
  `objectOverrideDefaultInitialization` on again, and applies its block.
- **`rdgConfig { }`**, which builds a standalone `GeneratorConfig` from `GeneratorConfig.builder()` and a
  `ConfigScope`, without the DSL's `objectOverrideDefaultInitialization`; `rdgConfig(base) { }` starts from
  `base.toBuilder()` instead.

`KotlinPrimaryConstructorAdapter.kt` holds the `ObjectConstructionAdapter` that core finds through `ServiceLoader`,
registered in
`kotlin-dsl/src/main/resources/META-INF/services/io.github.frikit.rdg.generator.object.ObjectConstructionAdapter`.
The class is `internal` for Kotlin callers, yet public on the JVM, so `ServiceLoader` can create it. Being a service,
it serves all object generation on the classpath, not only the DSL. Without it, core fails on an
immutable Kotlin class with a message that names `random-data-generator-kotlin-dsl`.

- **`supports`** claims a Kotlin class (one with `@Metadata`) that is an `object`, a value class, a sealed or an
  abstract type, that has a `val` (a final instance field), or that has a primary constructor with a default
  parameter or a parameter of a value-class type and no no-argument constructor beside it: the JVM form of such a
  constructor stands beside a synthetic one, and core cannot choose between the two. Other classes, such as a class
  with only `var` properties and no default, are filled field by field by core.
  `supports` sees the class and not the configuration, so a class it claims is built by the adapter under every
  construction policy, `UNSAFE_CONSTRUCTOR_BYPASS` included.
- **`sealedSubclasses`** lists a sealed type's subclasses from Kotlin metadata; core picks one.
- **`requiresValue`** tells core which members Kotlin declares non-null, so that `objectNullProbability` does not
  leave them `null`. Core asks every adapter, for any class and only after the probability has drawn `null`, so the
  answer is `false` for a class without `@Metadata` and for a name the class does not declare. A member is required
  when its type holds no `null` and, for a value class, neither do the types it wraps, with the value class's type
  arguments in place: a non-null value class over a `String?` may hold `null`. A type parameter holds no `null`
  where a bound rules it out or the declaration says `T & Any`, and a type that comes from Java says nothing. Core
  names the member three ways: a parameter of the class's own constructor, which core calls itself where
  `supports` declines the class, as the JVM `Parameter`, found by its position because Kotlin compiles no parameter
  names; a field as the `Field` and its name, with the class that declares it as the owner, so an inherited
  property is looked up on the superclass; and a parameter that `construct` resolves under its name, through
  whichever element carries its annotations, found as the primary constructor's parameter of that name, else the
  property. The answers are read once per class, in a `ClassValue`, since core creates a new adapter for each
  top-level generator.
- **`construct`** returns the instance of an `object` or a companion object, also one that a private class
  declares, and fails for an abstract type that needs a concrete type rule and for a class with a `val` and no
  primary constructor, which needs a type rule.
  Otherwise it calls the primary constructor, a private one too, with `callBy`; a value class whose only parameter
  keeps its default is built through the functions that Kotlin compiles into it, because `callBy` cannot fill that
  default in. For each parameter: an exclusion
  wins, leaving an optional parameter at its default and a nullable one `null`, and failing for a required non-null
  one; an optional parameter without an
  explicit rule keeps its default; any other is generated by core through `ObjectConstructionContext.generate`,
  under the parameter's name, with the generation annotations of the parameter, of its property's field, or of the
  value classes it wraps.
- **Nulls.** A `null` for a parameter that is not nullable, which with `requiresValue` comes from a rule, a cycle,
  the depth limit or a type parameter without a bound that rules `null` out, fails with the parameter's name, and a
  `null` element of
  a collection or an array, or a `null` key or value of a map, whose Kotlin type is not nullable fails with the
  member path, such as `Node.children[0]`: the constructor would take it, since the JVM does not check type
  arguments. An element whose type is a type parameter is not checked, because the adapter cannot see what it is
  bound to, nor one of a type argument that is projected `in`. The check is for what core generated: where
  `hasExplicitOverride` says that a rule gives the parameter, or a type rule the class of a collection inside it,
  or where a `@Randomizer` names the parameter's generator, that value is the caller's own object and is neither
  read nor copied. A value from a custom registry or an extension module cannot be told from a generated one. In what core generated the check reads
  only a `Collection`, a `Map` or an array whose declared type is an array or a type of `java.util`, entry by
  entry: the type arguments of a caller's own class need not be the types of its elements.
- **Mutable collections.** The pinned core gives an `ArrayList`, a `LinkedHashMap` and a `LinkedHashSet` for every
  `List`, `Map` and `Set`, all of which can change; an earlier core gave a `List` and a `Map` that could not, which
  is why the adapter copies. With the pinned core the copy adds no mutability. Its one visible effect is that a
  read-only collection which holds mutable ones, such as `List<MutableList<Int>>`, is passed as a read-only copy,
  where a `List<String>` that core gives can change. Where a parameter's Kotlin type
  declares a `MutableList`, `MutableSet` or `MutableMap`, at any depth, also as an element of an array, behind a
  type alias or as the property that a value class wraps, the adapter passes a copy in an `ArrayList`,
  a `LinkedHashSet` or a `LinkedHashMap` with the same elements in the same order, and a `TreeMap` with the
  comparator for a sorted map. The copy is made of what core generated, never of what a rule gave for the
  parameter or for a collection inside it, and only where it fits the parameter: a parameter declared as a class
  that the copy is not, such as `LinkedList<MutableList<String>>`, keeps core's value as it is. Reflection gives a
  mutable interface and its read-only one the same classifier, so the adapter reads the difference from the
  type's name. For the property of a generic value class it reads the name that the class's source wrote, since
  the type with the type arguments filled in is rebuilt and names the read-only interface.
  The adapter sees only the parameters of the constructors it calls: a property that core fills as a field, in a
  class body or in a class with only `var` properties, holds what core gave.
- **Value classes** are generated as the value they wrap, under the parameter's name, and boxed through their
  primary constructor, so their `init` block runs. A rule for the parameter or the value class may give the value
  class or the value it wraps. Type arguments of generic value classes are substituted into the wrapped type, and
  `KotlinJavaTypes` rebuilds a Java type where reflection cannot give one.
- **Annotations** count when their type is in `jakarta.validation.` or in core's
  `io.github.frikit.rdg.generator.object.` package. A rename of core's package must reach this check;
  `KotlinCoreAnnotationTest` fails if it does not. A parameter without any takes those of the value class it holds:
  the annotations of the wrapped property's constructor parameter, field and getter together, where the
  parameter's annotation of a type wins over the field's and the field's over the getter's, so a nested value class
  meets the constraints that it meets when it is generated itself.

`KotlinJavaTypes.kt` builds the `java.lang.reflect.Type` that core reads for a Kotlin type whose reflected Java type
does not describe it: one rebuilt from a value class's type arguments, or a parameter of a constructor that Kotlin
compiles to a synthetic JVM constructor without type arguments.

## kotest-extensions

`kotest-extensions/src/main/kotlin/io/github/frikit/rdg/kotest/RdgArb.kt` compiles to the facade class `RdgArbKt`.
The module exposes Kotest's `kotest-property` through its `api` configuration, because `Arb` and `PropTestConfig`
are part of its API.

- **`rdgArb(config, factory)`** returns an `Arb` whose every sample calls `factory` with a fresh configuration and
  generates one value. That configuration is `config` with a child seed (see
  [determinism](determinism-and-compatibility.md#how-the-kotest-adapters-seed-a-sample)), so samples share no
  generator state.
- **`rdgReplayObjectArb<T>(config)`** is the same for an `ObjectGenerator` of `T`; it is `inline` and `reified`,
  and only calls the `@PublishedApi internal` function `rdgObjectArb(T::class.java, typeOf<T>(), config)`, the one
  member of this module that a compiled caller names for it. As in the DSL, core takes a `Class`, so a generic
  root loses its type arguments, and the `Arb` adds the reason to the failure of such a root and of one that is not
  a class with properties. The module does not depend on `kotlin-dsl`, so an immutable Kotlin class is sampled only
  when that module is on the classpath too, and the default configuration is core's, which keeps a property's
  initializer where the DSL replaces it.
- **`rdgIntArb`, `rdgLongArb`, `rdgDoubleArb` and `rdgPickArb`** take no configuration. They give Kotest edge cases
  and shrinkers that stay inside a half-open range, or, for `rdgPickArb`, shrink toward the front of the list.
  Kotest's integer shrinkers aim at zero and at the values just below a positive number, so in a range that lies
  below zero they propose little or nothing inside it; there `rdgIntArb` and `rdgLongArb` add the endpoint nearest
  zero and the five values next to the failing one on that side.
- **`rdgKotestRecipe(config)`** returns core's portable recipe of `config`, with seed `0` when `config` is
  unseeded, as `GenerationRecipe.serializeForDiagnostics` writes it.
- **`checkAllWithRecipe`** runs Kotest's `checkAll` with the caller's `PropTestConfig` and property, which has
  Kotest's `PropertyContext` as its receiver, and returns that context. When the property fails, it throws an
  `AssertionError` with the failure as its cause. Its message is Kotest's, with Kotest's seed, then a blank line, a
  header that starts with `random-data-generator recipe` and says how the recipe's clock was read, and the recipe.
  One overload takes an `Arb` and reads the clock when the failure is reported; the other takes a factory,
  snapshots the clock once with `GeneratorConfig.snapshotClock` before sampling, and uses that snapshot for every
  sample and for the recipe.
- **A generator that throws while a sample is drawn** passes through Kotest without a seed report. So
  `checkAllWithRecipe` samples through a wrapper of the `Arb` that keeps the seed of the `RandomSource` Kotest gave
  it and what the `Arb` threw, and rethrows such an exception as an `AssertionError` that names the exception,
  that seed and the recipe. An `AssertionError` from the `Arb` is told from Kotest's report of a failed property
  by being the object that the `Arb` threw. It
  does not set a seed of its own, which Kotest's `failOnSeed` and its file of failed seeds would see. A
  cancellation that the `Arb` throws is rethrown as it is. One inside the property never reaches the helper as
  such: Kotest turns it into its report of a failed property, as in `checkAll`, which the helper passes on with
  the recipe. Where the configuration has no recipe, the failure says why in the recipe's
  place.

A sample needs only the configuration's seed, so the `Arb`s sample any configuration whose random source a seed
can replace, also one that has no portable recipe because it holds an override, an exclusion, a subtype mapping, a
custom registry or an extension module. A configuration with a caller-owned, secure or factory-backed random source
fails with an `IllegalArgumentException` when `rdgArb` or `rdgReplayObjectArb` creates the `Arb`, and `rdgDoubleArb`
rejects a range whose width is not finite then too. Only `rdgKotestRecipe` needs the recipe.

## Things that surprise newcomers

- `rdg<T>()` without `config { seed(...) }` is unseeded: every run gives other values.
- A seed alone does not fix a value that is relative to the present, such as a property named `birthDate` or one
  under `@Past`: it follows the configuration's clock, which is the system clock in the default time zone unless
  `config { clock(...) }` sets one.
- The DSL sets `objectOverrideDefaultInitialization(true)`, so `rdg<T>()` and `ObjectGenerator(T::class.java, config)`
  with the same seed agree only when the configuration sets it too; `RdgDslTest` compares them that way.
- An optional constructor parameter keeps its default unless a rule names it, while in the DSL a property that the
  class body declares with an initializer gets a generated value.
- A class whose primary constructor takes a value class or has a default parameter, but which has no `val` and has
  a no-argument constructor of its own, is built through that no-argument constructor and filled field by field,
  rules on its other fields included. Kotlin gives a class such a constructor when every parameter has a default,
  so `class Draft(var label: String = "new")` gets a generated `label` in the DSL, while
  `class Draft(var id: Int, var label: String = "new")` keeps `"new"`.
- `rdgArb` with an unseeded configuration samples as if the seed were `0`, so the Kotest seed alone replays it.
- `rdgIntArb(0, 10)` gives `0` to `9`: the ranges are half-open, as in core's generators.
- The adapter is `internal`, yet `ServiceLoader` creates it, because Kotlin compiles an internal class to a public JVM
  class.
