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
 * output: with the pinned core unchanged it is a finding, and after a move of the pinned core it is core's
 * change, which core's changelog lists.
 */
class SeededSamplesPinTest :
    DescribeSpec({

        describe("samples for a Kotest seed") {

            it("pins the range and pick arbitraries") {
                rdgIntArb(-50, 50).pinned(7L) shouldBe listOf(-47, -6, -8, 44)
                rdgIntArb(-50, 50).pinned(11L) shouldBe listOf(23, 47, -1, -24)
                rdgLongArb(-5_000_000_000L, 5_000_000_000L).pinned(7L) shouldBe
                    listOf(-1756282966L, -1142392280L, -2495234421L, 1448162863L)
                rdgDoubleArb(-1.0, 1.0).pinned(7L) shouldBe
                    listOf(-0.7264658047459789, 0.7377609012460344, 0.537801561967898, 0.576412744036674)
                rdgPickArb(listOf("a", "b", "c", "d", "e", "f", "g", "h")).pinned(7L) shouldBe
                    listOf("b", "g", "g", "g")
            }

            it("pins rdgArb for a numeric seed, a text seed and an unseeded configuration") {
                fun arb(config: GeneratorConfig) =
                    rdgArb(config) { sample -> Generator { sample.createRandom().nextInt(1000) } }

                arb(GeneratorConfig.builder().seed(42L).build()).pinned(7L) shouldBe listOf(585, 990, 809, 476)
                arb(GeneratorConfig.builder().seed("pin").build()).pinned(7L) shouldBe listOf(778, 806, 783, 731)
                arb(GeneratorConfig.defaults()).pinned(7L) shouldBe listOf(103, 544, 842, 294)
            }

            it("pins rdgReplayObjectArb") {
                val config = GeneratorConfig.builder().seed(42L).build()

                rdgReplayObjectArb<PinnedSample>(config)
                    .pinned(7L)
                    .map { sample -> listOf(sample.label, sample.count, sample.flag) } shouldBe
                    listOf(
                        listOf("CvTBzzoXDWSJwgryWi", 168436142, false),
                        listOf("kOwRZ", 443807400, false),
                        listOf("umkIaMMNVZmRvBNsy", -585708699, true),
                        listOf("bzJNQGUXHMN", -682054004, true),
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
