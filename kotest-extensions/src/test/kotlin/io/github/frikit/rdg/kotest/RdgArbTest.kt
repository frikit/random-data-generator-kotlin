/*
 * Copyright (c) 2026 random-data-generator contributors
 *
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */
package io.github.frikit.rdg.kotest

import io.github.frikit.rdg.generator.GeneratorConfig
import io.github.frikit.rdg.generator.`object`.exception.ObjectGenerationException
import io.github.frikit.rdg.generator.user.EmailGenerator
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.types.shouldBeInstanceOf
import io.kotest.property.Arb
import io.kotest.property.RandomSource
import io.kotest.property.arbitrary.take
import io.kotest.property.checkAll
import java.util.Random

class RdgArbTest :
    DescribeSpec({

        describe("failure recipes") {

            it("rdgKotestRecipe serializes the portable configuration") {
                val recipe = rdgKotestRecipe(GeneratorConfig.builder().locale(java.util.Locale.GERMANY).build())
                recipe shouldContain "locale=de-DE"
            }

            it("checkAllWithRecipe appends the recipe to a failing property") {
                val failure =
                    shouldThrow<AssertionError> {
                        checkAllWithRecipe(GeneratorConfig.defaults(), rdgIntArb(0, 10)) { value ->
                            value shouldBeGreaterThan 100
                        }
                    }
                (failure.message ?: "") shouldContain "random-data-generator recipe"
                (failure.message ?: "") shouldContain "format=rdg-recipe"
            }

            it("checkAllWithRecipe stays silent for passing properties") {
                checkAllWithRecipe(GeneratorConfig.defaults(), rdgIntArb(0, 10)) { value ->
                    value shouldBeGreaterThan -1
                }
            }
        }

        describe("rdgArb factory") {

            it("uses Kotest random-source draws to create fresh reproducible generators") {
                var factoryCalls = 0
                val arb =
                    rdgArb(GeneratorConfig.defaults()) { config ->
                        factoryCalls++
                        io.github.frikit.rdg.generator
                            .Generator { config.createRandom().nextInt() }
                    }

                val first =
                    arb
                        .samples(RandomSource.seeded(314159L))
                        .take(20)
                        .map { it.value }
                        .toList()
                val second =
                    arb
                        .samples(RandomSource.seeded(314159L))
                        .take(20)
                        .map { it.value }
                        .toList()

                first shouldBe second
                factoryCalls shouldBe 40
            }

            it("creates replay-safe scalar arbs from generator factories") {
                val emailArb: Arb<String> =
                    rdgArb(GeneratorConfig.defaults()) { config ->
                        EmailGenerator(config)
                    }
                val samples =
                    emailArb
                        .samples(RandomSource.seeded(7L))
                        .take(50)
                        .map { it.value }
                        .toList()
                samples shouldHaveSize 50
                samples.forEach { it shouldContain "@" }
            }

            it("works with checkAll property testing") {
                checkAll(50, rdgIntArb(1, 1000)) { value ->
                    value shouldBeGreaterThan 0
                }
            }
        }

        describe("rdgReplayObjectArb") {

            it("generates the properties of a class that its class does not initialize") {
                val samples = rdgReplayObjectArb<UninitializedPojo>().take(20, RandomSource.seeded(1L)).toList()

                samples shouldHaveSize 20
                samples.forEach { sample -> sample.name.isNullOrEmpty() shouldBe false }
                samples.map { sample -> sample.name }.toSet().size shouldBe 20
            }

            it("keeps a property's initializer with the default configuration") {
                val samples = rdgReplayObjectArb<SamplePojo>().take(20, RandomSource.seeded(1L)).toList()

                samples.map { sample -> sample.name }.toSet() shouldBe setOf("")
                samples.map { sample -> sample.age }.toSet().size shouldBeGreaterThan 1
            }

            it("replaces a property's initializer with a configuration that overrides default initialization") {
                val config =
                    GeneratorConfig
                        .builder()
                        .seed(42L)
                        .objectOverrideDefaultInitialization(true)
                        .build()

                val samples = rdgReplayObjectArb<SamplePojo>(config).take(10, RandomSource.seeded(1L)).toList()

                samples.forEach { sample -> sample.name.isEmpty() shouldBe false }
            }

            it("works with checkAll") {
                val arb = rdgReplayObjectArb<UninitializedPojo>()
                checkAll(20, arb) { pojo ->
                    pojo.name.isNullOrEmpty() shouldBe false
                }
            }

            it("names the module that builds an immutable Kotlin class when it is not on the classpath") {
                val failure =
                    shouldThrow<ObjectGenerationException> {
                        rdgReplayObjectArb<ImmutableSample>().sample(RandomSource.seeded(1L))
                    }

                failure.messages().joinToString("\n") shouldContain "random-data-generator-kotlin-dsl"
            }

            it("says why a generic root fails: its type arguments do not reach object generation") {
                val failure =
                    shouldThrow<ObjectGenerationException> {
                        rdgReplayObjectArb<GenericSample<String>>().sample(RandomSource.seeded(1L))
                    }

                failure.message shouldContain "(declared type T, depth 0)"
                failure.message shouldContain
                    "without the type arguments of ${GenericSample::class.java.name}<kotlin.String>"
                failure.cause.shouldBeInstanceOf<ObjectGenerationException>()
            }

            it("says why a root that is not a class with properties fails") {
                val failures =
                    listOf(
                        shouldThrow<ObjectGenerationException> {
                            rdgReplayObjectArb<String>().sample(RandomSource.seeded(1L))
                        } to "kotlin.String",
                        shouldThrow<ObjectGenerationException> {
                            rdgReplayObjectArb<SampleColor>().sample(RandomSource.seeded(1L))
                        } to SampleColor::class.java.name,
                    )

                failures.forEach { (failure, type) ->
                    failure.message shouldContain
                        "$type is not a class with properties to fill, which is what rdgReplayObjectArb samples"
                }
            }
        }

        describe("edge cases") {

            it("rdgIntArb supports zero and single-sample takes") {
                val intArb = rdgIntArb(1, 100)
                intArb.take(0).toList() shouldHaveSize 0
                intArb.take(1).toList() shouldHaveSize 1
            }

            it("rdgObjectArb with identical Kotest sources is deterministic across instances") {
                val config = GeneratorConfig.builder().seed(42L).build()
                val first =
                    rdgReplayObjectArb<SamplePojo>(config)
                        .samples(RandomSource.seeded(42L))
                        .take(10)
                        .map { it.value.name to it.value.age }
                        .toList()
                val second =
                    rdgReplayObjectArb<SamplePojo>(config)
                        .samples(RandomSource.seeded(42L))
                        .take(10)
                        .map { it.value.name to it.value.age }
                        .toList()
                first shouldBe second
            }

            it("rdgReplayObjectArb replays from the Kotest random source") {
                val config = GeneratorConfig.builder().seed(42L).build()
                val arb = rdgReplayObjectArb<SamplePojo>(config)

                val first =
                    arb
                        .samples(RandomSource.seeded(271828L))
                        .take(10)
                        .map { it.value.name to it.value.age }
                        .toList()
                val second =
                    arb
                        .samples(RandomSource.seeded(271828L))
                        .take(10)
                        .map { it.value.name to it.value.age }
                        .toList()

                first shouldBe second
            }

            it("rdgObjectArb rejects a caller-owned random source") {
                val config = GeneratorConfig.builder().random(Random(42L)).build()

                shouldThrow<IllegalArgumentException> {
                    rdgReplayObjectArb<SamplePojo>(config).sample(RandomSource.seeded(1L))
                }
            }
        }
    })

private fun Throwable.messages(): List<String?> = generateSequence(this) { it.cause }.map { it.message }.toList()

/** A class whose properties have initializers, which the default configuration keeps. */
class SamplePojo {
    var name: String = ""
    var age: Int = 0
    var email: String = ""
}

/** A class whose reference property has no value of its own, which every configuration generates. */
class UninitializedPojo {
    var name: String? = null
    var age: Int = 0
}

data class ImmutableSample(
    val name: String,
)

class GenericSample<T> {
    var value: T? = null
    var label: String? = null
}

enum class SampleColor { RED, GREEN }
