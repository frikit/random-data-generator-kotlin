/*
 * Copyright (c) 2026 random-data-generator contributors
 *
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */
package io.github.frikit.rdg.kotest

import io.github.frikit.rdg.generator.GeneratorConfig
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.assertions.throwables.shouldThrowAny
import io.kotest.common.ExperimentalKotest
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.ints.shouldBeInRange
import io.kotest.matchers.ints.shouldBeLessThan
import io.kotest.matchers.longs.shouldBeInRange
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.property.PropTestConfig
import io.kotest.property.RandomSource
import io.kotest.property.arbitrary.IntShrinker
import io.kotest.property.checkAll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlin.math.nextDown

@OptIn(ExperimentalKotest::class)
class RdgShrinkingArbTest :
    DescribeSpec({

        describe("rdgIntArb") {

            it("stays within the half-open range") {
                val samples =
                    rdgIntArb(10, 20)
                        .samples(RandomSource.seeded(1L))
                        .take(500)
                        .map { it.value }
                        .toList()
                samples.forEach { it shouldBeInRange 10..19 }
            }

            it("replays deterministically from the same Kotest seed") {
                val first =
                    rdgIntArb(1, 1_000_000)
                        .samples(RandomSource.seeded(99L))
                        .take(50)
                        .map { it.value }
                        .toList()
                val second =
                    rdgIntArb(1, 1_000_000)
                        .samples(RandomSource.seeded(99L))
                        .take(50)
                        .map { it.value }
                        .toList()
                first shouldBe second
            }

            it("offers only the in-range edge cases including the attainable bounds") {
                val arb = rdgIntArb(10, 20)
                val edges =
                    (1..200)
                        .mapNotNull { arb.edgecase(RandomSource.seeded(it.toLong()))?.value }
                        .toSet()
                edges shouldBe setOf(10, 19)
            }

            it("shrinks a failing property to the smallest counterexample") {
                val failure =
                    shouldThrowAny {
                        checkAll(PropTestConfig(seed = 4242L), rdgIntArb(0, 1000)) { value ->
                            value shouldBeLessThan 500
                        }
                    }
                val message = failure.message ?: ""
                message shouldContain Regex("""Arg 0: 500 \(shrunk from \d+\)""")
            }

            it("rejects equal bounds at creation time") {
                shouldThrow<IllegalArgumentException> { rdgIntArb(5, 5) }
            }
        }

        describe("rdgLongArb") {

            it("stays within the half-open range and replays deterministically") {
                val first =
                    rdgLongArb(10L, 1_000_000L)
                        .samples(RandomSource.seeded(7L))
                        .take(200)
                        .map { it.value }
                        .toList()
                val second =
                    rdgLongArb(10L, 1_000_000L)
                        .samples(RandomSource.seeded(7L))
                        .take(200)
                        .map { it.value }
                        .toList()
                first shouldBe second
                first.forEach { it shouldBeInRange 10L..999_999L }
            }

            it("shrinks a failing property to the smallest counterexample") {
                val failure =
                    shouldThrowAny {
                        checkAll(PropTestConfig(seed = 4242L), rdgLongArb(0L, 1000L)) { value ->
                            (value < 500L).shouldBeTrue()
                        }
                    }
                val message = failure.message ?: ""
                message shouldContain Regex("""Arg 0: 500L \(shrunk from \d+L\)""")
            }

            it("rejects equal bounds at creation time") {
                shouldThrow<IllegalArgumentException> { rdgLongArb(5L, 5L) }
            }
        }

        describe("a range below zero") {

            it("offers an int inside the range the endpoint nearest zero and the values next to it") {
                val sample = rdgIntArb(-100, -90).sample(RandomSource.seeded(7L))

                sample.value shouldBe -96
                sample.shrinks.children.value
                    .map { it.value() } shouldBe listOf(-91, -92, -93, -94, -95)
            }

            it("offers a long inside the range the endpoint nearest zero and the values next to it") {
                val sample = rdgLongArb(-100L, -90L).sample(RandomSource.seeded(7L))

                sample.value shouldBe -99L
                sample.shrinks.children.value
                    .map { it.value() } shouldBe listOf(-91L, -94L, -95L, -96L, -97L, -98L)
            }

            it("offers nothing for the endpoint nearest zero, and only nearer values for the farthest") {
                val samples = rdgIntArb(-100, -90).samples(RandomSource.seeded(1L)).take(500).toList()
                val nearest = samples.first { it.value == -91 }
                val farthest = samples.first { it.value == -100 }

                nearest.shrinks.children.value shouldBe emptyList()
                farthest.shrinks.children.value
                    .map { it.value() } shouldBe listOf(-91, -95, -96, -97, -98, -99)
            }

            it("keeps the candidates of Kotest where a wide range has some, and adds the nearer ones") {
                val sample =
                    rdgIntArb(-2000, -999)
                        .samples(RandomSource.seeded(3L))
                        .first { it.value < -1500 }
                val candidates =
                    sample.shrinks.children.value
                        .map { it.value() }

                candidates.first() shouldBe sample.value * 2 / 3
                candidates.drop(1) shouldBe listOf(-1000) + (sample.value + 5 downTo sample.value + 1)
            }

            it("shrinks a property that fails for every value to the endpoint nearest zero") {
                val ofInts =
                    shouldThrowAny {
                        checkAll(PropTestConfig(seed = 7L), rdgIntArb(-100, -90)) { value -> value shouldBe 0 }
                    }
                val ofLongs =
                    shouldThrowAny {
                        checkAll(PropTestConfig(seed = 7L), rdgLongArb(-100L, -90L)) { value -> value shouldBe 0L }
                    }

                (ofInts.message ?: "") shouldContain Regex("""Arg 0: -91( \(shrunk from -\d+\))?""")
                (ofLongs.message ?: "") shouldContain Regex("""Arg 0: -91L( \(shrunk from -\d+L\))?""")
            }

            it("leaves the candidates of a range that reaches zero or lies above it as Kotest gives them") {
                val across = rdgIntArb(-50, 51).samples(RandomSource.seeded(1L)).first { it.value < -5 }
                val above = rdgIntArb(91, 101).samples(RandomSource.seeded(1L)).first { it.value in 97..99 }

                across.shrinks.children.value
                    .map { it.value() } shouldBe
                    IntShrinker(-50..50).shrink(across.value)
                above.shrinks.children.value
                    .map { it.value() } shouldBe
                    IntShrinker(91..100).shrink(above.value)
            }
        }

        describe("rdgDoubleArb") {

            it("stays within the half-open range and replays deterministically") {
                val first =
                    rdgDoubleArb(0.5, 2.5)
                        .samples(RandomSource.seeded(11L))
                        .take(200)
                        .map { it.value }
                        .toList()
                val second =
                    rdgDoubleArb(0.5, 2.5)
                        .samples(RandomSource.seeded(11L))
                        .take(200)
                        .map { it.value }
                        .toList()
                first shouldBe second
                first.forEach { (it >= 0.5 && it < 2.5).shouldBeTrue() }
            }

            it("proposes only in-range shrink candidates") {
                val arb = rdgDoubleArb(250.0, 1000.0)
                val candidates =
                    (1..50).flatMap { seed ->
                        val sample = arb.sample(RandomSource.seeded(seed.toLong()))
                        sample.shrinks.children.value
                            .map { it.value() }
                    }
                candidates.shouldNotBeEmpty()
                candidates.forEach { (it >= 250.0 && it < 1000.0).shouldBeTrue() }
            }

            it("offers only in-range edge cases") {
                val arb = rdgDoubleArb(0.5, 2.5)
                val edges =
                    (1..200)
                        .mapNotNull { arb.edgecase(RandomSource.seeded(it.toLong()))?.value }
                        .toSet()
                edges.forEach { (it >= 0.5 && it < 2.5).shouldBeTrue() }
                edges shouldBe setOf(0.5, 2.5.nextDown(), 1.0)
            }

            it("rejects equal bounds at creation time") {
                shouldThrow<IllegalArgumentException> { rdgDoubleArb(1.5, 1.5) }
            }
        }

        describe("rdgPickArb") {

            it("samples only source elements and replays deterministically") {
                val source = listOf("basic", "premium", "enterprise")
                val first =
                    rdgPickArb(source)
                        .samples(RandomSource.seeded(21L))
                        .take(100)
                        .map { it.value }
                        .toList()
                val second =
                    rdgPickArb(source)
                        .samples(RandomSource.seeded(21L))
                        .take(100)
                        .map { it.value }
                        .toList()
                first shouldBe second
                first.forEach { (it in source).shouldBeTrue() }
            }

            it("uses the first element as the edge case") {
                val arb = rdgPickArb(listOf("alpha", "beta", "gamma"))
                val edges =
                    (1..50)
                        .mapNotNull { arb.edgecase(RandomSource.seeded(it.toLong()))?.value }
                        .toSet()
                edges shouldBe setOf("alpha")
            }

            it("shrinks selections toward the earliest failing source element") {
                val source = (0 until 100).toList()
                val failure =
                    shouldThrowAny {
                        checkAll(PropTestConfig(seed = 4242L), rdgPickArb(source)) { value ->
                            value shouldBeLessThan 50
                        }
                    }
                val message = failure.message ?: ""
                message shouldContain Regex("""Arg 0: 50 \(shrunk from \d+\)""")
            }

            it("rejects an empty source at creation time") {
                shouldThrow<IllegalArgumentException> { rdgPickArb(emptyList<String>()) }
            }
        }

        describe("parallel property isolation") {

            it("concurrent object sampling matches serial replay for each Kotest source") {
                val config = GeneratorConfig.builder().seed(42L).build()
                val expected =
                    (0 until 8).map { index ->
                        rdgReplayObjectArb<SamplePojo>(config)
                            .samples(RandomSource.seeded(1000L + index))
                            .take(25)
                            .map { it.value.name to it.value.age }
                            .toList()
                    }

                val actual =
                    coroutineScope {
                        (0 until 8)
                            .map { index ->
                                async(Dispatchers.Default) {
                                    rdgReplayObjectArb<SamplePojo>(config)
                                        .samples(RandomSource.seeded(1000L + index))
                                        .take(25)
                                        .map { it.value.name to it.value.age }
                                        .toList()
                                }
                            }.awaitAll()
                    }

                actual shouldBe expected
            }

            it("concurrent primitive sampling matches serial replay for each Kotest source") {
                val expected =
                    (0 until 8).map { index ->
                        rdgIntArb(0, 1_000_000)
                            .samples(RandomSource.seeded(2000L + index))
                            .take(100)
                            .map { it.value }
                            .toList()
                    }

                val actual =
                    coroutineScope {
                        (0 until 8)
                            .map { index ->
                                async(Dispatchers.Default) {
                                    rdgIntArb(0, 1_000_000)
                                        .samples(RandomSource.seeded(2000L + index))
                                        .take(100)
                                        .map { it.value }
                                        .toList()
                                }
                            }.awaitAll()
                    }

                actual shouldBe expected
            }
        }
    })
