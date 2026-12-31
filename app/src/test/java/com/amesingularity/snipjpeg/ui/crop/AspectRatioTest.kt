package com.amesingularity.snipjpeg.ui.crop

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.abs

class AspectRatioTest {

    private fun source(
        width: Int,
        height: Int,
        imcuW: Int = 16,
        imcuH: Int = 16,
        orientation: Int = 1,
    ) = SourceImage(
        path = "source.jpg",
        width = width,
        height = height,
        imcuW = imcuW,
        imcuH = imcuH,
        progressive = false,
        orientation = orientation,
    )

    // --- aspectConstraint / customAspectConstraint ---

    @Test
    fun free_returnsNull() {
        assertNull(aspectConstraint(source(1920, 1080), 0, "", ""))
        assertNull(aspectConstraint(source(1920, 1080), 0, "3", "4"))
    }

    @Test
    fun unknownIndex_returnsNull() {
        assertNull(aspectConstraint(source(1920, 1080), -1, "3", "4"))
        assertNull(aspectConstraint(source(1920, 1080), 3, "3", "4"))
    }

    @Test
    fun original_returnsSourceRatio() {
        assertEquals(
            AspectConstraint(4000, 3000),
            aspectConstraint(source(4000, 3000), 1, "", ""),
        )
    }

    @Test
    fun original_isIndependentOfOrientation() {
        // 表示向きの 5–8 では表示の縦横が入れ替わるが、ソース矩形の幅:高さは
        // ソース画像の幅:高さと一致する（表示画像の比率に追従する）
        for (orientation in 1..8) {
            val src = source(4000, 3000, orientation = orientation)
            assertEquals(
                "orientation=$orientation",
                AspectConstraint(4000, 3000),
                aspectConstraint(src, 1, "", ""),
            )
        }
    }

    @Test
    fun custom_mapsDisplayRatioToSourceSpace() {
        // 縦3・横4 → 表示 4:3（orientation 1–4 はソース空間も同一）
        assertEquals(
            AspectConstraint(4, 3),
            aspectConstraint(source(1920, 1080), 2, "3", "4"),
        )
    }

    @Test
    fun custom_swapsComponentsForRotatedOrientations() {
        // orientation 5–8 ではソース空間の幅:高さが表示と逆 → 縦:横
        assertEquals(
            AspectConstraint(3, 4),
            aspectConstraint(source(1920, 1080, orientation = 6), 2, "3", "4"),
        )
    }

    @Test
    fun custom_rejectsInvalidInputs() {
        val src = source(1920, 1080)
        assertNull(aspectConstraint(src, 2, "", "4"))           // 縦が空
        assertNull(aspectConstraint(src, 2, "3", ""))           // 横 missing
        assertNull(aspectConstraint(src, 2, " 3", "4"))         // 空白
        assertNull(aspectConstraint(src, 2, "0", "4"))          // ゼロ
        assertNull(aspectConstraint(src, 2, "-3", "4"))         // 負数
        assertNull(aspectConstraint(src, 2, "3.5", "4"))        // 非整数
        assertNull(aspectConstraint(src, 2, "abc", "4"))        // 非数値
        assertNull(aspectConstraint(src, 2, "2147483648", "4")) // オーバーフロー
    }

    // --- refitAspectCoords ---

    @Test
    fun refit_square_fitsLargestSquareInImage() {
        val src = source(1920, 1080)
        // 全画像（中心 960,540）→ 最大正方形 1080×1080、中心保ち（上下はクランプ）
        assertArrayEquals(
            intArrayOf(420, 0, 1500, 1080),
            refitAspectCoords(src, 0, 0, 1920, 1080, AspectConstraint(1, 1)),
        )
    }

    @Test
    fun refit_originalRatio_fitsFullImage() {
        val src = source(1920, 1080)
        // 任意のサブ矩形からでもオリジナル比率（16:9）→ 全画像へフィット
        assertArrayEquals(
            intArrayOf(0, 0, 1920, 1080),
            refitAspectCoords(src, 100, 100, 500, 300, AspectConstraint(1920, 1080)),
        )
    }

    @Test
    fun refit_preservesCenterWhenNotClamped() {
        val src = source(1920, 1080)
        // 4:3 → 1440×1080。入力矩形の中心 (960,540) を保つ
        assertArrayEquals(
            intArrayOf(240, 0, 1680, 1080),
            refitAspectCoords(src, 860, 440, 1060, 640, AspectConstraint(4, 3)),
        )
    }

    @Test
    fun refit_4x3InPortraitImage_fitsWidth() {
        val src = source(1080, 1920)
        // 縦長画像での 4:3（幅が律速）→ 1080×810、中心 (540,960) を保つ
        assertArrayEquals(
            intArrayOf(0, 555, 1080, 1365),
            refitAspectCoords(src, 0, 0, 1080, 1920, AspectConstraint(4, 3)),
        )
    }

    @Test
    fun refit_clampsToImageWhenCenterNearEdge() {
        val src = source(1920, 1080)
        // 左上隅の矩形（中心 50,50）→ 正方形 1080 は左上へクランプ
        assertArrayEquals(
            intArrayOf(0, 0, 1080, 1080),
            refitAspectCoords(src, 0, 0, 100, 100, AspectConstraint(1, 1)),
        )
    }

    @Test
    fun refit_isIdempotent() {
        val src = source(1920, 1080)
        val con = AspectConstraint(4, 3)
        val once = refitAspectCoords(src, 100, 200, 900, 500, con)
        val twice = refitAspectCoords(src, once[0], once[1], once[2], once[3], con)
        assertArrayEquals(once, twice)
    }

    // --- constrainMoveCoords ---

    @Test
    fun move_preservesSizeAndSlidesAlongEdge() {
        val src = source(1920, 1080)
        // 右端を越えてドラッグ → 幅 320 を保ったまま左へスライド
        assertArrayEquals(
            intArrayOf(1600, 100, 1920, 300),
            constrainMoveCoords(src, 1800, 100, 2120, 300),
        )
        // 下端を越えてドラッグ → 高さ 300 を保ったまま上へスライド
        assertArrayEquals(
            intArrayOf(100, 780, 420, 1080),
            constrainMoveCoords(src, 100, 1000, 420, 1300),
        )
        // 左上を越えてドラッグ → 0 へクランプ
        assertArrayEquals(
            intArrayOf(0, 0, 150, 50),
            constrainMoveCoords(src, -50, -20, 100, 30),
        )
    }

    @Test
    fun move_insideBounds_isUnchanged() {
        val src = source(1920, 1080)
        assertArrayEquals(
            intArrayOf(100, 50, 500, 400),
            constrainMoveCoords(src, 100, 50, 500, 400),
        )
    }

    // --- constrainResizeCoords ---

    @Test
    fun resize_allCornersAnchorFixed() {
        val src = source(1920, 1080)
        val con = AspectConstraint(1, 1) // 到達 400×300 → 幅優勢で 400×400
        // TL ドラッグ: アンカー BR (500,400) 固定
        assertArrayEquals(
            intArrayOf(100, 0, 500, 400),
            constrainResizeCoords(src, 100, 100, 500, 400, 1, con),
        )
        // TR ドラッグ: アンカー BL (100,400) 固定
        assertArrayEquals(
            intArrayOf(100, 0, 500, 400),
            constrainResizeCoords(src, 100, 100, 500, 400, 2, con),
        )
        // BR ドラッグ: アンカー TL (100,100) 固定
        assertArrayEquals(
            intArrayOf(100, 100, 500, 500),
            constrainResizeCoords(src, 100, 100, 500, 400, 3, con),
        )
        // BL ドラッグ: アンカー TR (500,100) 固定
        assertArrayEquals(
            intArrayOf(100, 100, 500, 500),
            constrainResizeCoords(src, 100, 100, 500, 400, 4, con),
        )
    }

    @Test
    fun resize_dominantAxisFollowsPointer() {
        val src = source(1920, 1080)
        // 制約 2:1、アンカー (0,0)、到達 (100,30): k = max(100/2, 30/1) = 50 → 100×50
        assertArrayEquals(
            intArrayOf(0, 0, 100, 50),
            constrainResizeCoords(src, 0, 0, 100, 30, 3, AspectConstraint(2, 1)),
        )
        // 到達 (100,80): k = max(50, 80) = 80 → 160×80（高さ駆動）
        assertArrayEquals(
            intArrayOf(0, 0, 160, 80),
            constrainResizeCoords(src, 0, 0, 100, 80, 3, AspectConstraint(2, 1)),
        )
    }

    @Test
    fun resize_shrinksToFitImageFromAnchor() {
        val src = source(1920, 1080)
        // アンカー TR (1900,900)、BL corner を大きく外へ → 下端（高さ 180）で律速
        // k = max(1900, 160) = 1900 → 1900×1900 ははみ出し → kFit = 180 → 180×180
        assertArrayEquals(
            intArrayOf(1720, 900, 1900, 1080),
            constrainResizeCoords(src, 0, 900, 1900, 1060, 4, AspectConstraint(1, 1)),
        )
    }

    @Test
    fun resize_crossedDragAtImageEdge_staysWithinImage() {
        val src = source(1920, 1080)
        val con = AspectConstraint(1, 1)
        // ドラッグがアンカーを越え、かつアンカー端が画像端にある raw 矩形。
        // 以前は left = -1 / right = width + 1 のような範囲外結果になり得た。
        val cases = listOf(
            intArrayOf(2320, 1480, 1920, 1080) to 1, // TL を右下方へ大きく（アンカーが右下端）
            intArrayOf(0, 100, -300, 300) to 2,      // TR を左方へ大きく（アンカーが左端）
            intArrayOf(0, 0, -300, -300) to 3,       // BR を左上方へ大きく（アンカーが左上角）
            intArrayOf(2220, 880, 1920, 1080) to 4,  // BL を右方へ大きく（アンカーが右端）
        )
        for ((raw, corner) in cases) {
            val out = constrainResizeCoords(src, raw[0], raw[1], raw[2], raw[3], corner, con)
            assertTrue("x bounds: ${out.toList()}", 0 <= out[0] && out[0] < out[2] && out[2] <= src.width)
            assertTrue("y bounds: ${out.toList()}", 0 <= out[1] && out[1] < out[3] && out[3] <= src.height)
        }
    }

    @Test
    fun invariantsHoldForCrossedDragRects() {
        val dims = listOf(
            Triple(1920, 1080, 16 to 16),
            Triple(1021, 765, 8 to 8),
            Triple(33, 17, 16 to 16),
        )
        val constraints = listOf(
            AspectConstraint(1, 1),
            AspectConstraint(4, 3),
            AspectConstraint(1920, 1080),
        )
        val rnd = Random(11L)
        for ((w, h, mcu) in dims) {
            val (mw, mh) = mcu
            val src = source(w, h, mw, mh)
            repeat(200) {
                // ジェスチャと同じ作製方法：開始矩形＋大きなオフセットで raw 矩形が
                // 反転・画像外へはみ出す場合を含む
                val rl = rnd.nextInt(w)
                val rt = rnd.nextInt(h)
                val rr = rl + 1 + rnd.nextInt(w - rl)
                val rb = rt + 1 + rnd.nextInt(h - rt)
                val corner = 1 + rnd.nextInt(4)
                val si = rnd.nextInt(2 * w + 1) - w
                val sj = rnd.nextInt(2 * h + 1) - h
                val raw = when (corner) {
                    1 -> intArrayOf(rl + si, rt + sj, rr, rb)
                    2 -> intArrayOf(rl, rt + sj, rr + si, rb)
                    3 -> intArrayOf(rl, rt, rr + si, rb + sj)
                    else -> intArrayOf(rl + si, rt, rr, rb + sj)
                }
                val constraint = constraints[rnd.nextInt(constraints.size)]
                val out = constrainResizeCoords(src, raw[0], raw[1], raw[2], raw[3], corner, constraint)
                assertTrue("x bounds: ${out.toList()}", 0 <= out[0] && out[0] < out[2] && out[2] <= w)
                assertTrue("y bounds: ${out.toList()}", 0 <= out[1] && out[1] < out[3] && out[3] <= h)
                assertTrue("min size: ${out.toList()}", out[2] - out[0] >= 1 && out[3] - out[1] >= 1)
                // snapAndClamp を通しても画像内の有効矩形のまま
                val snapped = snapAndClampCoords(src, out[0], out[1], out[2], out[3])
                assertTrue("snapped x bounds: ${snapped.toList()}", 0 <= snapped[0] && snapped[2] <= w)
                assertTrue("snapped y bounds: ${snapped.toList()}", 0 <= snapped[1] && snapped[3] <= h)
            }
        }
    }

    // --- 乱数不変条件 ---

    @Test
    fun invariantsHoldForRandomInputs() {
        val dims = listOf(
            Triple(1920, 1080, 16 to 16),
            Triple(1021, 765, 8 to 8),
            Triple(1920, 1080, 16 to 8),
            Triple(33, 17, 16 to 16),
            Triple(640, 480, 16 to 16),
        )
        val constraints = listOf(
            AspectConstraint(1, 1),
            AspectConstraint(4, 3),
            AspectConstraint(3, 4),
            AspectConstraint(1920, 1080),
            AspectConstraint(21, 9),
        )
        val rnd = Random(7L)
        for ((w, h, mcu) in dims) {
            val (mw, mh) = mcu
            val src = source(w, h, mw, mh)
            repeat(200) {
                // ランダムな有効矩形（画像内）
                val rl = rnd.nextInt(w)
                val rt = rnd.nextInt(h)
                val rr = rl + 1 + rnd.nextInt(w - rl)
                val rb = rt + 1 + rnd.nextInt(h - rt)
                val constraint = constraints[rnd.nextInt(constraints.size)]
                val cw = constraint.width.toLong()
                val ch = constraint.height.toLong()
                // 比率近似の誤差上限（各辺の丸め &lt;1px からの外積誤差）
                val ratioBound = (cw + ch) / 2 + 2

                // --- refit: 境界・比率近似・冪等性 ---
                val refit = refitAspectCoords(src, rl, rt, rr, rb, constraint)
                assertTrue("refit x bounds: ${refit.toList()}", 0 <= refit[0] && refit[0] < refit[2] && refit[2] <= w)
                assertTrue("refit y bounds: ${refit.toList()}", 0 <= refit[1] && refit[1] < refit[3] && refit[3] <= h)
                val rw = (refit[2] - refit[0]).toLong()
                val rh = (refit[3] - refit[1]).toLong()
                assertTrue("refit ratio: $refit vs $constraint", abs(rw * ch - rh * cw) <= ratioBound)
                assertArrayEquals(
                    "refit idempotent: ${refit.toList()}",
                    refit,
                    refitAspectCoords(src, refit[0], refit[1], refit[2], refit[3], constraint),
                )

                // --- move: サイズ保持・境界・スライド ---
                val dx = rnd.nextInt(2 * w + 1) - w
                val dy = rnd.nextInt(2 * h + 1) - h
                val moved = constrainMoveCoords(src, rl + dx, rt + dy, rr + dx, rb + dy)
                assertEquals("move width preserved", rr - rl, moved[2] - moved[0])
                assertEquals("move height preserved", rb - rt, moved[3] - moved[1])
                assertTrue("move x bounds: ${moved.toList()}", 0 <= moved[0] && moved[2] <= w)
                assertTrue("move y bounds: ${moved.toList()}", 0 <= moved[1] && moved[3] <= h)

                // --- resize: アンカー完全保持・境界・比率近似・スナップ後の有効性 ---
                for (corner in 1..4) {
                    val out = constrainResizeCoords(src, rl, rt, rr, rb, corner, constraint)
                    when (corner) {
                        1 -> {
                            assertEquals(rr, out[2])
                            assertEquals(rb, out[3])
                        }
                        2 -> {
                            assertEquals(rl, out[0])
                            assertEquals(rb, out[3])
                        }
                        3 -> {
                            assertEquals(rl, out[0])
                            assertEquals(rt, out[1])
                        }
                        4 -> {
                            assertEquals(rr, out[2])
                            assertEquals(rt, out[1])
                        }
                    }
                    assertTrue("resize x bounds: ${out.toList()}", 0 <= out[0] && out[0] < out[2] && out[2] <= w)
                    assertTrue("resize y bounds: ${out.toList()}", 0 <= out[1] && out[1] < out[3] && out[3] <= h)
                    val ow = (out[2] - out[0]).toLong()
                    val oh = (out[3] - out[1]).toLong()
                    assertTrue("resize ratio: $out vs $constraint", abs(ow * ch - oh * cw) <= ratioBound)
                    // snapAndClamp を通しても画像内の有効矩形のまま
                    val snapped = snapAndClampCoords(src, out[0], out[1], out[2], out[3])
                    assertTrue("snapped x bounds: ${snapped.toList()}", 0 <= snapped[0] && snapped[2] <= w)
                    assertTrue("snapped y bounds: ${snapped.toList()}", 0 <= snapped[1] && snapped[3] <= h)
                }
            }
        }
    }
}