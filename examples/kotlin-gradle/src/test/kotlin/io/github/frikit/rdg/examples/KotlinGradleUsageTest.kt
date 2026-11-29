/*
 * Copyright (c) 2026 random-data-generator contributors
 *
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */
package io.github.frikit.rdg.examples

import io.github.frikit.rdg.dsl.rdg
import io.github.frikit.rdg.dsl.rdgList
import io.github.frikit.rdg.generator.GeneratorConfig
import io.github.frikit.rdg.generator.Generators
import io.github.frikit.rdg.generator.user.EmailGenerator
import io.github.frikit.rdg.kotest.rdgArb
import io.kotest.property.arbitrary.take
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class KotlinGradleUsageTest {
    @Test
    fun `core can generate fixture data from kotlin`() {
        val fixture =
            UserFixture(
                name = Generators.ofFullName().generate(),
                email = Generators.ofEmail().generate(),
                country = Generators.ofCountry().generate(),
            )

        assertTrue(fixture.email.contains("@"))
        assertFalse(fixture.name.isBlank())
    }

    @Test
    fun `kotest extension is consumable from kotlin example`() {
        val samples =
            rdgArb(GeneratorConfig.defaults()) { config -> EmailGenerator(config) }
                .take(10)
                .toList()

        assertEquals(10, samples.size)
        samples.forEach { assertTrue(it.contains("@")) }
    }

    @Test
    fun `kotlin dsl is consumable from kotlin example`() {
        val fixture =
            rdg<DslUserFixture> {
                rule("name") { "Ada Lovelace" }
                rule("email") { "ada@example.test" }
                rule("country") { "United Kingdom" }
            }
        val fixtures =
            rdgList<DslUserFixture>(2) {
                rule("name") { "Grace Hopper" }
                rule("email") { "grace@example.test" }
                rule("country") { "United States" }
            }

        assertEquals("Ada Lovelace", fixture.name)
        assertEquals(2, fixtures.size)
        fixtures.forEach { assertEquals("Grace Hopper", it.name) }
    }

    @Test
    fun `kotlin dsl constructs immutable data classes`() {
        val fixture =
            rdg<ImmutableDslUserFixture> {
                rule("name") { "Ada Lovelace" }
                rule("email") { "ada@example.test" }
            }

        assertEquals("Ada Lovelace", fixture.name)
        assertEquals("ada@example.test", fixture.email)
        assertEquals("preserved-default", fixture.source)
    }
}

class DslUserFixture {
    var name: String = ""
    var email: String = ""
    var country: String = ""
}

data class ImmutableDslUserFixture(
    val name: String,
    val email: String,
    val source: String = "preserved-default",
)
