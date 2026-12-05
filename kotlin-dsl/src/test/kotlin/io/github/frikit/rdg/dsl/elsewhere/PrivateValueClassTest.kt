/*
 * Copyright (c) 2026 random-data-generator contributors
 *
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */
package io.github.frikit.rdg.dsl.elsewhere

import io.github.frikit.rdg.dsl.rdg
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe

/**
 * A private value class in a package other than the DSL's: the functions that Kotlin compiles into it are closed
 * to the DSL's classes, which call them to fill a default in and to take the wrapped value out.
 */
class PrivateValueClassTest :
    DescribeSpec({

        describe("a private value class of another package") {

            it("keeps its default when it is generated itself") {
                rdg<PrivateDefaulted>() shouldBe PrivateDefaulted(5)
            }

            it("is taken from a rule for a property that core fills as a field") {
                rdg<PrivateDefaultedHolder> { rule("code") { PrivateDefaulted(9) } }.code shouldBe PrivateDefaulted(9)
            }
        }
    })

@JvmInline
private value class PrivateDefaulted(
    val count: Int = 5,
)

private class PrivateDefaultedHolder {
    var code: PrivateDefaulted = PrivateDefaulted(1)
}
