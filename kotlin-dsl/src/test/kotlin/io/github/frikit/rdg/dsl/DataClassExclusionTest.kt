/*
 * Copyright (c) 2026 random-data-generator contributors
 *
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */
package io.github.frikit.rdg.dsl

import io.github.frikit.rdg.generator.GeneratorConfig
import io.github.frikit.rdg.generator.`object`.ObjectGenerator
import io.github.frikit.rdg.generator.`object`.exception.ObjectGenerationException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Exclusions apply to immutable Kotlin data classes, which are built through the
 * primary-constructor adapter.
 */
class DataClassExclusionTest {
    @Test
    fun excludedNullableConstructorPropertyIsNullAndNestedSameNamedPropertyIsGenerated() {
        val customer =
            rdg<ExcludedDataCustomer> {
                exclude(ExcludedDataCustomer::name)
            }

        assertNull(customer.name, "an excluded nullable constructor property must receive null")
        assertFalse(customer.company.name.isBlank(), "exclusions are scoped to the root type")
    }

    @Test
    fun excludedOptionalConstructorPropertyKeepsItsDefault() {
        val customer =
            rdg<ExcludedDataCustomer> {
                exclude(ExcludedDataCustomer::tier)
            }

        assertEquals("standard", customer.tier, "an excluded optional constructor property keeps its default")
    }

    @Test
    fun excludedRequiredNonNullConstructorPropertyFailsWhenTheGeneratorIsBuilt() {
        val failure =
            assertThrows(IllegalArgumentException::class.java) {
                rdgGenerator<ExcludedDataCompany> {
                    exclude(ExcludedDataCompany::name)
                }
            }

        assertEquals(
            "Cannot exclude 'name' of ${ExcludedDataCompany::class.java.name}: its constructor parameter is " +
                "required and not nullable; give the parameter a default, make it nullable, or register a rule " +
                "instead",
            failure.message,
        )
    }

    @Test
    fun excludedComponentOfAJvmRecordIsLeftToCoreWhichBuildsARecordItself() {
        val row = rdg<ExcludedRecordRow> { exclude(ExcludedRecordRow::count) }

        assertEquals(0, row.count, "core gives an excluded primitive component its default")
    }

    @Test
    fun excludedReferenceComponentOfAJvmRecordStillFailsWhenAnObjectIsGenerated() {
        val failure =
            assertThrows(ObjectGenerationException::class.java) {
                rdg<ExcludedRecordName> { exclude(ExcludedRecordName::name) }
            }

        assertTrue(
            generateSequence<Throwable>(failure) { it.cause }.any { it.message.orEmpty().contains("parameter name") },
            "the record's constructor rejects the null that core passes: $failure",
        )
    }

    @Test
    fun ruleForAValueClassComponentOfAJvmRecordMayGiveTheValueClass() {
        val row = rdg<ExcludedRecordCode> { rule(ExcludedRecordCode::code) { RecordCode("abc") } }

        assertEquals(RecordCode("abc"), row.code)
    }

    @Test
    fun excludedRequiredNonNullConstructorPropertyOfANestedTypeFailsWhenAnObjectIsGenerated() {
        val failure =
            assertThrows(ObjectGenerationException::class.java) {
                ObjectGenerator(
                    ExcludedDataCustomer::class.java,
                    GeneratorConfig.builder().objectExcludeField("name").build(),
                ).generate()
            }

        assertTrue(
            generateSequence<Throwable>(
                failure,
            ) { it.cause }.any { it.message.orEmpty().contains("required and not nullable") },
            "the failure must name the excluded required parameter: $failure",
        )
    }
}

data class ExcludedDataCustomer(
    val name: String?,
    val company: ExcludedDataCompany,
    val tier: String = "standard",
)

data class ExcludedDataCompany(
    val name: String,
)

@JvmRecord
data class ExcludedRecordRow(
    val count: Int,
)

@JvmRecord
data class ExcludedRecordName(
    val name: String,
)

@JvmInline
value class RecordCode(
    val text: String,
)

@JvmRecord
data class ExcludedRecordCode(
    val code: RecordCode,
)
