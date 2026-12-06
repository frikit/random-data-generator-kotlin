/*
 * Copyright (c) 2026 random-data-generator contributors
 *
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */
package io.github.frikit.rdg.dsl

import io.github.frikit.rdg.generator.`object`.ObjectConstructionAdapter
import io.github.frikit.rdg.generator.`object`.ObjectConstructionContext
import io.github.frikit.rdg.generator.`object`.Randomizer
import java.lang.reflect.AnnotatedElement
import java.lang.reflect.Executable
import java.lang.reflect.Field
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Modifier
import java.lang.reflect.Parameter
import java.lang.reflect.Type
import java.util.Optional
import java.util.SortedMap
import java.util.TreeMap
import kotlin.Metadata
import kotlin.reflect.KClass
import kotlin.reflect.KFunction
import kotlin.reflect.KParameter
import kotlin.reflect.KType
import kotlin.reflect.KTypeParameter
import kotlin.reflect.KTypeProjection
import kotlin.reflect.KVariance
import kotlin.reflect.full.createType
import kotlin.reflect.full.declaredMemberProperties
import kotlin.reflect.full.memberProperties
import kotlin.reflect.full.primaryConstructor
import kotlin.reflect.full.valueParameters
import kotlin.reflect.full.withNullability
import kotlin.reflect.jvm.isAccessible
import kotlin.reflect.jvm.javaConstructor
import kotlin.reflect.jvm.javaField
import kotlin.reflect.jvm.javaGetter
import kotlin.reflect.jvm.javaType
import kotlin.reflect.jvm.jvmErasure
import kotlin.reflect.jvm.kotlinFunction

/**
 * Service-loaded bridge that constructs immutable Kotlin values through their primary constructor,
 * boxes value classes through theirs, lists the subclasses of sealed types, and tells core which members Kotlin
 * declares non-null.
 *
 * The bridge lives in the Kotlin module so `random-data-generator-core` keeps no Kotlin runtime dependency. It is
 * internal to Kotlin callers; `ServiceLoader` still finds it, because Kotlin compiles an internal
 * class and its constructor to public JVM members.
 */
internal class KotlinPrimaryConstructorAdapter : ObjectConstructionAdapter {
    override fun supports(type: Class<*>): Boolean {
        if (!type.isAnnotationPresent(Metadata::class.java)) {
            return false
        }
        val kotlinType = type.kotlin
        if (singleton(type) != null || kotlinType.isValue || kotlinType.isSealed ||
            Modifier.isAbstract(type.modifiers)
        ) {
            return true
        }
        val hasVal =
            type.declaredFields.any { field ->
                !Modifier.isStatic(field.modifiers) && !field.isSynthetic && Modifier.isFinal(field.modifiers)
            }
        // A val cannot be set after construction, so a class that has one is claimed also where it has no
        // primary constructor to build it through, and construct says so.
        val constructor = kotlinType.primaryConstructor ?: return hasVal
        // A constructor that takes a value class is private on the JVM, beside a synthetic public form, and
        // one with a default parameter stands beside a synthetic form that fills the defaults in, so only
        // the Kotlin form of either can be called. A class with a no-argument constructor of its own is
        // still built through that one and filled field by field, rules on its other fields included.
        val needsKotlinForm =
            constructor.parameters.any { parameter -> parameter.isOptional || parameter.type.jvmErasure.isValue } &&
                type.declaredConstructors.none { candidate -> candidate.parameterCount == 0 }
        return needsKotlinForm || hasVal
    }

    /** Lists a Kotlin sealed type's subclasses from its metadata, whatever JVM target compiled it. */
    override fun sealedSubclasses(type: Class<*>): Optional<List<Class<*>>> {
        val kotlinType = type.kotlin
        return if (kotlinType.isSealed) {
            Optional.of(kotlinType.sealedSubclasses.map { subclass -> subclass.java })
        } else {
            Optional.empty()
        }
    }

    /**
     * Whether Kotlin declares the member non-null, so that `objectNullProbability` gives it a value: a constructor
     * parameter or a property of a Kotlin class whose type holds no `null` ([holdsNoNull]), and, for a value
     * class, none of the types that it wraps either, as a non-null value class over a `String?` may hold `null`.
     * A member of a class that is not Kotlin's, and a name that the class does not declare, are not required.
     *
     * Core names the owner and the member three ways. A parameter of the class's own constructor, which core
     * calls itself where the adapter does not build the class, is found by its position, since Kotlin compiles
     * no parameter names. A field is the property of that name of the class that declares it, also where a
     * subclass is generated. Any other member is a parameter that this adapter resolves, under its name, through
     * an element that may be its field or one inside the value class it wraps: the primary constructor's
     * parameter of that name, else the property.
     */
    override fun requiresValue(
        ownerType: Class<*>,
        memberName: String,
        member: AnnotatedElement,
    ): Boolean = REQUIRED_MEMBERS.get(ownerType).requiresValue(memberName, member)

    override fun construct(context: ObjectConstructionContext<*>): Any {
        val kotlinType = context.type.kotlin
        singleton(context.type)?.let { return it }
        if (Modifier.isAbstract(context.type.modifiers)) {
            throw UnsupportedOperationException(
                "Kotlin abstract type ${context.type.name} requires a concrete type override",
            )
        }

        val constructor =
            kotlinType.primaryConstructor
                ?: throw UnsupportedOperationException(
                    "Kotlin type ${context.type.name} has a val and no primary constructor to build it through; " +
                        "register a type rule for it",
                )
        // A private constructor is called too, as the object engine calls a Java one.
        constructor.isAccessible = true
        val javaParameters = jvmParameters(context.type, constructor)
        val arguments = LinkedHashMap<KParameter, Any?>()
        constructor.parameters
            .filter { parameter -> parameter.kind == KParameter.Kind.VALUE }
            .forEachIndexed { index, parameter ->
                val name =
                    parameter.name
                        ?: throw UnsupportedOperationException(
                            "Kotlin constructor parameter $index of ${context.type.name} has no stable name",
                        )
                val rawType = parameter.type.jvmErasure.java
                if (context.isExcluded(name)) {
                    // Exclusions win over overrides, as they do for fields.
                    when {
                        parameter.isOptional -> {
                            return@forEachIndexed
                        }

                        parameter.type.isMarkedNullable -> {
                            arguments[parameter] = null
                            return@forEachIndexed
                        }

                        else -> {
                            throw IllegalStateException(
                                "Excluded Kotlin constructor parameter '$name' of ${context.type.name} " +
                                    "is required and not nullable",
                            )
                        }
                    }
                }
                if (parameter.isOptional && !context.hasExplicitOverride(name, rawType)) {
                    return@forEachIndexed
                }
                val annotations = annotationElement(context.type, parameter, javaParameters.getOrNull(index))
                val value = generateArgument(context, parameter.type, name, annotations)
                if (!parameter.type.isMarkedNullable && value == null) {
                    throw IllegalStateException(
                        "Kotlin non-null constructor parameter '$name' of ${context.type.name} resolved to null",
                    )
                }
                arguments[parameter] = value
            }
        // kotlin-reflect cannot call a value class's constructor with its default argument.
        return if (kotlinType.isValue && arguments.isEmpty()) {
            valueClassDefault(context.type)
        } else {
            constructor.callBy(arguments)
        }
    }

    /**
     * The one instance of a Kotlin `object` or companion object, or `null` for any other class. kotlin-reflect
     * reads the static field that holds the instance without opening it, which fails for an object that a
     * private class declares, so that field is then read here.
     */
    private fun singleton(type: Class<*>): Any? =
        try {
            type.kotlin.objectInstance
        } catch (closed: IllegalAccessException) {
            val holder =
                if (type.kotlin.isCompanion) {
                    type.declaringClass.getDeclaredField(type.simpleName)
                } else {
                    type.getDeclaredField(OBJECT_INSTANCE)
                }
            holder.isAccessible = true
            holder.get(null) ?: throw closed
        }

    /**
     * A value class built with the default of its parameter, through the static functions that Kotlin compiles
     * into the class: the one that fills the default in and runs the `init` block, then the one that boxes. A
     * secondary constructor with a default has such a function of the same name, so the primary constructor's is
     * found by its parameters: the wrapped value, the mask of the defaults and a marker. Both are opened, as
     * the functions of a private class are closed to this one.
     */
    private fun valueClassDefault(type: Class<*>): Any {
        val box = type.declaredMethods.single { method -> method.name == VALUE_CLASS_BOX }
        val wrapped = box.parameterTypes.single()
        val withDefault =
            type.declaredMethods.single { method ->
                method.name == VALUE_CLASS_DEFAULT &&
                    method.parameterTypes.dropLast(1) == listOf(wrapped, Int::class.javaPrimitiveType)
            }
        box.isAccessible = true
        withDefault.isAccessible = true
        val unset =
            java.lang.reflect.Array
                .get(
                    java.lang.reflect.Array
                        .newInstance(wrapped, 1),
                    0,
                )
        val built =
            try {
                withDefault.invoke(null, unset, 1, null)
            } catch (rejected: InvocationTargetException) {
                throw IllegalStateException(
                    "Kotlin value class ${type.name} rejected the default of its own parameter",
                    rejected.targetException,
                )
            }
        return box.invoke(null, built)
    }

    /**
     * Fails where [value], which the object engine generated for [member], holds a `null` in a place that its
     * Kotlin [type] declares not nullable: an element of a collection or an array, or a key or a value of a map,
     * at any depth. The constructor would take such a value, since the JVM does not check type arguments, and the
     * `null` would surface far from its cause. An element whose type is a type parameter may be bound to a
     * nullable type, so it is not checked. Nor is what a rule gave, at any depth: that is the caller's own
     * object, which is passed on unread.
     */
    private fun requireElements(
        member: Member,
        type: KType,
        value: Any?,
        path: String,
    ) {
        val arguments = elementTypes(type) ?: return
        if (member.ruled(type)) {
            return
        }
        when {
            value is Map<*, *> && arguments.size == 2 -> {
                value.entries.forEachIndexed { index, entry ->
                    requireElement(member, arguments[0], entry.key, path, index)
                    requireElement(member, arguments[1], entry.value, path, index)
                }
            }

            value is Collection<*> && arguments.size == 1 -> {
                value.forEachIndexed { index, element -> requireElement(member, arguments[0], element, path, index) }
            }

            value is Array<*> && arguments.size == 1 -> {
                value.forEachIndexed { index, element -> requireElement(member, arguments[0], element, path, index) }
            }
        }
    }

    /** Checks the [element] at [index] of the collection, map or array at [path], whose elements are of [type]. */
    private fun requireElement(
        member: Member,
        type: KType?,
        element: Any?,
        path: String,
        index: Int,
    ) {
        if (type == null) {
            return
        }
        if (element != null) {
            requireElements(member, type, element, "$path[$index]")
        } else if (!type.isMarkedNullable && type.classifier !is KTypeParameter) {
            throw IllegalStateException(
                "Kotlin non-null element '$path[$index]' of ${member.context.type.name} resolved to null",
            )
        }
    }

    /**
     * The types of the elements of a value of [type], or `null` where the type arguments of [type] do not say
     * them. An array and the collections and maps of `java.util`, which Kotlin's collection types are on the JVM,
     * declare their elements as their type arguments. A class of the caller's own may declare anything: the
     * elements of `class Rows<T> : List<String?>` are not of type `T`. A type argument that is projected `in`
     * says what may be put in, not what is there, so its elements have no type here, as those of `*` have none.
     */
    private fun elementTypes(type: KType): List<KType?>? {
        val declared = type.jvmErasure.java
        return if (declared.isArray || declared.name.startsWith(JDK_COLLECTIONS_PACKAGE)) {
            type.arguments.map { projection -> projection.type.takeUnless { projection.variance == KVariance.IN } }
        } else {
            null
        }
    }

    /**
     * [value], which the object engine generated for [member], with a mutable collection wherever its Kotlin
     * [type] declares one. An object engine may give a `List` and a `Map` that cannot change, which a `MutableList`
     * or a `MutableMap` property must not hold; the pinned one gives collections that can, so for it the copy adds
     * no mutability, and a read-only collection that holds mutable ones becomes a read-only copy. The copy keeps the elements and their order, and a sorted map its
     * order. Collections inside a read-only collection are replaced in a copy of it, and a value whose type
     * declares no mutable collection is returned as it is. So is a value whose declared type is a class that the
     * copy is not, such as `LinkedList`, with the collections inside it: the parameter takes only that class. And
     * so is what a rule gave, at any depth: that is the caller's own object.
     *
     * [declared] is [type] as the source wrote it. The two differ for the property of a generic value class,
     * where [type] has the class's type arguments filled in and, rebuilt for that, has lost whether the source
     * wrote `MutableList` or `List`.
     */
    private fun mutableWhereDeclared(
        member: Member,
        type: KType?,
        declared: KType?,
        value: Any?,
    ): Any? {
        if (type == null || !declaresMutableCollection(type, declared)) {
            return value
        }
        val arguments = elementTypes(type) ?: return value
        if (member.ruled(type)) {
            return value
        }
        val written = written(type, declared)
        val copy = mutableCopy(member, arguments, written.arguments, isReadOnlyCollection(written), value)
        return if (type.jvmErasure.java.isInstance(copy)) copy else value
    }

    /**
     * The copy of [value] that [mutableWhereDeclared] gives, or [value] itself. [arguments] are the types of the
     * elements and [written] the same as the source wrote them; the copy is [readOnly] where the source wrote
     * one of Kotlin's read-only interfaces.
     */
    private fun mutableCopy(
        member: Member,
        arguments: List<KType?>,
        written: List<KTypeProjection>,
        readOnly: Boolean,
        value: Any?,
    ): Any? =
        when {
            value is Map<*, *> && arguments.size == 2 -> {
                @Suppress("UNCHECKED_CAST")
                val entries: MutableMap<Any?, Any?> =
                    if (value is SortedMap<*, *>) TreeMap(value.comparator() as Comparator<Any?>?) else LinkedHashMap()
                value.entries.associateTo(entries) { entry ->
                    mutableWhereDeclared(member, arguments[0], written[0].type, entry.key) to
                        mutableWhereDeclared(member, arguments[1], written[1].type, entry.value)
                }
                if (readOnly) java.util.Collections.unmodifiableMap(entries) else entries
            }

            value is Set<*> && arguments.size == 1 -> {
                val elements =
                    value.mapTo(LinkedHashSet()) { element ->
                        mutableWhereDeclared(member, arguments[0], written[0].type, element)
                    }
                if (readOnly) java.util.Collections.unmodifiableSet(elements) else elements
            }

            value is Collection<*> && arguments.size == 1 -> {
                val elements =
                    value.mapTo(ArrayList()) { element ->
                        mutableWhereDeclared(member, arguments[0], written[0].type, element)
                    }
                if (readOnly) java.util.Collections.unmodifiableList(elements) else elements
            }

            value is Array<*> && arguments.size == 1 -> {
                // A copy of the same array class, so it fits wherever the array did.
                val copy = value.copyOf()
                val component = value.javaClass.componentType
                value.forEachIndexed { index, element ->
                    val fitted = mutableWhereDeclared(member, arguments[0], written[0].type, element)
                    if (component.isInstance(fitted)) {
                        java.lang.reflect.Array
                            .set(copy, index, fitted)
                    }
                }
                copy
            }

            else -> {
                value
            }
        }

    /**
     * [type] as the source wrote it: [declared], or [type] itself where [declared] is a type parameter, whose
     * place the source of [type] took.
     */
    private fun written(
        type: KType,
        declared: KType?,
    ): KType = if (declared == null || declared.classifier is KTypeParameter) type else declared

    private fun declaresMutableCollection(
        type: KType?,
        declared: KType?,
    ): Boolean {
        if (type == null) {
            return false
        }
        val written = written(type, declared)
        return isMutableCollection(written) ||
            type.arguments.withIndex().any { (index, projection) ->
                declaresMutableCollection(projection.type, written.arguments[index].type)
            }
    }

    /**
     * Whether the source wrote [type] as one of Kotlin's read-only collection interfaces, such as `List`. Every
     * other collection type may change: Kotlin's mutable interfaces, and the JDK's own types, such as
     * `SortedMap` and `ArrayList`.
     */
    private fun isReadOnlyCollection(type: KType): Boolean {
        val name = expandedName(type)
        return name.startsWith(KOTLIN_COLLECTION_PREFIX) && !name.startsWith(MUTABLE_COLLECTION_PREFIX)
    }

    /**
     * Whether [type] is one of Kotlin's mutable collection interfaces. Reflection gives a mutable interface and
     * its read-only one the same classifier, since both are one JVM class, and tells them apart only in the
     * type's name, which for a type alias is the name of the type it stands for.
     */
    private fun isMutableCollection(type: KType): Boolean = expandedName(type).startsWith(MUTABLE_COLLECTION_PREFIX)

    /**
     * The name of [type] as reflection gives it, or of the type that [type] stands for where it is a type alias.
     * Reflection writes that type in a comment after the alias, as in
     * `Names /* = kotlin.collections.MutableList<kotlin.String> */`, and does the same for each type argument
     * that is an alias. So the alias's own comment is the last one that no other comment contains, and it ends
     * the name; a type that is no alias, such as `List<Names /* = … */>`, ends otherwise.
     */
    private fun expandedName(type: KType): String {
        val name = type.toString()
        var depth = 0
        var opened = -1
        var index = 0
        while (index < name.length) {
            when {
                name.startsWith(COMMENT_OPEN, index) -> {
                    if (depth == 0) {
                        opened = index
                    }
                    depth++
                    index += COMMENT_OPEN.length
                }

                name.startsWith(COMMENT_CLOSE, index) -> {
                    depth--
                    index += COMMENT_CLOSE.length
                }

                else -> {
                    index++
                }
            }
        }
        return if (name.endsWith(COMMENT_CLOSE)) name.substring(opened + ALIAS_EXPANSION.length) else name
    }

    /**
     * Generates an argument of [type]. A value class is generated as the value it wraps, under the
     * parameter's name and constraints, and boxed through its primary constructor, so its `init`
     * block runs; a rule for the parameter or the value class supplies the value class itself. The
     * value that is not a value class is checked for `null` elements and given the mutable collections
     * that [type] declares, where the object engine generated it; what a rule gave is passed as it is. A
     * [rebuilt] type was built from the type arguments of the value classes that wrap it, so its
     * reflected Java type does not describe it; [declared] is that type as the value class's source wrote
     * it, which still says where a collection is mutable.
     */
    private fun generateArgument(
        context: ObjectConstructionContext<*>,
        type: KType,
        name: String,
        element: AnnotatedElement?,
        rebuilt: Boolean = false,
        declared: KType = type,
    ): Any? {
        val valueClass = type.jvmErasure
        if (!valueClass.isValue) {
            val value = context.generate(javaTypeOf(type, context.type, rebuilt), valueClass.java, name, element)
            val member = Member(context, name, element)
            requireElements(member, type, value, "${context.path}.$name")
            return mutableWhereDeclared(member, type, declared, value)
        }
        val constructor = valueClass.primaryConstructor!!.apply { isAccessible = true }
        if (context.hasExplicitOverride(name, valueClass.java)) {
            val ruled = context.generate(valueClass.java, valueClass.java, name, element)
            // A rule may give the value class, or the value it wraps, as Java code can only do.
            return if (ruled == null || valueClass.isInstance(ruled)) {
                ruled
            } else {
                box(context, valueClass, constructor, ruled, name)
            }
        }
        val underlying = constructor.parameters.single().type
        val wrapped = substituted(underlying, valueClass.typeParameters.zip(type.arguments).toMap())
        // A nullable value class may be null, which a primitive it wraps cannot express, so the wrapped value
        // is generated as nullable and takes the null policy, such as @Null or objectNullProbability. That
        // null is the value class's own; only a value class that is not nullable holds a null inside.
        val generated = if (type.isMarkedNullable) wrapped.withNullability(true) else wrapped
        val value =
            generateArgument(context, generated, name, element, rebuilt = generated !== underlying, underlying)
        return when {
            value != null -> box(context, valueClass, constructor, value, name)
            type.isMarkedNullable || !wrapped.isMarkedNullable -> null
            else -> box(context, valueClass, constructor, null, name)
        }
    }

    /**
     * The Java type of [type]. A type parameter of [owner] is the owner's own type variable, which the
     * resolver binds, also where a value class's type argument passed it on. A [rebuilt] type, and a
     * parameterized type of a constructor that takes a value class, which compiles to a synthetic JVM
     * constructor whose parameters keep no type arguments, take the Java type of their Kotlin form.
     */
    private fun javaTypeOf(
        type: KType,
        owner: Class<*>,
        rebuilt: Boolean,
    ): Type {
        val ownerParameter = owner.kotlin.typeParameters.indexOf(type.classifier)
        if (ownerParameter >= 0) {
            return owner.typeParameters[ownerParameter]
        }
        val reflected = type.javaType
        return if (rebuilt || (reflected is Class<*> && type.arguments.isNotEmpty())) {
            KotlinJavaTypes.of(type, owner)
        } else {
            reflected
        }
    }

    private fun box(
        context: ObjectConstructionContext<*>,
        valueClass: KClass<*>,
        constructor: KFunction<*>,
        value: Any?,
        name: String,
    ): Any =
        try {
            constructor.call(value)!!
        } catch (rejected: InvocationTargetException) {
            throw IllegalStateException(
                "Kotlin value class ${valueClass.java.name} rejected the value generated for '$name' of " +
                    "${context.type.name}; constrain the value it wraps or register a rule",
                rejected.targetException,
            )
        } catch (mismatch: IllegalArgumentException) {
            throw IllegalStateException(
                "Kotlin value class ${valueClass.java.name} cannot hold the ${value?.javaClass?.name} " +
                    "generated for '$name' of ${context.type.name}",
                mismatch,
            )
        }

    /**
     * The JVM parameters that carry the constructor parameters' annotations. A value class's
     * constructor has no JVM constructor of its own; the private one that boxes carries them.
     */
    private fun jvmParameters(
        type: Class<*>,
        constructor: KFunction<*>,
    ): List<Parameter> =
        constructor.javaConstructor?.parameters?.toList()
            ?: type.declaredConstructors
                .single()
                .parameters
                .toList()

    private fun propertyField(
        owner: Class<*>,
        name: String?,
    ): AnnotatedElement? =
        owner.kotlin.memberProperties
            .firstOrNull { property -> property.name == name }
            ?.javaField

    private fun propertyGetter(
        owner: Class<*>,
        name: String?,
    ): AnnotatedElement? =
        owner.kotlin.memberProperties
            .firstOrNull { property -> property.name == name }
            ?.javaGetter

    /**
     * The parameter's or its property's generation annotations, else those declared inside the value
     * classes it wraps, outermost first, else the parameter or its property for nullability.
     */
    private fun annotationElement(
        owner: Class<*>,
        parameter: KParameter,
        javaParameter: AnnotatedElement?,
    ): AnnotatedElement? {
        val field = propertyField(owner, parameter.name)
        return listOf(javaParameter, field).firstOrNull(::hasGenerationAnnotation)
            ?: valueClassAnnotationElement(parameter.type)
            ?: javaParameter
            ?: field
    }

    /**
     * The generation annotations of the property that a value class wraps: those of its constructor parameter,
     * of its field and of its getter together, where the parameter's win over the field's and the field's over
     * the getter's, as the object engine reads them for a value class that it generates itself. A value class
     * without any passes the question on to the value class it wraps.
     */
    private fun valueClassAnnotationElement(type: KType): AnnotatedElement? {
        val valueClass = type.jvmErasure
        if (!valueClass.isValue) {
            return null
        }
        val underlying = valueClass.primaryConstructor!!.parameters.single()
        val javaParameter =
            valueClass.java.declaredConstructors
                .single()
                .parameters
                .single()
        val declared =
            listOf(
                javaParameter,
                propertyField(valueClass.java, underlying.name),
                propertyGetter(valueClass.java, underlying.name),
            ).filter(::hasGenerationAnnotation)
        return when (declared.size) {
            0 -> valueClassAnnotationElement(underlying.type)
            1 -> declared.single()
            else -> MergedAnnotations(declared.filterNotNull())
        }
    }

    private fun hasGenerationAnnotation(element: AnnotatedElement?): Boolean =
        element?.annotations?.any { annotation ->
            val typeName = annotation.annotationClass.java.name
            typeName.startsWith("jakarta.validation.") ||
                typeName.startsWith("io.github.frikit.rdg.generator.object.")
        } == true

    /** The annotations of several declarations as one, where an earlier declaration's annotation of a type wins. */
    private class MergedAnnotations(
        private val declarations: List<AnnotatedElement>,
    ) : AnnotatedElement {
        override fun <A : Annotation> getAnnotation(annotationClass: Class<A>): A? =
            declarations.firstNotNullOfOrNull { declaration -> declaration.getAnnotation(annotationClass) }

        override fun getAnnotations(): Array<Annotation> =
            declarations
                .flatMap { declaration -> declaration.annotations.asList() }
                .distinctBy { annotation -> annotation.annotationClass }
                .toTypedArray()

        override fun getDeclaredAnnotations(): Array<Annotation> = annotations
    }

    /**
     * A constructor parameter that is being resolved: the construction it belongs to, its name and the
     * [element] whose annotations it is generated under.
     */
    private inner class Member(
        val context: ObjectConstructionContext<*>,
        val name: String,
        private val element: AnnotatedElement?,
    ) {
        /** Whether a `@Randomizer` names the generator of this parameter, on it or on its property's field. */
        private val randomized by lazy {
            listOf(element, propertyField(context.type, name)).any { annotated ->
                annotated?.isAnnotationPresent(Randomizer::class.java) == true
            }
        }

        /**
         * Whether the caller gives the values of [type] for this parameter: by a rule for the parameter itself,
         * by a type rule for the class of [type], which also gives the elements of that class inside a
         * collection, or by the generator of a `@Randomizer`.
         */
        fun ruled(type: KType): Boolean = randomized || context.hasExplicitOverride(name, type.jvmErasure.java)
    }

    /**
     * Which members of [owner] Kotlin declares non-null, by the three ways in which core names them; see
     * [requiresValue]. [byConstructor] holds, for each constructor of [owner], whether each of its JVM parameters
     * is required, [parameters] the primary constructor's parameters by name and [properties] the properties that
     * [owner] declares by name. All three are empty for a class that is not Kotlin's.
     */
    private class RequiredMembers(
        private val owner: Class<*>,
        private val byConstructor: Map<Executable, List<Boolean>>,
        private val parameters: Map<String?, Boolean>,
        private val properties: Map<String, Boolean>,
    ) {
        fun requiresValue(
            name: String,
            member: AnnotatedElement,
        ): Boolean {
            if (member is Parameter) {
                val constructor = member.declaringExecutable
                byConstructor[constructor]?.let { required -> return required[constructor.parameters.indexOf(member)] }
            }
            if (member is Field && member.declaringClass == owner) {
                return properties[name] ?: false
            }
            return parameters[name] ?: properties[name] ?: false
        }
    }

    private companion object {
        /** The members of each class that Kotlin declares non-null, read once per class. */
        private val REQUIRED_MEMBERS =
            object : ClassValue<RequiredMembers>() {
                override fun computeValue(type: Class<*>): RequiredMembers = requiredMembers(type)
            }

        private fun requiredMembers(owner: Class<*>): RequiredMembers {
            if (!owner.isAnnotationPresent(Metadata::class.java)) {
                return RequiredMembers(owner, emptyMap(), emptyMap(), emptyMap())
            }
            val kotlinType = owner.kotlin
            // A constructor that the JVM gives other parameters than Kotlin does, such as the synthetic one that
            // fills defaults in or one of an enum or an inner class, is not looked up by position.
            val byConstructor =
                owner.declaredConstructors
                    .mapNotNull<_, Pair<Executable, List<Boolean>>> { constructor ->
                        constructor.kotlinFunction
                            ?.valueParameters
                            ?.takeIf { parameters -> parameters.size == constructor.parameterCount }
                            ?.let { parameters ->
                                constructor to
                                    parameters.map { parameter -> required(parameter.type) }
                            }
                    }.toMap()
            val parameters =
                kotlinType.primaryConstructor
                    ?.valueParameters
                    .orEmpty()
                    .associate { parameter -> parameter.name to required(parameter.type) }
            val properties =
                kotlinType.declaredMemberProperties.associate { property ->
                    property.name to required(property.returnType)
                }
            return RequiredMembers(owner, byConstructor, parameters, properties)
        }

        /**
         * Whether a member of [type] must not be `null`: [type] holds no `null`, and where it is a value class,
         * neither does the type that it wraps, with the value class's type arguments in place, at any depth. A
         * value class over a nullable type may hold `null`, as the adapter builds it.
         */
        private fun required(type: KType): Boolean {
            if (!holdsNoNull(type)) {
                return false
            }
            val valueClass = type.classifier as? KClass<*>
            if (valueClass == null || !valueClass.isValue) {
                return true
            }
            val underlying =
                valueClass.primaryConstructor!!
                    .parameters
                    .single()
                    .type
            return required(substituted(underlying, valueClass.typeParameters.zip(type.arguments).toMap()))
        }

        /**
         * [type] with the type parameters in [bindings] replaced by their arguments at any depth, or [type]
         * itself when none occurs. A parameter bound to a star projection stays itself at the top, so the
         * failure names it, and is a star projection inside a type argument.
         */
        private fun substituted(
            type: KType,
            bindings: Map<KTypeParameter, KTypeProjection>,
        ): KType {
            val classifier = type.classifier
            if (classifier is KTypeParameter) {
                val argument = bindings[classifier]?.type ?: return type
                return argument.withNullability(type.isMarkedNullable || argument.isMarkedNullable)
            }
            val arguments =
                type.arguments.map { projection ->
                    val argument = projection.type
                    val binding = (argument?.classifier as? KTypeParameter)?.let(bindings::get)
                    when {
                        argument == null -> projection
                        binding != null && binding.type == null -> KTypeProjection.STAR
                        else -> KTypeProjection(projection.variance, substituted(argument, bindings))
                    }
                }
            return if (arguments == type.arguments) {
                type
            } else {
                (classifier as KClass<*>).createType(arguments, type.isMarkedNullable)
            }
        }

        /** The static field in which Kotlin keeps the instance of an `object`. */
        private const val OBJECT_INSTANCE = "INSTANCE"

        /** The static functions that Kotlin compiles into a value class. */
        private const val VALUE_CLASS_DEFAULT = "constructor-impl\$default"
        private const val VALUE_CLASS_BOX = "box-impl"

        /** The package of the JDK's collections and maps, such as `List`, `LinkedList` and `Map`. */
        private const val JDK_COLLECTIONS_PACKAGE = "java.util."

        /** What follows the name of a type alias in a type's name, before the type that the alias stands for. */
        private const val ALIAS_EXPANSION = "/* = "
        private const val COMMENT_OPEN = "/*"
        private const val COMMENT_CLOSE = "*/"

        /** How reflection names Kotlin's collection interfaces, such as `kotlin.collections.List`. */
        private const val KOTLIN_COLLECTION_PREFIX = "kotlin.collections."

        /** How reflection names the mutable collection interfaces: `kotlin.collections.MutableList` and the others. */
        private const val MUTABLE_COLLECTION_PREFIX = "kotlin.collections.Mutable"
    }
}
