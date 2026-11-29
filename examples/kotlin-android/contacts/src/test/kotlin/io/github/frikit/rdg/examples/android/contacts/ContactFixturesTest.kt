/*
 * Copyright (c) 2026 random-data-generator contributors
 *
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */
package io.github.frikit.rdg.examples.android.contacts

import android.net.Uri
import io.github.frikit.rdg.dsl.rdg
import io.github.frikit.rdg.generator.Generators
import io.github.frikit.rdg.generator.RandomDataGenerator
import io.github.frikit.rdg.generator.`object`.exception.ObjectGenerationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito.mock

/** JUnit 4 local unit tests, the Android default, compiled for JVM target 17. */
class ContactFixturesTest {
    @Test
    fun `a seeded session gives the same values again`() {
        val first = RandomDataGenerator.seeded("contacts")
        val second = RandomDataGenerator.seeded("contacts")

        assertEquals(first.fullName(), second.fullName())
        assertEquals(first.email(), second.email())
    }

    @Test
    fun `generator factories work in a local unit test`() {
        val email = Generators.ofEmail().generate()

        assertTrue(email.contains('@'))
    }

    @Test
    fun `the Kotlin DSL builds a data class whose Uri comes from a rule`() {
        val photo = mock(Uri::class.java)

        val contact =
            rdg<Contact> {
                config { seed(42L) }
                ruleForType<Uri> { photo }
            }

        assertSame(photo, contact.photo)
        assertTrue(contact.email.contains('@'))
    }

    @Test
    fun `a Uri without a rule fails and names its type`() {
        val failure = assertThrows(ObjectGenerationException::class.java) { rdg<Contact>() }

        assertTrue(failure.message.orEmpty().contains("declared type android.net.Uri"))
    }
}
