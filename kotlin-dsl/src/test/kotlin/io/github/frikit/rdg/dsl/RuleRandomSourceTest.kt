/*
 * Copyright (c) 2026 random-data-generator contributors
 *
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */
package io.github.frikit.rdg.dsl

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.collections.shouldBeIn
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe

/**
 * A rule's lambda draws from a random source of its own, which follows the configuration's seed: the same seed
 * gives a rule the same sequence of values, and a rule's draws leave every other value as it was.
 */
class RuleRandomSourceTest :
    DescribeSpec({

        fun scored(seed: Long) =
            rdgList<Scored>(3) {
                config { seed(seed) }
                rule(Scored::score) { random.nextInt(1_000_000) }
            }

        describe("a rule's random source") {

            it("gives a seeded rule other values from object to object, and the same ones for the same seed") {
                val first = scored(42L)

                first.map { it.score }.toSet() shouldHaveSize 3
                scored(42L) shouldBe first
                scored(43L).map { it.score } shouldNotBe first.map { it.score }
            }

            it("pins the values a seed gives a field rule and a type rule") {
                scored(42L).map { it.score } shouldBe listOf(313235, 722999, 985700)
                rdgList<Scored>(3) {
                    config { seed(42L) }
                    ruleForType<Int> { random.nextInt(1_000_000) }
                }.map { it.score } shouldBe listOf(378883, 704060, 925369)
            }

            it("leaves the values of the other properties as they are without the rule") {
                val plain = rdgList<Scored>(3) { config { seed(42L) } }

                scored(42L).map { it.label to it.ratio } shouldBe plain.map { it.label to it.ratio }
            }

            it("gives each rule a stream of its own") {
                val pair =
                    rdg<ScoredPair> {
                        config { seed(42L) }
                        rule(ScoredPair::left) { random.nextLong() }
                        rule(ScoredPair::right) { random.nextLong() }
                    }
                val alone =
                    rdg<ScoredPair> {
                        config { seed(42L) }
                        rule(ScoredPair::right) { random.nextLong() }
                    }

                pair.left shouldNotBe pair.right
                pair.right shouldBe alone.right
            }

            it("reaches a rule by name and a type rule") {
                val scored =
                    rdg<Scored> {
                        config { seed(7L) }
                        rule("score") { random.nextInt(10, 20) }
                        ruleForType<String> { listOf("a", "b", "c")[random.nextInt(3)] }
                    }

                scored.score shouldBeIn (10 until 20).toList()
                scored.label shouldBeIn listOf("a", "b", "c")
            }

            it("is unseeded without a seed") {
                val scores =
                    (1..5).map { rdg<Scored> { rule(Scored::score) { random.nextInt() } }.score }

                scores.toSet().size shouldNotBe 1
            }
        }
    })

data class Scored(
    val label: String,
    val score: Int,
    val ratio: Double,
)

data class ScoredPair(
    val left: Long,
    val right: Long,
)
