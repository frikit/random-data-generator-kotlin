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
 * What `objectNullProbability` does to Kotlin classes. Core applies it to every member that is not primitive, has
 * no override and carries no constraint that requires a value, also to a member with a semantic name such as
 * `street`. Where it draws `null`, the construction adapter tells core which members Kotlin declares non-null, and
 * those get a value: a constructor parameter, whether the adapter or core calls the constructor, and a property
 * that core fills as a field, also one that a superclass declares. A member that Kotlin declares nullable, and a
 * member of a Java class, can still be `null`.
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

            it("gives a value to a non-null parameter with a semantic name, the one it has at probability zero") {
                rdg<NullableAddress> { config(alwaysNull) } shouldBe NullableAddress("1007 Roosevelt Cir", "Oceanside")
                rdg<NullableAddress> { config { seed(7L) } } shouldBe NullableAddress("1007 Roosevelt Cir", "Oceanside")
            }

            it("gives a value to a non-null parameter of any other name") {
                rdg<NullableLabel> { config(alwaysNull) } shouldBe NullableLabel("IowVUB")
            }

            it("gives null to a nullable parameter") {
                rdg<NullableNote> { config(alwaysNull) }.note shouldBe null
            }

            it("gives a value to a non-null property that core fills as a field") {
                rdg<NullableFields> { config(alwaysNull) }.street shouldBe "9308 Cedar Mews"
            }

            it("gives a value to a non-null property that a superclass declares, and null to a nullable one") {
                val built = rdg<RequiredSubclass> { config(alwaysNull) }
                val filled = rdg<RequiredFieldSubclass> { config(alwaysNull) }

                built.street shouldBe "9308 Cedar Mews"
                built.note shouldBe null
                filled.street shouldBe "9308 Cedar Mews"
                filled.label shouldBe "uToFdZwOo"
                filled.note shouldBe null
            }

            it("gives a value to a non-null parameter of a constructor that core calls itself") {
                val varParameters = rdg<VarParameters> { config(alwaysNull) }

                varParameters.street shouldBe "9308 Cedar Mews"
                varParameters.label shouldBe "inDVCfWpL"
            }

            it("gives a value to a non-null value class, and keeps null inside one over a nullable value") {
                rdg<RequiredValueClasses> { config(alwaysNull) } shouldBe
                    RequiredValueClasses(KEmailAddress("hperry@example.net"), KNote(null), null)
                rdg<RequiredValueClassField> { config(alwaysNull) }.id shouldBe KUserId("5255265450806996588")
            }

            it("gives a value to the parameter of a value class that is generated itself") {
                rdg<KUserId> { config(alwaysNull) } shouldBe KUserId("OtMnkWlHAlMPWiUvN")
            }

            it("gives a value to a type parameter with a bound that is not nullable") {
                rdg<BoundedParameterHolder> { config(alwaysNull) }.inner.label shouldBe "YchcA"
            }

            it("still fails for a type parameter without such a bound, which may stand for a nullable type") {
                val failure =
                    shouldThrow<ObjectGenerationException> { rdg<BareParameterHolder> { config(alwaysNull) } }

                causes(failure) shouldContain
                    "Kotlin non-null constructor parameter 'label' of ${BareParameter::class.java.name} " +
                    "resolved to null"
            }

            it("leaves a member of a Java class null") {
                rdg<JavaLabel> { config(alwaysNull) }.text shouldBe null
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

open class RequiredSuperclass {
    var street: String = ""
    var note: String? = "note"
}

class RequiredSubclass(
    val id: String,
) : RequiredSuperclass()

class RequiredFieldSubclass : RequiredSuperclass() {
    var label: String = ""
}

class VarParameters(
    var street: String,
    var label: String,
)

data class RequiredValueClasses(
    val email: KEmailAddress,
    val note: KNote,
    val backup: KUserId?,
)

class RequiredValueClassField {
    var id: KUserId = KUserId("")
}

data class BoundedParameter<T : CharSequence>(
    val label: T,
)

data class BoundedParameterHolder(
    val inner: BoundedParameter<String>,
)

data class BareParameter<T>(
    val label: T,
)

data class BareParameterHolder(
    val inner: BareParameter<String>,
)
