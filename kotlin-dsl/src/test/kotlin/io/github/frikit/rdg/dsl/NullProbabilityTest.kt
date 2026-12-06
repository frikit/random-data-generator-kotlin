/*
 * Copyright (c) 2026 random-data-generator contributors
 *
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */
package io.github.frikit.rdg.dsl

import io.github.frikit.rdg.generator.GeneratorConfig
import io.github.frikit.rdg.generator.`object`.exception.ObjectGenerationException
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain

/**
 * What `objectNullProbability` does to a class that the construction adapter builds. Core applies it to every
 * member that is not primitive, has no override and carries no constraint that requires a value, also to a
 * member with a semantic name such as `street`. Core cannot see that a Kotlin parameter is not nullable, and the
 * adapter has no way to tell it, so such a parameter can resolve to `null`, which the adapter rejects.
 */
class NullProbabilityTest :
    DescribeSpec({

        val alwaysNull =
            GeneratorConfig
                .builder()
                .seed(7L)
                .objectNullProbability(1.0)
                .build()

        fun causes(failure: Throwable): String =
            generateSequence(failure) { it.cause }.joinToString(" | ") { it.message.orEmpty() }

        describe("objectNullProbability for a class that the adapter builds") {

            it("fails for a non-null parameter with a semantic name") {
                val failure = shouldThrow<ObjectGenerationException> { rdg<NullableAddress> { config(alwaysNull) } }

                causes(failure) shouldContain
                    "Kotlin non-null constructor parameter 'street' of ${NullableAddress::class.java.name} " +
                    "resolved to null"
            }

            it("fails for a non-null parameter of any other name") {
                val failure = shouldThrow<ObjectGenerationException> { rdg<NullableLabel> { config(alwaysNull) } }

                causes(failure) shouldContain
                    "Kotlin non-null constructor parameter 'label' of ${NullableLabel::class.java.name} " +
                    "resolved to null"
            }

            it("gives null to a nullable parameter") {
                rdg<NullableNote> { config(alwaysNull) }.note shouldBe null
            }

            it("leaves a non-null property that core fills as a field holding null, without a failure") {
                val filled = rdg<NullableFields> { config(alwaysNull) }

                @Suppress("USELESS_CAST")
                (filled.street as String?) shouldBe null
            }
        }
    })

data class NullableAddress(
    val street: String,
    val city: String,
)

data class NullableLabel(
    val label: String,
)

data class NullableNote(
    val note: String?,
)

class NullableFields {
    var street: String = ""
}
