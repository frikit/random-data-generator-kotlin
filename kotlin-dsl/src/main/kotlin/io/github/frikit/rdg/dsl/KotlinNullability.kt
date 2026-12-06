/*
 * Copyright (c) 2026 random-data-generator contributors
 *
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */
package io.github.frikit.rdg.dsl

import kotlin.reflect.KType
import kotlin.reflect.KTypeParameter

/** How the name of a type ends that is a type parameter without `null`, as in `T & Any`. */
private const val DEFINITELY_NOT_NULL = " & Any"

/**
 * Whether a value of [type] is never `null`. A type parameter holds none where one of its bounds holds none, as
 * `T : Any` and `T : CharSequence` do for every type they stand for; one without such a bound may stand for a
 * nullable type, unless the declaration says `T & Any`, which reflection shows only in the type's name. A type that
 * comes from Java, which reflection marks with `!`, says nothing, so it may hold `null`.
 */
internal fun holdsNoNull(type: KType): Boolean {
    val name = type.toString()
    if (type.isMarkedNullable || name.endsWith("!")) {
        return false
    }
    val classifier = type.classifier
    return classifier !is KTypeParameter || name.endsWith(DEFINITELY_NOT_NULL) ||
        classifier.upperBounds.any(::holdsNoNull)
}
