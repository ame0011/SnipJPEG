package com.amesingularity.snipjpeg.ui.crop

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

class SnapAndClampTest {

    private fun source(
        width: Int,
        height: Int,
        imcuW: Int = 16,
        imcuH: Int = 16,
    ) = SourceImage(
        path = "source.jpg",
        width = width,
        height = height,
        imcuW = imcuW,
        imcuH = imcuH,
        progressive = false,
        orientation = 1,
    )

    @Test
    fun fullImage_isUnchangedForAlignedDimensions() {
        val src = source(1920, 1080)
        assertArrayEquals(
            intArrayOf(0, 0, 1920, 1080),
            snapAndClampCoords(src, 0, 0, 1920, 1080),
        )
    }

    @Test
    fun fullImage_keepsUnalignedImageEdge() {
        val src = source(1021, 765, imcuW = 8, imcuH = 8)
        assertArrayEquals(
            intArrayOf(0, 0, 1021, 765),
            snapAndClampCoords(src, 0, 0, 1021, 765),
        )
    }

    @Test
    fun fullImage_keepsTrailingPartialBandWhenRemainderBelowHalfMcu() {
        // 100x100 (iMCU 16x16): 端数 4 < iMCU/2 でも画像端まで切り落とさない
        val src = source(100, 100)
        assertArrayEquals(
            intArrayOf(0, 0, 100, 100),
            snapAndClampCoords(src, 0, 0, 100, 100),
        )
    }

    @Test
    fun nonMultipleHeight_alignsTopLeftAndKeepsImageEdge() {
        // 1920x1080 の 4:2:0。top は 16 の倍数 1008 に整列し、bottom は画像端 1080 を許容する
        val src = source(1920, 1080)
        assertArrayEquals(
            intArrayOf(0, 1008, 1920, 1080),
            snapAndClampCoords(src, 0, 1000, 1920, 1080),
        )
    }

    @Test
    fun rectSmallerThanMcu_expandsToOneMcu() {
        val src = source(1920, 1080)
        assertArrayEquals(
            intArrayOf(96, 96, 112, 112),
            snapAndClampCoords(src, 101, 101, 103, 103),
        )
    }

    @Test
    fun outOfBounds_clampsToImage() {
        val src = source(1920, 1080)
        assertArrayEquals(
            intArrayOf(0, 0, 1920, 1080),
            snapAndClampCoords(src, -50, -50, 5000, 5000),
        )
    }

    @Test
    fun oneMcuImage_returnsFullImage() {
        val src = source(16, 16)
        assertArrayEquals(
            intArrayOf(0, 0, 16, 16),
            snapAndClampCoords(src, 5, 5, 10, 10),
        )
    }

    @Test
    fun nonSquareMcu_422_alignsWidth16Height8() {
        val src = source(1920, 1080, imcuW = 16, imcuH = 8)
        assertArrayEquals(
            intArrayOf(32, 32, 304, 200),
            snapAndClampCoords(src, 35, 35, 300, 200),
        )
    }

    @Test
    fun grayscale_8x8_alignsTo8() {
        val src = source(1021, 765, imcuW = 8, imcuH = 8)
        assertArrayEquals(
            intArrayOf(16, 16, 504, 400),
            snapAndClampCoords(src, 13, 13, 500, 400),
        )
    }

    @Test
    fun invariantsHoldForRandomRects() {
        val dims = listOf(
            Triple(1920, 1080, 16 to 16),
            Triple(4000, 3000, 16 to 16),
            Triple(1021, 765, 8 to 8),
            Triple(1920, 1080, 16 to 8),
            Triple(33, 17, 16 to 16),
            Triple(16, 16, 16 to 16),
        )
        val rnd = Random(0L)
        for ((w, h, mcu) in dims) {
            val (mw, mh) = mcu
            val src = source(w, h, mw, mh)
            repeat(500) {
                val l = rnd.nextInt(w * 2 + mw) - w / 2
                val t = rnd.nextInt(h * 2 + mh) - h / 2
                val r = l + rnd.nextInt(w + mw) - w / 2
                val b = t + rnd.nextInt(h + mh) - h / 2
                val res = snapAndClampCoords(src, l, t, r, b)
                assertEquals(4, res.size)
                val rl = res[0]
                val rt = res[1]
                val rr = res[2]
                val rb = res[3]

                assertTrue("bounds: $rl,$rt,$rr,$rb in ${w}x$h", 0 <= rl && rl <= rr && rr <= w)
                assertTrue("bounds: $rl,$rt,$rr,$rb in ${w}x$h", 0 <= rt && rt <= rb && rb <= h)
                assertTrue("min width: $res for mcuW=$mw", rr - rl >= mw)
                assertTrue("min height: $res for mcuH=$mh", rb - rt >= mh)
                assertEquals("left aligned: $res", 0, rl % mw)
                assertEquals("top aligned: $res", 0, rt % mh)
                assertTrue("right aligned or edge: $res w=$w mw=$mw", rr % mw == 0 || rr == w)
                assertTrue("bottom aligned or edge: $res h=$h mh=$mh", rb % mh == 0 || rb == h)
                assertArrayEquals(
                    "idempotent: $res from ($l,$t,$r,$b)",
                    res,
                    snapAndClampCoords(src, rl, rt, rr, rb),
                )
            }
        }
    }
}
