package com.amesingularity.snipjpeg.ui.crop

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class OrientationMapperTest {

    @Test
    fun displaySize_keepsDimensionsForOrientations1To4() {
        for (orientation in 1..4) {
            assertEquals(4000 to 3000, OrientationMapper.displaySize(4000, 3000, orientation))
        }
    }

    @Test
    fun displaySize_swapsDimensionsForOrientations5To8() {
        for (orientation in 5..8) {
            assertEquals(3000 to 4000, OrientationMapper.displaySize(4000, 3000, orientation))
        }
    }

    @Test
    fun displaySize_fallsBackForOutOfRangeOrientation() {
        assertEquals(4000 to 3000, OrientationMapper.displaySize(4000, 3000, 0))
        assertEquals(4000 to 3000, OrientationMapper.displaySize(4000, 3000, 9))
    }

    @Test
    fun toDisplayCoords_mapsAllOrientations() {
        val srcW = 4000
        val srcH = 3000
        // ソース矩形 (100, 200)-(500, 600)
        val expected = mapOf(
            1 to intArrayOf(100, 200, 500, 600),
            2 to intArrayOf(3500, 200, 3900, 600),
            3 to intArrayOf(3500, 2400, 3900, 2800),
            4 to intArrayOf(100, 2400, 500, 2800),
            5 to intArrayOf(200, 100, 600, 500),
            6 to intArrayOf(2400, 100, 2800, 500),
            7 to intArrayOf(2400, 3500, 2800, 3900),
            8 to intArrayOf(200, 3500, 600, 3900),
        )
        for ((orientation, coords) in expected) {
            assertArrayEquals(
                "orientation=$orientation",
                coords,
                OrientationMapper.toDisplayCoords(100, 200, 500, 600, orientation, srcW, srcH),
            )
        }
    }

    @Test
    fun toDisplayCoords_isIdentityForOutOfRangeOrientation() {
        val input = intArrayOf(100, 200, 500, 600)
        assertArrayEquals(
            input,
            OrientationMapper.toDisplayCoords(100, 200, 500, 600, 0, 4000, 3000),
        )
        assertArrayEquals(
            input,
            OrientationMapper.toDisplayCoords(100, 200, 500, 600, 9, 4000, 3000),
        )
    }

    @Test
    fun toDisplayCoords_mapsFullImageToDisplaySize() {
        val srcW = 4000
        val srcH = 3000
        for (orientation in 1..8) {
            val (dispW, dispH) = OrientationMapper.displaySize(srcW, srcH, orientation)
            assertArrayEquals(
                "orientation=$orientation",
                intArrayOf(0, 0, dispW, dispH),
                OrientationMapper.toDisplayCoords(0, 0, srcW, srcH, orientation, srcW, srcH),
            )
        }
    }

    @Test
    fun deltaToSource_mapsAllOrientations() {
        val expected = mapOf(
            1 to (3f to -5f),
            2 to (-3f to -5f),
            3 to (-3f to 5f),
            4 to (3f to 5f),
            5 to (-5f to 3f),
            6 to (-5f to -3f),
            7 to (5f to -3f),
            8 to (5f to 3f),
        )
        for ((orientation, pair) in expected) {
            val actual = OrientationMapper.deltaToSource(3f, -5f, orientation)
            assertEquals("orientation=$orientation dx", pair.first, actual.first, 0f)
            assertEquals("orientation=$orientation dy", pair.second, actual.second, 0f)
        }
    }

    @Test
    fun deltaToSource_isIdentityForOutOfRangeOrientation() {
        assertEquals(3f to -5f, OrientationMapper.deltaToSource(3f, -5f, 0))
        assertEquals(3f to -5f, OrientationMapper.deltaToSource(3f, -5f, 9))
    }

    @Test
    fun sourceCornerFor_agreesWithToDisplayCornerMapping() {
        val srcW = 64
        val srcH = 48
        // ソース空間の各 corner における 1×1 px の微小矩形
        val sourceCorners = mapOf(
            1 to intArrayOf(0, 0, 1, 1),                       // TL
            2 to intArrayOf(srcW - 1, 0, srcW, 1),             // TR
            3 to intArrayOf(srcW - 1, srcH - 1, srcW, srcH),   // BR
            4 to intArrayOf(0, srcH - 1, 1, srcH),             // BL
        )
        for (orientation in 1..8) {
            val (dispW, dispH) = OrientationMapper.displaySize(srcW, srcH, orientation)
            for ((sourceCorner, r) in sourceCorners) {
                val d = OrientationMapper.toDisplayCoords(
                    r[0], r[1], r[2], r[3], orientation, srcW, srcH,
                )
                // 微小矩形が収まる表示 corner を決定する
                val displayMode = when {
                    d[2] <= dispW / 2 && d[3] <= dispH / 2 -> 1 // TL
                    d[0] >= dispW / 2 && d[3] <= dispH / 2 -> 2 // TR
                    d[0] >= dispW / 2 && d[1] >= dispH / 2 -> 3 // BR
                    else -> 4 // BL
                }
                assertEquals(
                    "orientation=$orientation sourceCorner=$sourceCorner",
                    sourceCorner,
                    OrientationMapper.sourceCornerFor(orientation, displayMode),
                )
            }
        }
    }

    @Test
    fun sourceCornerFor_isIdentityForOutOfRangeOrientation() {
        for (mode in 1..4) {
            assertEquals(mode, OrientationMapper.sourceCornerFor(0, mode))
            assertEquals(mode, OrientationMapper.sourceCornerFor(9, mode))
        }
    }
}
