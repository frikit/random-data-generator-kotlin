/*
 * Copyright (c) 2026 random-data-generator contributors
 *
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */
package io.github.frikit.rdg.dsl

import io.github.frikit.rdg.generator.Generator
import io.github.frikit.rdg.generator.GeneratorConfig
import io.github.frikit.rdg.generator.`object`.ObjectGenerator
import io.github.frikit.rdg.generator.`object`.exception.ObjectGenerationException
import java.lang.reflect.Field
import java.lang.reflect.Modifier
import java.util.Random
import kotlin.reflect.KParameter
import kotlin.reflect.KProperty1
import kotlin.reflect.KType
import kotlin.reflect.KTypeParameter
import kotlin.reflect.full.declaredMemberProperties
import kotlin.reflect.full.memberProperties
import kotlin.reflect.full.primaryConstructor
import kotlin.reflect.jvm.javaConstructor
import kotlin.reflect.jvm.javaField
import kotlin.reflect.jvm.jvmErasure
import kotlin.reflect.typeOf

/**
 * Entry point for the random-data-generator Kotlin DSL.
 *
 * ```kotlin
 * val person = rdg<Person> {
 *     config { seed(42L) }
 *     rule("firstName") { "Ada" }
 *     rule("age") { 30 }
 * }
 * ```
 *
 * `T` is a class with properties to fill. The type arguments of a generic `T` do not reach object generation:
 * `rdg<Box<String>>()` reads `Box`, so a member whose type is a type parameter needs a rule, or `Box<String>` is
 * generated as a property of another class. A `T` that is not such a class, as a `String`, a number, a collection
 * or an enum, is generated only from a `ruleForType` for it.
 */
public inline fun <reified T : Any> rdg(block: RdgBuilder<T>.() -> Unit = {}): T {
    val builder = rdgBuilder(T::class.java, typeOf<T>())
    builder.block()
    return builder.generator().generate()
}

/**
 * Generates a list of random instances using the random-data-generator DSL.
 *
 * ```kotlin
 * val people = rdgList<Person>(10) {
 *     rule("firstName") { "Ada" }
 * }
 * ```
 *
 * `T` is a class with properties to fill, as for [rdg]: a generic `T` loses its type arguments.
 */
public inline fun <reified T : Any> rdgList(
    count: Int,
    block: RdgBuilder<T>.() -> Unit = {},
): List<T> {
    val builder = rdgBuilder(T::class.java, typeOf<T>())
    builder.block()
    return builder.generator().generateList(count)
}

/**
 * Creates a reusable generator using the random-data-generator DSL.
 *
 * ```kotlin
 * val gen = rdgGenerator<Person> {
 *     config { seed(42L) }
 * }
 * val person = gen.generate()
 * ```
 *
 * `T` is a class with properties to fill, as for [rdg]: a generic `T` loses its type arguments.
 */
public inline fun <reified T : Any> rdgGenerator(block: RdgBuilder<T>.() -> Unit = {}): Generator<T> {
    val builder = rdgBuilder(T::class.java, typeOf<T>())
    builder.block()
    return builder.generator()
}

/**
 * The builder that [rdg], [rdgList] and [rdgGenerator] fill. Those functions are inlined into the caller, so this
 * function and [RdgBuilder.generator] are all of this module that a caller's compiled code names: what they do can
 * change without compiling the caller again. [kotlinType] is the caller's `T` with its type arguments, which
 * [type] has lost.
 */
@PublishedApi
internal fun <T : Any> rdgBuilder(
    type: Class<T>,
    kotlinType: KType,
): RdgBuilder<T> = RdgBuilder(type, kotlinType)

/**
 * Builds a standalone [GeneratorConfig] with the DSL's [ConfigScope].
 *
 * The returned configuration exposes its portable replay recipe through
 * [GeneratorConfig.getGenerationRecipe] when it is seed-owned:
 *
 * ```kotlin
 * val config = rdgConfig { seed(42L) }
 * val recipe = config.generationRecipe.orElseThrow().serialize()
 * ```
 */
public fun rdgConfig(block: ConfigScope.() -> Unit): GeneratorConfig {
    val builder = GeneratorConfig.builder()
    ConfigScope(builder).block()
    return builder.build()
}

/**
 * Builds a [GeneratorConfig] that starts from [base] and applies [block] to it.
 *
 * Every setting of [base] is kept, those that [ConfigScope] has no function for included, unless [block] sets it
 * again; [base] itself is not changed.
 *
 * ```kotlin
 * val fixed = rdgConfig(base) { clock(Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC)) }
 * ```
 */
public fun rdgConfig(
    base: GeneratorConfig,
    block: ConfigScope.() -> Unit,
): GeneratorConfig {
    val builder = base.toBuilder()
    ConfigScope(builder).block()
    return builder.build()
}

/**
 * Builder for configuring random-data-generator object generation via DSL.
 *
 * Defaults match the Java `ObjectGenerator` with one intentional, documented difference:
 * the DSL enables `objectOverrideDefaultInitialization` so `ruleForType` values and generated
 * values also replace Kotlin/Java field initializers. A `rule(...)` replaces its property's
 * initializer, as field rules do in the Java API.
 *
 * A rule's lambda runs with a [RuleScope] as its receiver, which gives it a random source of its own that
 * follows the configuration's seed.
 *
 * A builder comes from [rdg], [rdgList], or [rdgGenerator], which build it.
 */
@RdgDslMarker
public class RdgBuilder<T : Any>
    internal constructor(
        private val type: Class<T>,
        private val kotlinType: KType,
    ) {
        private var configBuilder =
            GeneratorConfig
                .builder()
                .objectOverrideDefaultInitialization(true)
        private val fieldRules = linkedMapOf<String, Rule>()
        private val typeRules = linkedMapOf<Class<*>, Rule>()
        private val exclusions = linkedSetOf<String>()

        /**
         * Configures the underlying [GeneratorConfig].
         */
        public fun config(block: ConfigScope.() -> Unit) {
            ConfigScope(configBuilder).block()
        }

        /**
         * Starts from the configuration [base], built elsewhere, and applies [block] to it.
         *
         * Every setting of [base] is kept, those that [ConfigScope] has no function for included, such as a
         * null probability, subtype mappings or safety policies. The DSL still turns on
         * `objectOverrideDefaultInitialization`, as it does without a base. The base replaces what
         * [config] and [maxDepth] set before this call, so call it first; rules and exclusions are kept.
         *
         * ```kotlin
         * val shared = rdgConfig { seed(42L) }
         * val person = rdg<Person> { config(shared) }
         * ```
         */
        public fun config(
            base: GeneratorConfig,
            block: ConfigScope.() -> Unit = {},
        ) {
            configBuilder = base.toBuilder().objectOverrideDefaultInitialization(true)
            ConfigScope(configBuilder).block()
        }

        /**
         * Registers a type-safe field-level override through a property reference.
         *
         * The property reference survives renames, and the rule is typed by the property: the lambda must
         * give the property's type, so `rule(Person::age) { "text" }` and, for a property that is not
         * nullable, `rule(Person::name) { null }` do not compile. The lambda's receiver is a [RuleScope],
         * whose [RuleScope.random] follows the configuration's seed.
         *
         * ```kotlin
         * rule(Person::firstName) { "Ada" }
         * rule(Person::age) { random.nextInt(18, 65) }
         * ```
         *
         * A property that the class body initializes as a `val` is not a constructor parameter and cannot
         * be set, so a rule for it fails when the generator is built, as a rule for a computed or delegated
         * property does.
         *
         * @throws IllegalArgumentException when a rule for the same property is already registered
         */
        public fun <V> rule(
            property: KProperty1<T, V>,
            generator: RuleScope<V>.() -> V,
        ) {
            @Suppress("UNCHECKED_CAST")
            registerFieldRule(property.name, generator as Rule)
        }

        /**
         * Registers a field-level override by field name.
         *
         * Use this string form only for fields that cannot be referenced as a Kotlin property;
         * prefer the type-safe [rule] overload with a property reference. Unknown field names fail
         * when the generator is built. The compiler cannot check the value against the field, so a value
         * of another type, or `null` for a Kotlin property that is not nullable, fails when an object is
         * generated, with a message that names the field.
         *
         * ```kotlin
         * rule("firstName") { "Ada" }
         * ```
         *
         * @throws IllegalArgumentException when a rule for the same field is already registered
         */
        public fun <V> rule(
            fieldName: String,
            generator: RuleScope<*>.() -> V,
        ) {
            registerFieldRule(fieldName, generator)
        }

        private fun registerFieldRule(
            fieldName: String,
            rule: Rule,
        ) {
            require(!fieldRules.containsKey(fieldName)) {
                "Duplicate rule for field '$fieldName' of ${type.name}"
            }
            fieldRules[fieldName] = rule
        }

        /**
         * Registers a type-level override.
         *
         * When [clazz] is a primitive or wrapper type, the override is registered for both
         * forms, so an override for `Int` matches both `int` and `Integer` fields, and a second rule for
         * the other form is a duplicate.
         *
         * ```kotlin
         * ruleForType(String::class.java) { "fixed" }
         * ```
         *
         * @throws IllegalArgumentException when a rule for the same type is already registered
         */
        public fun <V> ruleForType(
            clazz: Class<V>,
            generator: RuleScope<V>.() -> V,
        ) {
            val counterpart = primitiveWrapperCounterpart(clazz)
            require(!typeRules.containsKey(clazz) && (counterpart == null || !typeRules.containsKey(counterpart))) {
                "Duplicate type rule for ${clazz.name}"
            }
            @Suppress("UNCHECKED_CAST")
            typeRules[clazz] = generator as Rule
        }

        /**
         * Registers a type-level override using reified type.
         *
         * Primitive/wrapper symmetry applies: `ruleForType<Int>` matches both `int` and
         * `Integer` fields. A type is matched by its class, without its type arguments, so
         * `ruleForType<List<String>>` gives the value of every `List`, whatever its elements; give such a
         * property a [rule] of its own instead.
         *
         * ```kotlin
         * ruleForType<String> { "fixed" }
         * ```
         *
         * @throws IllegalArgumentException when a rule for the same type is already registered
         */
        public inline fun <reified V> ruleForType(noinline generator: RuleScope<V>.() -> V) {
            ruleForType(V::class.java, generator)
        }

        /**
         * Sets the maximum object nesting depth.
         */
        public fun maxDepth(depth: Int) {
            configBuilder.objectMaxDepth(depth)
        }

        /**
         * Excludes a property of the generated type from generation through a type-safe reference.
         *
         * The exclusion is scoped to the generated (root) type's field: a nested object's field with
         * the same name is still generated. A field inherited from a superclass is matched by that
         * superclass field wherever it appears in the object graph. Computed and delegated properties
         * have no backing field to exclude and are rejected when the generator is built.
         *
         * Where an object is built through its primary constructor, an excluded parameter with a default
         * keeps it and a nullable one is `null`. One that is required and not nullable has no value to fall
         * back on, so generating such an object fails, with a message that names the parameter. That is
         * decided when the constructor is called, not when the generator is built: an `object`, a
         * `@JvmRecord` class, whose excluded primitive component gets its default, and a type that a rule
         * supplies are not built through that constructor.
         */
        public fun exclude(property: KProperty1<T, *>) {
            exclude(property.name)
        }

        /**
         * Excludes a field of the generated type by name from generation.
         *
         * Like the property-reference form, the exclusion is scoped to the generated (root) type's
         * field; unknown names fail when the generator is built.
         */
        public fun exclude(fieldName: String) {
            exclusions += fieldName
        }

        /**
         * The generator of what this builder describes: core's object generator, or, for a root type that
         * object generation cannot fill by itself, one that adds the reason to a failure.
         */
        @PublishedApi
        internal fun generator(): Generator<T> {
            val generator = build()
            val hint = rootHint() ?: return generator
            return HintedGenerator(generator, hint)
        }

        /**
         * What to tell the caller when a root of this type fails, or `null` for a class that object generation
         * fills by itself. Such a root is not rejected here, because a rule can supply what generation cannot.
         */
        private fun rootHint(): String? =
            when {
                type.isEnum || type.isArray || JDK_PACKAGES.any { prefix -> type.name.startsWith(prefix) } -> {
                    "$kotlinType is not a class with properties to fill, which is what rdg<T>(), rdgList and " +
                        "rdgGenerator generate. Generate a class that declares it as a property, or register a " +
                        "ruleForType for it."
                }

                type.typeParameters.isNotEmpty() -> {
                    "The root type is read as the class ${type.name}, without the type arguments of $kotlinType, " +
                        "so a member whose type is a type parameter has no type to generate. Generate a class " +
                        "that declares a property of type $kotlinType, or register a rule for each such member."
                }

                else -> {
                    null
                }
            }

        private fun build(): ObjectGenerator<T> {
            val targets = RuleTargets(type)
            val streams = RuleStreams()
            for ((fieldName, rule) in fieldRules) {
                val target = targets.ruleTarget(fieldName)
                val scope = RuleScope<Any?> { streams.random("$FIELD_RULE_STREAM$fieldName") }
                configBuilder.objectOverride(
                    target.owner,
                    fieldName,
                    Generator { fieldValue(fieldName, target, scope.rule()) },
                )
            }
            for (fieldName in exclusions) {
                val excluded = targets.excludedField(fieldName)
                configBuilder.objectExclude { candidate -> candidate == excluded }
            }
            for ((clazz, rule) in typeRules) {
                val scope = RuleScope<Any?> { streams.random("$TYPE_RULE_STREAM${clazz.name}") }

                @Suppress("UNCHECKED_CAST")
                val gen = Generator { scope.rule() } as Generator<Any>
                @Suppress("UNCHECKED_CAST")
                configBuilder.objectOverride(clazz as Class<Any>, gen)
                // Register for the primitive/wrapper counterpart so that
                // ruleForType<Int> matches both int and Integer fields.
                val counterpart = primitiveWrapperCounterpart(clazz)
                if (counterpart != null) {
                    @Suppress("UNCHECKED_CAST")
                    configBuilder.objectOverride(counterpart as Class<Any>, gen)
                }
            }

            val config = configBuilder.build()
            streams.config = config
            return ObjectGenerator(type, config)
        }

        /**
         * The value a field rule gave, as its field holds it. The value must fit the field, which the
         * compiler does not check for a rule by name: `null` only where the property is nullable, and a
         * value of the field's class. A field that is filled after construction holds the value that the
         * property's value class wraps, so that class is unwrapped; the property's type decides it, not what
         * the field could hold, since the field of a value class that wraps `Any` holds any object. A value
         * class that the property does not declare is a value of another type.
         */
        private fun fieldValue(
            fieldName: String,
            target: RuleTarget,
            value: Any?,
        ): Any? {
            check(value != null || target.nullable) {
                "The rule for '$fieldName' of ${type.name} gave null, but the property is not nullable"
            }
            val valueType = target.valueType ?: return value
            var fitted = value
            if (target.unwrapped?.isInstance(value) == true) {
                // Opened, as the function of a private value class is closed to this class.
                val unbox = target.unwrapped.getDeclaredMethod(VALUE_CLASS_UNBOX)
                unbox.isAccessible = true
                fitted = unbox.invoke(value)
            }
            if (fitted != null && !valueType.isInstance(fitted)) {
                throw IllegalStateException(
                    "The rule for '$fieldName' of ${type.name} gave a ${fitted.javaClass.name}, " +
                        "but the property holds a ${valueType.name}",
                )
            }
            return fitted
        }

        /**
         * Creates each rule's random source from the built configuration: the child stream of the rule's
         * name, so that a seed repeats each rule's values and a rule draws nothing from another's stream.
         */
        private class RuleStreams {
            /** Set once the configuration is built, which is before any rule runs. */
            lateinit var config: GeneratorConfig

            fun random(stream: String): Random = config.forChildStream(stream).createRandom()
        }

        /**
         * Where a field rule applies: the [owner] type under which it is looked up, the class that its value
         * must be an instance of, or `null` where the construction adapter takes the value as it is, and
         * whether the rule may give `null`. The adapter checks a constructor parameter for `null` itself.
         * [unwrapped] is the value class that the property declares where its field holds what that class
         * wraps, or `null` where the property declares none or its field holds the value class itself.
         */
        private class RuleTarget(
            val owner: Class<*>,
            val valueType: Class<*>?,
            val nullable: Boolean = true,
            val unwrapped: Class<*>? = null,
        )

        /**
         * Resolves rule and exclusion names against what object generation can actually target: Java
         * fields of the generated type and its superclasses, and Kotlin primary-constructor parameters.
         */
        private class RuleTargets(
            private val type: Class<*>,
        ) {
            private val fields = LinkedHashMap<String, Field>()
            private val constructorParameters = LinkedHashMap<String, KParameter>()
            private val memberPropertiesWithoutField = mutableSetOf<String>()

            /**
             * Whether the construction adapter builds the type, and so resolves its constructor parameters. Core
             * builds a JVM record itself, from its components, before it asks an adapter.
             */
            private val adapterBuilds by lazy {
                !type.isRecord && runCatching { KotlinPrimaryConstructorAdapter().supports(type) }.getOrDefault(false)
            }

            init {
                var current: Class<*>? = type
                while (current != null && current != Any::class.java) {
                    current.declaredFields
                        .filterNot { field -> Modifier.isStatic(field.modifiers) }
                        .forEach { field -> fields.putIfAbsent(field.name, field) }
                    current = current.superclass
                }
                // Reflection over synthetic/local classes can fail; that supplementary Kotlin lookup
                // must not block validation of the Java field names collected above.
                runCatching {
                    type.kotlin.primaryConstructor?.parameters?.forEach { parameter ->
                        parameter.name?.let { name -> constructorParameters[name] = parameter }
                    }
                    type.kotlin.memberProperties
                        .map { property -> property.name }
                        .filterNot { name -> name in fields || name in constructorParameters }
                        .forEach { name -> memberPropertiesWithoutField += name }
                }
            }

            /**
             * Resolves a field rule: a constructor parameter or an own field is looked up under the
             * generated type, and an inherited field under the superclass that declares it. A `val` of a
             * Kotlin class that is not a constructor parameter is never set, so a rule for it would be
             * ignored. The rule's value is checked against the class of the field it fills, or of the
             * parameter where the construction adapter passes it to the constructor; the adapter itself
             * takes a value class as itself or as the value it wraps.
             */
            fun ruleTarget(name: String): RuleTarget {
                val parameter = constructorParameters[name]
                val field = fields[name]
                if (parameter != null && (field == null || adapterBuilds)) {
                    val valueClass = parameter.type.jvmErasure.isValue
                    return RuleTarget(type, if (valueClass) null else jvmClass(parameter).kotlin.javaObjectType)
                }
                if (field == null) {
                    throw unresolved(name, "rule")
                }
                val initializedVal =
                    parameter == null &&
                        Modifier.isFinal(field.modifiers) &&
                        field.declaringClass.isAnnotationPresent(Metadata::class.java)
                require(!initializedVal) {
                    "Property '$name' of ${type.name} is a val that its class initializes and not a " +
                        "primary-constructor parameter, so a rule cannot apply to it"
                }
                return RuleTarget(
                    if (parameter !=
                        null
                    ) {
                        type
                    } else {
                        field.declaringClass
                    },
                    field.type.kotlin.javaObjectType,
                    nullable = !holdsNoNull(field),
                    unwrapped =
                        declaredType(field)
                            ?.jvmErasure
                            ?.takeIf { declared -> declared.isValue && declared.java != field.type }
                            ?.java,
                )
            }

            /** The Kotlin type of the property that [field] backs, or `null` where there is none to read. */
            private fun declaredType(field: Field): KType? =
                runCatching {
                    field.declaringClass.kotlin.declaredMemberProperties
                        .firstOrNull { property -> property.javaField == field }
                        ?.returnType
                }.getOrNull()

            /**
             * The class that the JVM constructor takes for [parameter]. It is not always the class of the
             * Kotlin type: `Array<in String>` is an `Object[]` there. A value class's primary constructor has
             * no JVM form of its own; the one constructor that the class compiles to, which boxes, takes the
             * same parameter.
             */
            private fun jvmClass(parameter: KParameter): Class<*> {
                val constructor =
                    type.kotlin.primaryConstructor?.javaConstructor ?: type.declaredConstructors.first()
                return constructor.parameterTypes.getOrNull(parameter.index) ?: parameter.type.jvmErasure.java
            }

            /**
             * Whether [field] backs a Kotlin property whose type says that it holds no `null`. A Java field
             * says nothing, nor does a property whose type comes from Java, which reflection marks with `!`.
             */
            private fun holdsNoNull(field: Field): Boolean = declaredType(field)?.let(::holdsNoNull) ?: false

            /**
             * Whether a value of [type] is never `null`. A type parameter holds none where one of its bounds
             * holds none, as `T : Any` and `T : CharSequence` do for every type they stand for; one without
             * such a bound may stand for a nullable type, unless the property is declared `T & Any`, which
             * reflection shows only in the type's name.
             */
            private fun holdsNoNull(type: KType): Boolean {
                val name = type.toString()
                if (type.isMarkedNullable || name.endsWith("!")) {
                    return false
                }
                val classifier = type.classifier
                return classifier !is KTypeParameter || name.endsWith(DEFINITELY_NOT_NULL) ||
                    classifier.upperBounds.any(::holdsNoNull)
            }

            /**
             * Returns the backing field an exclusion matches. Whether a constructor parameter can be left out
             * is decided where the constructor is called: only there is it known that it runs at all, and not
             * a singleton, a record or a rule for the type instead.
             */
            fun excludedField(name: String): Field =
                fields[name] ?: if (name in constructorParameters) {
                    throw IllegalArgumentException(
                        "Cannot exclude constructor parameter '$name' of ${type.name}: it has no backing " +
                            "field; declare it as a property or register a rule instead",
                    )
                } else {
                    throw unresolved(name, "exclusion")
                }

            private fun unresolved(
                name: String,
                kind: String,
            ): IllegalArgumentException =
                if (name in memberPropertiesWithoutField) {
                    IllegalArgumentException(
                        "Property '$name' of ${type.name} has no backing field (computed or delegated) and " +
                            "is not a primary-constructor parameter, so a $kind cannot apply to it",
                    )
                } else {
                    IllegalArgumentException(
                        "Unknown field $kind [$name] for ${type.name}; known fields: " +
                            (fields.keys + constructorParameters.keys).toSortedSet(),
                    )
                }
        }

        private companion object {
            /** The child streams of the rules' random sources; a change renames every rule's seeded values. */
            private const val FIELD_RULE_STREAM = "kotlin-dsl.rule.field."
            private const val TYPE_RULE_STREAM = "kotlin-dsl.rule.type."

            /** The method that Kotlin compiles into a value class to give the value it wraps. */
            private const val VALUE_CLASS_UNBOX = "unbox-impl"

            /** How the name of a type ends that is a type parameter without `null`, as in `T & Any`. */
            private const val DEFINITELY_NOT_NULL = " & Any"

            /** The packages of the JDK's own types, such as `String`, `Integer`, `List` and `LocalDate`. */
            private val JDK_PACKAGES = listOf("java.", "javax.")

            @Suppress("PLATFORM_CLASS_MAPPED_TO_KOTLIN")
            private val WRAPPER_TO_PRIMITIVE =
                mapOf<Class<*>, Class<*>>(
                    java.lang.Boolean::class.java to Boolean::class.javaPrimitiveType!!,
                    java.lang.Byte::class.java to Byte::class.javaPrimitiveType!!,
                    java.lang.Short::class.java to Short::class.javaPrimitiveType!!,
                    java.lang.Integer::class.java to Int::class.javaPrimitiveType!!,
                    java.lang.Long::class.java to Long::class.javaPrimitiveType!!,
                    java.lang.Float::class.java to Float::class.javaPrimitiveType!!,
                    java.lang.Double::class.java to Double::class.javaPrimitiveType!!,
                    java.lang.Character::class.java to Char::class.javaPrimitiveType!!,
                )

            private val PRIMITIVE_TO_WRAPPER = WRAPPER_TO_PRIMITIVE.entries.associate { (k, v) -> v to k }

            private fun primitiveWrapperCounterpart(clazz: Class<*>): Class<*>? =
                WRAPPER_TO_PRIMITIVE[clazz] ?: PRIMITIVE_TO_WRAPPER[clazz]
        }
    }

/**
 * Scope for configuring [GeneratorConfig] properties within the DSL.
 *
 * A scope comes from [RdgBuilder.config] or [rdgConfig].
 */
@RdgDslMarker
public class ConfigScope internal constructor(
    private val builder: GeneratorConfig.Builder,
) {
    /**
     * Seeds generation, so that the same seed, settings and rules give the same values.
     *
     * A value that is relative to the present, such as a property named `birthDate`, `createdAt` or
     * `updatedAt` or one under `@Past` or `@Future`, also follows the configuration's clock, which is the
     * system clock in the default time zone unless [clock] sets another. Fix the clock to make such values
     * repeat on another day or in another time zone.
     */
    public fun seed(seed: Long) {
        builder.seed(seed)
    }

    /**
     * Sets the clock that gives generation the present moment and its time zone.
     *
     * With a seed and a fixed clock, generated values do not depend on the day or on the default time zone:
     *
     * ```kotlin
     * config {
     *     seed(42L)
     *     clock(Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC))
     * }
     * ```
     */
    public fun clock(clock: java.time.Clock) {
        builder.clock(clock)
    }

    public fun locale(locale: java.util.Locale) {
        builder.locale(locale)
    }

    public fun stringLength(
        min: Int,
        max: Int,
    ) {
        builder.stringLength(min, max)
    }

    public fun collectionSize(
        min: Int,
        max: Int,
    ) {
        builder.collectionSize(min, max)
    }

    public fun objectMaxDepth(depth: Int) {
        builder.objectMaxDepth(depth)
    }

    /**
     * Requests the fields whose values must not repeat across a generator's objects, however they are
     * produced. This replaces the names that are unique by default, and with no names nothing is unique.
     */
    public fun objectUniqueFields(vararg fieldNames: String) {
        builder.objectUniqueFields(*fieldNames)
    }

    /** Selects the explicit object construction policy (safe constructors by default). */
    public fun constructionPolicy(policy: io.github.frikit.rdg.generator.`object`.ObjectConstructionPolicy) {
        builder.objectConstructionPolicy(policy)
    }

    /**
     * Receives a value-free report entry for each value that object generation produces: its path, seed
     * source, recipe settings, generator, matched rule, constraints, safety policies and fallback decisions,
     * never the value. Reporting draws nothing, so seeded values are the same with or without a listener.
     *
     * ```kotlin
     * val entries = mutableListOf<GenerationReportEntry>()
     * rdg<Person> { config { generationReportListener { entry -> entries += entry } } }
     * ```
     */
    public fun generationReportListener(listener: io.github.frikit.rdg.generator.report.GenerationReportListener) {
        builder.generationReportListener(listener)
    }

    /**
     * Makes the generation report list each object, collection and element before its members, and deliver a
     * generation's entries once it ends. Off by default, which lists them after their members. The entries,
     * the values and the recipe stay the same. See `GeneratorConfig.Builder.generationReportParentsFirst`.
     */
    public fun generationReportParentsFirst(parentsFirst: Boolean) {
        builder.generationReportParentsFirst(parentsFirst)
    }

    /**
     * Sets a textual seed using the same derivation contract as `GeneratorConfig`. Values that are relative
     * to the present follow the clock, as the numeric [seed] describes.
     */
    public fun seed(seedText: String) {
        builder.seed(seedText)
    }
}

/**
 * Receiver of a rule's lambda: what a rule can use to make its value.
 *
 * A scope comes from [RdgBuilder.rule] or [RdgBuilder.ruleForType], which create one for each rule.
 *
 * @param V the type of value the rule gives. It types the lambda of a rule for a property reference by the
 * property, so that the compiler rejects a lambda that gives another type.
 */
@RdgDslMarker
public class RuleScope<V> internal constructor(
    source: () -> Random,
) {
    /**
     * The rule's own random source, for a value that varies from object to object.
     *
     * With a seeded configuration it is seeded from the configuration's seed and the rule's property or
     * type, so the same seed gives the rule the same sequence of values, and a rule draws nothing from the
     * stream of another rule or of a generated property. Without a seed it is unseeded. It is the
     * configuration's own source where the configuration holds a caller-owned `Random`.
     *
     * ```kotlin
     * rule(Person::age) { random.nextInt(18, 65) }
     * ```
     */
    public val random: Random by lazy(source)
}

/** A rule's lambda as the builder keeps it, whatever value type it was registered with. */
private typealias Rule = RuleScope<Any?>.() -> Any?

/** A generator that adds [hint] to the failure of [generator], and keeps the failure as the cause. */
private class HintedGenerator<T : Any>(
    private val generator: Generator<T>,
    private val hint: String,
) : Generator<T> {
    override fun generate(): T =
        try {
            generator.generate()
        } catch (failure: ObjectGenerationException) {
            val message = "${failure.message}\n$hint"
            throw failure.context
                .map { context -> ObjectGenerationException(message, context, failure) }
                .orElseGet { ObjectGenerationException(message, failure) }
        }

    override fun toString(): String = generator.toString()
}

/**
 * DSL marker to prevent scope leaking.
 */
@DslMarker
public annotation class RdgDslMarker
