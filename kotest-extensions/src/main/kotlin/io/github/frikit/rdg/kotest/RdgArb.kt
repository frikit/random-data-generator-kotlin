/*
 * Copyright (c) 2026 random-data-generator contributors
 *
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */
package io.github.frikit.rdg.kotest

import io.github.frikit.rdg.generator.GenerationRecipe
import io.github.frikit.rdg.generator.Generator
import io.github.frikit.rdg.generator.GeneratorConfig
import io.github.frikit.rdg.generator.base.DoubleGenerator
import io.github.frikit.rdg.generator.base.IntGenerator
import io.github.frikit.rdg.generator.base.LongGenerator
import io.github.frikit.rdg.generator.`object`.ObjectGenerator
import io.github.frikit.rdg.generator.`object`.exception.ObjectGenerationException
import io.github.frikit.rdg.generator.selection.PickGenerator
import io.kotest.property.Arb
import io.kotest.property.Classifier
import io.kotest.property.PropTestConfig
import io.kotest.property.PropertyContext
import io.kotest.property.RandomSource
import io.kotest.property.Sample
import io.kotest.property.Shrinker
import io.kotest.property.arbitrary.DoubleShrinker
import io.kotest.property.arbitrary.IntShrinker
import io.kotest.property.arbitrary.LongShrinker
import io.kotest.property.arbitrary.arbitrary
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.nextDown
import kotlin.reflect.KType
import kotlin.reflect.typeOf

/**
 * Creates a Kotest [Arb] from a factory that receives a fresh, host-seeded random-data-generator configuration
 * for every sample.
 *
 * The [config] supplies locale, clock, safety, and object-generation settings, and its seed (`0`
 * when unseeded) parents every sample seed. Kotest's [RandomSource] supplies the per-case random
 * draw, so rerunning a Kotest seed with the same configuration reproduces the same sequence without
 * sharing mutable generator state between cases.
 *
 * Every other setting of [config] reaches each sample as it is, also an override, an exclusion or a subtype
 * mapping, which a portable recipe cannot carry: [rdgKotestRecipe] has no recipe for such a configuration, and the
 * Kotest seed replays its samples with the same configuration built in code.
 *
 * The seed replays what the library draws. A callback that [config] carries, such as the generator of an
 * override, is the same object in every sample, and the library does not reset it: a callback that counts, reads
 * a clock of its own or draws from its own random source gives a replay other values, unless the test builds it
 * again in the state it started from.
 *
 * @throws IllegalArgumentException when the `Arb` is created, if [config] has a random source that a seed cannot
 * replace: a caller-owned, secure or factory-backed one
 */
public fun <T> rdgArb(
    config: GeneratorConfig,
    factory: (GeneratorConfig) -> Generator<T>,
): Arb<T> {
    config.requireSeedOwned()
    return arbitrary { randomSource ->
        factory(config.forKotestSample(randomSource)).generate()
    }
}

/**
 * Creates a replay-safe Kotest [Arb] for objects by deriving a fresh random-data-generator configuration from
 * every host [RandomSource] draw, parented by the seed of [config] (`0` when unseeded).
 *
 * The Kotest seed replays what the library draws. A callback that [config] carries, such as the generator of an
 * override, is the same object in every sample and keeps its state between them, as [rdgArb] describes: give
 * such a callback no state, or build it again in the state it started from before a replay.
 *
 * Each sample is what core's `ObjectGenerator` gives for `T` and that configuration:
 * - An immutable Kotlin class, such as a data class, is built by the construction adapter of
 *   `random-data-generator-kotlin-dsl`, which this module does not bring. Add that module to the test classpath;
 *   without it a sample fails with a message that names it.
 * - With the default [config], a property that its class initializes keeps that value, so `var name: String = ""`
 *   stays `""` in every sample, where the Kotlin DSL's `rdg<T>()` generates it. Pass a configuration built with
 *   `objectOverrideDefaultInitialization(true)` to generate such properties here too.
 * - `T` is a class with properties to fill. The type arguments of a generic `T` do not reach object generation, so
 *   a member whose type is a type parameter needs an override in [config]; sample a `String`, a number, a
 *   collection or an enum with [rdgArb] and a generator of the value.
 *
 * @throws IllegalArgumentException when the `Arb` is created, if [config] has a random source that a seed cannot
 * replace: a caller-owned, secure or factory-backed one
 */
public inline fun <reified T : Any> rdgReplayObjectArb(config: GeneratorConfig = GeneratorConfig.defaults()): Arb<T> =
    rdgObjectArb(T::class.java, typeOf<T>(), config)

/**
 * The [Arb] of [rdgReplayObjectArb]. That function is inlined into the caller, so this function is all of this
 * module that a caller's compiled code names for it: what it does can change without compiling the caller again.
 * [kotlinType] is the caller's `T` with its type arguments, which [type] has lost.
 */
@PublishedApi
internal fun <T : Any> rdgObjectArb(
    type: Class<T>,
    kotlinType: KType,
    config: GeneratorConfig,
): Arb<T> {
    config.requireSeedOwned()
    val hint = rootHint(type, kotlinType)
    return arbitrary { randomSource ->
        val generator = ObjectGenerator(type, config.forKotestSample(randomSource))
        try {
            generator.generate()
        } catch (failure: ObjectGenerationException) {
            throw if (hint == null) failure else failure.withHint(hint)
        }
    }
}

/**
 * What to tell the caller when a root of this type fails, or `null` for a class that object generation fills by
 * itself. Such a root is not rejected when the `Arb` is created, because an override can supply what generation
 * cannot.
 */
private fun rootHint(
    type: Class<*>,
    kotlinType: KType,
): String? =
    when {
        type.isEnum || type.isArray || JDK_PACKAGES.any { prefix -> type.name.startsWith(prefix) } -> {
            "$kotlinType is not a class with properties to fill, which is what rdgReplayObjectArb samples. Use " +
                "rdgArb with a generator of the value, or give the configuration an override for the type."
        }

        type.typeParameters.isNotEmpty() -> {
            "The root type is read as the class ${type.name}, without the type arguments of $kotlinType, so a " +
                "member whose type is a type parameter has no type to generate. Sample a class that declares a " +
                "property of type $kotlinType, or give the configuration an override for each such member."
        }

        else -> {
            null
        }
    }

/** This failure with [hint] added to its message, and itself as the cause. */
private fun ObjectGenerationException.withHint(hint: String): ObjectGenerationException {
    val text = "$message\n$hint"
    return context
        .map { context -> ObjectGenerationException(text, context, this) }
        .orElseGet { ObjectGenerationException(text, this) }
}

/** The packages of the JDK's own types, such as `String`, `Integer`, `List` and `LocalDate`. */
private val JDK_PACKAGES = listOf("java.", "javax.")

/**
 * Creates a shrinking-aware Kotest [Arb] of ints in random-data-generator's half-open range [[min], [max]).
 *
 * Kotest's [RandomSource] owns determinism: replaying a failing Kotest seed reproduces the same
 * values. Edge cases cover the attainable bounds plus `-1`, `0`, and `1` when they fall inside the
 * range, and shrinking proposes only in-range values: Kotest's candidates, and in a range that lies below zero
 * also the endpoint nearest zero and the values next to the failing one on that side.
 *
 * @throws IllegalArgumentException when [min] is not less than [max]
 */
public fun rdgIntArb(
    min: Int,
    max: Int,
): Arb<Int> {
    require(min < max) { "min must be less than max, got: min=$min, max=$max" }
    val lo = min
    val hi = max - 1
    val edges = listOf(lo, hi, -1, 0, 1).filter { it in lo..hi }.distinct()
    return arbitrary(edges, intShrinker(lo, hi)) { randomSource ->
        IntGenerator(min, max, kotestChildConfig(randomSource)).generate()
    }
}

/**
 * Creates a shrinking-aware Kotest [Arb] of longs in random-data-generator's half-open range [[min], [max]).
 *
 * Kotest's [RandomSource] owns determinism: replaying a failing Kotest seed reproduces the same
 * values. Edge cases cover the attainable bounds plus `-1`, `0`, and `1` when they fall inside the
 * range, and shrinking proposes only in-range values: Kotest's candidates, and in a range that lies below zero
 * also the endpoint nearest zero and the values next to the failing one on that side.
 *
 * @throws IllegalArgumentException when [min] is not less than [max]
 */
public fun rdgLongArb(
    min: Long,
    max: Long,
): Arb<Long> {
    require(min < max) { "min must be less than max, got: min=$min, max=$max" }
    val lo = min
    val hi = max - 1
    val edges = listOf(lo, hi, -1L, 0L, 1L).filter { it in lo..hi }.distinct()
    return arbitrary(edges, longShrinker(lo, hi)) { randomSource ->
        LongGenerator(min, max, kotestChildConfig(randomSource)).generate()
    }
}

/**
 * Creates a shrinking-aware Kotest [Arb] of doubles in random-data-generator's half-open range [[min], [max]).
 *
 * Kotest's [RandomSource] owns determinism: replaying a failing Kotest seed reproduces the same
 * values. Edge cases cover the attainable bounds plus `-1.0`, `0.0`, and `1.0` when they fall
 * inside the range, and shrink candidates outside the range are discarded so a reported
 * counterexample is always a value this [Arb] can generate.
 *
 * @throws IllegalArgumentException when [min] is not less than [max], or when `max - min` is not finite, as for
 * an infinite bound or a range wider than [Double.MAX_VALUE]
 */
public fun rdgDoubleArb(
    min: Double,
    max: Double,
): Arb<Double> {
    require(min < max) { "min must be less than max, got: min=$min, max=$max" }
    require((max - min).isFinite()) { "max - min must be finite, got: min=$min, max=$max" }
    val lo = min
    val hiExclusive = max
    val edges =
        listOf(lo, hiExclusive.nextDown(), -1.0, 0.0, 1.0)
            .filter { it >= lo && it < hiExclusive }
            .distinct()
    val shrinker =
        Shrinker<Double> { value ->
            DoubleShrinker.shrink(value).filter { it >= lo && it < hiExclusive }
        }
    return arbitrary(edges, shrinker) { randomSource ->
        DoubleGenerator(min, max, kotestChildConfig(randomSource)).generate()
    }
}

/**
 * Creates a shrinking-aware Kotest [Arb] that picks one element from [source].
 *
 * Kotest's [RandomSource] owns determinism: replaying a failing Kotest seed reproduces the same
 * selections. The first element is the edge case, and shrinking proposes only elements that appear
 * earlier in [source], so "smaller" means "closer to the front of the list".
 *
 * @throws IllegalArgumentException when [source] is empty
 */
public fun <T : Any> rdgPickArb(source: List<T>): Arb<T> {
    require(source.isNotEmpty()) { "source must not be empty" }
    val elements = source.toList()
    return arbitrary(listOf(elements.first()), PickShrinker(elements)) { randomSource ->
        PickGenerator(elements, kotestChildConfig(randomSource)).generate()
    }
}

/**
 * Returns the portable, value-free random-data-generator recipe for [config] as used by the Kotest adapters.
 *
 * Together with the Kotest seed printed on failure, this recipe determines the generated values:
 * it carries the parent seed of every sample (the configured seed, or `0` when [config] is
 * unseeded) and the configuration (locale, clock, profile, safety and construction policies)
 * needed to reconstruct the same [GeneratorConfig] on another machine. A live clock is read when
 * this function is called; snapshot the configuration first for temporal replay.
 *
 * @throws IllegalArgumentException when [config] has a random source that a seed cannot replace, or holds what a
 * recipe cannot carry: an override, an exclusion, a subtype mapping, a custom registry or an extension module.
 * The `Arb`s sample the latter all the same.
 */
public fun rdgKotestRecipe(config: GeneratorConfig = GeneratorConfig.defaults()): String =
    config.kotestPortableRecipe().serializeForDiagnostics()

/**
 * Runs [io.kotest.property.checkAll] over [arb] and, when the test fails, rethrows the failure with the
 * random-data-generator recipe of [config] appended alongside Kotest's own seed report, so a CI failure carries
 * both replay halves.
 *
 * [property] and [propTestConfig] are those of Kotest's `checkAll`: the property runs with the
 * [PropertyContext] as its receiver, so `collect` and `classify` resolve in it, and the returned context holds
 * what they recorded. Pass the seed that a failure printed as `PropTestConfig(seed = …)` to replay it.
 *
 * A failed assertion is rethrown as an [AssertionError] whose message is Kotest's, then the recipe. A generator
 * that throws while a sample is drawn stops Kotest before it reports its seed; that failure is rethrown as an
 * [AssertionError] too, with the exception, the Kotest seed and the recipe in its message and the exception as its
 * cause. A cancellation that a generator throws while a sample is drawn is rethrown as it is. A cancellation
 * inside the property is Kotest's to handle, as in `checkAll`: Kotest reports it as a failed property, and that
 * report is rethrown with the recipe like any other.
 *
 * The recipe's clock is read from [config] when the failure is reported, which the appended
 * header states. For temporal replay prefer the `checkAllWithRecipe(config, arbFactory)` overload,
 * which snapshots the clock once for sampling and the recipe, or call
 * [GeneratorConfig.snapshotClock] before creating the Arb and pass that same configuration here.
 * This helper cannot recover the clock used earlier by an independently constructed Arb.
 *
 * A [config] that [rdgKotestRecipe] has no recipe for, such as one with an override, does not stop the test: the
 * failure then says why there is no recipe, and the Kotest seed replays it with the same configuration built in
 * code.
 */
public suspend fun <A> checkAllWithRecipe(
    config: GeneratorConfig,
    arb: Arb<A>,
    propTestConfig: PropTestConfig = PropTestConfig(),
    property: suspend PropertyContext.(A) -> Unit,
): PropertyContext =
    checkAllReporting(arb, propTestConfig, property) {
        "random-data-generator recipe (configuration portion; combine with the Kotest seed above; clock " +
            "read when the failure was reported unless the configuration was snapshotted before sampling):\n" +
            config.recipeOrReason()
    }

/**
 * Runs [io.kotest.property.checkAll] with one clock snapshot shared by sampling and the failure
 * recipe.
 *
 * The clock of [config] is captured once with [GeneratorConfig.snapshotClock]; [arbFactory]
 * receives that snapshot, so every sample sees the same instant, and a failing test is rethrown
 * with the recipe of the same snapshot appended below Kotest's seed report. Replaying the Kotest seed
 * (for example through [propTestConfig]) with a configuration rebuilt from that recipe reproduces the
 * failing samples, including time-relative values.
 *
 * ```kotlin
 * checkAllWithRecipe(config, { session ->
 *     rdgArb(session) { sample -> Generator { DateGenerator(sample).future(7) } }
 * }) { date ->
 *     // assert the application contract
 * }
 * ```
 *
 * [property], [propTestConfig], the returned [PropertyContext] and the failures are those of the overload that
 * takes an `Arb`. A [config] without a recipe, such as one with an override, does not stop the test.
 *
 * @throws IllegalArgumentException before sampling when [config] has a random source that a seed cannot replace
 */
public suspend fun <A> checkAllWithRecipe(
    config: GeneratorConfig,
    arbFactory: (GeneratorConfig) -> Arb<A>,
    propTestConfig: PropTestConfig = PropTestConfig(),
    property: suspend PropertyContext.(A) -> Unit,
): PropertyContext {
    val session = config.snapshotClock()
    session.requireSeedOwned()
    val recipe = session.recipeOrReason()
    return checkAllReporting(arbFactory(session), propTestConfig, property) {
        "random-data-generator recipe (configuration portion with the clock snapshotted before sampling; " +
            "combine with the Kotest seed above):\n" + recipe
    }
}

/**
 * Runs Kotest's `checkAll` and rethrows what stops it with [recipe] below it. Kotest reports a failed property
 * with its seed. What the `Arb` throws while a sample is drawn, an assertion error included, passes through
 * Kotest unreported, so it is told from a failed property by being the object that the `Arb` threw, and the seed
 * is taken from the random source that the `Arb` was given.
 */
private suspend fun <A> checkAllReporting(
    arb: Arb<A>,
    propTestConfig: PropTestConfig,
    property: suspend PropertyContext.(A) -> Unit,
    recipe: () -> String,
): PropertyContext {
    val sampled = SeedRecordingArb(arb)
    try {
        return io.kotest.property.checkAll(propTestConfig, sampled, property)
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (failure: AssertionError) {
        throw if (failure === sampled.thrown) {
            sampled.stoppedBy(failure, recipe())
        } else {
            AssertionError((failure.message ?: "Property failed") + "\n\n" + recipe(), failure)
        }
    } catch (failure: Exception) {
        throw sampled.stoppedBy(failure, recipe())
    }
}

/** The recipe of this configuration, or the reason why it has none, for a failure report. */
private fun GeneratorConfig.recipeOrReason(): String =
    try {
        rdgKotestRecipe(this)
    } catch (unavailable: IllegalArgumentException) {
        "none: ${unavailable.message}"
    }

/**
 * [arb] itself, which also keeps the seed of the random source that Kotest samples it with and what [arb] threw
 * while a sample was drawn.
 */
private class SeedRecordingArb<A>(
    private val arb: Arb<A>,
) : Arb<A>() {
    private var seed: Long? = null

    /** What [arb] threw last while Kotest drew a sample or an edge case, or `null`. */
    var thrown: Throwable? = null
        private set

    override val classifier: Classifier<out A>?
        get() = arb.classifier

    override fun edgecase(rs: RandomSource): Sample<A>? = recording(rs) { arb.edgecase(rs) }

    override fun sample(rs: RandomSource): Sample<A> = recording(rs) { arb.sample(rs) }

    /** The report of a [failure] that stopped the property test, with the seed that repeats it and [recipe]. */
    fun stoppedBy(
        failure: Throwable,
        recipe: String,
    ): AssertionError {
        val repeat = seed?.let { seed -> "\nRepeat this test by using seed $seed" }.orEmpty()
        return AssertionError("Property test stopped by $failure$repeat\n\n$recipe", failure)
    }

    private inline fun <R> recording(
        rs: RandomSource,
        draw: () -> R,
    ): R {
        seed = rs.seed
        try {
            return draw()
        } catch (failure: Throwable) {
            thrown = failure
            throw failure
        }
    }
}

/**
 * Kotest's shrinker within [lo]..[hi], with candidates of its own for a range that lies below zero. Kotest shrinks
 * a number toward zero and, for a positive one, to the values just below it. It has no values just above a
 * negative one, so in a range below zero most of its candidates, or all, fall outside the range. There this
 * shrinker adds the endpoint nearest zero and the values next to the number on that side, as many as Kotest gives
 * a positive number.
 */
private fun intShrinker(
    lo: Int,
    hi: Int,
): Shrinker<Int> {
    val kotest = IntShrinker(lo..hi)
    if (hi >= 0) {
        return kotest
    }
    return Shrinker { value ->
        val nearer = (listOf(hi) + (value + NEIGHBOURS downTo value + 1)).filter { it in (value + 1)..hi }
        (kotest.shrink(value) + nearer).distinct()
    }
}

/** As [intShrinker], for longs. */
private fun longShrinker(
    lo: Long,
    hi: Long,
): Shrinker<Long> {
    val kotest = LongShrinker(lo..hi)
    if (hi >= 0) {
        return kotest
    }
    return Shrinker { value ->
        val nearer = (listOf(hi) + (value + NEIGHBOURS downTo value + 1)).filter { it in (value + 1)..hi }
        (kotest.shrink(value) + nearer).distinct()
    }
}

/** How many values next to a failing number a shrinker proposes, as Kotest's integer shrinkers do. */
private const val NEIGHBOURS = 5

private class PickShrinker<T>(
    private val source: List<T>,
) : Shrinker<T> {
    override fun shrink(value: T): List<T> {
        val index = source.indexOf(value)
        if (index <= 0) {
            return emptyList()
        }
        return listOf(source[0], source[index / 2], source[index - 1])
            .distinct()
            .filter { source.indexOf(it) < index }
    }
}

private fun GeneratorConfig.forKotestSample(randomSource: RandomSource): GeneratorConfig {
    val hostDraw = randomSource.random.nextLong()
    val childSeed =
        GenerationRecipe.deriveChildSeed(
            kotestParentSeed(),
            "kotest|source=${randomSource.seed}|draw=$hostDraw",
        )
    return toBuilder().seed(childSeed).build()
}

/**
 * The seed that parents every Kotest sample: the configured seed (a text seed contributes its derived numeric
 * seed), or `0` for an unseeded configuration.
 */
private fun GeneratorConfig.kotestParentSeed(): Long = if (seed.isPresent) seed.asLong else 0L

/**
 * This configuration with the parent seed of its samples, or a failure where its random source is one that a
 * seed must not replace: a caller-owned `Random`, a random factory or secure mode. Their values are not
 * repeatable, so a Kotest seed could not replay a sample. Every sample is seeded the same way, so a configuration
 * that passes here can be sampled.
 */
private fun GeneratorConfig.requireSeedOwned(): GeneratorConfig {
    require(random.isEmpty && randomFactory.isEmpty && !isSecureRandom) {
        "Kotest integration requires a seed-owned GeneratorConfig; caller-owned, secure and factory-backed " +
            "random sources are not replayable"
    }
    return toBuilder().seed(kotestParentSeed()).build()
}

/** Returns the portable recipe whose seed parents every Kotest sample. */
private fun GeneratorConfig.kotestPortableRecipe(): GenerationRecipe =
    requireSeedOwned().generationRecipe.orElseThrow {
        IllegalArgumentException(
            "Kotest integration requires a portable seed-owned GeneratorConfig for a recipe: an override, an " +
                "exclusion, a subtype mapping, a custom registry or an extension module cannot be written into one",
        )
    }

private fun kotestChildConfig(randomSource: RandomSource): GeneratorConfig {
    val hostDraw = randomSource.random.nextLong()
    val childSeed =
        GenerationRecipe.deriveChildSeed(
            0L,
            "kotest|source=${randomSource.seed}|draw=$hostDraw",
        )
    return GeneratorConfig.builder().seed(childSeed).build()
}
