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

            it("fails with the field's name for null where the property is not nullable") {
                val failures =
                    listOf(
                        shouldThrow<RuntimeException> { rdg<RuledCounter> { rule("label") { null } } },
                        shouldThrow<RuntimeException> { rdg<RuledCounter> { rule("count") { null } } },
                        shouldThrow<RuntimeException> { rdg<RuledLate> { rule("late") { null } } },
                        shouldThrow<RuntimeException> { rdg<RuledChild> { rule("inherited") { null } } },
                        shouldThrow<RuntimeException> { rdg<RuledBoundedText> { rule("entry") { null } } },
                        shouldThrow<RuntimeException> { rdg<RuledSlot<String>> { rule("item") { null } } },
                        shouldThrow<RuntimeException> { rdg<RuledDefiniteText> { rule("entry") { null } } },
                    )

                failures.map { failure -> failure.messages().last() } shouldBe
                    listOf(
                        "The rule for 'label' of ${RuledCounter::class.java.name} gave null, but the property is " +
                            "not nullable",
                        "The rule for 'count' of ${RuledCounter::class.java.name} gave null, but the property is " +
                            "not nullable",
                        "The rule for 'late' of ${RuledLate::class.java.name} gave null, but the property is not " +
                            "nullable",
                        "The rule for 'inherited' of ${RuledChild::class.java.name} gave null, but the property " +
                            "is not nullable",
                        "The rule for 'entry' of ${RuledBoundedText::class.java.name} gave null, but the property " +
                            "is not nullable",
                        "The rule for 'item' of ${RuledSlot::class.java.name} gave null, but the property is not " +
                            "nullable",
                        "The rule for 'entry' of ${RuledDefiniteText::class.java.name} gave null, but the property " +
                            "is not nullable",
                    )
            }

            it("fails for a value class that the property does not declare, also one that wraps null") {
                val failure =
                    shouldThrow<RuntimeException> { rdg<RuledCounter> { rule("label") { RuledMaybe(null) } } }

                failure.messages().last() shouldBe
                    "The rule for 'label' of ${RuledCounter::class.java.name} gave a ${RuledMaybe::class.java.name}, " +
                    "but the property holds a java.lang.String"
            }

            it("stores what the property's own value class wraps, as the field holds it") {
                val ids =
                    rdg<RuledIds> {
                        rule("any") { RuledAnyId("x") }
                        rule("maybe") { RuledMaybe(null) }
                        rule("count") { RuledCount(3) }
                    }

                ids.any.raw shouldBe "x"
                ids.maybe shouldBe RuledMaybe(null)
                ids.count shouldBe RuledCount(3)
            }

            it("accepts null where the property's type does not say that it holds none") {
                val platform = rdg<RuledPlatform> { rule("version") { null } }
                val unbounded = rdg<RuledOpenText> { rule("entry") { null } }
                val optional = rdg<RuledOptional<String>> { rule("item") { null } }

                (platform.version as String?) shouldBe null
                unbounded.entry shouldBe null
                optional.item shouldBe null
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
    var label: String = "initial"
}

class RuledLate {
    lateinit var late: String
}

open class RuledParent {
    var inherited: String = "initial"
}

class RuledChild : RuledParent() {
    var own: Int = 0
}

/** A property whose type comes from Java, so Kotlin does not know whether it holds `null`. */
class RuledPlatform {
    var version = System.getProperty("java.version")
}

/** A property of a type parameter whose bound rules `null` out for every binding. */
class RuledSlot<T : Any> {
    lateinit var item: T
}

open class RuledBounded<T : CharSequence>(
    initial: T,
) {
    var entry: T = initial
}

class RuledBoundedText : RuledBounded<String>("set")

/** A property of a type parameter without a bound, which may stand for a nullable type. */
open class RuledOpen<T>(
    initial: T,
) {
    var entry: T = initial
}

class RuledOpenText : RuledOpen<String?>("set")

/** A property that rules `null` out although its type parameter may stand for a nullable type. */
open class RuledDefinite<T>(
    initial: T & Any,
) {
    var entry: T & Any = initial
}

class RuledDefiniteText : RuledDefinite<String?>("set")

class RuledOptional<T : Any> {
    var item: T? = null
}

@JvmInline
value class RuledMaybe(
    val text: String?,
)

@JvmInline
value class RuledAnyId(
    val raw: Any,
)

@JvmInline
value class RuledCount(
    val count: Int,
)

/** Value classes in the three forms a field holds them: any object, a wrapped `null`, and the boxed class. */
class RuledIds {
    var any: RuledAnyId = RuledAnyId("initial")
    var maybe: RuledMaybe = RuledMaybe("initial")
    var count: RuledCount? = null
}
