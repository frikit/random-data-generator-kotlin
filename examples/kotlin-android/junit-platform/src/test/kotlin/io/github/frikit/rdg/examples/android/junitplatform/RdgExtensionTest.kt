/*
 * Copyright (c) 2026 random-data-generator contributors
 *
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */
package io.github.frikit.rdg.examples.android.junitplatform

import io.github.frikit.rdg.dsl.rdg
import io.github.frikit.rdg.generator.GeneratorConfig
import io.github.frikit.rdg.generator.RandomDataGenerator
import io.github.frikit.rdg.junit.RdgExtension
import io.github.frikit.rdg.junit.RdgSeed
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

/** JUnit Jupiter local unit tests on the JUnit Platform, where random-data-generator-junit seeds each test. */
@ExtendWith(RdgExtension::class)
class RdgExtensionTest {
    @Test
    fun `injects a seeded session`(fake: RandomDataGenerator) {
        assertTrue(fake.email().contains('@'))
    }

    @Test
    @RdgSeed(20261112L)
    fun `pins the seed of the test`(
        config: GeneratorConfig,
        fake: RandomDataGenerator,
    ) {
        assertEquals(20261112L, config.seed.asLong)
        // A session built again from the test's configuration draws the injected session's values.
        assertEquals(RandomDataGenerator.of(config).fullName(), fake.fullName())
    }

    @Test
    @RdgSeed(20261112L)
    fun `seeds the Kotlin DSL with the seed of the test`(generatorConfig: GeneratorConfig) {
        val pinned = generatorConfig.seed.asLong

        val first = rdg<Badge> { config { seed(pinned) } }
        val second = rdg<Badge> { config { seed(pinned) } }

        assertEquals(first, second)
    }
}

data class Badge(
    val holder: String,
    val email: String,
)
