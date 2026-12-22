package com.amesingularity.snipjpeg.ui.crop

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.abs

class PinchZoomTest {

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

    // --- 自由モード（拘束なし）---

    @Test
    fun scaleUp_doublesAroundCenter() {
        val src = source(1920, 1080)
        // 960×540・中心 (960,540) を 2 倍 → 全画像
        assertArrayEquals(
            intArrayOf(0, 0, 1920, 1080),
            pinchScaleCoords(src, 480, 270, 1440, 810, 2f, 0f, 0f, null),
        )
    }

    @Test
    fun scaleDown_halvesAroundCenter() {
        val src = source(1920, 1080)
        // 960×540・中心 (960,540) を 0.5 倍 → 480×270
        assertArrayEquals(
            intArrayOf(720, 405, 1200, 675),
            pinchScaleCoords(src, 480, 270, 1440, 810, 0.5f, 0f, 0f, null),
        )
    }

    @Test
    fun factorOneNoTranslation_isIdentity() {
        val src = source(1920, 1080)
        assertArrayEquals(
            intArrayOf(100, 200, 500, 350),
            pinchScaleCoords(src, 100, 200, 500, 350, 1f, 0f, 0f, null),
        )
    }

    @Test
    fun offCenterRect_scalesAroundItsOwnCenter() {
        val src = source(1920, 1080)
        // 中心 (300,200) の 200×100 を 2 倍 → 400×200（中心据え置き）
        assertArrayEquals(
            intArrayOf(100, 100, 500, 300),
            pinchScaleCoords(src, 200, 150, 400, 250, 2f, 0f, 0f, null),
        )
    }

    @Test
    fun scaleUp_clampedToImageSize() {
        val src = source(1920, 1080)
        // 3 倍 → 2880×1620 は画像寸法でクランプされ全画像になる
        assertArrayEquals(
            intArrayOf(0, 0, 1920, 1080),
            pinchScaleCoords(src, 480, 270, 1440, 810, 3f, 0f, 0f, null),
        )
    }

    @Test
    fun scaleDown_minSizeIsOnePx() {
        val src = source(1920, 1080)
        // 0.001 倍 → 0.96×0.54 は各辺 1px へ。中心 (960,540) のまま
        // l = 960-0.5 = 959.5 → 960、t = 540-0.5 = 539.5 → 540
        assertArrayEquals(
            intArrayOf(960, 540, 961, 541),
            pinchScaleCoords(src, 480, 270, 1440, 810, 0.001f, 0f, 0f, null),
        )
    }

    @Test
    fun translation_clampsInsideImage() {
        val src = source(1920, 1080)
        // 200×200・中心 (200,200) を (1000,1000) 並進 → 中心 (1200,1200)。
        // 下端が 1080 を超えるため t は 880 へクランプ（x は収まる）
        assertArrayEquals(
            intArrayOf(1100, 880, 1300, 1080),
            pinchScaleCoords(src, 100, 100, 300, 300, 1f, 1000f, 1000f, null),
        )
    }

    @Test
    fun scaleAndTranslation_combined() {
        val src = source(1920, 1080)
        // 400×200・中心 (200,100) を 2 倍 → 800×400。(-200,-100) 並進で中心 (0,0)
        // へ → 左上クランプされ (0,0) 起点になる
        assertArrayEquals(
            intArrayOf(0, 0, 800, 400),
            pinchScaleCoords(src, 0, 0, 400, 200, 2f, -200f, -100f, null),
        )
    }

    @Test
    fun free_preservesAspectRatio() {
        val src = source(1920, 1080)
        // 16:9 の 960×540 を 1.3 倍 → 1248×702（16:9 保持）
        val out = pinchScaleCoords(src, 480, 270, 1440, 810, 1.3f, 0f, 0f, null)
        assertArrayEquals(intArrayOf(336, 189, 1584, 891), out)
        val w = (out[2] - out[0]).toLong()
        val h = (out[3] - out[1]).toLong()
        assertTrue("ratio: $out", w * 9 == h * 16)
    }

    // --- 拘束モード ---

    @Test
    fun constrained_scaleDown_preservesRatio() {
        val src = source(1920, 1080)
        // 最大 4:3 矩形 1440×1080 を 0.5 倍 → 720×540（中心 (960,540)）
        assertArrayEquals(
            intArrayOf(600, 270, 1320, 810),
            pinchScaleCoords(src, 240, 0, 1680, 1080, 0.5f, 0f, 0f, AspectConstraint(4, 3)),
        )
    }

    @Test
    fun constrained_scaleUp_clampedToMaxRatioRect() {
        val src = source(1920, 1080)
        // 最大 4:3 矩形（1440×1080）でのピンチアウトは比率を崩さず据え置き
        assertArrayEquals(
            intArrayOf(240, 0, 1680, 1080),
            pinchScaleCoords(src, 240, 0, 1680, 1080, 2f, 0f, 0f, AspectConstraint(4, 3)),
        )
    }

    @Test
    fun constrained_withTranslation() {
        val src = source(1920, 1080)
        // 400×300（4:3）を 0.5 倍 → 200×150。(300,200) 並進 → 中心 (900,550)
        assertArrayEquals(
            intArrayOf(800, 475, 1000, 625),
            pinchScaleCoords(src, 400, 200, 800, 500, 0.5f, 300f, 200f, AspectConstraint(4, 3)),
        )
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
        val constraints = listOf<AspectConstraint?>(
            null,
            AspectConstraint(1, 1),
            AspectConstraint(4, 3),
            AspectConstraint(3, 4),
            AspectConstraint(1920, 1080),
        )
        val rnd = Random(3L)
        for ((w, h, mcu) in dims) {
            val (mw, mh) = mcu
            val src = source(w, h, mw, mh)
            repeat(300) {
                // ランダムな有効矩形（画像内）
                val rl = rnd.nextInt(w)
                val rt = rnd.nextInt(h)
                val rr = rl + 1 + rnd.nextInt(w - rl)
                val rb = rt + 1 + rnd.nextInt(h - rt)
                val factor = 0.05f + rnd.nextFloat() * 3f
                val dx = (rnd.nextFloat() - 0.5f) * 2 * w
                val dy = (rnd.nextFloat() - 0.5f) * 2 * h
                val con = constraints[rnd.nextInt(constraints.size)]

                val out = pinchScaleCoords(src, rl, rt, rr, rb, factor, dx, dy, con)

                // 4辺が画像内・最低サイズ 1px
                assertTrue("bounds: ${out.toList()}", 0 <= out[0] && out[2] <= w && 0 <= out[1] && out[3] <= h)
                assertTrue("min size: ${out.toList()}", out[2] - out[0] >= 1 && out[3] - out[1] >= 1)

                // 中心はクランプを伴わない限り保たれる（丸め誤差 ≤1px）
                val ow = out[2] - out[0]
                val oh = out[3] - out[1]
                val expCx = ((rl + rr) / 2f + dx).coerceIn(ow / 2f, w - ow / 2f)
                val expCy = ((rt + rb) / 2f + dy).coerceIn(oh / 2f, h - oh / 2f)
                assertTrue("center x: $out", abs((out[0] + out[2]) / 2f - expCx) <= 1f)
                assertTrue("center y: $out", abs((out[1] + out[3]) / 2f - expCy) <= 1f)

                // 単調性：factor が大きい方へ面積は非減少（同一中心・並進）
                val small = pinchScaleCoords(src, rl, rt, rr, rb, factor / 2f, dx, dy, con)
                val area = ow.toLong() * oh
                val sArea = (small[2] - small[0]).toLong() * (small[3] - small[1])
                assertTrue("monotonic: $out vs ${small.toList()}", sArea <= area)

                // 拘束時の比率近似（最低サイズ 1px への丸めが発生する場合を除外）
                if (con != null) {
                    val rawW = (rr - rl) * factor
                    val rawH = rawW * con.height / con.width.toFloat()
                    if (rawW >= 2f && rawH >= 2f) {
                        val cw = con.width.toLong()
                        val ch = con.height.toLong()
                        // 各辺の丸め誤差 <1px からの外積誤差上限
                        val ratioBound = (cw + ch) / 2 + 2
                        assertTrue(
                            "ratio: $out vs $con",
                            abs(ow.toLong() * ch - oh.toLong() * cw) <= ratioBound,
                        )
                    }
                }

                // snapAndClamp を合成しても画像内の有効矩形のまま
                val snapped = snapAndClampCoords(src, out[0], out[1], out[2], out[3])
                assertTrue("snapped x bounds: ${snapped.toList()}", 0 <= snapped[0] && snapped[2] <= w)
                assertTrue("snapped y bounds: ${snapped.toList()}", 0 <= snapped[1] && snapped[3] <= h)
                assertTrue("snapped min width: $snapped", snapped[2] - snapped[0] >= mw)
                assertTrue("snapped min height: $snapped", snapped[3] - snapped[1] >= mh)
            }
        }
    }
}