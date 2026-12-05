/*
 * Copyright (c) 2026 random-data-generator contributors
 *
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */
package io.github.frikit.rdg.dsl

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe

/**
 * Pins the literal values that a seed gives, one class per construction path. A value that moves here is a
 * change of seeded output: with the pinned core unchanged it is a finding, and after a move of the pinned core
 * it is core's change, which core's changelog lists.
 */
class SeededValuesPinTest :
    DescribeSpec({

        describe("rdg<T>() with a seed") {

            it("pins a data class, built through its primary constructor") {
                rdg<PinnedDataClass> { config { seed(1L) } } shouldBe
                    PinnedDataClass(
                        label = "JGRUsTHnuGZwCMOz",
                        count = 66693677,
                        total = -2136038850343678423L,
                        ratio = 0.8339795769480058,
                        flag = false,
                        notes =
                            listOf(
                                "CgpVTSkny",
                                "MCHXmHlDJvcuJ",
                                "VSeHzklikjBucZU",
                                "ZvesqVI",
                                "ZEZxWhyBTwyu",
                                "sUboIbgDBgFnfNntQ",
                                "IeEqE",
                            ),
                    )
                rdg<PinnedDataClass> { config { seed(42L) } } shouldBe
                    PinnedDataClass(
                        label = "ikKpNPQMpYZABvJPTt",
                        count = -306606486,
                        total = -2966396608616765459L,
                        ratio = 0.4234890106508873,
                        flag = true,
                        notes =
                            listOf(
                                "vXCvWdDwdMpg",
                                "ZlsairprzKDRIcPWeFXo",
                                "xulHMmzuGEcKZvgcP",
                                "cwxCmfEBNiRJtTOSeGP",
                                "OVpDcOcxDK",
                                "SBOLztcOUYgNpzj",
                                "rgxnJYAYDUrjsneaMOL",
                            ),
                    )
            }

            it("pins a list from a text seed") {
                rdgList<PinnedDataClass>(2) { config { seed("pin") } } shouldBe
                    listOf(
                        PinnedDataClass(
                            label = "iFKyyZJmB",
                            count = 1061234477,
                            total = -6003358576890264220L,
                            ratio = 0.7722842233482701,
                            flag = false,
                            notes = listOf("KzlJhDfDyPendSiwk", "FyFOwRCJEFysCvMkAJC"),
                        ),
                        PinnedDataClass(
                            label = "nitMDgCPzMV",
                            count = 62049361,
                            total = 1731437262548819418L,
                            ratio = 0.29954138806857167,
                            flag = false,
                            notes = listOf("uGuWHyboqsOJVMIlvf", "oqXVAGUhqc", "SQfyaXNxrq", "XSpTEqfuV"),
                        ),
                    )
            }

            it("pins a value class and a class that holds one") {
                rdg<PinnedCode> { config { seed(1L) } } shouldBe PinnedCode("fnCLzwkTTiX")
                rdg<PinnedTagged> { config { seed(42L) } } shouldBe
                    PinnedTagged(PinnedCode("YryXeerLfXbri"), 1384007150)
            }

            it("pins the subclass and the values of a sealed type") {
                (1L..4L).map { seed -> rdg<PinnedShape> { config { seed(seed) } } } shouldBe
                    listOf(
                        PinnedCircle(-1438339408),
                        PinnedCircle(-185457070),
                        PinnedRectangle(-2020811680, -683312089),
                        PinnedCircle(-1177713606),
                    )
            }

            it("pins a class with a no-argument constructor, filled field by field") {
                fun values(seed: Long) =
                    rdg<PinnedMutable> { config { seed(seed) } }.let { it ->
                        listOf(it.label, it.count, it.ratio, it.flag)
                    }

                values(1L) shouldBe listOf("ZJkXCYcq", 442663138, 0.1845172089131366, false)
                values(42L) shouldBe listOf("yaLAoIhZn", -1055277018, 0.5785004712123677, false)
            }
        }
    })

data class PinnedDataClass(
    val label: String,
    val count: Int,
    val total: Long,
    val ratio: Double,
    val flag: Boolean,
    val notes: List<String>,
)

@JvmInline
value class PinnedCode(
    val text: String,
)

data class PinnedTagged(
    val code: PinnedCode,
    val count: Int,
)

sealed interface PinnedShape

data class PinnedCircle(
    val radius: Int,
) : PinnedShape

data class PinnedRectangle(
    val width: Int,
    val height: Int,
) : PinnedShape

data object PinnedPoint : PinnedShape

class PinnedMutable {
    var label: String = ""
    var count: Int = 0
    var ratio: Double = 0.0
    var flag: Boolean = false
}
