/*
 * Copyright (c) 2026 random-data-generator contributors
 *
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */
package io.github.frikit.rdg.dsl

import io.github.frikit.rdg.generator.`object`.exception.ObjectGenerationException
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.types.shouldBeSameInstanceAs
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size

/**
 * Shapes of Kotlin classes that the construction adapter builds, and what it does with the values that it passes
 * to their constructors.
 */
class KotlinConstructionShapesTest :
    DescribeSpec({

        describe("default parameters") {

            it("builds a class of var properties with one default through its primary constructor") {
                val ordinary = rdg<VarWithDefault> { config { seed(7L) } }

                ordinary.label shouldBe "fixed"
                ordinary shouldBe rdg<VarWithDefault> { config { seed(7L) } }
            }

            it("lets a rule replace the default of such a class") {
                rdg<VarWithDefault> { rule(VarWithDefault::label) { "ruled" } }.label shouldBe "ruled"
            }

            it("keeps the default of a value class that is generated itself, and runs its init block") {
                rdg<DefaultedCode>() shouldBe DefaultedCode("fixed")
                rdg<DefaultedCodes> { config { seed(7L) } }.codes.toSet() shouldBe setOf(DefaultedCode("fixed"))
                rdg<DefaultedCount>() shouldBe DefaultedCount(3)
            }

            it("lets a rule replace the default of a value class") {
                rdg<DefaultedCode> { rule("text") { "ruled" } } shouldBe DefaultedCode("ruled")
            }
        }

        describe("singletons") {

            it("returns the instance of an object in a private class") {
                rdg<HiddenSignal> { config { seed(7L) } } shouldBeSameInstanceAs HiddenSignal.stop()
                rdg<HiddenSingleton>() shouldBeSameInstanceAs HiddenSingleton
            }

            it("returns the instance of a companion object in a private class") {
                rdg<HiddenHost.Companion>() shouldBeSameInstanceAs HiddenHost.Companion
            }
        }

        describe("a class with only secondary constructors") {

            it("fails with what to do, not with advice to add the module that is already there") {
                val failure = shouldThrow<ObjectGenerationException> { rdg<SecondaryOnly>() }

                failure.messages() shouldContain
                    "Kotlin type ${SecondaryOnly::class.java.name} has a val and no primary constructor to build it " +
                    "through; register a type rule for it"
            }

            it("is generated from a type rule") {
                rdg<SecondaryOnly> { ruleForType<SecondaryOnly> { SecondaryOnly(3) } }.label shouldBe "3"
            }
        }

        describe("constraints inside a value class") {

            it("meets a getter's constraint on the wrapped property of a nested value class") {
                rdg<GetterSizedCode> { config { seed(7L) } }.text.length shouldBe 3
                rdg<GetterSizedHolder> { config { seed(7L) } }.code.text.length shouldBe 3
            }

            it("meets the constraints of the parameter and of the field of the wrapped property together") {
                val root = rdg<DoublyConstrainedCode> { config { seed(7L) } }
                val nested = rdg<DoublyConstrainedHolder> { config { seed(7L) } }

                root.text.length shouldBe 3
                nested.code.text.length shouldBe 3
                nested.code.text.isBlank() shouldBe false
            }
        }
    })

private fun Throwable.messages(): List<String?> = generateSequence(this) { it.cause }.map { it.message }.toList()

data class VarWithDefault(
    var id: Int,
    var label: String = "fixed",
)

@JvmInline
value class DefaultedCode(
    val text: String = "fixed",
) {
    init {
        require(text.isNotBlank()) { "blank code" }
    }
}

data class DefaultedCodes(
    val codes: List<DefaultedCode>,
)

@JvmInline
value class DefaultedCount(
    val count: Int = 3,
)

private sealed class HiddenSignal {
    private data object Stop : HiddenSignal()

    companion object {
        fun stop(): HiddenSignal = Stop
    }
}

private object HiddenSingleton

private class HiddenHost {
    companion object
}

class SecondaryOnly {
    val label: String

    constructor(number: Int) {
        label = number.toString()
    }

    constructor(text: String, repeat: Int) {
        label = text.repeat(repeat)
    }
}

@JvmInline
value class GetterSizedCode(
    @get:Size(min = 3, max = 3) val text: String,
)

data class GetterSizedHolder(
    val code: GetterSizedCode,
)

@JvmInline
value class DoublyConstrainedCode(
    @param:NotBlank @field:Size(min = 3, max = 3) val text: String,
)

data class DoublyConstrainedHolder(
    val code: DoublyConstrainedCode,
)
