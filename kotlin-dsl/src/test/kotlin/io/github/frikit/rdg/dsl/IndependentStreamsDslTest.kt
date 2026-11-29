/*
 * Copyright (c) 2026 random-data-generator contributors
 *
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */
package io.github.frikit.rdg.dsl

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe

class IndependentStreamsDslTest :
    DescribeSpec({
        it("an unrelated Kotlin rule does not perturb the other seeded fields") {
            val plain =
                rdgList<StreamFixture>(5) {
                    config {
                        seed(42L)
                    }
                }
            val customized =
                rdgList<StreamFixture>(5) {
                    config {
                        seed(42L)
                    }
                    rule(StreamFixture::name) { "fixed" }
                }
            plain.map { it.age } shouldBe customized.map { it.age }
            plain.map { it.values } shouldBe customized.map { it.values }
        }
    })

data class StreamFixture(
    val name: String,
    val age: Int,
    val values: List<Int>,
)
