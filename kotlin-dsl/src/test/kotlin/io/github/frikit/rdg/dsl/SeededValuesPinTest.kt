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
 * change of seeded output: with the pinned core unchanged it is a defect, and after a move of the pinned core
 * it is core's change, which core's changelog lists.
 */
class SeededValuesPinTest :
    DescribeSpec({

        describe("rdg<T>() with a seed") {

            it("pins a data class, built through its primary constructor") {
                rdg<PinnedDataClass> { config { seed(1L) } } shouldBe
                    PinnedDataClass(
                        label = "aDzHdEmHkI",
                        count = -1573356505,
                        total = -4476479161427507509L,
                        ratio = 0.44691651532694254,
                        flag = false,
                        notes =
                            listOf(
                                "NSPemdJmXULcAvk",
                                "cxKnVZOhfsXwdAPCFX",
                                "YfsxNjJajxWOzIyltrc",
                                "SrChvsTooAHSqQoMS",
                            ),
                    )
                rdg<PinnedDataClass> { config { seed(42L) } } shouldBe
                    PinnedDataClass(
                        label = "umUJLSpMrhbQslcoa",
                        count = -711077977,
                        total = -5154310527955744195L,
                        ratio = 0.7358834546907366,
                        flag = false,
                        notes =
                            listOf(
                                "vamfUZRzRKM",
                                "vwhBTFgrIpJMzATFDa",
                                "ScTCiIytHVBqiDpzS",
                            ),
                    )
            }

            it("pins a list from a text seed") {
                rdgList<PinnedDataClass>(2) { config { seed("pin") } } shouldBe
                    listOf(
                        PinnedDataClass(
                            label = "qPOrxmKwKdXHDBuck",
                            count = -286259420,
                            total = -6194016438497072960L,
                            ratio = 0.6466586693412231,
                            flag = false,
                            notes =
                                listOf(
                                    "JvnBJsMLBuRjCnyL",
                                    "MIJKIvAJuFmAJIPIUIHN",
                                    "yMLsywNOpUe",
                                    "WmsFRWmiBAsMfbj",
                                    "MhSzcUZmRPYTGTFL",
                                    "BGayTXkkMDmUN",
                                    "ScPcRx",
                                ),
                        ),
                        PinnedDataClass(
                            label = "FfbwveHNRooSxZYK",
                            count = -2126112497,
                            total = 8276007662892271098L,
                            ratio = 0.6857894554498626,
                            flag = true,
                            notes =
                                listOf(
                                    "KWsFEqOCi",
                                    "XgukwOvHn",
                                    "iOcJw",
                                    "pIdGqqbA",
                                    "XTOASs",
                                    "ewUvEUFJmPQEPiWcl",
                                ),
                        ),
                    )
            }

            it("pins a value class and a class that holds one") {
                rdg<PinnedCode> { config { seed(1L) } } shouldBe PinnedCode("foHvtpEuTssf")
                rdg<PinnedTagged> { config { seed(42L) } } shouldBe
                    PinnedTagged(PinnedCode("SxXGVoywSmyyBFppBF"), -100869541)
            }

            it("pins the subclass and the values of a sealed type") {
                (1L..4L).map { seed -> rdg<PinnedShape> { config { seed(seed) } } } shouldBe
                    listOf(
                        PinnedPoint,
                        PinnedRectangle(-915803597, 2068531061),
                        PinnedPoint,
                        PinnedRectangle(953615019, -1080240510),
                    )
            }

            it("pins a class with a no-argument constructor, filled field by field") {
                fun values(seed: Long) =
                    rdg<PinnedMutable> { config { seed(seed) } }.let { it ->
                        listOf(it.label, it.count, it.ratio, it.flag)
                    }

                values(1L) shouldBe listOf("LURuvIrooHaahVeMRUn", 1992566240, 0.9547802936854108, false)
                values(42L) shouldBe listOf("WcPwsjZHm", -2016323180, 0.542311945868558, false)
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
