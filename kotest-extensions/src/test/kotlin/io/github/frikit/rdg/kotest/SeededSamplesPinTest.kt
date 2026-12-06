/*
 * Copyright (c) 2026 random-data-generator contributors
 *
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */
package io.github.frikit.rdg.kotest

import io.github.frikit.rdg.generator.Generator
import io.github.frikit.rdg.generator.GeneratorConfig
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.kotest.property.Arb
import io.kotest.property.RandomSource

/**
 * Pins the literal samples that a Kotest seed gives each `Arb`. A sample that moves here is a change of seeded
 * output: with the pinned core unchanged it is a defect, and after a move of the pinned core it is core's
 * change, which core's changelog lists.
 */
class SeededSamplesPinTest :
    DescribeSpec({

        describe("samples for a Kotest seed") {

            it("pins the range and pick arbitraries") {
                rdgIntArb(-50, 50).pinned(7L) shouldBe listOf(44, 19, 23, -40)
                rdgIntArb(-50, 50).pinned(11L) shouldBe listOf(5, 30, 16, -3)
                rdgLongArb(-5_000_000_000L, 5_000_000_000L).pinned(7L) shouldBe
                    listOf(1407754261L, 4330526138L, -2166634840L, 4257583148L)
                rdgDoubleArb(-1.0, 1.0).pinned(7L) shouldBe
                    listOf(0.3928486083490912, 0.877175705752079, 0.20337417610852748, -0.3089086304494013)
                rdgPickArb(listOf("a", "b", "c", "d", "e", "f", "g", "h")).pinned(7L) shouldBe
                    listOf("f", "h", "e", "c")
            }

            it("pins rdgArb for a numeric seed, a text seed and an unseeded configuration") {
                fun arb(config: GeneratorConfig) =
                    rdgArb(config) { sample -> Generator { sample.createRandom().nextInt(1000) } }

                arb(GeneratorConfig.builder().seed(42L).build()).pinned(7L) shouldBe listOf(943, 874, 493, 444)
                arb(GeneratorConfig.builder().seed("pin").build()).pinned(7L) shouldBe listOf(907, 639, 531, 765)
                arb(GeneratorConfig.defaults()).pinned(7L) shouldBe listOf(794, 69, 173, 710)
            }

            it("pins rdgReplayObjectArb") {
                val config = GeneratorConfig.builder().seed(42L).build()

                rdgReplayObjectArb<PinnedSample>(config)
                    .pinned(7L)
                    .map { sample -> listOf(sample.label, sample.count, sample.flag) } shouldBe
                    listOf(
                        listOf("GeJbokHTgYJzLtAHMk", -1812844373, true),
                        listOf("fiUVzOsXofTRQCyMcrcz", -691693379, false),
                        listOf("WJsdlONqp", 249671120, true),
                        listOf("HucvAUGhvXyahXLGHAz", -1652772612, false),
                    )
            }
        }
    })

private fun <T> Arb<T>.pinned(kotestSeed: Long): List<T> =
    samples(RandomSource.seeded(kotestSeed)).take(4).map { sample -> sample.value }.toList()

class PinnedSample {
    var label: String? = null
    var count: Int? = null
    var flag: Boolean? = null
}
