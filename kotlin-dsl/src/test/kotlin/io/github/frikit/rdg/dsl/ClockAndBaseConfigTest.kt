/*
 * Copyright (c) 2026 random-data-generator contributors
 *
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */
package io.github.frikit.rdg.dsl

import io.github.frikit.rdg.generator.GeneratorConfig
import io.github.frikit.rdg.generator.`object`.ObjectGenerator
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.kotest.matchers.types.shouldBeSameInstanceAs
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale
import java.util.Random
import java.util.TimeZone

/**
 * With a seed and a fixed clock, the DSL gives the same values on any day and in any time zone, and a
 * configuration that was built elsewhere reaches the DSL with every setting it holds.
 */
class ClockAndBaseConfigTest :
    DescribeSpec({

        val december = Clock.fixed(Instant.parse("2026-12-05T10:00:00Z"), ZoneOffset.UTC)
        val june = Clock.fixed(Instant.parse("2027-06-01T10:00:00Z"), ZoneOffset.UTC)

        fun <R> inTimeZone(
            id: String,
            block: () -> R,
        ): R {
            val before = TimeZone.getDefault()
            TimeZone.setDefault(TimeZone.getTimeZone(id))
            return try {
                block()
            } finally {
                TimeZone.setDefault(before)
            }
        }

        fun customer(clock: Clock) =
            rdg<DatedCustomer> {
                config {
                    seed(42L)
                    clock(clock)
                }
            }

        describe("config { clock(...) }") {

            it("gives a seed the same clock-relative values in any default time zone") {
                val london = inTimeZone("Europe/London") { customer(december) }
                val kiritimati = inTimeZone("Pacific/Kiritimati") { customer(december) }

                kiritimati shouldBe london
            }

            it("pins the clock-relative values of a seed and a fixed clock") {
                customer(december) shouldBe
                    DatedCustomer(
                        label = "tuFDBcgbkWeYBMV",
                        birthDate = LocalDate.parse("1952-11-22"),
                        createdAt = Instant.parse("2021-12-21T00:48:31.245Z"),
                        updatedAt = Instant.parse("2024-11-26T00:16:30.625Z"),
                    )
            }

            it("moves the clock-relative values with the clock, and no other value") {
                val later = customer(june)

                later.label shouldBe customer(december).label
                later.birthDate shouldNotBe customer(december).birthDate
                later.createdAt shouldNotBe customer(december).createdAt
            }

            it("is the clock of a configuration that rdgConfig builds") {
                rdgConfig { clock(december) }.clock shouldBeSameInstanceAs december
            }
        }

        describe("a base configuration") {

            val base =
                GeneratorConfig
                    .builder()
                    .seed(7L)
                    .locale(Locale.GERMANY)
                    .clock(december)
                    .stringLength(3, 3)
                    .objectSubtype(BaseTag::class.java, BaseTagImpl::class.java)
                    .build()

            it("reaches rdg<T>() with every setting, also one that ConfigScope has no function for") {
                val generated = rdg<BaseConfigured> { config(base) }

                generated.label.length shouldBe 3
                generated.tag.shouldBeInstanceOf<BaseTagImpl>()
                generated shouldBe
                    ObjectGenerator(
                        BaseConfigured::class.java,
                        base.toBuilder().objectOverrideDefaultInitialization(true).build(),
                    ).generate()
            }

            it("takes the settings of the block after those of the base") {
                val reseeded = rdg<BaseConfigured> { config(base) { seed(8L) } }

                reseeded.label.length shouldBe 3
                reseeded shouldNotBe rdg<BaseConfigured> { config(base) }
                reseeded shouldBe rdg<BaseConfigured> { config(base) { seed(8L) } }
            }

            it("replaces what config and maxDepth set before it, and keeps the rules") {
                val generated =
                    rdg<BaseConfigured> {
                        config { stringLength(9, 9) }
                        rule(BaseConfigured::count) { 5 }
                        config(base)
                    }

                generated.label.length shouldBe 3
                generated.count shouldBe 5
            }

            it("still replaces property initializers, as the DSL does without a base") {
                rdg<InitializedLabel> { config(base) }.label shouldNotBe "initial"
            }

            it("is the start of a configuration that rdgConfig derives, and is left as it was") {
                val derived = rdgConfig(base) { clock(june) }

                derived.clock shouldBeSameInstanceAs june
                derived.locale shouldBe Locale.GERMANY
                derived.seed.asLong shouldBe 7L
                derived.objectSubtypes shouldBe mapOf(BaseTag::class.java to BaseTagImpl::class.java)
                base.clock shouldBeSameInstanceAs december
            }

            it("gives a rule the caller's own random source where the base holds one") {
                val callerOwned = Random(5L)
                var seen: Random? = null

                rdg<Scored> {
                    config(GeneratorConfig.builder().random(callerOwned).build())
                    rule(Scored::score) {
                        seen = random
                        1
                    }
                }

                seen shouldBeSameInstanceAs callerOwned
            }
        }
    })

data class DatedCustomer(
    val label: String,
    val birthDate: LocalDate,
    val createdAt: Instant,
    val updatedAt: Instant,
)

data class BaseConfigured(
    val label: String,
    val count: Int,
    val tag: BaseTag,
)

interface BaseTag

data class BaseTagImpl(
    val id: Int,
) : BaseTag

class InitializedLabel {
    var label: String = "initial"
}
