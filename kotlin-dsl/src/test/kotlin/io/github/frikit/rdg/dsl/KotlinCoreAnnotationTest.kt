/*
 * Copyright (c) 2026 random-data-generator contributors
 *
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */
package io.github.frikit.rdg.dsl

import io.github.frikit.rdg.generator.`object`.Fake
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.string.shouldContain

/**
 * A core generation annotation on a primary-constructor property. `@Fake` targets fields only, so Kotlin puts it on
 * the backing field and not on the constructor parameter: only the adapter's own lookup, which recognises core's
 * annotations by their package, finds it there.
 */
class KotlinCoreAnnotationTest :
    DescribeSpec({

        describe("core generation annotations on Kotlin constructor properties") {

            it("applies a field-only @Fake through the primary constructor") {
                (1L..20L).forEach { seed ->
                    rdg<FakedContact> { config { seed(seed) } }.contact shouldContain "@"
                }
            }
        }
    })

/** A name that maps to no semantic provider, so only `@Fake` makes it an email address. */
data class FakedContact(
    @Fake("email") val contact: String,
)
