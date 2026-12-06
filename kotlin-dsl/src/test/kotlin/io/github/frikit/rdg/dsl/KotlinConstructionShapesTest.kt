/*
 * Copyright (c) 2026 random-data-generator contributors
 *
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */
package io.github.frikit.rdg.dsl

import io.github.frikit.rdg.generator.Generator
import io.github.frikit.rdg.generator.`object`.ObjectConstructionPolicy
import io.github.frikit.rdg.generator.`object`.Randomizer
import io.github.frikit.rdg.generator.`object`.exception.ObjectGenerationException
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.types.shouldBeSameInstanceAs
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size
import java.util.LinkedList
import java.util.SortedMap

/**
 * Shapes of Kotlin classes that the construction adapter builds, and what it does with the values that it passes
 * to their constructors.
 */
class KotlinConstructionShapesTest :
    DescribeSpec({

        describe("default parameters") {

            it("builds a class of var properties with one default through its primary constructor") {
                val ordinary = rdg<VarWithDefault> { config { seed(7L) } }

                ordinary.label shouldBe "fixed"
                ordinary shouldBe rdg<VarWithDefault> { config { seed(7L) } }
            }

            it("builds such a class through its primary constructor under the bypass policy too") {
                val bypassed =
                    rdg<VarWithDefault> {
                        config {
                            seed(7L)
                            constructionPolicy(ObjectConstructionPolicy.UNSAFE_CONSTRUCTOR_BYPASS)
                        }
                    }

                // The adapter cannot see the policy, so a class it claims is built the same way under each.
                bypassed.label shouldBe "fixed"
                bypassed shouldBe rdg<VarWithDefault> { config { seed(7L) } }
            }

            it("lets a rule replace the default of such a class") {
                rdg<VarWithDefault> { rule(VarWithDefault::label) { "ruled" } }.label shouldBe "ruled"
            }

            it("keeps the default of a value class that is generated itself, and runs its init block") {
                rdg<DefaultedCode>() shouldBe DefaultedCode("fixed")
                rdg<DefaultedCodes> { config { seed(7L) } }.codes.toSet() shouldBe setOf(DefaultedCode("fixed"))
                rdg<DefaultedCount>() shouldBe DefaultedCount(3)
            }

            it("keeps the default of the primary constructor where a secondary one has a default too") {
                rdg<TwiceDefaulted>() shouldBe TwiceDefaulted(123)
            }

            it("lets a rule replace the default of a value class") {
                rdg<DefaultedCode> { rule("text") { "ruled" } } shouldBe DefaultedCode("ruled")
            }
        }

        describe("singletons") {

            it("returns the instance of an object in a private class") {
                rdg<HiddenSignal> { config { seed(7L) } } shouldBeSameInstanceAs HiddenSignal.stop()
                rdg<HiddenSingleton>() shouldBeSameInstanceAs HiddenSingleton
            }

            it("returns the instance of a companion object in a private class") {
                rdg<HiddenHost.Companion>() shouldBeSameInstanceAs HiddenHost.Companion
            }
        }

        describe("a class with only secondary constructors") {

            it("fails with what to do, not with advice to add the module that is already there") {
                val failure = shouldThrow<ObjectGenerationException> { rdg<SecondaryOnly>() }

                failure.messages() shouldContain
                    "Kotlin type ${SecondaryOnly::class.java.name} has a val and no primary constructor to build it " +
                    "through; register a type rule for it"
            }

            it("is generated from a type rule") {
                rdg<SecondaryOnly> { ruleForType<SecondaryOnly> { SecondaryOnly(3) } }.label shouldBe "3"
            }
        }

        describe("mutable collections") {

            it("gives a parameter declared as a mutable collection a collection that can change") {
                val bag = rdg<MutableBag> { config { seed(7L) } }
                val sizes = listOf(bag.list.size, bag.set.size, bag.map.size)

                bag.list.add("added")
                bag.set.add("added")
                bag.map["added"] = 1

                listOf(bag.list.size, bag.set.size, bag.map.size) shouldBe sizes.map { size -> size + 1 }
            }

            it("keeps the elements that the seed gives, in their order") {
                val bag =
                    rdg<MutableBag> {
                        config {
                            seed(7L)
                            collectionSize(2, 2)
                        }
                    }

                bag.list shouldBe listOf("QscBh", "rEVeSzVszXdHxm")
                bag.set.toList() shouldBe listOf("vHAMskRnUIm", "AyReARDIlysl")
                bag.map.entries.map { entry -> entry.key to entry.value } shouldBe
                    listOf("PkUgxREIEVThUllxEheh" to -1094172145, "ZLjuZikCAPPcU" to 1347633084)
            }

            it("gives mutable collections inside a collection too, and leaves null as it is") {
                val nested =
                    rdg<NestedMutableBag> {
                        config {
                            seed(7L)
                            collectionSize(2, 2)
                        }
                    }

                nested.rows shouldBe listOf(listOf(423715235, 142714824), listOf(964528473, 1619010647))
                nested.byName.entries.map { entry -> entry.key to entry.value.toList() } shouldBe
                    listOf(
                        "VGyhCLe" to listOf("XTkShiGjMZPSnhwAgT", "ikYlkZhTbjJAYcdBro"),
                        "WyNwFhnJxYugsdX" to listOf("EzEpwQKfNrpwpFFlR", "HxUnLLQbiDWXzSTvdUcT"),
                    )
                nested.rows.first().add(1)
                nested.byName.values
                    .first()
                    .add("added")
                shouldThrow<UnsupportedOperationException> {
                    (nested.rows as MutableList<MutableList<Int>>).add(mutableListOf())
                }
                nested.maybe shouldBe null
            }

            it("sees a mutable collection behind a type alias") {
                val aliased =
                    rdg<AliasedBag> {
                        config {
                            seed(7L)
                            collectionSize(2, 2)
                        }
                    }

                aliased.names.add("added")
                aliased.maybe!!.add("added")
                aliased.inner.first().add("added")
                aliased.twice.add("added")
                aliased.rows.first().add("added")

                listOf(aliased.names, aliased.maybe, aliased.inner.first(), aliased.twice, aliased.rows.first())
                    .map { names -> names?.size } shouldBe listOf(3, 3, 3, 3, 3)
            }

            it("keeps a read-only collection of an aliased mutable one read-only") {
                val aliased =
                    rdg<AliasedBag> {
                        config {
                            seed(7L)
                            collectionSize(2, 2)
                        }
                    }
                val generic =
                    rdg<GenericAliasBag> {
                        config {
                            seed(7L)
                            collectionSize(2, 2)
                        }
                    }

                listOf(aliased.inner, aliased.rows, generic.readOnly).forEach { outer ->
                    shouldThrow<UnsupportedOperationException> {
                        (outer as MutableList<MutableList<String>>).add(mutableListOf())
                    }
                }
                generic.readOnly.first().add("added")
                generic.mutable.add("added")
                generic.mutableOfAliases.add(mutableListOf("added"))
                generic.mutableOfAliases.first().add("added")

                listOf(generic.readOnly.first().size, generic.mutable.size, generic.mutableOfAliases.size) shouldBe
                    listOf(3, 3, 3)
            }

            it("gives the elements of an array mutable collections, and leaves a null element as it is") {
                val arrays =
                    rdg<ArrayOfMutableBag> {
                        config {
                            seed(7L)
                            collectionSize(2, 2)
                        }
                    }
                val nulls = rdg<ArrayOfNullableMutableBag> { ruleForType<MutableList<String>?> { null } }

                arrays.rows.forEach { row -> row.add("added") }

                arrays.rows.map { row -> row.size } shouldBe listOf(3, 3)
                nulls.rows.toSet() shouldBe setOf(null)
            }

            it("gives a nested value class the mutable collection that it wraps") {
                val outside =
                    rdg<MutableOutside> {
                        config {
                            seed(7L)
                            collectionSize(2, 2)
                        }
                    }

                outside.inside.children.add("added")

                outside.inside.children.size shouldBe 3
            }

            it("passes the collection that a rule gives as the rule gave it") {
                val rows = LinkedList(listOf(mutableListOf("one")))
                val names = mutableListOf("a")

                val concrete = rdg<ConcreteRows> { rule(ConcreteRows::rows) { rows } }
                val bag = rdg<MutableBag> { rule(MutableBag::list) { names } }
                val typed = rdg<MutableBag> { ruleForType<MutableList<String>> { names } }

                concrete.rows shouldBeSameInstanceAs rows
                concrete.rows shouldBe listOf(listOf("one"))
                bag.list shouldBeSameInstanceAs names
                typed.list shouldBeSameInstanceAs names
            }

            it("gives a parameter declared as a collection class a copy only where the copy is of that class") {
                val generated =
                    rdg<ConcreteGenerated> {
                        config {
                            seed(7L)
                            collectionSize(2, 2)
                        }
                    }

                generated.rows.map { row -> row.size } shouldBe listOf(2, 2)
                generated.names.size shouldBe 2
                generated.rows.add(mutableListOf("added"))
                generated.names.add("added")
                // An ArrayList is what the adapter copies into; a LinkedList keeps what core gave, lists included,
                // which core gives as lists that can change.
                generated.rows.first().add("added")
                generated.linked.size shouldBe 2
                generated.linked.first().add("added") shouldBe true
            }

            it("gives a generic value class the mutable collection that it wraps") {
                val rows =
                    rdg<GenericRowsHolder> {
                        config {
                            seed(7L)
                            collectionSize(1, 1)
                        }
                    }

                rows.held.rows.add(1)
                rows.nested.rows.add(mutableListOf("added"))
                rows.nested.rows
                    .first()
                    .add("added")

                listOf(
                    rows.held.rows.size,
                    rows.nested.rows.size,
                    rows.nested.rows
                        .first()
                        .size,
                ) shouldBe
                    listOf(2, 2, 2)
            }

            it("keeps a sorted map sorted where its values become mutable") {
                val sorted =
                    rdg<SortedBag> {
                        config {
                            seed(7L)
                            collectionSize(3, 3)
                        }
                    }
                val keys = sorted.byName.keys.toList()

                sorted.byName.values
                    .first()
                    .add("added")
                sorted.byName["\u0000first"] = mutableListOf()

                keys shouldBe keys.sorted()
                sorted.byName.values.map { names -> names.size } shouldBe listOf(0, 4, 3, 3)
                sorted.byName.firstKey() shouldBe "\u0000first"
            }

            it("leaves a read-only collection as core returned it, which core gives as a collection that can change") {
                val readOnly = rdg<ReadOnlyBag> { config { seed(7L) } }

                readOnly.list.javaClass shouldBe java.util.ArrayList::class.java
                readOnly.map.javaClass shouldBe java.util.LinkedHashMap::class.java
                (readOnly.list as MutableList<String>).add("added") shouldBe true
            }
        }

        describe("constraints inside a value class") {

            it("meets a getter's constraint on the wrapped property of a nested value class") {
                rdg<GetterSizedCode> { config { seed(7L) } }.text.length shouldBe 3
                rdg<GetterSizedHolder> { config { seed(7L) } }.code.text.length shouldBe 3
            }

            it("meets the constraints of the parameter and of the field of the wrapped property together") {
                val root = rdg<DoublyConstrainedCode> { config { seed(7L) } }
                val nested = rdg<DoublyConstrainedHolder> { config { seed(7L) } }

                root.text.length shouldBe 3
                nested.code.text.length shouldBe 3
                nested.code.text.isBlank() shouldBe false
            }
        }

        describe("elements that are not nullable") {

            it("fails with the member path for a null in a list of a type that is not nullable") {
                val failure =
                    shouldThrow<ObjectGenerationException> {
                        rdg<ElementHolder> { ruleForType<ElementItem?> { null } }
                    }

                failure.messages().joinToString("\n") shouldContain
                    "Kotlin non-null element 'ElementHolder.items[0]' of ${ElementHolder::class.java.name} resolved " +
                    "to null"
            }

            it("fails with the member path for a null value of a map and a null element of an array") {
                val inMap =
                    shouldThrow<ObjectGenerationException> {
                        rdg<ElementMapHolder> { ruleForType<ElementItem?> { null } }
                    }
                val inArray =
                    shouldThrow<ObjectGenerationException> {
                        rdg<ElementArrayHolder> { ruleForType<ElementItem?> { null } }
                    }

                inMap.messages().joinToString("\n") shouldContain "Kotlin non-null element 'ElementMapHolder.byName["
                inArray.messages().joinToString("\n") shouldContain
                    "Kotlin non-null element 'ElementArrayHolder.rows[0][0]'"
            }

            it("accepts a null element where the element type is nullable or a type parameter") {
                val nullable = rdg<NullableElementHolder> { ruleForType<ElementItem?> { null } }
                val generic = rdg<GenericElementUser> { ruleForType<ElementItem?> { null } }

                nullable.items.toSet() shouldBe setOf(null)
                generic.box.items.toSet() shouldBe setOf(null)
            }

            it("fails with the member path for a null in the list that a nested value class wraps") {
                val failure =
                    shouldThrow<ObjectGenerationException> {
                        rdg<ElementWrapHolder> { ruleForType<ElementItem?> { null } }
                    }

                failure.messages().joinToString("\n") shouldContain
                    "Kotlin non-null element 'ElementWrapHolder.wrap[0]'"
            }

            it("passes on what a rule gives the parameter unread, which is the caller's own object") {
                val unreadable = Unreadable()
                val withNull = listOf(ElementItem(1), null)

                val unread = rdg<UnreadHolder> { rule(UnreadHolder::rows) { unreadable } }
                val holder = rdg<ElementHolder> { rule("items") { withNull } }

                unread.rows shouldBeSameInstanceAs unreadable
                holder.items shouldBeSameInstanceAs withNull
            }

            it("passes on a collection that a type rule gives as an element unread") {
                val unreadable = Unreadable()

                val nested = rdg<UnreadNestedHolder> { ruleForType<List<Int>> { unreadable } }

                nested.byName.values.forEach { rows -> rows shouldBeSameInstanceAs unreadable }
                nested.byName.isEmpty() shouldBe false
            }

            it("passes on what the generator of a @Randomizer gives unread") {
                val holder = rdg<RandomizedHolder>()

                (holder.rows is Unreadable) shouldBe true
                (holder.wrapped.rows is Unreadable) shouldBe true
            }

            it("takes what a rule gives a parameter whose type argument is projected in") {
                val items = mutableListOf<Any?>(null, 3)
                val array = arrayOf<Any?>(null, 3)

                rdg<SinkHolder> { rule(SinkHolder::items) { items } }.items shouldBeSameInstanceAs items
                rdg<ArraySinkHolder> { rule(ArraySinkHolder::items) { array } }.items shouldBeSameInstanceAs array
                rdg<ArraySinkCode> { rule(ArraySinkCode::items) { array } }.items shouldBeSameInstanceAs array
            }

            it("does not check the elements of a type argument that is projected in, which may hold null") {
                val sink = rdg<ElementSinkHolder> { ruleForType<ElementItem?> { null } }

                sink.items.toSet() shouldBe setOf<Any?>(null)
            }

            it("leaves an iterable that is not a collection unread, since it may be readable only once") {
                val bag = rdg<OneShotBag> { rule(OneShotBag::numbers) { OneShot(listOf(42).iterator()) } }

                bag.numbers.toList() shouldBe listOf(42)
            }

            it("does not take the type arguments of a caller's own class for the types of its elements") {
                val iterable = rdg<OddBag> { rule(OddBag::odd) { Odd<Int>(listOf(null)) } }
                val list = rdg<OddListBag> { rule(OddListBag::odd) { OddList<Int>(listOf(null)) } }

                iterable.odd.toList() shouldBe listOf(null)
                list.odd shouldBe listOf(null)
            }

            it("accepts a list whose elements are all there") {
                rdg<ElementHolder> { config { seed(7L) } }.items shouldNotBe emptyList<ElementItem>()
            }
        }
    })

private fun Throwable.messages(): List<String?> = generateSequence(this) { it.cause }.map { it.message }.toList()

data class VarWithDefault(
    var id: Int,
    var label: String = "fixed",
)

@JvmInline
value class DefaultedCode(
    val text: String = "fixed",
) {
    init {
        require(text.isNotBlank()) { "blank code" }
    }
}

data class DefaultedCodes(
    val codes: List<DefaultedCode>,
)

@JvmInline
value class DefaultedCount(
    val count: Int = 3,
)

@JvmInline
value class TwiceDefaulted(
    val count: Int = 123,
) {
    constructor(text: String = "other") : this(text.length)
}

private sealed class HiddenSignal {
    private data object Stop : HiddenSignal()

    companion object {
        fun stop(): HiddenSignal = Stop
    }
}

private object HiddenSingleton

private class HiddenHost {
    companion object
}

class SecondaryOnly {
    val label: String

    constructor(number: Int) {
        label = number.toString()
    }

    constructor(text: String, repeat: Int) {
        label = text.repeat(repeat)
    }
}

data class MutableBag(
    val list: MutableList<String>,
    val set: MutableSet<String>,
    val map: MutableMap<String, Int>,
)

data class ReadOnlyBag(
    val list: List<String>,
    val set: Set<String>,
    val map: Map<String, Int>,
)

data class NestedMutableBag(
    val rows: List<MutableList<Int>>,
    val byName: Map<String, MutableSet<String>>,
    val maybe: MutableList<String>? = null,
)

typealias MutableNames = MutableList<String>

typealias MutableNamesAgain = MutableNames

typealias MutableNameRows = List<MutableNames>

data class AliasedBag(
    val names: MutableNames,
    val maybe: MutableNames?,
    val inner: List<MutableNames>,
    val twice: MutableNamesAgain,
    val rows: MutableNameRows,
)

typealias MutableBagOf<T> = MutableList<T>

typealias ReadOnlyOf<T> = List<T>

data class GenericAliasBag(
    val mutable: MutableBagOf<String>,
    val readOnly: ReadOnlyOf<MutableNames>,
    val mutableOfAliases: MutableBagOf<MutableNames>,
)

data class ArrayOfMutableBag(
    val rows: Array<MutableList<String>>,
)

data class ArrayOfNullableMutableBag(
    val rows: Array<MutableList<String>?>,
)

@JvmInline
value class MutableInside(
    val children: MutableList<String>,
)

data class MutableOutside(
    val inside: MutableInside,
)

data class ConcreteRows(
    val rows: LinkedList<MutableList<String>>,
)

data class ConcreteGenerated(
    val rows: ArrayList<MutableList<String>>,
    val names: LinkedList<String>,
    val linked: LinkedList<MutableList<String>>,
)

@JvmInline
value class GenericRows<T>(
    val rows: MutableList<T>,
)

data class GenericRowsHolder(
    val held: GenericRows<Int>,
    val nested: GenericRows<MutableList<String>>,
)

data class SortedBag(
    val byName: SortedMap<String, MutableList<String>>,
)

@JvmInline
value class GetterSizedCode(
    @get:Size(min = 3, max = 3) val text: String,
)

data class GetterSizedHolder(
    val code: GetterSizedCode,
)

@JvmInline
value class DoublyConstrainedCode(
    @param:NotBlank @field:Size(min = 3, max = 3) val text: String,
)

data class DoublyConstrainedHolder(
    val code: DoublyConstrainedCode,
)

data class ElementItem(
    val id: Int,
)

data class ElementHolder(
    val items: List<ElementItem>,
)

data class ElementMapHolder(
    val byName: Map<String, ElementItem>,
)

data class ElementArrayHolder(
    val rows: Array<List<ElementItem>>,
)

@JvmInline
value class ElementWrap(
    val items: List<ElementItem>,
)

data class ElementWrapHolder(
    val wrap: ElementWrap,
)

data class NullableElementHolder(
    val items: List<ElementItem?>,
)

/** A list that fails when it is read through its iterator. */
class Unreadable : AbstractList<Int>() {
    override val size: Int
        get() = 2

    override fun get(index: Int): Int = index

    override fun iterator(): Iterator<Int> = error("the list was read")
}

data class UnreadHolder(
    val rows: List<Int>,
)

class UnreadableRows : Generator<List<Int>> {
    override fun generate(): List<Int> = Unreadable()
}

@JvmInline
value class RandomizedRows(
    @field:Randomizer(UnreadableRows::class) val rows: List<Int>,
)

data class RandomizedHolder(
    @field:Randomizer(UnreadableRows::class) val rows: List<Int>,
    val wrapped: RandomizedRows,
)

data class UnreadNestedHolder(
    val byName: Map<String, List<Int>>,
)

class SinkHolder(
    val items: MutableList<in String>,
)

class ArraySinkHolder(
    val items: Array<in String>,
)

@JvmInline
value class ArraySinkCode(
    val items: Array<in String>,
)

class ElementSinkHolder(
    val items: MutableList<in ElementItem>,
)

class OneShot(
    private val once: Iterator<Int>,
) : Iterable<Int> {
    override fun iterator(): Iterator<Int> = once
}

data class OneShotBag(
    val numbers: Iterable<Int>,
)

class Odd<T>(
    private val items: List<String?>,
) : Iterable<String?> {
    override fun iterator(): Iterator<String?> = items.iterator()
}

data class OddBag(
    val odd: Odd<Int>,
)

class OddList<T>(
    private val items: List<String?>,
) : AbstractList<String?>() {
    override val size: Int
        get() = items.size

    override fun get(index: Int): String? = items[index]
}

data class OddListBag(
    val odd: OddList<Int>,
)

data class GenericElements<T>(
    val items: List<T>,
)

data class GenericElementUser(
    val box: GenericElements<ElementItem?>,
)
