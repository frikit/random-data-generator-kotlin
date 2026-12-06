/*
 * Copyright (c) 2026 random-data-generator contributors
 *
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */
package io.github.frikit.rdg.kotest

import io.github.frikit.rdg.generator.Generator
import io.github.frikit.rdg.generator.GeneratorConfig
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.common.ExperimentalKotest
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.kotest.matchers.types.shouldBeInstanceOf
import io.kotest.matchers.types.shouldBeSameInstanceAs
import io.kotest.property.PropTestConfig
import io.kotest.property.checkAll
import java.util.Random
import kotlin.coroutines.cancellation.CancellationException

/**
 * The contract of `checkAllWithRecipe` beside a failed assertion: the property runs in Kotest's property context
 * with Kotest's configuration, a generator that throws while a sample is drawn still gets the Kotest seed and the
 * recipe, and a configuration without a recipe never hides the failure.
 */
@OptIn(ExperimentalKotest::class)
class CheckAllWithRecipeTest :
    DescribeSpec({

        val config = GeneratorConfig.builder().seed(42L).build()
        val pinned = PropTestConfig(seed = 7L, iterations = 5)

        fun failingArb(session: GeneratorConfig) =
            rdgArb<Int>(session) { _ -> Generator { throw IllegalStateException("generation failed") } }

        describe("the property") {

            it("runs with Kotest's property context as its receiver, which the call returns") {
                val context =
                    checkAllWithRecipe(config, rdgIntArb(0, 10), pinned) { value ->
                        collect(value % 2)
                        classify(value < 5, "low", "high")
                    }
                val fromFactory =
                    checkAllWithRecipe(config, { _ -> rdgIntArb(0, 10) }, pinned) { value -> collect(value % 2) }

                context.successes() shouldBe 5
                context
                    .statistics()
                    .values
                    .single()
                    .values
                    .sum() shouldBe 5
                context.classifications().values.sum() shouldBe 5
                fromFactory.successes() shouldBe 5
            }

            it("replays a Kotest seed through the overload that takes an Arb") {
                suspend fun values(): List<Int> {
                    val seen = mutableListOf<Int>()
                    checkAllWithRecipe(config, rdgIntArb(0, 1000), pinned) { value -> seen += value }
                    return seen
                }

                val first = values()

                first.size shouldBe 5
                values() shouldBe first
            }

            it("sees the values that Kotest's checkAll gives the same Arb and seed, edge cases included") {
                val arb = rdgIntArb(-1000, 1000)
                val wide = PropTestConfig(seed = 7L, iterations = 200)
                val fromKotest = mutableListOf<Int>()
                val fromHelper = mutableListOf<Int>()

                checkAll(wide, arb) { value -> fromKotest += value }
                checkAllWithRecipe(config, arb, wide) { value -> fromHelper += value }

                fromHelper shouldBe fromKotest
                fromKotest.intersect(setOf(-1000, 999, -1, 0, 1)).isNotEmpty() shouldBe true
            }

            it("shrinks a failing value as Kotest's checkAll does") {
                val arb = rdgIntArb(0, 1000)
                val seeded = PropTestConfig(seed = 4242L)
                val fromKotest =
                    shouldThrow<AssertionError> {
                        checkAll(seeded, arb) { value ->
                            (value < 500) shouldBe
                                true
                        }
                    }
                val fromHelper =
                    shouldThrow<AssertionError> {
                        checkAllWithRecipe(config, arb, seeded) { value -> (value < 500) shouldBe true }
                    }

                fromHelper.message shouldContain "Arg 0: 500 (shrunk from"
                fromHelper.message shouldContain (fromKotest.message ?: "no message")
            }

            it("reports a cancellation inside the property as Kotest's checkAll does, with the recipe") {
                val cancellation = CancellationException("stopped")
                val seeded = PropTestConfig(seed = 77L)

                val fromKotest =
                    shouldThrow<AssertionError> { checkAll(seeded, rdgIntArb(0, 10)) { throw cancellation } }
                val fromHelper =
                    shouldThrow<AssertionError> {
                        checkAllWithRecipe(config, rdgIntArb(0, 10), seeded) { throw cancellation }
                    }

                fromKotest.message shouldContain "Property failed after 1 attempts"
                fromHelper.message shouldContain (fromKotest.message ?: "no message")
                fromHelper.message shouldContain "format=rdg-recipe"
                generateSequence<Throwable>(fromHelper) { it.cause }.any { it === cancellation } shouldBe true
            }

            it("still takes a lambda of the value alone") {
                val context = checkAllWithRecipe(config, rdgIntArb(0, 10)) { value -> (value in 0..9) shouldBe true }

                context.failures() shouldBe 0
                (context.successes() > 0) shouldBe true
            }
        }

        describe("a generator that throws while a sample is drawn") {

            it("is reported with the Kotest seed and the recipe by the overload that takes a factory") {
                val failure =
                    shouldThrow<AssertionError> {
                        checkAllWithRecipe(config, { session -> failingArb(session) }, pinned) { }
                    }

                failure.message shouldContain "java.lang.IllegalStateException: generation failed"
                failure.message shouldContain "Repeat this test by using seed 7"
                failure.message shouldContain "random-data-generator recipe"
                failure.message shouldContain "format=rdg-recipe"
                failure.cause.shouldBeInstanceOf<IllegalStateException>()
            }

            it("is reported with the Kotest seed and the recipe by the overload that takes an Arb") {
                val failure =
                    shouldThrow<AssertionError> {
                        checkAllWithRecipe(config, failingArb(config)) { }
                    }

                failure.message shouldContain "java.lang.IllegalStateException: generation failed"
                failure.message shouldContain "Repeat this test by using seed "
                failure.message shouldContain "format=rdg-recipe"
            }

            it("is reported with the Kotest seed when what it throws is an assertion error") {
                val arb = rdgArb<Int>(config) { _ -> Generator { throw AssertionError("drawing broke") } }

                val fromArb =
                    shouldThrow<AssertionError> { checkAllWithRecipe(config, arb, PropTestConfig(seed = 77L)) { } }
                val fromFactory =
                    shouldThrow<AssertionError> {
                        checkAllWithRecipe(config, { _ -> arb }, PropTestConfig(seed = 77L)) { }
                    }

                listOf(fromArb, fromFactory).forEach { failure ->
                    failure.message shouldContain "java.lang.AssertionError: drawing broke"
                    failure.message shouldContain "Repeat this test by using seed 77"
                    failure.message shouldContain "format=rdg-recipe"
                    failure.cause?.message shouldBe "drawing broke"
                }
            }

            it("leaves a cancellation that the generator throws as it is") {
                val cancellation = CancellationException("stopped")
                val arb = rdgArb<Int>(config) { _ -> Generator { throw cancellation } }

                shouldThrow<CancellationException> { checkAllWithRecipe(config, arb) { } } shouldBeSameInstanceAs
                    cancellation
            }
        }

        describe("a configuration without a recipe") {

            val overridden =
                GeneratorConfig
                    .builder()
                    .seed(
                        42L,
                    ).objectOverride(String::class.java, Generator { "x" })
                    .build()

            it("runs a property that passes") {
                checkAllWithRecipe(overridden, rdgIntArb(0, 10)) { value -> (value in 0..9) shouldBe true }
                checkAllWithRecipe(overridden, { _ -> rdgIntArb(0, 10) }) { value -> (value in 0..9) shouldBe true }
            }

            it("reports the failure of the property and says why there is no recipe") {
                val failures =
                    listOf(
                        shouldThrow<AssertionError> {
                            checkAllWithRecipe(overridden, rdgIntArb(0, 10)) { value -> value shouldBe -1 }
                        },
                        shouldThrow<AssertionError> {
                            checkAllWithRecipe(overridden, { _ -> rdgIntArb(0, 10) }) { value -> value shouldBe -1 }
                        },
                    )

                failures.forEach { failure ->
                    failure.message shouldContain "Property failed after"
                    failure.message shouldContain "random-data-generator recipe"
                    failure.message shouldContain "none: "
                    failure.message shouldContain "an override, an exclusion, a subtype mapping"
                    failure.message shouldNotContain "format=rdg-recipe"
                }
            }

            it("reports the failure of the property for a random source that no seed owns") {
                val callerOwned = GeneratorConfig.builder().random(Random(1L)).build()

                val failure =
                    shouldThrow<AssertionError> {
                        checkAllWithRecipe(callerOwned, rdgIntArb(0, 10)) { value -> value shouldBe -1 }
                    }

                failure.message shouldContain "Property failed after"
                failure.message shouldContain "none: Kotest integration requires a seed-owned GeneratorConfig"
            }

            it("is still rejected before sampling by the overload that takes a factory, where no seed owns it") {
                val callerOwned = GeneratorConfig.builder().random(Random(1L)).build()

                shouldThrow<IllegalArgumentException> {
                    checkAllWithRecipe(callerOwned, { _ -> rdgIntArb(0, 10) }) { }
                }
            }
        }
    })
