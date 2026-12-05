/*
 * Copyright (c) 2026 random-data-generator contributors
 *
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */
package io.github.frikit.rdg.dsl

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.shouldBe

/**
 * A rule's value fits its property. The compiler checks a rule for a property reference, whose lambda is typed
 * by the property: `rule(RuledAccount::balance) { "text" }` does not compile. A rule that the compiler cannot
 * check, one by name or one whose value type the caller widened, is checked when it runs.
 */
class RuleTypingTest :
    DescribeSpec({

        describe("a rule for a property reference") {

            it("types its lambda by the property, so an integer literal is the property's Long") {
                rdg<RuledAccount> { rule(RuledAccount::balance) { 1 } }.balance shouldBe 1L
            }

            it("accepts a subtype of the property's type") {
                rdg<RuledAccount> { rule(RuledAccount::tags) { arrayListOf("a", "b") } }.tags shouldBe listOf("a", "b")
            }

            it("fails with the property's name when the caller widens the value type") {
                val failure =
                    shouldThrow<RuntimeException> {
                        rdg<RuledAccount> { rule<Any?>(RuledAccount::balance) { "text" } }
                    }

                failure.messages() shouldContain
                    "The rule for 'balance' of ${RuledAccount::class.java.name} gave a java.lang.String, " +
                    "but the property holds a java.lang.Long"
            }
        }

        describe("a rule by name") {

            it("fails with the field's name when its value is of another type") {
                val failure =
                    shouldThrow<RuntimeException> {
                        rdg<RuledAccount> { rule("owner") { 42 } }
                    }

                failure.messages() shouldContain
                    "The rule for 'owner' of ${RuledAccount::class.java.name} gave a java.lang.Integer, " +
                    "but the property holds a java.lang.String"
            }

            it("fails the same way for a class that is filled field by field") {
                val failure =
                    shouldThrow<RuntimeException> {
                        rdg<RuledCounter> { rule("count") { "text" } }
                    }

                failure.messages() shouldContain
                    "The rule for 'count' of ${RuledCounter::class.java.name} gave a java.lang.String, " +
                    "but the property holds a java.lang.Integer"
            }

            it("accepts a value of the field's type and null for a nullable field") {
                val counter =
                    rdg<RuledCounter> {
                        rule("count") { 7 }
                        rule("note") { null }
                    }

                counter.count shouldBe 7
                counter.note shouldBe null
            }
        }
    })

private fun Throwable.messages(): List<String?> = generateSequence(this) { it.cause }.map { it.message }.toList()

data class RuledAccount(
    val owner: String,
    val balance: Long,
    val tags: List<String>,
)

class RuledCounter {
    var count: Int = 0
    var note: String? = "initial"
}
