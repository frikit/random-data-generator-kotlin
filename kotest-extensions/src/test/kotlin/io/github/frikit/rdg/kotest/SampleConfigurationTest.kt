/*
 * Copyright (c) 2026 random-data-generator contributors
 *
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */
package io.github.frikit.rdg.kotest

import io.github.frikit.rdg.generator.Generator
import io.github.frikit.rdg.generator.GeneratorConfig
import io.github.frikit.rdg.generator.base.IntGenerator
import io.github.frikit.rdg.generator.`object`.ObjectGenerator
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.types.shouldBeInstanceOf
import io.kotest.property.Arb
import io.kotest.property.RandomSource
import io.kotest.property.arbitrary.take
import java.util.Random

/**
 * Which configurations the `Arb`s sample: any that owns its seed, also one with an override, an exclusion or a
 * subtype mapping, which has no portable recipe. One that cannot be sampled is rejected when the `Arb` is created.
 */
class SampleConfigurationTest :
    DescribeSpec({

        fun seeded() = GeneratorConfig.builder().seed(42L)

        describe("a configuration without a portable recipe") {

            it("is sampled by rdgReplayObjectArb with a type override, a field override and an exclusion") {
                val config =
                    seeded()
                        .objectOverride(String::class.java, Generator { "ruled" })
                        .objectOverride(Customised::class.java, "count", Generator { 7 })
                        .objectExcludeField("skipped")
                        .build()

                val samples = rdgReplayObjectArb<Customised>(config).take(5, RandomSource.seeded(1L)).toList()

                samples.map { it.label }.toSet() shouldBe setOf("ruled")
                samples.map { it.count }.toSet() shouldBe setOf(7)
                samples.map { it.skipped }.toSet() shouldBe setOf(null)
            }

            it("is sampled by rdgReplayObjectArb with a subtype mapping") {
                val config = seeded().objectSubtype(Shape::class.java, Square::class.java).build()

                val samples = rdgReplayObjectArb<Drawing>(config).take(3, RandomSource.seeded(1L)).toList()

                samples.forEach { it.shape.shouldBeInstanceOf<Square>() }
            }

            it("is sampled by rdgReplayObjectArb for a generic root whose member of a type parameter has an override") {
                val config = seeded().objectOverride(GenericSample::class.java, "value", Generator { "ruled" }).build()

                rdgReplayObjectArb<GenericSample<String>>(config).sample(RandomSource.seeded(1L)).value.value shouldBe
                    "ruled"
            }

            it("is sampled by rdgArb") {
                val config = seeded().objectOverride(String::class.java, Generator { "ruled" }).build()

                val samples =
                    rdgArb(config) { sample -> ObjectGenerator(Customised::class.java, sample) }
                        .take(3, RandomSource.seeded(1L))
                        .toList()

                samples.map { it.label }.toSet() shouldBe setOf("ruled")
            }

            it("keeps the override's generator, with its state, so a replay needs that state at its start again") {
                var next = 0

                fun arb(): Arb<Customised> =
                    rdgReplayObjectArb(
                        seeded().objectOverride(Customised::class.java, "count", Generator { ++next }).build(),
                    )

                fun counts(arb: Arb<Customised>) = arb.take(3, RandomSource.seeded(7L)).map { it.count }.toList()

                val shared = arb()
                val first = counts(shared)
                val again = counts(shared)
                next = 0
                val restarted = counts(arb())

                first shouldBe listOf(1, 2, 3)
                again shouldBe listOf(4, 5, 6)
                restarted shouldBe first
            }

            it("takes the sample seeds of the same configuration without the override") {
                val config = seeded().objectOverride(String::class.java, Generator { "ruled" }).build()

                fun ints(source: GeneratorConfig) =
                    rdgArb(source) { sample -> IntGenerator(1, 1000, sample) }
                        .take(4, RandomSource.seeded(7L))
                        .toList()

                ints(config) shouldBe ints(seeded().build())
            }
        }

        describe("a configuration that cannot be sampled") {

            it("is rejected when rdgArb or rdgReplayObjectArb creates the Arb, not on the first sample") {
                val callerOwned = GeneratorConfig.builder().random(Random(42L)).build()

                val fromArb =
                    shouldThrow<IllegalArgumentException> {
                        rdgArb(callerOwned) { sample -> IntGenerator(1, 10, sample) }
                    }
                val fromObjectArb =
                    shouldThrow<IllegalArgumentException> { rdgReplayObjectArb<Customised>(callerOwned) }

                fromArb.message shouldContain "requires a seed-owned GeneratorConfig"
                fromObjectArb.message shouldContain "requires a seed-owned GeneratorConfig"
            }

            it("is rejected for each random source that a seed cannot replace") {
                val unreplayable =
                    listOf(
                        GeneratorConfig.builder().random(Random(42L)).build(),
                        GeneratorConfig.builder().randomFactory { Random(42L) }.build(),
                        GeneratorConfig.builder().secureRandom().build(),
                    )

                unreplayable.forEach { config ->
                    shouldThrow<IllegalArgumentException> {
                        rdgArb(config) { sample -> IntGenerator(1, 10, sample) }
                    }.message shouldContain "requires a seed-owned GeneratorConfig"
                    shouldThrow<IllegalArgumentException> { rdgReplayObjectArb<Customised>(config) }
                }
            }
        }

        describe("a range that cannot be sampled") {

            it("is rejected when rdgDoubleArb creates the Arb") {
                val unbounded = shouldThrow<IllegalArgumentException> { rdgDoubleArb(0.0, Double.POSITIVE_INFINITY) }
                val tooWide =
                    shouldThrow<IllegalArgumentException> { rdgDoubleArb(-Double.MAX_VALUE, Double.MAX_VALUE) }

                unbounded.message shouldContain "max - min must be finite"
                tooWide.message shouldContain "max - min must be finite"
            }
        }
    })

class Customised {
    var label: String? = null
    var count: Int = 0
    var skipped: String? = null
}

interface Shape

class Square : Shape {
    var side: Int = 0
}

class Drawing {
    var shape: Shape? = null
}
